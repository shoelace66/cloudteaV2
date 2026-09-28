package com.cloudtea.merchantworkflow;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.marketing.MarketingCopyGateway;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import static com.cloudtea.merchantworkflow.WorkflowDtos.*;
import static com.cloudtea.merchantworkflow.WorkflowRepository.*;

@Service
public class WorkflowApplicationService {
    private final WorkflowRepository db;private final WorkflowPolicy policy;private final WorkflowSteps steps;
    private final WorkflowBusinessService business;private final WorkflowPublicationService publication;private final WorkflowConfiguration config;
    public WorkflowApplicationService(WorkflowRepository db,WorkflowPolicy policy,WorkflowSteps steps,WorkflowBusinessService business,
                                      WorkflowPublicationService publication,WorkflowConfiguration config) {
        this.db=db;this.policy=policy;this.steps=steps;this.business=business;this.publication=publication;this.config=config;
    }
    public Map<String,Object> templates() {
        policy.enabled();return Map.of("items",List.of(Map.of("key","PRODUCT_LAUNCH_V1","version",1,"name","商品上新与营销发布","channels",Channel.values(),
                "constraints",Map.of("productsPerRun",1,"skusPerRun",1,"sourceFileMaxBytes",20*1024*1024,"imageMaxBytes",10*1024*1024,"maxImages",5,"maxSourceFiles",5,"reviewExpiresDays",7,"maxPublicationDays",90))),
                "capabilities",Map.of("workerEnabled",config.workerEnabled(),"publicEnabled",config.publicEnabled(),"copyEnabled",config.copyEnabled()));
    }
    public CommandResult create(ActorPrincipal a,String key,CreateRun request) {
        policy.enabled();return db.command(a,"CREATE_RUN",CREATE_RESOURCE,key,request,201,()->{
            ObjectNode draft=policy.validateDraft(request.draft());policy.validateReferences(a,draft);UUID id=UUID.randomUUID();
            db.scoped("INSERT INTO merchant_workflow_run(id,tenant_id,store_id,created_by,mode,status,draft) VALUES(:id,:t::uuid,:s::uuid,:a::uuid,'NEW_PRODUCT','DRAFT',CAST(:draft AS jsonb))",a)
                    .param("id",id).param("a",a.actorId()).param("draft",db.write(draft)).update();
            db.audit(a,"WORKFLOW_CREATED","merchant_workflow",id,Map.of("confirmedFactKeys",draft.path("confirmedFactKeys")));return get(a,id);
        });
    }
    public CommandResult draft(ActorPrincipal a,UUID id,String key,DraftCommand request) {
        policy.enabled();return db.command(a,"SAVE_DRAFT",id,key,request,200,()->{
            var run=editable(a,id,request.expectedRevision());policy.idle(run);
            ObjectNode draft=policy.validateDraft(request.draft());policy.validateReferences(a,draft);var old=db.object(run.get("draft"));
            if("REFRESH_MARKETING".equals(run.get("mode"))&&!policy.businessFingerprint(draft).equals(policy.businessFingerprint(old)))
                throw new com.cloudtea.shared.api.ApiException(org.springframework.http.HttpStatus.BAD_REQUEST,"READ_ONLY_SOURCE","营销修订不能修改商品或知识，请使用业务入口后刷新来源");
            boolean stale=!policy.sourceFingerprint(draft).equals(policy.sourceFingerprint(old));steps.invalidate(id,stale);
            db.jdbc.sql("UPDATE merchant_workflow_run SET draft=CAST(:draft AS jsonb),draft_revision=draft_revision+1 WHERE id=:id")
                    .param("draft",db.write(draft)).param("id",id).update();steps.state(id,"WAITING_INPUT","FACTS",null);
            db.audit(a,"WORKFLOW_DRAFT_UPDATED","merchant_workflow",id,Map.of("confirmedFactKeys",draft.path("confirmedFactKeys"),"draftRevision",number(run,"draft_revision")+1));return get(a,id);
        });
    }
    public CommandResult enqueue(ActorPrincipal a,UUID id,String key,RevisionCommand request,String step,Channel channel) {
        policy.enabled();return db.command(a,step+(channel==null?"":":"+channel),id,key,request,202,()->{
            var run=editable(a,id,request.expectedRevision());policy.idle(run);var draft=db.object(run.get("draft"));
            policy.validateReferences(a,draft);
            if(!"EXTRACT_SOURCE".equals(step))policy.requireComplete(draft);
            if(channel!=null) {
                prepared(a,run,draft);
                if(!policy.channels(draft).contains(channel))throw invalid("请先在草稿中选择该渠道");
            }
            steps.invalidate(id,false);steps.enqueue(a,run,step+(channel==null?"":":"+channel),Map.of("draft",draft));
            db.audit(a,"WORKFLOW_STEP_QUEUED","merchant_workflow",id,Map.of("step",step,"channel",channel==null?"":channel.name()));return get(a,id);
        });
    }
    public CommandResult manual(ActorPrincipal a,UUID id,String key,Channel channel,CreativeCommand request) {
        policy.enabled();return db.command(a,"MANUAL_CREATIVE:"+channel,id,key,request,202,()->{
            var run=editable(a,id,request.expectedRevision());policy.idle(run);var draft=db.object(run.get("draft"));prepared(a,run,draft);
            if(!policy.channels(draft).contains(channel))throw invalid("请先在草稿中选择该渠道");
            policy.requireComplete(draft);steps.invalidate(id,false);
            db.jdbc.sql("UPDATE merchant_workflow_run SET draft_revision=draft_revision+1 WHERE id=:id").param("id",id).update();run=db.run(a,id,false);
            UUID creative=steps.creative(a,run,channel,new MarketingCopyGateway.Generation(request.content(),"MANUAL",null,List.of(),null,null));
            db.audit(a,"WORKFLOW_CREATIVE_EDITED","merchant_workflow",id,Map.of("creativeId",creative,"channel",channel));return get(a,id);
        });
    }
    public CommandResult submit(ActorPrincipal a,UUID id,String key,SubmitCommand request) {
        policy.enabled();return db.command(a,"SUBMIT_REVIEW",id,key,request,200,()->{
            var run=editable(a,id,request.expectedRevision());publication.submit(a,run,request);return get(a,id);
        });
    }
    public CommandResult review(ActorPrincipal a,UUID id,String key,ReviewCommand request) {
        policy.enabled();WorkflowPolicy.owner(a);publication.preflight(a,id,request);
        return db.command(a,"REVIEW",id,key,request,200,()->{publication.review(a,db.run(a,id,true),request);return get(a,id);});
    }
    public CommandResult retry(ActorPrincipal a,UUID id,String key,RetryCommand request) {
        policy.enabled();return db.command(a,"RETRY",id,key,request,202,()->{
            var run=editable(a,id,request.expectedRevision());policy.idle(run);
            var row=db.scoped("SELECT * FROM merchant_workflow_step WHERE id=:id AND run_id=:run AND "+SCOPE+" FOR UPDATE",a)
                    .param("id",request.stepId()).param("run",id).query().listOfRows().stream().findFirst().orElseThrow(()->missing("STEP_NOT_FOUND","步骤不存在"));
            boolean latest=db.jdbc.sql("SELECT count(*) FROM merchant_workflow_step WHERE run_id=:run AND step_key=:key AND generation>:gen")
                    .param("run",id).param("key",row.get("step_key")).param("gen",number(row,"generation")).query(Integer.class).single()==0;
            if(!steps.retryable(row,run,latest))
                throw conflict("STEP_NOT_RETRYABLE","只可重试当前草稿的最新失败步骤");
            steps.invalidate(id,false);steps.enqueue(a,run,row.get("step_key").toString(),db.read(row.get("input")));return get(a,id);
        });
    }
    public CommandResult cancel(ActorPrincipal a,UUID id,String key,CancelCommand request) {
        policy.enabled();return db.command(a,"CANCEL",id,key,request,200,()->{
            editable(a,id,request.expectedRevision());steps.invalidate(id,false);
            db.jdbc.sql("UPDATE merchant_workflow_step SET status='CANCELLED',fence=fence+1,lease_until=NULL,finished_at=now() WHERE run_id=:id AND status IN ('RUNNING','PENDING')")
                    .param("id",id).update();
            db.jdbc.sql("UPDATE merchant_workflow_attempt SET status='DISCARDED',finished_at=now(),error_code='CANCELLED' WHERE status='RESERVED' AND step_id IN (SELECT id FROM merchant_workflow_step WHERE run_id=:id)").param("id",id).update();
            steps.state(id,"CANCELLED","CANCELLED",null);db.audit(a,"WORKFLOW_CANCELLED","merchant_workflow",id,Map.of("reason",Objects.toString(request.reason(),"")));return get(a,id);
        });
    }
    public CommandResult revision(ActorPrincipal a,UUID id,String key,RevisionCommand request) {
        policy.enabled();return db.command(a,"CREATE_REVISION",id,key,request,201,()->{
            var parent=db.run(a,id,true);WorkflowPolicy.version(parent,request.expectedRevision());
            if(!"SUCCEEDED".equals(parent.get("status")))throw conflict("INVALID_WORKFLOW_STATE","只能从已完成流程建立营销修订");
            UUID campaign=id(parent,"campaign_id");
            db.scoped("SELECT id FROM campaign WHERE id=:id AND "+SCOPE+" FOR UPDATE",a).param("id",campaign).query().singleRow();
            if(db.jdbc.sql("SELECT count(*) FROM merchant_workflow_run WHERE campaign_id=:id AND status NOT IN ('SUCCEEDED','CANCELLED')").param("id",campaign).query(Integer.class).single()>0)
                throw conflict("REVISION_ALREADY_OPEN","该活动已有未完成修订，请先处理或取消");
            UUID next=UUID.randomUUID();var source=new LinkedHashMap<>(parent);source.put("mode","REFRESH_MARKETING");pinCurrentVersion(source,true);
            ObjectNode draft=business.reloadDraft(a,source,db.object(parent.get("draft")));var versions=business.versions(a,source,true);
            db.scoped("""
                INSERT INTO merchant_workflow_run(id,tenant_id,store_id,created_by,mode,parent_run_id,status,draft,
                    product_id,sku_id,knowledge_scope_id,document_id,document_version_id,campaign_id,source_versions,prepared_fingerprint,prepared_revision)
                VALUES(:id,:t::uuid,:s::uuid,:a::uuid,'REFRESH_MARKETING',:parent,'DRAFT',CAST(:draft AS jsonb),
                    :p,:sku,:scope,:doc,:version,:campaign,CAST(:versions AS jsonb),:fingerprint,1)
                """,a).param("id",next).param("a",a.actorId()).param("parent",id).param("draft",db.write(draft)).param("p",id(parent,"product_id"))
                    .param("sku",id(parent,"sku_id")).param("scope",id(parent,"knowledge_scope_id")).param("doc",id(parent,"document_id"))
                    .param("version",id(source,"document_version_id")).param("campaign",campaign).param("versions",db.write(versions)).param("fingerprint",policy.businessFingerprint(draft)).update();
            db.audit(a,"WORKFLOW_REVISION_CREATED","merchant_workflow",next,Map.of("parentRunId",id));return get(a,next);
        });
    }
    public CommandResult refresh(ActorPrincipal a,UUID id,String key,RevisionCommand request) {
        policy.enabled();return db.command(a,"REFRESH_SOURCE",id,key,request,200,()->{
            var run=new LinkedHashMap<>(editable(a,id,request.expectedRevision()));policy.idle(run);
            if(id(run,"product_id")==null)throw conflict("DRAFTS_NOT_PREPARED","尚未创建商品草稿");
            pinCurrentVersion(run,"REFRESH_MARKETING".equals(run.get("mode")));
            var draft=business.reloadDraft(a,run,db.object(run.get("draft")));steps.invalidate(id,true);
            db.jdbc.sql("""
                UPDATE merchant_workflow_run SET draft=CAST(:draft AS jsonb),document_version_id=:version,
                source_versions=CAST(:versions AS jsonb),prepared_fingerprint=:hash,draft_revision=draft_revision+1 WHERE id=:id
                """).param("draft",db.write(draft)).param("version",id(run,"document_version_id")).param("versions",db.write(business.versions(a,run,true)))
                    .param("hash",policy.businessFingerprint(draft)).param("id",id).update();
            steps.state(id,"WAITING_INPUT","FACTS",null);db.audit(a,"WORKFLOW_SOURCE_REFRESHED","merchant_workflow",id,Map.of("requiresConfirmation",true));return get(a,id);
        });
    }
    private void pinCurrentVersion(Map<String,Object> run,boolean published) {
        UUID version=db.jdbc.sql(published?"SELECT active_version_id FROM document WHERE id=:id":"SELECT id FROM document_version WHERE document_id=:id ORDER BY version_no DESC LIMIT 1")
                .param("id",id(run,"document_id")).query(UUID.class).optional().orElseThrow(()->conflict("RESOURCE_CHANGED","知识尚未公开，无法建立营销修订"));
        run.put("document_version_id",version);
    }
    private Map<String,Object> editable(ActorPrincipal a,UUID id,long revision){var run=db.run(a,id,true);policy.editable(a,run,revision);return run;}
    private void prepared(ActorPrincipal a,Map<String,Object> run,ObjectNode draft) {
        if(id(run,"product_id")==null||!policy.businessFingerprint(draft).equals(run.get("prepared_fingerprint")))throw conflict("DRAFTS_NOT_PREPARED","请先准备当前商品和知识");
        business.assertCurrent(a,run,db.read(run.get("source_versions")),true);
    }
    public Map<String,Object> get(ActorPrincipal a,UUID id) {
        policy.enabled();var row=db.run(a,id,false);Map<String,Object> out=summary(row);var draft=db.object(row.get("draft"));out.put("draft",draft);
        var stepRows=db.jdbc.sql("SELECT * FROM merchant_workflow_step WHERE run_id=:id ORDER BY created_at,id").param("id",id).query().listOfRows();
        List<Map<String,Object>> stepViews=new ArrayList<>();
        for(var step:stepRows) {
            var v=new LinkedHashMap<String,Object>();v.put("id",id(step,"id").toString());v.put("key",step.get("step_key"));v.put("generation",step.get("generation"));
            v.put("status",step.get("status"));v.put("attempt",step.get("attempt"));v.put("errorCode",step.get("error_code"));v.put("errorMessage",step.get("error_message"));
            boolean latest=stepRows.stream().noneMatch(s->s.get("step_key").equals(step.get("step_key"))&&number(s,"generation")>number(step,"generation"));
            v.put("retryable",steps.retryable(step,row,latest));
            v.put("startedAt",instant(step.get("started_at")));v.put("finishedAt",instant(step.get("finished_at")));stepViews.add(v);
        }out.put("steps",stepViews);
        List<Map<String,Object>> creatives=new ArrayList<>();
        for(var creative:db.jdbc.sql("SELECT * FROM campaign_creative WHERE run_id=:id ORDER BY channel,version_no DESC").param("id",id).query().listOfRows()) {
            var v=new LinkedHashMap<String,Object>();v.put("id",id(creative,"id").toString());v.put("channel",creative.get("channel"));v.put("version",creative.get("version_no"));
            v.put("state",creative.get("state"));v.put("generationMode",creative.get("generation_mode"));v.put("sourceFingerprint",creative.get("source_fingerprint"));
            v.put("content",db.read(creative.get("content")));v.put("renderedContent",db.read(creative.get("rendered_content")));v.put("assetIds",db.read(creative.get("asset_ids")));
            v.put("warnings",db.read(creative.get("warnings")));creatives.add(v);
        }out.put("creatives",creatives);
        var reviews=db.jdbc.sql("SELECT * FROM merchant_workflow_review WHERE run_id=:id ORDER BY created_at DESC LIMIT 1").param("id",id).query().listOfRows();
        Map<String,Object> review=null;
        if(!reviews.isEmpty()){var r=reviews.getFirst();review=new LinkedHashMap<>();review.put("id",id(r,"id").toString());review.put("status",r.get("status"));review.put("snapshotHash",r.get("snapshot_hash"));
            review.put("expiresAt",instant(r.get("expires_at")));review.put("reason",r.get("reason"));review.put("selectionSummary",db.read(r.get("snapshot")));}out.put("review",review);
        out.put("result",db.read(row.get("result")));out.put("warnings",db.read(row.get("warnings")));out.put("validationIssues",policy.issues(draft));
        List<String> allowed=new ArrayList<>();boolean canEdit=a.hasRole("OWNER")||a.actorId().equals(row.get("created_by").toString());String status=row.get("status").toString();
        if("SUCCEEDED".equals(status)){allowed.add("CREATE_REVISION");if(db.read(row.get("result")).has("releaseId"))allowed.add("EXPORT");}
        else if(!"CANCELLED".equals(status)&&canEdit) {
            allowed.add("CANCEL");
            if(!"RUNNING".equals(status)){allowed.addAll(List.of("EDIT","EXTRACT","PREPARE"));if(id(row,"product_id")!=null)allowed.addAll(List.of("REFRESH_SOURCE","GENERATE","EDIT_CREATIVE","SUBMIT"));if(stepViews.stream().anyMatch(s->Boolean.TRUE.equals(s.get("retryable"))))allowed.add("RETRY");}
        }
        if(a.hasRole("OWNER")&&"WAITING_REVIEW".equals(status))allowed.add("REVIEW");
        out.put("allowedActions",allowed);return out;
    }
    private Map<String,Object> summary(Map<String,Object> row) {
        var out=new LinkedHashMap<String,Object>();
        for(var entry:Map.of("id","id","templateKey","template_key","templateVersion","template_version","mode","mode","parentRunId","parent_run_id",
                "status","status","phase","phase","revision","revision","draftRevision","draft_revision").entrySet()){Object value=row.get(entry.getValue());out.put(entry.getKey(),value instanceof UUID?value.toString():value);}
        out.put("createdBy",row.get("created_by").toString());out.put("createdAt",instant(row.get("created_at")));out.put("updatedAt",instant(row.get("updated_at")));
        out.put("name",db.read(row.get("draft")).path("product").path("name").asText("未命名上新"));
        Map<String,Object> artifacts=new LinkedHashMap<>();for(String field:List.of("product","sku","document","document_version","campaign"))artifacts.put(switch(field){case "document_version"->"documentVersionId";default->field+"Id";},id(row,field+"_id")==null?null:id(row,field+"_id").toString());
        artifacts.put("releaseId",db.read(row.get("result")).path("releaseId").isTextual()?db.read(row.get("result")).path("releaseId").asText():null);out.put("artifacts",artifacts);return out;
    }
    public Map<String,Object> list(ActorPrincipal a,String status,int limit,String cursor) {
        policy.enabled();if(limit<1||limit>100)throw invalid("limit应为1至100");if(status!=null&&!Set.of("DRAFT","RUNNING","WAITING_INPUT","WAITING_REVIEW","SUCCEEDED","FAILED","CANCELLED").contains(status))throw invalid("流程状态无效");
        String scope=db.hash(Map.of("tenant",a.tenantId(),"store",a.storeId(),"status",Objects.toString(status,"")));String time=null;UUID last=null;
        if(cursor!=null)try{var node=db.json.readTree(Base64.getUrlDecoder().decode(cursor));if(!scope.equals(node.path("scope").asText()))throw invalid("分页游标范围不匹配");time=node.path("time").asText();Instant.parse(time);last=UUID.fromString(node.path("id").asText());}catch(Exception ex){throw invalid("分页游标无效");}
        String sql="SELECT * FROM merchant_workflow_run WHERE "+SCOPE+(status==null?"":" AND status=:status")+(last==null?"":" AND (updated_at,id)<(:time,:last)")+" ORDER BY updated_at DESC,id DESC LIMIT :limit";
        var query=db.scoped(sql,a).param("limit",limit+1);if(status!=null)query=query.param("status",status);if(last!=null)query=query.param("time",Timestamp.from(Instant.parse(time))).param("last",last);
        var rows=query.query().listOfRows();String next=null;if(rows.size()>limit){var row=rows.get(limit-1);next=Base64.getUrlEncoder().withoutPadding().encodeToString(db.write(Map.of("scope",scope,"time",instant(row.get("updated_at")),"id",id(row,"id").toString())).getBytes(StandardCharsets.UTF_8));rows=rows.subList(0,limit);}
        Map<String,Object> out=new LinkedHashMap<>();out.put("items",rows.stream().map(this::summary).toList());out.put("nextCursor",next);return out;
    }
}
