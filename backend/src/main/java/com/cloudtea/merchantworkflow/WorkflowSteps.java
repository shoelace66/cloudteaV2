package com.cloudtea.merchantworkflow;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.marketing.MarketingCopyGateway.Generation;
import com.cloudtea.marketing.MarketingCopyPolicy;
import com.cloudtea.merchantworkflow.WorkflowDtos.Channel;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import java.util.*;
import static com.cloudtea.merchantworkflow.WorkflowRepository.*;

/** Queue mutations are always called while holding the parent run lock. */
@Service
public class WorkflowSteps {
    private final WorkflowRepository db;private final WorkflowPolicy policy;private final MarketingCopyPolicy copy;
    public WorkflowSteps(WorkflowRepository db,WorkflowPolicy policy,MarketingCopyPolicy copy){this.db=db;this.policy=policy;this.copy=copy;}
    public UUID enqueue(ActorPrincipal a,Map<String,Object> run,String key,Object input) {
        UUID runId=id(run,"id"),stepId=UUID.randomUUID();
        ObjectNode snapshot=db.json.valueToTree(input);
        if(!snapshot.has("retryRoot"))snapshot.put("retryRoot",stepId.toString());
        int generation=db.jdbc.sql("SELECT coalesce(max(generation),0)+1 FROM merchant_workflow_step WHERE run_id=:id AND step_key=:key")
                .param("id",runId).param("key",key).query(Integer.class).single();
        if(generation>6)throw conflict("GENERATION_LIMIT_REACHED","该步骤已达到六次生成上限，请建立新流程或人工编辑");
        db.scoped("""
            INSERT INTO merchant_workflow_step(id,tenant_id,store_id,run_id,step_key,generation,input_revision,input_hash,input,status,requested_by)
            VALUES(:id,:t::uuid,:s::uuid,:run,:key,:gen,:rev,:hash,CAST(:input AS jsonb),'PENDING',:a::uuid)
            """,a).param("id",stepId).param("run",runId).param("key",key).param("gen",generation)
                .param("rev",number(run,"draft_revision")).param("hash",db.hash(snapshot)).param("input",db.write(snapshot)).param("a",a.actorId()).update();
        state(runId,"RUNNING",key,null);return stepId;
    }
    public void state(UUID id,String status,String phase,String error) {
        db.jdbc.sql("UPDATE merchant_workflow_run SET status=:status,phase=:phase,error_code=:error,revision=revision+1,updated_at=now() WHERE id=:id")
                .param("status",status).param("phase",phase).param("error",error).param("id",id).update();
    }
    public void invalidate(UUID runId,boolean stale) {
        db.jdbc.sql("UPDATE merchant_workflow_review SET status='INVALIDATED' WHERE run_id=:id AND status='PENDING'").param("id",runId).update();
        if(stale)db.jdbc.sql("UPDATE campaign_creative SET state='STALE' WHERE run_id=:id AND state<>'STALE'").param("id",runId).update();
    }
    public UUID creative(ActorPrincipal a,Map<String,Object> run,Channel channel,Generation generated) {
        ObjectNode draft=db.object(run.get("draft"));var facts=policy.facts(draft);
        ObjectNode content=copy.validate(generated.content(),channel,facts);ObjectNode rendered=copy.render(content,facts);
        UUID creative=UUID.randomUUID();
        int version=db.jdbc.sql("SELECT coalesce(max(version_no),0)+1 FROM campaign_creative WHERE run_id=:id AND channel=:c")
                .param("id",id(run,"id")).param("c",channel.name()).query(Integer.class).single();
        db.scoped("""
            INSERT INTO campaign_creative(id,tenant_id,store_id,campaign_id,run_id,channel,version_no,content,rendered_content,
                generation_mode,model,source_fingerprint,state,warnings)
            VALUES(:id,:t::uuid,:s::uuid,:campaign,:run,:channel,:version,CAST(:content AS jsonb),CAST(:rendered AS jsonb),:mode,:model,:hash,'RENDERING',CAST(:warnings AS jsonb))
            """,a).param("id",creative).param("campaign",id(run,"campaign_id")).param("run",id(run,"id")).param("channel",channel.name())
                .param("version",version).param("content",db.write(content)).param("rendered",db.write(rendered)).param("mode",generated.mode())
                .param("model",generated.model()).param("hash",policy.sourceFingerprint(draft)).param("warnings",db.write(generated.warnings())).update();
        enqueue(a,run,"RENDER_ASSETS:"+channel,Map.of("creativeId",creative.toString(),"draft",draft,"rendered",rendered));
        return creative;
    }
    public void settle(UUID runId) {
        int pending=db.jdbc.sql("SELECT count(*) FROM merchant_workflow_step WHERE run_id=:id AND status IN ('PENDING','RUNNING')").param("id",runId).query(Integer.class).single();
        if(pending==0)state(runId,"WAITING_INPUT","PREVIEW",null);
    }
    public boolean retryable(Map<String,Object> step,Map<String,Object> run,boolean latest) {
        if(!latest||!"FAILED".equals(step.get("status"))||number(step,"generation")>=6||number(step,"input_revision")!=number(run,"draft_revision"))return false;
        int attempts=db.jdbc.sql("""
            SELECT count(*) FROM merchant_workflow_attempt a JOIN merchant_workflow_step s ON s.id=a.step_id
            WHERE s.run_id=:run AND coalesce(s.input->>'retryRoot',s.id::text)=:root
            """).param("run",id(run,"id")).param("root",db.read(step.get("input")).path("retryRoot").asText(id(step,"id").toString())).query(Integer.class).single();
        return attempts<6;
    }
}
