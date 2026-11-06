package com.cloudtea.catalog;

import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

import static com.cloudtea.catalog.MerchantCatalogController.*;

/** Shared business writes: HTTP endpoints and durable workflows use the same invariants. */
@Service
public class CatalogCommandService {
    private final JdbcClient jdbc;
    private final Validator validator;
    private final ObjectMapper json;

    public CatalogCommandService(JdbcClient jdbc, Validator validator, ObjectMapper json) {
        this.jdbc=jdbc; this.validator=validator; this.json=json;
    }

    @Transactional
    public Map<String,Object> create(ActorPrincipal a, ProductRequest r) {
        merchant(a); validate(r);
        UUID product=UUID.randomUUID(), sku=UUID.randomUUID();
        jdbc.sql("""
            INSERT INTO product(id,tenant_id,name,tea_type,flavor_tags,origin_claim,description,status)
            VALUES(:id,:t::uuid,:name,:type,string_to_array(:tags,','),:origin,:description,'DRAFT')
            """).param("id",product).param("t",a.tenantId()).param("name",r.name()).param("type",r.teaType())
                .param("tags",tags(r.flavorTags())).param("origin",r.originClaim()).param("description",Objects.requireNonNullElse(r.description(),"")).update();
        jdbc.sql("""
            INSERT INTO sku(id,tenant_id,product_id,name,net_content_grams,price_fen,status)
            VALUES(:id,:t::uuid,:product,:name,:grams,:price,'ACTIVE')
            """).param("id",sku).param("t",a.tenantId()).param("product",product).param("name",r.skuName())
                .param("grams",BigDecimal.valueOf(r.netContentGrams())).param("price",r.priceFen()).update();
        jdbc.sql("INSERT INTO stock_balance(tenant_id,store_id,sku_id,on_hand) VALUES(:t::uuid,:s::uuid,:sku,:stock)")
                .param("t",a.tenantId()).param("s",a.storeId()).param("sku",sku).param("stock",r.initialStock()).update();
        price(a,sku,r.priceFen());
        ledger(a,sku,r.initialStock(),r.initialStock(),"INITIAL_STOCK");
        audit(a,"PRODUCT_CREATED",product,Map.of("skuId",sku));
        return Map.of("productId",product.toString(),"skuId",sku.toString(),"status","DRAFT");
    }

    @Transactional
    public Map<String,Object> update(ActorPrincipal a, UUID product, UpdateProduct r) {
        merchant(a);validate(r);
        int changed=jdbc.sql("""
            UPDATE product SET name=:name,tea_type=:type,origin_claim=:origin,description=:description,
                flavor_tags=string_to_array(:tags,','),revision=revision+1,updated_at=now()
            WHERE id=:id AND tenant_id=:t::uuid AND revision=:revision
            """).param("name",r.name()).param("type",r.teaType()).param("origin",r.originClaim())
                .param("description",Objects.requireNonNullElse(r.description(),"")).param("tags",tags(r.flavorTags()))
                .param("id",product).param("t",a.tenantId()).param("revision",r.revision()).update();
        if(changed!=1)throw conflict("REVISION_CONFLICT","商品已被其他人更新，请刷新后重试");
        audit(a,"PRODUCT_UPDATED",product,Map.of());
        return Map.of("productId",product.toString(),"status","UPDATED");
    }

