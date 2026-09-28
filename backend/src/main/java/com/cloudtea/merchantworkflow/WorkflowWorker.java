package com.cloudtea.merchantworkflow;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.marketing.*;
import com.cloudtea.merchantworkflow.WorkflowDtos.Channel;
import com.cloudtea.shared.api.ApiException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import static com.cloudtea.merchantworkflow.WorkflowRepository.*;

/** Durable bounded workers. All network, parsing and image work happens between short transactions. */
@Component
public class WorkflowWorker {
    private static final Logger log=LoggerFactory.getLogger(WorkflowWorker.class);
    private final WorkflowRepository db;private final WorkflowSteps steps;private final WorkflowPolicy policy;
    private final WorkflowBusinessService business;private final MarketingMediaService media;private final MarketingCopyGateway copy;
    private final WorkflowConfiguration config;private final ExecutorService workers;private final Semaphore slots;
    private final String workerId=UUID.randomUUID().toString();
    public WorkflowWorker(WorkflowRepository db,WorkflowSteps steps,WorkflowPolicy policy,WorkflowBusinessService business,
                          MarketingMediaService media,MarketingCopyGateway copy,WorkflowConfiguration config) {
        this.db=db;this.steps=steps;this.policy=policy;this.business=business;this.media=media;this.copy=copy;this.config=config;
        slots=new Semaphore(config.concurrency());workers=Executors.newFixedThreadPool(config.concurrency(),Thread.ofPlatform().name("launch-worker-",0).factory());
    }
    @Scheduled(fixedDelay=500,initialDelay=2000)
    public void tick() {
        if(!config.enabled()||!config.workerEnabled())return;
        if(!slots.tryAcquire())return;
        try {
            var claimed=claim(null);
            if(claimed.isEmpty()){slots.release();return;}
            workers.submit(()->{try{execute(claimed.get());}finally{slots.release();}});
        }catch(RuntimeException ex){slots.release();log.warn("Launch queue unavailable: {}",ex.getClass().getSimpleName());}
    }
    /** Runs one durable step through the production path, useful for deterministic integration checks. */
    public boolean executeOne(UUID runId) {var row=claim(runId);row.ifPresent(this::execute);return row.isPresent();}
    @Scheduled(fixedDelay=10000,initialDelay=10000)
    public void expireReviews() {
        if(!config.enabled()||!config.workerEnabled())return;
        db.tx.executeWithoutResult(tx->{
            var runs=db.jdbc.sql("""
                SELECT r.id FROM merchant_workflow_run r WHERE r.status='WAITING_REVIEW'
                AND EXISTS(SELECT 1 FROM merchant_workflow_review v WHERE v.run_id=r.id AND v.status='PENDING' AND v.expires_at<=now())
                ORDER BY r.updated_at LIMIT 50 FOR UPDATE OF r SKIP LOCKED
                """).query(UUID.class).list();
            for(UUID id:runs){db.jdbc.sql("UPDATE merchant_workflow_review SET status='EXPIRED' WHERE run_id=:id AND status='PENDING' AND expires_at<=now()").param("id",id).update();steps.state(id,"WAITING_INPUT","REVIEW_EXPIRED","REVIEW_EXPIRED");}
        });
    }
    private Optional<Map<String,Object>> claim(UUID onlyRun) {
        return db.tx.execute(tx->{
            String sql="""
                SELECT r.* FROM merchant_workflow_run r WHERE r.status='RUNNING'
                AND EXISTS(SELECT 1 FROM merchant_workflow_step s WHERE s.run_id=r.id AND
                  ((s.status='PENDING' AND s.next_attempt_at<=now()) OR (s.status='RUNNING' AND s.lease_until<=now())))
                """+(onlyRun==null?"":" AND r.id=:id")+" ORDER BY r.updated_at,r.id LIMIT 1 FOR UPDATE OF r SKIP LOCKED";
            var query=db.jdbc.sql(sql);if(onlyRun!=null)query=query.param("id",onlyRun);
            var rows=query.query().listOfRows();if(rows.isEmpty())return Optional.empty();var run=rows.getFirst();UUID runId=id(run,"id");
            var row=new LinkedHashMap<>(db.jdbc.sql("""
                SELECT * FROM merchant_workflow_step WHERE run_id=:id AND
                ((status='PENDING' AND next_attempt_at<=now()) OR (status='RUNNING' AND lease_until<=now()))
                ORDER BY created_at,id LIMIT 1 FOR UPDATE
                """).param("id",runId).query().singleRow());UUID stepId=id(row,"id");
            db.jdbc.sql("UPDATE merchant_workflow_attempt SET status='DISCARDED',finished_at=now(),error_code='LEASE_EXPIRED' WHERE step_id=:id AND status='RESERVED'").param("id",stepId).update();
            boolean expired=row.get("deadline_at")!=null&&!Instant.parse(instant(row.get("deadline_at"))).isAfter(Instant.now());
            int seriesAttempts=db.jdbc.sql("""
                SELECT count(*) FROM merchant_workflow_attempt a JOIN merchant_workflow_step s ON s.id=a.step_id
                WHERE s.run_id=:run AND coalesce(s.input->>'retryRoot',s.id::text)=:root
                """).param("run",runId).param("root",db.read(row.get("input")).path("retryRoot").asText(stepId.toString())).query(Integer.class).single();
            if(seriesAttempts>=6){terminalFailure(row,"GENERATION_QUOTA_EXCEEDED","本次生成及人工重试已用尽六次尝试，请人工编辑或发起新的生成版本");return Optional.empty();}
            if(number(row,"attempt")>=3||expired) {
                terminalFailure(row,"STEP_DEADLINE_EXCEEDED","生成超时或恢复次数已用尽");return Optional.empty();
            }
            ActorPrincipal actor;
            try{actor=db.currentActor(row.get("requested_by").toString(),row.get("tenant_id").toString(),row.get("store_id").toString());}
            catch(ApiException ex){terminalFailure(row,ex.code(),ex.getMessage());return Optional.empty();}
            if(!actor.hasRole("OWNER")&&!actor.actorId().equals(run.get("created_by").toString())){terminalFailure(row,"ACTOR_NO_LONGER_AUTHORIZED","请店主接手处理");return Optional.empty();}
            String key=row.get("step_key").toString(),kind=key.startsWith("GENERATE_COPY:")?(copy.available()?"MODEL":"TEMPLATE"):"LOCAL";
            if(kind.equals("MODEL")) {
                db.jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:k,0))").param("k",actor.tenantId()+":"+actor.storeId()+":model-quota").query().singleRow();
                int calls=db.scoped("SELECT count(*) FROM merchant_workflow_attempt WHERE "+SCOPE+" AND kind='MODEL' AND reserved_at>now()-interval '1 hour'",actor).query(Integer.class).single();
                if(calls>=config.modelCallsPerHour()){kind="TEMPLATE";row.put("fallback_warning","GENERATION_QUOTA_EXCEEDED");}
            }
            long fence=number(row,"fence")+1,attempt=number(row,"attempt")+1;
            db.jdbc.sql("""
                UPDATE merchant_workflow_step SET status='RUNNING',attempt=:attempt,fence=:fence,lease_owner=:worker,
                lease_until=now()+interval '90 seconds',deadline_at=coalesce(deadline_at,now()+interval '180 seconds'),
                started_at=coalesce(started_at,now()),error_code=NULL,error_message=NULL WHERE id=:id
                """).param("attempt",attempt).param("fence",fence).param("worker",workerId).param("id",stepId).update();
            db.scoped("""
                INSERT INTO merchant_workflow_attempt(id,tenant_id,store_id,step_id,attempt_no,fence,kind,status)
                VALUES(:id,:t::uuid,:s::uuid,:step,:attempt,:fence,:kind,'RESERVED')
                """,actor).param("id",UUID.randomUUID()).param("step",stepId).param("attempt",attempt).param("fence",fence).param("kind",kind).update();
            row.put("fence",fence);row.put("attempt",attempt);row.put("execution_kind",kind);return Optional.of(row);
        });
    }
    private void execute(Map<String,Object> claim) {
        Map<String,MarketingMediaService.PreparedAsset> assets=new LinkedHashMap<>();boolean kept=false;long started=System.nanoTime();
        try {
            ActorPrincipal actor=actor(claim);String key=claim.get("step_key").toString();var input=db.read(claim.get("input"));var draft=(com.fasterxml.jackson.databind.node.ObjectNode)input.path("draft");
            Object result;
            if(key.equals("EXTRACT_SOURCE"))result=media.extractSources(actor,draft);
            else if(key.equals("SAVE_DRAFTS"))result=Map.of();
            else if(key.startsWith("GENERATE_COPY:")) {
                Channel channel=channel(key);var facts=policy.facts(draft);
                if("TEMPLATE".equals(claim.get("execution_kind")))result=copy.template(channel,facts,Objects.toString(claim.get("fallback_warning"),"MODEL_DISABLED"));
                else {
                    try{result=copy.generate(channel,facts,draft.path("marketing").path("goal").asText(),draft.path("marketing").path("tone").asText());}
                    catch(ApiException ex){
                        if(number(claim,"attempt")>=3||("MODEL_OUTPUT_INVALID".equals(ex.code())&&number(claim,"attempt")>=2)||Set.of("MODEL_CONFIGURATION_ERROR","COPY_POLICY_REJECTED").contains(ex.code()))
                            result=copy.template(channel,facts,ex.code());
                        else throw ex;
                    }
                }
            } else if(key.startsWith("RENDER_ASSETS:")) {
                assets=media.render(actor,channel(key),input.path("rendered"),UUID.fromString(draft.path("imageAssetIds").path(0).asText()),policy.facts(draft));result=assets;
            } else throw new IllegalStateException("Unknown workflow step");
            kept=complete(claim,result,assets);
        } catch(Exception ex) {
            String code=ex instanceof ApiException api?api.code():"STEP_EXECUTION_FAILED";
            String message=ex instanceof ApiException?ex.getMessage():"处理暂时失败，请重试或联系店主";
            try{fail(claim,code,message);}catch(RuntimeException failure){log.warn("Launch step {} needs lease recovery: {}",claim.get("id"),failure.getClass().getSimpleName());}
            log.debug("Launch step {} failed",claim.get("id"),ex);
        }finally{if(!kept)assets.values().forEach(media::discard);
            log.info("Workflow step finished runId={} stepId={} attempt={} fence={} committed={} elapsedMs={}",claim.get("run_id"),claim.get("id"),claim.get("attempt"),claim.get("fence"),kept,(System.nanoTime()-started)/1_000_000);}
    }
    private boolean complete(Map<String,Object> claim,Object result,Map<String,MarketingMediaService.PreparedAsset> assets) {
        return Boolean.TRUE.equals(db.tx.execute(tx->{
            ActorPrincipal a=actor(claim);var run=db.run(a,id(claim,"run_id"),true);var current=lockedStep(claim);
            if(!fenced(run,current,claim))return false;
            // Revalidate membership and ownership after external work, including demotion while a request was in flight.
            a=db.currentActor(a.actorId(),a.tenantId(),a.storeId());
            if(!a.hasRole("OWNER")&&!a.actorId().equals(run.get("created_by").toString()))throw conflict("ACTOR_NO_LONGER_AUTHORIZED","请店主接手处理");
            String key=claim.get("step_key").toString();var draft=db.object(run.get("draft"));Object output=result;
            if(key.equals("SAVE_DRAFTS")) {
                output=business.prepare(a,run,draft);run=db.run(a,id(run,"id"),false);
                for(Channel channel:policy.channels(draft))steps.enqueue(a,run,"GENERATE_COPY:"+channel,Map.of("draft",draft));
            } else if(key.startsWith("GENERATE_COPY:")) {
                var generated=(MarketingCopyGateway.Generation)result;UUID creative=steps.creative(a,run,channel(key),generated);
                output=Map.of("creativeId",creative.toString(),"generationMode",generated.mode(),"warnings",generated.warnings());
                db.jdbc.sql("UPDATE merchant_workflow_attempt SET input_tokens=:input,output_tokens=:output WHERE step_id=:id AND fence=:f")
                        .param("input",generated.inputTokens()).param("output",generated.outputTokens()).param("id",id(claim,"id")).param("f",number(claim,"fence")).update();
            } else if(key.startsWith("RENDER_ASSETS:")) {
                Map<String,String> ids=new LinkedHashMap<>();for(var asset:assets.values()){media.persist(a,asset);ids.put(asset.kind(),asset.id().toString());}
                UUID creative=UUID.fromString(db.read(claim.get("input")).path("creativeId").asText());
                db.jdbc.sql("UPDATE campaign_creative SET state='READY',asset_ids=CAST(:assets AS jsonb) WHERE id=:id AND run_id=:run")
                        .param("assets",db.write(ids)).param("id",creative).param("run",id(run,"id")).update();output=Map.of("creativeId",creative.toString(),"assetIds",ids);
            } else if(key.equals("EXTRACT_SOURCE")) {
                db.jdbc.sql("UPDATE merchant_workflow_run SET result=jsonb_set(result,'{extraction}',CAST(:result AS jsonb)) WHERE id=:id")
                        .param("result",db.write(result)).param("id",id(run,"id")).update();
            }
            db.jdbc.sql("UPDATE merchant_workflow_step SET status='SUCCEEDED',output=CAST(:output AS jsonb),finished_at=now(),lease_until=NULL WHERE id=:id")
                    .param("output",db.write(output)).param("id",id(claim,"id")).update();
            db.jdbc.sql("UPDATE merchant_workflow_attempt SET status='SUCCEEDED',finished_at=now() WHERE step_id=:id AND fence=:f")
                    .param("id",id(claim,"id")).param("f",number(claim,"fence")).update();
            steps.settle(id(run,"id"));return true;
        }));
    }
    private void fail(Map<String,Object> claim,String code,String message) {
        db.tx.executeWithoutResult(tx->{
            var a=actor(claim);var run=db.run(a,id(claim,"run_id"),true);var step=lockedStep(claim);
            if(!fenced(run,step,claim))return;
            db.jdbc.sql("UPDATE merchant_workflow_attempt SET status='FAILED',error_code=:code,finished_at=now() WHERE step_id=:id AND fence=:f")
                    .param("code",code).param("id",id(claim,"id")).param("f",number(claim,"fence")).update();
            if(Set.of("MODEL_TIMEOUT","MODEL_UNAVAILABLE","MODEL_RATE_LIMITED","MODEL_OUTPUT_INVALID").contains(code)&&number(claim,"attempt")<3) {
                db.jdbc.sql("UPDATE merchant_workflow_step SET status='PENDING',error_code=:code,error_message=:message,lease_until=NULL,next_attempt_at=now()+make_interval(secs=>:delay) WHERE id=:id")
                        .param("code",code).param("message",message).param("delay",(number(claim,"attempt")==1?2:4)+ThreadLocalRandom.current().nextDouble(0.25)).param("id",id(claim,"id")).update();
            }else terminalFailure(step,code,message);
        });
    }
    private void terminalFailure(Map<String,Object> step,String code,String message) {
        UUID runId=id(step,"run_id");String key=step.get("step_key").toString();
        db.jdbc.sql("UPDATE merchant_workflow_step SET status='FAILED',error_code=:code,error_message=:message,lease_until=NULL,finished_at=now() WHERE id=:id")
                .param("code",code).param("message",message.length()>500?message.substring(0,500):message).param("id",id(step,"id")).update();
        if(key.startsWith("RENDER_ASSETS:"))db.jdbc.sql("UPDATE campaign_creative SET state='FAILED' WHERE id=:id AND run_id=:run")
                .param("id",UUID.fromString(db.read(step.get("input")).path("creativeId").asText())).param("run",runId).update();
        if(key.equals("SAVE_DRAFTS")||key.equals("EXTRACT_SOURCE"))steps.state(runId,"FAILED",key,code);else steps.settle(runId);
    }
    private Map<String,Object> lockedStep(Map<String,Object> claim){return db.jdbc.sql("SELECT * FROM merchant_workflow_step WHERE id=:id FOR UPDATE").param("id",id(claim,"id")).query().singleRow();}
    private boolean fenced(Map<String,Object> run,Map<String,Object> step,Map<String,Object> claim) {
        return "RUNNING".equals(run.get("status"))&&"RUNNING".equals(step.get("status"))&&number(step,"fence")==number(claim,"fence")
                &&number(run,"draft_revision")==number(step,"input_revision")&&Instant.parse(instant(step.get("lease_until"))).isAfter(Instant.now())
                &&Instant.parse(instant(step.get("deadline_at"))).isAfter(Instant.now());
    }
    private ActorPrincipal actor(Map<String,Object> row){return new ActorPrincipal(row.get("requested_by").toString(),row.get("tenant_id").toString(),row.get("store_id").toString(),Set.of());}
    private Channel channel(String key){return Channel.valueOf(key.substring(key.indexOf(':')+1));}
    @PreDestroy public void close(){workers.shutdownNow();}
}
