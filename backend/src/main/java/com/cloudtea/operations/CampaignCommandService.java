package com.cloudtea.operations;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.merchantworkflow.WorkflowPolicy;
import com.cloudtea.merchantworkflow.WorkflowRepository;
import com.cloudtea.shared.api.ApiException;
import com.cloudtea.shared.safety.ContentSafetyService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import static com.cloudtea.merchantworkflow.WorkflowRepository.*;

@Service
public class CampaignCommandService {
    private final WorkflowRepository db;private final ContentSafetyService safety;
    public CampaignCommandService(WorkflowRepository db,ContentSafetyService safety){this.db=db;this.safety=safety;}
    @Transactional public Map<String,Object> create(ActorPrincipal a,MerchantOperationsController.CampaignRequest r) {
        if(!a.hasRole("OWNER")&&!a.hasRole("STAFF"))throw new ApiException(HttpStatus.FORBIDDEN,"MERCHANT_PERMISSION_REQUIRED","需要商家权限");
        if(r.startsAt()!=null&&r.endsAt()!=null&&!r.endsAt().isAfter(r.startsAt()))throw invalid("活动结束时间应晚于开始时间");
        UUID id=UUID.randomUUID();db.scoped("INSERT INTO campaign(id,tenant_id,store_id,name,content_draft,status,starts_at,ends_at,created_by) VALUES(:id,:t::uuid,:s::uuid,:name,:content,'DRAFT',:start,:end,:a::uuid)",a)
                .param("id",id).param("name",r.name()).param("content",r.content()).param("start",time(r.startsAt())).param("end",time(r.endsAt())).param("a",a.actorId()).update();
        db.audit(a,"CAMPAIGN_CREATED","campaign",id,Map.of());return Map.of("id",id.toString(),"status","DRAFT");
    }
    @Transactional public Map<String,Object> approve(ActorPrincipal a,UUID id) {
        WorkflowPolicy.owner(a);var row=lock(a,id);legacy(row);
        if(!"DRAFT".equals(row.get("status")))throw conflict("CAMPAIGN_NOT_APPROVABLE","活动已离开草稿状态");
        var review=safety.review(a,"campaign",id,row.get("name")+"\n"+row.get("content_draft"));
        if(!review.publicAllowed())throw conflict("CAMPAIGN_REVIEW_REQUIRED","活动文案需人工复核："+String.join("；",review.reasons()));
        db.jdbc.sql("UPDATE campaign SET status='APPROVED',approved_by=:a::uuid,approved_at=now(),revision=revision+1,updated_at=now() WHERE id=:id").param("a",a.actorId()).param("id",id).update();
        db.audit(a,"CAMPAIGN_APPROVED","campaign",id,Map.of());return Map.of("id",id.toString(),"status","APPROVED","moderationPolicy","local-content-v1");
    }
    @Transactional public Map<String,Object> activate(ActorPrincipal a,UUID id) {
        WorkflowPolicy.owner(a);var row=lock(a,id);legacy(row);
        if(!"APPROVED".equals(row.get("status"))||(row.get("ends_at")!=null&&!Instant.parse(instant(row.get("ends_at"))).isAfter(Instant.now())))
            throw conflict("CAMPAIGN_NOT_ACTIVATABLE","活动必须先审核且尚未过期");
        db.jdbc.sql("UPDATE campaign SET status='ACTIVE',revision=revision+1,updated_at=now() WHERE id=:id").param("id",id).update();
        db.audit(a,"CAMPAIGN_ACTIVATED","campaign",id,Map.of());return Map.of("id",id.toString(),"status","ACTIVE");
    }
    @Transactional public Map<String,Object> end(ActorPrincipal a,UUID id,Long expectedRevision,boolean workflowEntry) {
        WorkflowPolicy.owner(a);var row=lock(a,id);if(!workflowEntry)legacy(row);
        if(expectedRevision!=null&&number(row,"revision")!=expectedRevision)throw conflict("REVISION_CONFLICT","活动版本已变化，请刷新");
        if(!Set.of("ACTIVE","APPROVED").contains(row.get("status")))throw conflict("CAMPAIGN_NOT_ENDABLE","活动当前状态不能结束");
        db.jdbc.sql("UPDATE campaign SET status='ENDED',revision=revision+1,updated_at=now() WHERE id=:id").param("id",id).update();
        db.jdbc.sql("UPDATE campaign_placement SET enabled=false WHERE campaign_id=:id").param("id",id).update();
        db.audit(a,"CAMPAIGN_ENDED","campaign",id,Map.of());return Map.of("id",id.toString(),"status","ENDED","revision",number(row,"revision")+1);
    }
    private Map<String,Object> lock(ActorPrincipal a,UUID id){return db.scoped("SELECT * FROM campaign WHERE id=:id AND "+SCOPE+" FOR UPDATE",a).param("id",id).query().listOfRows().stream().findFirst().orElseThrow(()->missing("CAMPAIGN_NOT_FOUND","活动不存在"));}
    private void legacy(Map<String,Object> row){if(Boolean.TRUE.equals(row.get("managed_by_workflow")))throw conflict("WORKFLOW_MANAGED_RESOURCE","该活动由上新工作流管理，请在流程中审核或撤回");}
    private Timestamp time(Instant value){return value==null?null:Timestamp.from(value);}
}