    @Transactional
    public void updateDraft(ActorPrincipal a, UUID product, UUID sku, long productRevision, long skuRevision,
                            long stockRevision, ProductRequest r) {
        merchant(a);validate(r);
        var current=jdbc.sql("SELECT status FROM product WHERE id=:p AND tenant_id=:t::uuid AND revision=:r FOR UPDATE")
                .param("p",product).param("t",a.tenantId()).param("r",productRevision).query(String.class).optional();
        if(current.isEmpty()||!"DRAFT".equals(current.get()))throw conflict("RESOURCE_CHANGED","商品草稿已变化，请重新核对");
        update(a,product,new UpdateProduct(r.name(),r.teaType(),r.flavorTags(),r.originClaim(),r.description(),productRevision));
        var oldPrice=jdbc.sql("SELECT price_fen FROM sku WHERE id=:sku AND tenant_id=:t::uuid AND product_id=:p AND revision=:r FOR UPDATE")
                .param("sku",sku).param("t",a.tenantId()).param("p",product).param("r",skuRevision).query(Long.class).optional()
                .orElseThrow(()->conflict("RESOURCE_CHANGED","商品规格已变化"));
        jdbc.sql("UPDATE sku SET name=:name,net_content_grams=:grams,price_fen=:price,revision=revision+1 WHERE id=:sku")
                .param("name",r.skuName()).param("grams",BigDecimal.valueOf(r.netContentGrams())).param("price",r.priceFen()).param("sku",sku).update();
        if(oldPrice!=r.priceFen())price(a,sku,r.priceFen());
        var oldStock=jdbc.sql("SELECT on_hand FROM stock_balance WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND sku_id=:sku AND revision=:r AND reserved=0 FOR UPDATE")
                .param("t",a.tenantId()).param("s",a.storeId()).param("sku",sku).param("r",stockRevision).query(Integer.class).optional()
                .orElseThrow(()->conflict("RESOURCE_CHANGED","草稿库存已变化或已被预占"));
        if(oldStock!=r.initialStock()) {
            jdbc.sql("UPDATE stock_balance SET on_hand=:n,revision=revision+1,updated_at=now() WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND sku_id=:sku")
                    .param("n",r.initialStock()).param("t",a.tenantId()).param("s",a.storeId()).param("sku",sku).update();
            ledger(a,sku,r.initialStock()-oldStock,r.initialStock(),"DRAFT_STOCK");
        }
    }

    @Transactional
    public Map<String,Object> publish(ActorPrincipal a, UUID product) {
        owner(a);
        int changed=jdbc.sql("""
            UPDATE product SET status='PUBLISHED',published_at=now(),revision=revision+1,updated_at=now()
            WHERE id=:id AND tenant_id=:t::uuid AND status IN ('DRAFT','WITHDRAWN')
              AND EXISTS(SELECT 1 FROM sku WHERE tenant_id=:t::uuid AND product_id=:id AND status='ACTIVE')
            """).param("id",product).param("t",a.tenantId()).update();
        if(changed!=1)throw conflict("PRODUCT_NOT_PUBLISHABLE","商品不存在、已发布或缺少可用规格");
        audit(a,"PRODUCT_PUBLISHED",product,Map.of());
        return Map.of("productId",product.toString(),"status","PUBLISHED");
    }

    @Transactional
    public Map<String,Object> withdraw(ActorPrincipal a, UUID product) {
        owner(a);
        int changed=jdbc.sql("UPDATE product SET status='WITHDRAWN',revision=revision+1,updated_at=now() WHERE id=:id AND tenant_id=:t::uuid AND status='PUBLISHED'")
                .param("id",product).param("t",a.tenantId()).update();
        if(changed!=1)throw conflict("PRODUCT_NOT_PUBLISHED","商品不是已发布状态");
        audit(a,"PRODUCT_WITHDRAWN",product,Map.of());
        return Map.of("productId",product.toString(),"status","WITHDRAWN");
    }

