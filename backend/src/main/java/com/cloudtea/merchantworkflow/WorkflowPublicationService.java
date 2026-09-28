package com.cloudtea.merchantworkflow;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.marketing.MarketingMediaService;
import com.cloudtea.shared.safety.ContentSafetyService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import static com.cloudtea.merchantworkflow.WorkflowDtos.*;
import static com.cloudtea.merchantworkflow.WorkflowRepository.*;

/** Called inside the idempotent owner command transaction; no network or image rendering here. */
@Service
public class WorkflowPublicationService {
    private final WorkflowRepository db;private final WorkflowPolicy policy;private final WorkflowBusinessService business;
    private final WorkflowSteps steps;private final MarketingMediaService media;private final ContentSafetyService safety;
    public WorkflowPublicationService(WorkflowRepository db,WorkflowPolicy policy,WorkflowBusinessService business,
                                     WorkflowSteps steps,MarketingMediaService media,ContentSafetyService safety){
        this.db=db;this.policy=policy;this.business=business;this.steps=steps;this.media=media;this.safety=safety;
    }
    public void submit(ActorPrincipal a,Map<String,Object> run,SubmitCommand request) {
        policy.idle(run);ObjectNode draft=db.object(run.get("draft"));policy.requireComplete(draft);
        if(id(run,"product_id")==null||!policy.businessFingerprint(draft).equals(run.get("prepared_fingerprint")))
            throw conflict("DRAFTS_NOT_PREPARED","请先准备当前版本的商品和知识草稿");
        business.assertCurrent(a,run,db.read(run.get("source_versions")),true);
        if(new HashSet<>(request.selectedCreativeIds()).size()!=request.selectedCreativeIds().size())throw invalid("素材选择不能重复");
        if("REFRESH_MARKETING".equals(run.get("mode"))&&request.selectedCreativeIds().isEmpty())throw invalid("营销修订至少选择一个渠道");
        ObjectNode publication=policy.publication(request.publication());var selection=db.json.createArrayNode();Set<String> channels=new HashSet<>();
        for(UUID creativeId:request.selectedCreativeIds()) {
            var creative=db.scoped("SELECT * FROM campaign_creative WHERE id=:id AND run_id=:run AND "+SCOPE+" FOR UPDATE",a)
                    .param("id",creativeId).param("run",id(run,"id")).query().listOfRows().stream().findFirst().orElseThrow(()->missing("CREATIVE_NOT_FOUND","素材不存在"));
            String channel=creative.get("channel").toString();
            if(!channels.add(channel))throw invalid("同一渠道只能选择一个素材版本");
            if(!"READY".equals(creative.get("state")))throw conflict("CHANNEL_NOT_READY","选中的渠道尚未准备好");
            if(!policy.sourceFingerprint(draft).equals(creative.get("source_fingerprint")))throw conflict("ASSET_STALE","素材来源已变化，请重新生成");
            JsonNode content=db.read(creative.get("rendered_content")),assetIds=db.read(creative.get("asset_ids"));
            ObjectNode assetHashes=db.json.createObjectNode();
            if(!db.read(creative.get("content")).path("missingFactKeys").isEmpty())throw conflict("CHANNEL_NOT_READY","选中的文案仍有待确认事实");
            for(String kind:channel.equals("MINIPROGRAM")?List.of("BANNER","CARD"):List.of("POSTER")) {
                if(!assetIds.path(kind).isTextual())throw conflict("CHANNEL_NOT_READY","选中的渠道缺少图片");
                var asset=media.asset(a,UUID.fromString(assetIds.path(kind).asText()));
                if(!kind.equals(asset.get("kind")))throw conflict("CHANNEL_NOT_READY","图片类型不匹配");
                assetHashes.put(kind,asset.get("sha256").toString());
            }
            var review=safety.review(a,"campaign_creative",creativeId,content.path("title").asText()+"\n"+content.path("subtitle").asText()+"\n"+content.path("body").asText()+"\n"+content.path("sellingPoints"));
            if(!review.publicAllowed())throw conflict("COPY_REVIEW_REQUIRED","文案需修改后重新提交："+String.join("；",review.reasons()));
            var frozen=selection.addObject();frozen.put("id",creativeId.toString()).put("channel",channel).put("version",number(creative,"version_no"));
            frozen.put("generationMode",creative.get("generation_mode").toString());frozen.set("content",content);frozen.set("assetIds",assetIds);
            frozen.set("assetHashes",assetHashes);
            frozen.set("warnings",db.read(creative.get("warnings")));frozen.put("sourceFingerprint",creative.get("source_fingerprint").toString());
        }
        if(request.publication().siteEnabled()&&!channels.contains("MINIPROGRAM"))throw conflict("CHANNEL_NOT_READY","站内推广需要选择已准备好的小程序素材");
        UUID runId=id(run,"id");steps.invalidate(runId,false);long draftRevision=number(run,"draft_revision")+1;
        ObjectNode snapshot=db.json.createObjectNode();snapshot.set("draft",draft);snapshot.set("creatives",selection);snapshot.set("publication",publication);
        snapshot.set("sourceVersions",db.read(run.get("source_versions")));snapshot.put("draftRevision",draftRevision);
        UUID reviewId=UUID.randomUUID();
        db.scoped("""
            INSERT INTO merchant_workflow_review(id,tenant_id,store_id,run_id,draft_revision,snapshot,snapshot_hash,status,submitted_by)
            VALUES(:id,:t::uuid,:s::uuid,:run,:rev,CAST(:snapshot AS jsonb),:hash,'PENDING',:a::uuid)
            """,a).param("id",reviewId).param("run",runId).param("rev",draftRevision).param("snapshot",db.write(snapshot)).param("hash",db.hash(snapshot)).param("a",a.actorId()).update();
        db.jdbc.sql("UPDATE merchant_workflow_run SET draft_revision=:rev WHERE id=:id").param("rev",draftRevision).param("id",runId).update();
        steps.state(runId,"WAITING_REVIEW","REVIEW",null);db.audit(a,"WORKFLOW_SUBMITTED","merchant_workflow",runId,Map.of("reviewId",reviewId,"snapshotHash",db.hash(snapshot)));
    }
    /** Physical checks are outside the publish transaction. Immutable IDs/hashes are checked again at commit. */
    public void preflight(ActorPrincipal a,UUID runId,ReviewCommand request) {
        if(request.decision()!=Decision.APPROVE)return;
        var run=db.run(a,runId,false);if(!"WAITING_REVIEW".equals(run.get("status")))return;
        var rows=db.scoped("SELECT snapshot FROM merchant_workflow_review WHERE id=:id AND run_id=:run AND "+SCOPE+" AND snapshot_hash=:hash AND status='PENDING'",a)
                .param("id",request.reviewId()).param("run",runId).param("hash",request.snapshotHash()).query().listOfRows();
        if(rows.isEmpty())return;
        for(var creative:db.read(rows.getFirst().get("snapshot")).path("creatives"))
            creative.path("assetIds").elements().forEachRemaining(value->media.image(a,UUID.fromString(value.asText())));
    }
    public void review(ActorPrincipal a,Map<String,Object> run,ReviewCommand request) {
        WorkflowPolicy.owner(a);WorkflowPolicy.version(run,request.expectedRevision());
        if(!"WAITING_REVIEW".equals(run.get("status")))throw conflict("REVIEW_INVALIDATED","该审核已失效，请刷新");
        UUID runId=id(run,"id");
        var row=db.scoped("SELECT * FROM merchant_workflow_review WHERE id=:id AND run_id=:run AND "+SCOPE+" FOR UPDATE",a)
                .param("id",request.reviewId()).param("run",runId).query().listOfRows().stream().findFirst().orElseThrow(()->missing("REVIEW_NOT_FOUND","审核不存在"));
        if(!"PENDING".equals(row.get("status"))||!request.snapshotHash().equals(row.get("snapshot_hash"))||number(run,"draft_revision")!=number(row,"draft_revision"))
            throw conflict("REVIEW_INVALIDATED","审核版本已变化，请重新提交");
        if(!Instant.parse(instant(row.get("expires_at"))).isAfter(Instant.now()))throw conflict("REVIEW_EXPIRED","审核已超过七天，请重新提交");
        if(request.decision()==Decision.REJECT) {
            if(request.reason()==null||request.reason().isBlank())throw invalid("请填写退回原因");
            decide(a,request,"REJECTED");steps.state(runId,"WAITING_INPUT","REVIEW_REJECTED",null);
            db.audit(a,"WORKFLOW_REJECTED","merchant_workflow",runId,Map.of("reviewId",request.reviewId(),"reason",request.reason()));return;
        }
        JsonNode snapshot=db.read(row.get("snapshot"));
        if(!db.hash(snapshot).equals(request.snapshotHash()))throw conflict("REVIEW_INVALIDATED","审核快照校验失败");
        business.assertCurrent(a,run,snapshot.path("sourceVersions"),true);
        JsonNode publication=snapshot.path("publication");boolean site=publication.path("siteEnabled").asBoolean();
        if(site&&!Instant.parse(publication.path("endsAt").asText()).isAfter(Instant.now()))throw conflict("REVIEW_EXPIRED","推广排期已结束，请重新提交");
        for(var creative:snapshot.path("creatives")) {
            var current=db.scoped("SELECT content,rendered_content,asset_ids,state FROM campaign_creative WHERE id=:id AND run_id=:run AND "+SCOPE+" FOR UPDATE",a)
                    .param("id",UUID.fromString(creative.path("id").asText())).param("run",runId).query().singleRow();
            if(!"READY".equals(current.get("state"))||!db.hash(db.read(current.get("rendered_content"))).equals(db.hash(creative.path("content")))||!db.hash(db.read(current.get("asset_ids"))).equals(db.hash(creative.path("assetIds"))))
                throw conflict("ASSET_STALE","素材版本已变化");
            creative.path("assetIds").fields().forEachRemaining(value->{
                var asset=media.asset(a,UUID.fromString(value.getValue().asText()));
                if(!Objects.equals(asset.get("sha256"),creative.path("assetHashes").path(value.getKey()).asText()))throw conflict("ASSET_STALE","审核图片校验值已变化，请重新生成");
            });
        }
        var productResult=business.publishBusiness(a,run);UUID releaseId=null;
        if(!snapshot.path("creatives").isEmpty()) {
            releaseId=UUID.randomUUID();ObjectNode manifest=db.json.createObjectNode();manifest.set("creatives",snapshot.path("creatives"));manifest.set("publication",publication);
            manifest.set("product",snapshot.path("draft").path("product"));manifest.put("reviewHash",request.snapshotHash());
            var versions=business.versions(a,run,true);
            db.scoped("""
                INSERT INTO campaign_release(id,tenant_id,store_id,campaign_id,run_id,review_id,product_id,sku_id,
                  knowledge_scope_id,document_id,document_version_id,source_versions,manifest,manifest_hash,approved_by)
                VALUES(:id,:t::uuid,:s::uuid,:campaign,:run,:review,:product,:sku,:scope,:doc,:version,CAST(:versions AS jsonb),CAST(:manifest AS jsonb),:hash,:a::uuid)
                """,a).param("id",releaseId).param("campaign",id(run,"campaign_id")).param("run",runId).param("review",request.reviewId())
                    .param("product",id(run,"product_id")).param("sku",id(run,"sku_id")).param("scope",id(run,"knowledge_scope_id"))
                    .param("doc",id(run,"document_id")).param("version",id(run,"document_version_id")).param("versions",db.write(versions))
                    .param("manifest",db.write(manifest)).param("hash",db.hash(manifest)).param("a",a.actorId()).update();
            for(JsonNode slot:publication.path("slots"))db.scoped("""
                INSERT INTO campaign_placement(id,tenant_id,store_id,campaign_id,release_id,slot,starts_at,ends_at,priority)
                VALUES(:id,:t::uuid,:s::uuid,:campaign,:release,:slot,:start,:end,:priority)
                """,a).param("id",UUID.randomUUID()).param("campaign",id(run,"campaign_id")).param("release",releaseId).param("slot",slot.asText())
                    .param("start",Timestamp.from(Instant.parse(publication.path("startsAt").asText()))).param("end",Timestamp.from(Instant.parse(publication.path("endsAt").asText())))
                    .param("priority",publication.path("priority").asInt()).update();
            db.jdbc.sql("""
                UPDATE campaign SET status='ACTIVE',active_release_id=:release,approved_by=:a::uuid,approved_at=now(),revision=revision+1,
                starts_at=:start,ends_at=:end,updated_at=now() WHERE id=:id
                """).param("release",releaseId).param("a",a.actorId()).param("start",site?Timestamp.from(Instant.parse(publication.path("startsAt").asText())):null)
                    .param("end",site?Timestamp.from(Instant.parse(publication.path("endsAt").asText())):null).param("id",id(run,"campaign_id")).update();
        }
        ObjectNode result=db.json.createObjectNode();result.set("product",db.json.valueToTree(productResult));
        result.put("site",site?(Instant.parse(publication.path("startsAt").asText()).isAfter(Instant.now())?"SCHEDULED":"LIVE"):"DISABLED");
        if(releaseId!=null)result.put("releaseId",releaseId.toString());
        for(Channel channel:List.of(Channel.WECHAT_MOMENTS,Channel.SOCIAL_GENERIC)) {
            boolean selected=false;for(var c:snapshot.path("creatives"))if(channel.name().equals(c.path("channel").asText()))selected=true;
            result.put(channel.name(),selected?"EXPORT_READY":"OMITTED");
        }
        db.jdbc.sql("UPDATE merchant_workflow_run SET result=CAST(:result AS jsonb),source_versions=CAST(:versions AS jsonb) WHERE id=:id")
                .param("result",db.write(result)).param("versions",db.write(business.versions(a,run,true))).param("id",runId).update();
        decide(a,request,"APPROVED");steps.state(runId,"SUCCEEDED","PUBLISHED",null);
        db.audit(a,"WORKFLOW_PUBLISHED","merchant_workflow",runId,Map.of("reviewId",request.reviewId(),"snapshotHash",request.snapshotHash(),"result",result));
    }
    private void decide(ActorPrincipal a,ReviewCommand request,String state) {
        db.jdbc.sql("UPDATE merchant_workflow_review SET status=:status,reviewed_by=:a::uuid,reason=:reason,reviewed_at=now() WHERE id=:id")
                .param("status",state).param("a",a.actorId()).param("reason",Objects.toString(request.reason(),"")).param("id",request.reviewId()).update();
    }
}
