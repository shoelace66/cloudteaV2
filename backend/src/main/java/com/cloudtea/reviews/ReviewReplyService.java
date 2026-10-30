package com.cloudtea.reviews;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;

/** All writers lock policy -> review -> job. Model calls never hold a database transaction. */
@Service
public class ReviewReplyService {
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final ReviewReplyGateway model;
    private final int callsPerHour;
    private static final String SCOPE = "tenant_id=:t::uuid AND store_id=:s::uuid";
    public ReviewReplyService(JdbcClient jdbc, TransactionTemplate tx, ReviewReplyGateway model,
                              @Value("${cloudtea.reviews.model-calls-per-store-hour:30}") int callsPerHour) {
        this.jdbc=jdbc; this.tx=tx; this.model=model; this.callsPerHour=Math.max(1,callsPerHour);
    }
    private JdbcClient.StatementSpec scoped(String sql, String tenant, String store) {
        return jdbc.sql(sql).param("t",tenant).param("s",store);
    }
    private static long number(Map<String,Object> row,String key) { return ((Number)row.get(key)).longValue(); }
    private static ApiException conflict(String message) { return new ApiException(HttpStatus.CONFLICT,"REVIEW_STATE_CONFLICT",message); }
    private Map<String,Object> lockPolicy(String tenant,String store) {
        scoped("INSERT INTO review_reply_policy(tenant_id,store_id) VALUES(:t::uuid,:s::uuid) ON CONFLICT DO NOTHING",tenant,store).update();
        return scoped("SELECT * FROM review_reply_policy WHERE "+SCOPE+" FOR UPDATE",tenant,store).query().singleRow();
    }
    public Map<String,Object> policy(ActorPrincipal actor) {
        var rows=scoped("SELECT enabled,revision FROM review_reply_policy WHERE "+SCOPE,actor.tenantId(),actor.storeId()).query().listOfRows();
        var result=new LinkedHashMap<String,Object>();
        result.put("enabled",!rows.isEmpty()&&Boolean.TRUE.equals(rows.getFirst().get("enabled")));
        result.put("revision",rows.isEmpty()?0:number(rows.getFirst(),"revision"));
        result.put("modelAvailable",model.available());
        result.put("pendingCount",scoped("SELECT count(*) FROM review_reply_job WHERE "+SCOPE+" AND status IN ('QUEUED','RUNNING')",actor.tenantId(),actor.storeId()).query(Long.class).single());
        return result;
    }
    public Map<String,Object> setPolicy(ActorPrincipal actor,boolean enabled,long expectedRevision) {
        return tx.execute(status->{
            var old=lockPolicy(actor.tenantId(),actor.storeId());
            if(number(old,"revision")!=expectedRevision)throw conflict("开关已被其他操作更新，请刷新后重试");
            if(enabled&&!model.available())throw conflict("文本模型未配置或已停用，请联系管理员配置后再开启");
            if(Boolean.TRUE.equals(old.get("enabled"))==enabled)return policy(actor);
            scoped("UPDATE review_reply_policy SET enabled=:enabled,revision=revision+1,updated_by=:a::uuid,updated_at=now() WHERE "+SCOPE,actor.tenantId(),actor.storeId())
                .param("enabled",enabled).param("a",actor.actorId()).update();
            if(enabled)enqueueEligible(actor.tenantId(),actor.storeId(),number(old,"revision")+1,null);
            else {
                scoped("UPDATE review_reply_job SET status='CANCELLED',fence=fence+1,lease_until=NULL,error_message=NULL,updated_at=now() WHERE "+SCOPE+" AND status IN ('QUEUED','RUNNING')",actor.tenantId(),actor.storeId()).update();
                scoped("UPDATE review_reply_attempt SET status='DISCARDED',finished_at=now() WHERE "+SCOPE+" AND status='RESERVED'",actor.tenantId(),actor.storeId()).update();
            }
            return policy(actor);
        });
    }
    /** Called inside the customer's review transaction: the policy lock also serializes enable/backfill. */
    public void enqueueNewReview(ActorPrincipal actor,UUID review) {
        var policy=lockPolicy(actor.tenantId(),actor.storeId());
        if(Boolean.TRUE.equals(policy.get("enabled")))enqueueEligible(actor.tenantId(),actor.storeId(),number(policy,"revision"),review);
    }
    private void enqueueEligible(String tenant,String store,long revision,UUID onlyReview) {
        String only=onlyReview==null?"":" AND r.id=:review ";
        var query=scoped("""
            INSERT INTO review_reply_job(review_id,tenant_id,store_id,policy_revision,status)
            SELECT r.id,r.tenant_id,o.store_id,:revision,'QUEUED' FROM order_review r
            JOIN customer_order o ON o.id=r.order_id AND o.tenant_id=r.tenant_id
            WHERE o.tenant_id=:t::uuid AND o.store_id=:s::uuid AND r.rating>=4
            AND NOT EXISTS(SELECT 1 FROM review_reply p WHERE p.review_id=r.id)
            """+only+"""
            ON CONFLICT(review_id) DO UPDATE SET status='QUEUED',policy_revision=excluded.policy_revision,
              attempt=0,fence=review_reply_job.fence+1,next_attempt_at=now(),lease_until=NULL,error_message=NULL,updated_at=now()
            WHERE review_reply_job.status='CANCELLED'
            """,tenant,store).param("revision",revision);
        if(onlyReview!=null)query=query.param("review",onlyReview);
        query.update();
    }
    private Map<String,Object> lockReview(String tenant,String store,UUID review) {
        var rows=scoped("""
            SELECT r.* FROM order_review r JOIN customer_order o ON o.id=r.order_id AND o.tenant_id=r.tenant_id
            WHERE r.id=:id AND o.tenant_id=:t::uuid AND o.store_id=:s::uuid FOR UPDATE OF r
            """,tenant,store).param("id",review).query().listOfRows();
        if(rows.isEmpty())throw new ApiException(HttpStatus.NOT_FOUND,"REVIEW_NOT_FOUND","评价不存在或不属于当前门店");
        return rows.getFirst();
    }
    public Map<String,Object> list(ActorPrincipal actor,String filter,int page) {
        String condition=switch(filter){case "ALL"->"";case "UNREPLIED"->" AND p.review_id IS NULL";case "REPLIED"->" AND p.review_id IS NOT NULL";default->throw new ApiException(HttpStatus.BAD_REQUEST,"REVIEW_FILTER_INVALID","评价筛选条件无效");};
        if(page<1||page>1000000)throw new ApiException(HttpStatus.BAD_REQUEST,"PAGE_INVALID","页码无效");
        String from=" FROM order_review r JOIN customer_order o ON o.id=r.order_id AND o.tenant_id=r.tenant_id LEFT JOIN review_reply p ON p.review_id=r.id WHERE o.tenant_id=:t::uuid AND o.store_id=:s::uuid"+condition;
        long total=scoped("SELECT count(*)"+from,actor.tenantId(),actor.storeId()).query(Long.class).single();
        var items=scoped("""
            SELECT r.id,r.rating,r.content,r.created_at AS "createdAt",o.id AS "orderId",o.order_no AS "orderNo",
              (SELECT display_name FROM platform_user WHERE id=r.customer_id) AS "customerName",
              (SELECT string_agg(i.name_snapshot,'、' ORDER BY i.id) FROM order_item i WHERE i.order_id=o.id) AS "productNames",
              p.content AS "replyContent",p.source AS "replySource",p.updated_at AS "repliedAt",coalesce(p.revision,0) AS "replyRevision",
              CASE WHEN p.review_id IS NOT NULL THEN 'REPLIED' ELSE coalesce((SELECT j.status FROM review_reply_job j WHERE j.review_id=r.id),'MANUAL') END AS "replyStatus",
              (SELECT j.error_message FROM review_reply_job j WHERE j.review_id=r.id) AS "replyError"
            """+from+" ORDER BY r.created_at DESC,r.id DESC LIMIT 20 OFFSET :offset",actor.tenantId(),actor.storeId()).param("offset",(page-1)*20).query().listOfRows();
        return Map.of("items",items,"total",total,"page",page,"pageSize",20);
    }
    public Map<String,Object> manual(ActorPrincipal actor,UUID review,String text,long expectedRevision) {
        return tx.execute(status->{
            lockPolicy(actor.tenantId(),actor.storeId());lockReview(actor.tenantId(),actor.storeId(),review);
            var replies=jdbc.sql("SELECT * FROM review_reply WHERE review_id=:id").param("id",review).query().listOfRows();
            long revision=replies.isEmpty()?0:number(replies.getFirst(),"revision");
            if(revision!=expectedRevision)throw conflict("该评价的回复已更新，请刷新后核对再提交");
            publish(review,actor.tenantId(),actor.storeId(),text.strip(),"MANUAL",revision+1,UUID.fromString(actor.actorId()));
            jdbc.sql("UPDATE review_reply_job SET status='CANCELLED',fence=fence+1,lease_until=NULL,error_message=NULL,updated_at=now() WHERE review_id=:id AND status<>'SUCCEEDED'").param("id",review).update();
            jdbc.sql("UPDATE review_reply_attempt SET status='DISCARDED',finished_at=now() WHERE review_id=:id AND status='RESERVED'").param("id",review).update();
            return Map.of("revision",revision+1);
        });
    }
    private void publish(UUID review,String tenant,String store,String content,String source,long revision,UUID actor) {
        scoped("""
            INSERT INTO review_reply(review_id,tenant_id,store_id,content,source,revision,replied_by)
            VALUES(:id,:t::uuid,:s::uuid,:content,:source,:revision,:actor)
            ON CONFLICT(review_id) DO UPDATE SET content=excluded.content,source=excluded.source,
              revision=excluded.revision,replied_by=excluded.replied_by,updated_at=now()
            """,tenant,store).param("id",review).param("content",content).param("source",source).param("revision",revision).param("actor",actor).update();
        jdbc.sql("INSERT INTO review_reply_history(review_id,revision,content,source,replied_by) VALUES(:id,:revision,:content,:source,:actor)")
            .param("id",review).param("revision",revision).param("content",content).param("source",source).param("actor",actor).update();
    }
    public void retry(ActorPrincipal actor,UUID review) {
        tx.executeWithoutResult(status->{
            var policy=lockPolicy(actor.tenantId(),actor.storeId());var row=lockReview(actor.tenantId(),actor.storeId(),review);
            if(!Boolean.TRUE.equals(policy.get("enabled"))||number(row,"rating")<4||hasReply(review))throw conflict("仅开启自动回复后，未回复的4～5星评价可以重试");
            if(!model.available())throw conflict("文本模型暂不可用，请联系管理员或人工回复");
            int changed=jdbc.sql("""
                UPDATE review_reply_job SET status='QUEUED',attempt=0,fence=fence+1,policy_revision=:revision,
                  next_attempt_at=now(),lease_until=NULL,error_message=NULL,updated_at=now()
                WHERE review_id=:id AND status='FAILED'
                """).param("id",review).param("revision",number(policy,"revision")).update();
            if(changed!=1)throw conflict("该评价没有可重试的失败任务，请刷新状态");
        });
    }
    private boolean hasReply(UUID review) { return jdbc.sql("SELECT EXISTS(SELECT 1 FROM review_reply WHERE review_id=:id)").param("id",review).query(Boolean.class).single(); }
    public record Claim(UUID reviewId,String tenantId,String storeId,long policyRevision,long fence,int attempt,int rating,String review,String products) {}

