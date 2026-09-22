package com.cloudtea.catalog;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Objects;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/merchant/catalog")
public class MerchantCatalogController {
    private final JdbcClient jdbc;
    private final ActorContext actors;

    public MerchantCatalogController(JdbcClient jdbc, ActorContext actors) { this.jdbc = jdbc; this.actors = actors; }

    @GetMapping
    List<Map<String,Object>> list() {
        ActorPrincipal actor = actors.requireMerchant();
        return jdbc.sql("""
                SELECT p.id::text product_id,p.name product_name,p.tea_type,array_to_string(p.flavor_tags,',') flavor_tags,p.origin_claim,p.description,
                       p.status product_status,p.revision product_revision,s.id::text sku_id,s.name sku_name,
                       s.net_content_grams,s.price_fen,s.status sku_status,s.revision sku_revision,
                       b.on_hand,b.reserved,(b.on_hand-b.reserved) available,b.revision stock_revision,b.updated_at
                FROM product p JOIN sku s ON s.tenant_id=p.tenant_id AND s.product_id=p.id
                LEFT JOIN stock_balance b ON b.tenant_id=s.tenant_id AND b.sku_id=s.id AND b.store_id=:store::uuid
                WHERE p.tenant_id=:tenant::uuid ORDER BY p.updated_at DESC,p.name
                """).param("tenant",actor.tenantId()).param("store",actor.storeId()).query().listOfRows();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String,Object> create(@Valid @RequestBody ProductRequest request) {
        ActorPrincipal actor=actors.requireMerchant();
        UUID product=UUID.randomUUID(), sku=UUID.randomUUID();
        String tags=String.join(",",request.flavorTags()==null?List.of():request.flavorTags());
        jdbc.sql("""
                INSERT INTO product(id,tenant_id,name,tea_type,flavor_tags,origin_claim,description,status)
                VALUES (:id,:tenant::uuid,:name,:type,string_to_array(:tags,','),:origin,:description,'DRAFT')
                """).param("id",product).param("tenant",actor.tenantId()).param("name",request.name())
                .param("type",request.teaType()).param("tags",tags).param("origin",request.originClaim())
                .param("description",request.description()==null?"":request.description()).update();
        jdbc.sql("""
                INSERT INTO sku(id,tenant_id,product_id,name,net_content_grams,price_fen,status)
                VALUES (:id,:tenant::uuid,:product,:name,:grams,:price,'ACTIVE')
                """).param("id",sku).param("tenant",actor.tenantId()).param("product",product)
                .param("name",request.skuName()).param("grams",request.netContentGrams()).param("price",request.priceFen()).update();
        jdbc.sql("INSERT INTO stock_balance(tenant_id,store_id,sku_id,on_hand) VALUES (:tenant::uuid,:store::uuid,:sku,:stock)")
                .param("tenant",actor.tenantId()).param("store",actor.storeId()).param("sku",sku).param("stock",request.initialStock()).update();
        jdbc.sql("INSERT INTO price_history(tenant_id,sku_id,price_fen,changed_by) VALUES (:tenant::uuid,:sku,:price,:actor::uuid)")
                .param("tenant",actor.tenantId()).param("sku",sku).param("price",request.priceFen()).param("actor",actor.actorId()).update();
        audit(actor,"PRODUCT_CREATED",product,Map.of("skuId",sku.toString()));
        return Map.of("productId",product.toString(),"skuId",sku.toString(),"status","DRAFT");
    }

    @PatchMapping("/{productId}")
    @Transactional
    Map<String,Object> update(@PathVariable UUID productId,@Valid @RequestBody UpdateProduct request) {
        ActorPrincipal actor=actors.requireMerchant();
        int changed=jdbc.sql("""
                UPDATE product SET name=:name,tea_type=:type,origin_claim=:origin,description=:description,
                    flavor_tags=string_to_array(:tags,','),revision=revision+1,updated_at=now()
                WHERE id=:id AND tenant_id=:tenant::uuid AND revision=:revision
                """).param("name",request.name()).param("type",request.teaType()).param("origin",request.originClaim())
                .param("description",request.description()==null?"":request.description())
                .param("tags",String.join(",",request.flavorTags()==null?List.of():request.flavorTags()))
                .param("id",productId).param("tenant",actor.tenantId()).param("revision",request.revision()).update();
        if(changed!=1) throw new ApiException(HttpStatus.CONFLICT,"REVISION_CONFLICT","商品已被其他人更新，请刷新后重试");
        audit(actor,"PRODUCT_UPDATED",productId,Map.of());
        return Map.of("productId",productId.toString(),"status","UPDATED");
    }

    @PostMapping("/{productId}/publish")
    @Transactional
    Map<String,Object> publish(@PathVariable UUID productId) {
        ActorPrincipal actor=actors.requireOwner();
        int changed=jdbc.sql("""
                UPDATE product SET status='PUBLISHED',published_at=now(),revision=revision+1,updated_at=now()
                WHERE id=:id AND tenant_id=:tenant::uuid AND status IN ('DRAFT','WITHDRAWN')
                  AND EXISTS(SELECT 1 FROM sku WHERE tenant_id=:tenant::uuid AND product_id=:id AND status='ACTIVE')
                """).param("id",productId).param("tenant",actor.tenantId()).update();
        if(changed!=1) throw new ApiException(HttpStatus.CONFLICT,"PRODUCT_NOT_PUBLISHABLE","商品不存在、已发布或缺少可用规格");
        audit(actor,"PRODUCT_PUBLISHED",productId,Map.of());
        return Map.of("productId",productId.toString(),"status","PUBLISHED");
    }

    @PostMapping("/{productId}/withdraw")
    @Transactional
    Map<String,Object> withdraw(@PathVariable UUID productId) {
        ActorPrincipal actor=actors.requireOwner();
        int changed=jdbc.sql("UPDATE product SET status='WITHDRAWN',revision=revision+1,updated_at=now() WHERE id=:id AND tenant_id=:tenant::uuid AND status='PUBLISHED'")
                .param("id",productId).param("tenant",actor.tenantId()).update();
        if(changed!=1) throw new ApiException(HttpStatus.CONFLICT,"PRODUCT_NOT_PUBLISHED","商品不是已发布状态");
        audit(actor,"PRODUCT_WITHDRAWN",productId,Map.of());
        return Map.of("productId",productId.toString(),"status","WITHDRAWN");
    }

    @PostMapping("/skus/{skuId}/stock")
    @Transactional
    Map<String,Object> adjustStock(@PathVariable UUID skuId,@Valid @RequestBody StockAdjustment request) {
        ActorPrincipal actor=actors.requireMerchant();
        var row=jdbc.sql("""
                UPDATE stock_balance SET on_hand=on_hand+:delta,revision=revision+1,updated_at=now()
                WHERE tenant_id=:tenant::uuid AND store_id=:store::uuid AND sku_id=:sku AND revision=:revision
                  AND on_hand+:delta>=reserved RETURNING on_hand,reserved,revision
                """).param("delta",request.delta()).param("tenant",actor.tenantId()).param("store",actor.storeId())
                .param("sku",skuId).param("revision",request.revision()).query().listOfRows().stream().findFirst()
                .orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"STOCK_CONFLICT","库存已变化或调整后小于已预占数量"));
        jdbc.sql("""
                INSERT INTO stock_ledger(tenant_id,store_id,sku_id,change_on_hand,change_reserved,reason,actor_id,balance_after)
                VALUES (:tenant::uuid,:store::uuid,:sku,:delta,0,:reason,:actor::uuid,:after)
                """).param("tenant",actor.tenantId()).param("store",actor.storeId()).param("sku",skuId)
                .param("delta",request.delta()).param("reason",request.reason()).param("actor",actor.actorId()).param("after",row.get("on_hand")).update();
        audit(actor,"STOCK_ADJUSTED",skuId,Map.of("delta",request.delta(),"reason",request.reason()));
        return row;
    }

    @GetMapping("/{productId}/batches")
    List<Map<String,Object>> batches(@PathVariable UUID productId){
        ActorPrincipal actor=actors.requireMerchant();
        return jdbc.sql("SELECT id::text,batch_code,origin_claim,produced_on,expires_on,status,revision,created_at FROM product_batch WHERE tenant_id=:t::uuid AND product_id=:p ORDER BY created_at DESC")
                .param("t",actor.tenantId()).param("p",productId).query().listOfRows();
    }

    @PostMapping("/{productId}/batches")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String,Object> createBatch(@PathVariable UUID productId,@Valid@RequestBody BatchRequest request){
        ActorPrincipal actor=actors.requireMerchant();
        boolean product=jdbc.sql("SELECT count(*)>0 FROM product WHERE tenant_id=:t::uuid AND id=:p").param("t",actor.tenantId()).param("p",productId).query(Boolean.class).single();
        if(!product)throw new ApiException(HttpStatus.NOT_FOUND,"PRODUCT_NOT_FOUND","商品不存在");
        if(request.producedOn()!=null&&request.expiresOn()!=null&&request.expiresOn().isBefore(request.producedOn()))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_BATCH_DATES","到期日期不能早于生产日期");
        UUID id=UUID.randomUUID();
        try{jdbc.sql("INSERT INTO product_batch(id,tenant_id,product_id,batch_code,origin_claim,produced_on,expires_on,status) VALUES (:id,:t::uuid,:p,:code,:origin,:produced,:expires,'ACTIVE')")
                .param("id",id).param("t",actor.tenantId()).param("p",productId).param("code",request.batchCode()).param("origin",request.originClaim()).param("produced",request.producedOn()).param("expires",request.expiresOn()).update();}
        catch(org.springframework.dao.DuplicateKeyException ex){throw new ApiException(HttpStatus.CONFLICT,"BATCH_CODE_EXISTS","该商品已存在相同批次号");}
        audit(actor,"PRODUCT_BATCH_CREATED",id,Map.of("productId",productId.toString()));
        return Map.of("id",id.toString(),"productId",productId.toString(),"status","ACTIVE");
    }

    @PostMapping("/batches/{batchId}/recall")
    @Transactional
    Map<String,Object> recallBatch(@PathVariable UUID batchId){ActorPrincipal actor=actors.requireOwner();int changed=jdbc.sql("UPDATE product_batch SET status='RECALLED',revision=revision+1 WHERE id=:id AND tenant_id=:t::uuid AND status='ACTIVE'").param("id",batchId).param("t",actor.tenantId()).update();if(changed!=1)throw new ApiException(HttpStatus.CONFLICT,"BATCH_NOT_RECALLABLE","批次不存在或已停止使用");audit(actor,"PRODUCT_BATCH_RECALLED",batchId,Map.of());return Map.of("id",batchId.toString(),"status","RECALLED");}

    @GetMapping("/{productId}/batch-differences")
    Map<String,Object> batchDifferences(@PathVariable UUID productId){ActorPrincipal actor=actors.requireMerchant();var rows=jdbc.sql("SELECT id::text,batch_code,origin_claim,produced_on,expires_on,status FROM product_batch WHERE tenant_id=:t::uuid AND product_id=:p ORDER BY batch_code").param("t",actor.tenantId()).param("p",productId).query().listOfRows();if(rows.isEmpty())throw new ApiException(HttpStatus.NOT_FOUND,"BATCH_NOT_FOUND","该商品尚未维护批次");var origins=rows.stream().map(r->r.get("origin_claim")).filter(Objects::nonNull).map(Object::toString).distinct().toList();var alerts=new java.util.ArrayList<String>();if(origins.size()>1)alerts.add("不同批次的包装产地声明不一致，请核对原图和供应商资料");long expired=rows.stream().filter(r->r.get("expires_on") instanceof LocalDate d&&!d.isAfter(LocalDate.now())).count();if(expired>0)alerts.add(expired+" 个批次已到期或今日到期");if(rows.stream().anyMatch(r->"RECALLED".equals(r.get("status"))))alerts.add("存在已召回批次，不应继续销售");return Map.of("productId",productId.toString(),"batches",rows,"alerts",alerts,"comparisonRuleVersion","batch-diff-v1");}

    private void audit(ActorPrincipal a,String action,UUID id,Object detail){
        jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id,detail) VALUES (:t::uuid,:a::uuid,:action,'catalog',:id,CAST(:detail AS jsonb))")
                .param("t",a.tenantId()).param("a",a.actorId()).param("action",action).param("id",id.toString()).param("detail",detail.toString().equals("{}")?"{}":"{\"changed\":true}").update();
    }

    public record ProductRequest(@NotBlank @Size(max=160) String name,@NotBlank @Size(max=40) String teaType,
       @Size(max=20) List<@Pattern(regexp="[a-z0-9_]{1,40}") String> flavorTags,@Size(max=200) String originClaim,
       @Size(max=2000) String description,@NotBlank @Size(max=180) String skuName,
       @DecimalMin("0.01") @DecimalMax("100000") Double netContentGrams,@Min(0) @Max(10_000_000) long priceFen,
       @Min(0) @Max(1_000_000) int initialStock){}
    public record UpdateProduct(@NotBlank @Size(max=160) String name,@NotBlank @Size(max=40) String teaType,
       @Size(max=20) List<@Pattern(regexp="[a-z0-9_]{1,40}") String> flavorTags,@Size(max=200) String originClaim,
       @Size(max=2000) String description,@Min(1) long revision){}
    public record StockAdjustment(@Min(-1_000_000) @Max(1_000_000) int delta,@NotBlank @Size(max=40) String reason,@Min(1) long revision){}
    public record BatchRequest(@NotBlank@Size(max=80)String batchCode,@Size(max=200)String originClaim,LocalDate producedOn,LocalDate expiresOn){}
}