    @Transactional
    public void delete(ActorPrincipal a,UUID product) {
        owner(a);
        var name=jdbc.sql("SELECT name FROM product WHERE id=:p AND tenant_id=:t::uuid FOR UPDATE")
                .param("p",product).param("t",a.tenantId()).query(String.class).optional();
        if(name.isEmpty())return;
        boolean inUse=jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM stock_balance WHERE tenant_id=:t::uuid
                  AND sku_id IN (SELECT id FROM sku WHERE tenant_id=:t::uuid AND product_id=:p)
                  AND (reserved>0 OR store_id<>:s::uuid))
                """).param("t",a.tenantId()).param("p",product).param("s",a.storeId()).query(Boolean.class).single();
        if(inUse)throw conflict("PRODUCT_IN_USE","商品仍有预占库存或其他门店库存，请先核对后再删除");
        if(jdbc.sql("SELECT EXISTS(SELECT 1 FROM document WHERE product_id=:p)").param("p",product).query(Boolean.class).single())
            throw conflict("PRODUCT_HAS_HISTORY","商品仍有关联知识资料，请保留下架状态以便追溯");
        try {
            for(String table:List.of("cart_item","price_history","stock_ledger","stock_balance"))
                jdbc.sql("DELETE FROM "+table+" WHERE tenant_id=:t::uuid AND sku_id IN (SELECT id FROM sku WHERE tenant_id=:t::uuid AND product_id=:p)")
                        .param("t",a.tenantId()).param("p",product).update();
            for(String table:List.of("customer_favorite","customer_browse","product_discount","product_batch"))
                jdbc.sql("DELETE FROM "+table+" WHERE tenant_id=:t::uuid AND product_id=:p")
                        .param("t",a.tenantId()).param("p",product).update();
            jdbc.sql("DELETE FROM sku WHERE tenant_id=:t::uuid AND product_id=:p").param("t",a.tenantId()).param("p",product).update();
            jdbc.sql("DELETE FROM product WHERE tenant_id=:t::uuid AND id=:p").param("t",a.tenantId()).param("p",product).update();
        }catch(org.springframework.dao.DataIntegrityViolationException ex){
            throw conflict("PRODUCT_HAS_HISTORY","商品已关联订单、库存盘点或上新流程，请保留下架状态以便追溯");
        }
        audit(a,"PRODUCT_DELETED",product,Map.of("name",name.get()));
    }

    private void price(ActorPrincipal a, UUID sku, long price) {
        jdbc.sql("INSERT INTO price_history(tenant_id,sku_id,price_fen,changed_by) VALUES(:t::uuid,:sku,:p,:a::uuid)")
                .param("t",a.tenantId()).param("sku",sku).param("p",price).param("a",a.actorId()).update();
    }
    private void ledger(ActorPrincipal a, UUID sku, int delta, int balance, String reason) {
        jdbc.sql("INSERT INTO stock_ledger(tenant_id,store_id,sku_id,change_on_hand,change_reserved,reason,actor_id,balance_after) VALUES(:t::uuid,:s::uuid,:sku,:d,0,:reason,:a::uuid,:b)")
                .param("t",a.tenantId()).param("s",a.storeId()).param("sku",sku).param("d",delta).param("reason",reason).param("a",a.actorId()).param("b",balance).update();
    }
    private void audit(ActorPrincipal a,String action,UUID id,Object detail) {
        try {jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id,detail) VALUES(:t::uuid,:a::uuid,:action,'catalog',:id,CAST(:d AS jsonb))")
                .param("t",a.tenantId()).param("a",a.actorId()).param("action",action).param("id",id.toString()).param("d",json.writeValueAsString(detail)).update();}
        catch(com.fasterxml.jackson.core.JsonProcessingException ex){throw new IllegalStateException(ex);}
    }
    private void validate(Object value) {
        var violations=validator.validate(value);
        if(!violations.isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR",violations.iterator().next().getMessage());
        if(value instanceof ProductRequest r && r.netContentGrams()==null)throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","请填写净含量");
    }
    private static String tags(List<String> values){return String.join(",",values==null?List.of():values);}
    private static void merchant(ActorPrincipal a){if(!a.hasRole("OWNER")&&!a.hasRole("STAFF"))throw new ApiException(HttpStatus.FORBIDDEN,"MERCHANT_PERMISSION_REQUIRED","当前账号没有商家权限");}
    private static void owner(ActorPrincipal a){if(!a.hasRole("OWNER"))throw new ApiException(HttpStatus.FORBIDDEN,"OWNER_PERMISSION_REQUIRED","当前操作需要店主权限");}
    private static ApiException conflict(String code,String message){return new ApiException(HttpStatus.CONFLICT,code,message);}
}