    Optional<Claim> claim(UUID onlyReview) {
        return tx.execute(status->{
            var query=jdbc.sql("""
                SELECT review_id,tenant_id::text,store_id::text FROM review_reply_job
                WHERE ((status='QUEUED' AND next_attempt_at<=now()) OR (status='RUNNING' AND lease_until<now()))
                """+(onlyReview==null?"":" AND review_id=:id")+" ORDER BY next_attempt_at,review_id LIMIT 1");
            if(onlyReview!=null)query=query.param("id",onlyReview);
            for(var candidate:query.query().listOfRows()){
                UUID id=(UUID)candidate.get("review_id");String tenant=(String)candidate.get("tenant_id"),store=(String)candidate.get("store_id");
                var policy=lockPolicy(tenant,store);var review=lockReview(tenant,store,id);
                var jobs=jdbc.sql("SELECT * FROM review_reply_job WHERE review_id=:id AND ((status='QUEUED' AND next_attempt_at<=now()) OR (status='RUNNING' AND lease_until<now())) FOR UPDATE SKIP LOCKED").param("id",id).query().listOfRows();
                if(jobs.isEmpty())continue;var job=jobs.getFirst();
                jdbc.sql("UPDATE review_reply_attempt SET status='DISCARDED',finished_at=now() WHERE review_id=:id AND status='RESERVED'").param("id",id).update();
                boolean active=scoped("SELECT EXISTS(SELECT 1 FROM store s JOIN tenant t ON t.id=s.tenant_id WHERE s.tenant_id=:t::uuid AND s.id=:s::uuid AND s.status='ACTIVE' AND t.status='ACTIVE')",tenant,store).query(Boolean.class).single();
                if(!active||!Boolean.TRUE.equals(policy.get("enabled"))||number(policy,"revision")!=number(job,"policy_revision")||number(review,"rating")<4||hasReply(id)){
                    jdbc.sql("UPDATE review_reply_job SET status='CANCELLED',fence=fence+1,lease_until=NULL,updated_at=now() WHERE review_id=:id").param("id",id).update();continue;
                }
                if(number(job,"attempt")>=3){jdbc.sql("UPDATE review_reply_job SET status='FAILED',lease_until=NULL,error_message='处理恢复次数已用尽，请人工回复或重试',updated_at=now() WHERE review_id=:id").param("id",id).update();continue;}
                long calls=scoped("SELECT count(*) FROM review_reply_attempt WHERE "+SCOPE+" AND created_at>now()-interval '1 hour'",tenant,store).query(Long.class).single();
                if(calls>=callsPerHour){jdbc.sql("UPDATE review_reply_job SET status='QUEUED',lease_until=NULL,next_attempt_at=now()+interval '1 minute',error_message='已进入排队，将在调用额度恢复后继续',updated_at=now() WHERE review_id=:id").param("id",id).update();continue;}
                long fence=number(job,"fence")+1;int attempt=(int)number(job,"attempt")+1;
                jdbc.sql("UPDATE review_reply_job SET status='RUNNING',attempt=:attempt,fence=:fence,lease_until=now()+interval '60 seconds',error_message=NULL,updated_at=now() WHERE review_id=:id")
                    .param("id",id).param("attempt",attempt).param("fence",fence).update();
                scoped("INSERT INTO review_reply_attempt(review_id,tenant_id,store_id,fence) VALUES(:id,:t::uuid,:s::uuid,:fence)",tenant,store).param("id",id).param("fence",fence).update();
                String products=jdbc.sql("SELECT coalesce(string_agg(name_snapshot,'、' ORDER BY id),'') FROM order_item WHERE order_id=:id").param("id",review.get("order_id")).query(String.class).single();
                return Optional.of(new Claim(id,tenant,store,number(policy,"revision"),fence,attempt,(int)number(review,"rating"),(String)review.get("content"),products));
            }
            return Optional.empty();
        });
    }
    void finish(Claim claim,ReviewReplyGateway.GeneratedReply result,ReviewReplyGateway.Failure failure) {
        tx.executeWithoutResult(status->{
            var policy=lockPolicy(claim.tenantId(),claim.storeId());var review=lockReview(claim.tenantId(),claim.storeId(),claim.reviewId());
            var job=jdbc.sql("SELECT * FROM review_reply_job WHERE review_id=:id FOR UPDATE").param("id",claim.reviewId()).query().singleRow();
            boolean active=scoped("SELECT EXISTS(SELECT 1 FROM store s JOIN tenant t ON t.id=s.tenant_id WHERE s.tenant_id=:t::uuid AND s.id=:s::uuid AND s.status='ACTIVE' AND t.status='ACTIVE')",claim.tenantId(),claim.storeId()).query(Boolean.class).single();
            boolean valid=active&&Boolean.TRUE.equals(policy.get("enabled"))&&number(policy,"revision")==claim.policyRevision()
                &&number(job,"fence")==claim.fence()&&"RUNNING".equals(job.get("status"))&&!hasReply(claim.reviewId())&&number(review,"rating")>=4;
            if(!valid){markAttempt(claim,"DISCARDED",result);return;}
            if(failure==null){
                publish(claim.reviewId(),claim.tenantId(),claim.storeId(),result.content(),"AI",1,(UUID)policy.get("updated_by"));
                jdbc.sql("UPDATE review_reply_job SET status='SUCCEEDED',lease_until=NULL,error_message=NULL,updated_at=now() WHERE review_id=:id").param("id",claim.reviewId()).update();
                markAttempt(claim,"SUCCEEDED",result);
            }else{
                boolean retry=failure.retryable()&&claim.attempt()<3;
                jdbc.sql("UPDATE review_reply_job SET status=:status,lease_until=NULL,next_attempt_at=now()+(:delay * interval '1 second'),error_message=:message,updated_at=now() WHERE review_id=:id")
                    .param("id",claim.reviewId()).param("status",retry?"QUEUED":"FAILED").param("delay",claim.attempt()==1?5:30).param("message",failure.getMessage()).update();
                markAttempt(claim,"FAILED",null);
            }
        });
    }
    private void markAttempt(Claim claim,String status,ReviewReplyGateway.GeneratedReply result) {
        jdbc.sql("UPDATE review_reply_attempt SET status=:status,model=:model,finished_at=now() WHERE review_id=:id AND fence=:fence AND status='RESERVED'")
            .param("id",claim.reviewId()).param("fence",claim.fence()).param("status",status).param("model",result==null?null:result.model()).update();
    }
}
