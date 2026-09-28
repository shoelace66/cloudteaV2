package com.cloudtea.merchantworkflow;

import com.cloudtea.catalog.CatalogCommandService;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.knowledge.KnowledgeService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

import static com.cloudtea.merchantworkflow.WorkflowRepository.*;

/** Adapts confirmed workflow input to the existing catalog and knowledge business services. */
@Service
public class WorkflowBusinessService {
    private final WorkflowRepository db;
    private final WorkflowPolicy policy;
    private final CatalogCommandService catalog;
    private final KnowledgeService knowledge;
    public WorkflowBusinessService(WorkflowRepository db,WorkflowPolicy policy,CatalogCommandService catalog,KnowledgeService knowledge) {
        this.db=db;this.policy=policy;this.catalog=catalog;this.knowledge=knowledge;
    }
    @Transactional
    public Map<String,Object> prepare(ActorPrincipal a,Map<String,Object> run,ObjectNode draft) {
        policy.requireComplete(draft);policy.validateReferences(a,draft);
        UUID runId=id(run,"id");String fingerprint=policy.businessFingerprint(draft);
        UUID product=id(run,"product_id"),sku=id(run,"sku_id"),doc=id(run,"document_id"),version=id(run,"document_version_id");
        if(product!=null)assertCurrent(a,run,db.read(run.get("source_versions")),true);
        if("NEW_PRODUCT".equals(run.get("mode"))) {
            if(product==null) {
                var created=catalog.create(a,policy.product(draft));product=UUID.fromString(created.get("productId").toString());sku=UUID.fromString(created.get("skuId").toString());
            } else if(!fingerprint.equals(run.get("prepared_fingerprint"))) {
                JsonNode before=db.read(run.get("source_versions"));
                catalog.updateDraft(a,product,sku,before.path("productRevision").asLong(),before.path("skuRevision").asLong(),before.path("stockRevision").asLong(),policy.product(draft));
            }
            var k=draft.path("knowledge");
            @SuppressWarnings("unchecked") Map<String,Object> facts=db.json.convertValue(k.path("facts"),Map.class);
            if(doc==null) {
                var created=knowledge.create(a,k.path("title").asText(),"CUSTOMER_PUBLIC",product.toString(),k.path("content").asText(),facts);
                doc=UUID.fromString(created.get("documentId").toString());version=UUID.fromString(created.get("versionId").toString());
                knowledge.approve(a,doc,version);
            } else if(!fingerprint.equals(run.get("prepared_fingerprint"))) {
                // The catalog update and revised knowledge version are one local transaction.
                var revised=knowledge.revise(a,doc,k.path("content").asText(),facts);version=UUID.fromString(revised.get("versionId").toString());
                db.jdbc.sql("UPDATE document SET title=:title,revision=revision+1 WHERE id=:id")
                        .param("title",k.path("title").asText()).param("id",doc).update();
                knowledge.approve(a,doc,version);
            }
        }
        UUID scope=db.jdbc.sql("SELECT scope_id FROM document WHERE id=:id").param("id",doc).query(UUID.class).single();
        UUID campaign=id(run,"campaign_id");
        if(campaign==null) {
            campaign=UUID.randomUUID();String name=draft.path("product").path("name").asText();
            if(name.length()>110)name=name.substring(0,110);
            db.scoped("INSERT INTO campaign(id,tenant_id,store_id,name,content_draft,status,created_by,managed_by_workflow) VALUES(:id,:t::uuid,:s::uuid,:name,'','DRAFT',:a::uuid,true)",a)
                    .param("id",campaign).param("name",name+" · 上新").param("a",a.actorId()).update();
        }
        db.jdbc.sql("""
            UPDATE merchant_workflow_run SET product_id=:p,sku_id=:sku,knowledge_scope_id=:scope,document_id=:doc,
                document_version_id=:version,campaign_id=:campaign,prepared_revision=draft_revision,prepared_fingerprint=:fingerprint
            WHERE id=:id
            """).param("p",product).param("sku",sku).param("scope",scope).param("doc",doc).param("version",version).param("campaign",campaign)
                .param("fingerprint",fingerprint).param("id",runId).update();
        var updated=db.run(a,runId,false);var versions=versions(a,updated,true);
        db.jdbc.sql("UPDATE merchant_workflow_run SET source_versions=CAST(:v AS jsonb) WHERE id=:id").param("v",db.write(versions)).param("id",runId).update();
        db.audit(a,"WORKFLOW_DRAFTS_PREPARED","merchant_workflow",runId,Map.of("productId",product,"documentVersionId",version));
        return Map.of("productId",product,"skuId",sku,"documentId",doc,"documentVersionId",version,"campaignId",campaign);
    }
    public Map<String,Object> resources(ActorPrincipal a,Map<String,Object> run,boolean lock) {
        return db.scoped("""
            SELECT p.id product_id,p.name,p.tea_type,p.origin_claim,p.description,array_to_string(p.flavor_tags,',') tags,
                p.status product_status,p.revision product_revision,s.id sku_id,s.name sku_name,s.net_content_grams,s.price_fen,
                s.status sku_status,s.revision sku_revision,b.on_hand,b.reserved,b.revision stock_revision,
                d.id document_id,d.scope_id,d.title,d.visibility,d.revision document_revision,d.active_version_id,d.withdrawn_at,
                v.id version_id,v.status version_status,v.revision version_revision,v.source_text,v.reviewed_facts,
                (SELECT x.id FROM document_version x WHERE x.document_id=d.id ORDER BY version_no DESC LIMIT 1) latest_version_id
            FROM product p JOIN sku s ON s.tenant_id=p.tenant_id AND s.product_id=p.id
            JOIN stock_balance b ON b.tenant_id=p.tenant_id AND b.sku_id=s.id AND b.store_id=:s::uuid
            JOIN document d ON d.id=:doc AND d.product_id=p.id
            JOIN knowledge_scope ks ON ks.id=d.scope_id AND ks.owner_tenant_id=p.tenant_id
            JOIN document_version v ON v.scope_id=d.scope_id AND v.document_id=d.id AND v.id=:version
            WHERE p.tenant_id=:t::uuid AND p.id=:p AND s.id=:sku
            """+(lock?" FOR UPDATE OF p,s,b,d,v":""),a).param("doc",id(run,"document_id")).param("version",id(run,"document_version_id"))
                .param("p",id(run,"product_id")).param("sku",id(run,"sku_id")).query().listOfRows().stream().findFirst()
                .orElseThrow(()->conflict("RESOURCE_CHANGED","商品或知识资源不存在，请核对业务资料"));
    }
    public Map<String,Object> versions(ActorPrincipal a,Map<String,Object> run,boolean lock) {
        var resource=resources(a,run,lock);Map<String,Object> out=new LinkedHashMap<>();
        out.put("productRevision",resource.get("product_revision"));out.put("skuRevision",resource.get("sku_revision"));out.put("stockRevision",resource.get("stock_revision"));
        out.put("documentRevision",resource.get("document_revision"));out.put("versionRevision",resource.get("version_revision"));
        out.put("documentVersionId",resource.get("version_id").toString());out.put("latestVersionId",resource.get("latest_version_id").toString());
        out.put("productStatus",resource.get("product_status"));out.put("skuStatus",resource.get("sku_status"));out.put("versionStatus",resource.get("version_status"));
        out.put("activeVersionId",resource.get("active_version_id")==null?null:resource.get("active_version_id").toString());
        out.put("visibility",resource.get("visibility"));
        if(id(run,"campaign_id")!=null) {
            var campaign=db.scoped("SELECT revision,status FROM campaign WHERE id=:id AND "+SCOPE+(lock?" FOR UPDATE":""),a)
                    .param("id",id(run,"campaign_id")).query().singleRow();
            out.put("campaignRevision",campaign.get("revision"));out.put("campaignStatus",campaign.get("status"));
        }
        return out;
    }
    public void assertCurrent(ActorPrincipal a,Map<String,Object> run,JsonNode expected,boolean lock) {
        JsonNode current=db.json.valueToTree(versions(a,run,lock));
        for(String key:List.of("productRevision","skuRevision","documentRevision","versionRevision","documentVersionId","latestVersionId","productStatus","skuStatus","versionStatus","activeVersionId","visibility","campaignRevision","campaignStatus")) {
            if(!current.path(key).asText().equals(expected.path(key).asText()))throw conflict("RESOURCE_CHANGED","商品、知识或活动已变化，请重新读取并核对来源");
        }
        if("NEW_PRODUCT".equals(run.get("mode"))&&!current.path("stockRevision").asText().equals(expected.path("stockRevision").asText()))throw conflict("RESOURCE_CHANGED","草稿库存已变化，请重新核对");
        if(!"CUSTOMER_PUBLIC".equals(current.path("visibility").asText()))throw conflict("RESOURCE_CHANGED","公开推广需要顾客可见的商品知识");
        if("REFRESH_MARKETING".equals(run.get("mode"))&&(!"PUBLISHED".equals(current.path("productStatus").asText())||!"PUBLISHED".equals(current.path("versionStatus").asText())||!current.path("activeVersionId").equals(current.path("documentVersionId"))))
            throw conflict("RESOURCE_CHANGED","商品或知识已撤回，暂不能修订推广");
    }
    public ObjectNode reloadDraft(ActorPrincipal a,Map<String,Object> run,ObjectNode previous) {
        var row=resources(a,run,true);ObjectNode draft=previous.deepCopy();ObjectNode p=draft.putObject("product");
        p.put("name",row.get("name").toString()).put("teaType",row.get("tea_type").toString()).put("skuName",row.get("sku_name").toString())
                .put("netContentGrams",row.get("net_content_grams").toString()).put("priceFen",((Number)row.get("price_fen")).longValue())
                .put("initialStock",((Number)row.get("on_hand")).intValue()).put("description",Objects.toString(row.get("description"),""));
        if(row.get("origin_claim")==null)p.putNull("originClaim");else p.put("originClaim",row.get("origin_claim").toString());
        var tags=p.putArray("flavorTags");String raw=Objects.toString(row.get("tags"),"");if(!raw.isBlank())Arrays.stream(raw.split(",")).forEach(tags::add);
        var k=draft.putObject("knowledge");k.put("title",row.get("title").toString()).put("content",row.get("source_text").toString()).set("facts",db.read(row.get("reviewed_facts")));
        draft.putArray("confirmedFactKeys");return draft;
    }
    @Transactional
    public Map<String,Object> publishBusiness(ActorPrincipal a,Map<String,Object> run) {
        WorkflowPolicy.owner(a);
        if("NEW_PRODUCT".equals(run.get("mode"))) {
            var current=resources(a,run,true);
            if(!"DRAFT".equals(current.get("product_status"))||!"READY".equals(current.get("version_status")))throw conflict("RESOURCE_CHANGED","只能发布已准备好的商品和知识草稿");
            catalog.publish(a,id(run,"product_id"));knowledge.publish(a,id(run,"document_id"),id(run,"document_version_id"));
        }
        return Map.of("productId",id(run,"product_id").toString(),"skuId",id(run,"sku_id").toString(),"documentId",id(run,"document_id").toString(),"documentVersionId",id(run,"document_version_id").toString(),"status","PUBLISHED");
    }
}
