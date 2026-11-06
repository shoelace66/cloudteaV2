package com.cloudtea.commerce;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class StorefrontController {
    private final JdbcClient jdbc;
    private final ActorContext actors;
    public StorefrontController(JdbcClient jdbc, ActorContext actors) { this.jdbc=jdbc; this.actors=actors; }
    private static ApiException bad(String code,String message){return new ApiException(HttpStatus.CONFLICT,code,message);}

    @GetMapping("/me/addresses")
    List<Map<String,Object>> addresses(){var a=actors.requireCustomer();return jdbc.sql("SELECT id::text,recipient,phone,province,city,district,detail,is_default FROM customer_address WHERE tenant_id=:t::uuid AND customer_id=:c::uuid ORDER BY is_default DESC,created_at DESC")
            .param("t",a.tenantId()).param("c",a.actorId()).query().listOfRows();}
    @PostMapping("/me/addresses") @Transactional
    Map<String,Object> address(@Valid @RequestBody Address r){var a=actors.requireCustomer();UUID id=UUID.randomUUID();
        if(r.isDefault())jdbc.sql("UPDATE customer_address SET is_default=false WHERE tenant_id=:t::uuid AND customer_id=:c::uuid")
                .param("t",a.tenantId()).param("c",a.actorId()).update();
        jdbc.sql("INSERT INTO customer_address(id,tenant_id,customer_id,recipient,phone,province,city,district,detail,is_default) VALUES (:id,:t::uuid,:c::uuid,:recipient,:phone,:province,:city,:district,:detail,:default)")
                .param("id",id).param("t",a.tenantId()).param("c",a.actorId()).param("recipient",r.recipient()).param("phone",r.phone())
                .param("province",r.province()).param("city",r.city()).param("district",r.district()==null?"":r.district())
                .param("detail",r.detail()).param("default",r.isDefault()).update();return Map.of("id",id.toString());}
    @DeleteMapping("/me/addresses/{id}")
    Map<String,Object> deleteAddress(@PathVariable UUID id){var a=actors.requireCustomer();jdbc.sql("DELETE FROM customer_address WHERE id=:id AND tenant_id=:t::uuid AND customer_id=:c::uuid")
            .param("id",id).param("t",a.tenantId()).param("c",a.actorId()).update();return Map.of("id",id.toString());}
    public record Address(@NotBlank @Size(max=80) String recipient,@NotBlank @Size(max=30) String phone,@NotBlank @Size(max=80) String province,
                          @NotBlank @Size(max=80) String city,@Size(max=80) String district,@NotBlank @Size(max=300) String detail,boolean isDefault){}

    @GetMapping("/me/cart")
    List<Map<String,Object>> cart(){var a=actors.requireCustomer();return jdbc.sql("""
            SELECT c.sku_id::text,p.id::text product_id,
                   CASE WHEN strpos(s.name,p.name)>0 THEN s.name ELSE p.name || ' ' || s.name END AS name,
                   p.name product_name,s.name sku_name,p.product_type,p.tea_type,
                   c.quantity,s.price_fen,(b.on_hand-b.reserved) available
            FROM cart_item c JOIN sku s ON s.id=c.sku_id AND s.tenant_id=c.tenant_id
            JOIN product p ON p.id=s.product_id AND p.tenant_id=s.tenant_id
            JOIN stock_balance b ON b.tenant_id=c.tenant_id AND b.store_id=c.store_id AND b.sku_id=c.sku_id
            WHERE c.tenant_id=:t::uuid AND c.store_id=:s::uuid AND c.customer_id=:c::uuid ORDER BY c.updated_at DESC
            """).param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).query().listOfRows();}
    @PutMapping("/me/cart/{sku}") @Transactional
    Map<String,Object> cartItem(@PathVariable UUID sku,@Valid @RequestBody CartQuantity r){var a=actors.requireCustomer();
        boolean available=jdbc.sql("SELECT count(*)>0 FROM sku s JOIN product p ON p.id=s.product_id AND p.tenant_id=s.tenant_id JOIN stock_balance b ON b.sku_id=s.id AND b.tenant_id=s.tenant_id WHERE s.id=:sku AND s.tenant_id=:t::uuid AND b.store_id=:s::uuid AND s.status='ACTIVE' AND p.status='PUBLISHED'")
                .param("sku",sku).param("t",a.tenantId()).param("s",a.storeId()).query(Boolean.class).single();
        if(!available)throw bad("SKU_NOT_AVAILABLE","商品未在当前门店上架");
        jdbc.sql("INSERT INTO cart_item(tenant_id,store_id,customer_id,sku_id,quantity) VALUES (:t::uuid,:s::uuid,:c::uuid,:sku,:q) ON CONFLICT(tenant_id,store_id,customer_id,sku_id) DO UPDATE SET quantity=:q,updated_at=now()")
                .param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).param("sku",sku).param("q",r.quantity()).update();return Map.of("skuId",sku.toString(),"quantity",r.quantity());}
    @DeleteMapping("/me/cart/{sku}")
    Map<String,Object> removeCart(@PathVariable UUID sku){var a=actors.requireCustomer();jdbc.sql("DELETE FROM cart_item WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND customer_id=:c::uuid AND sku_id=:sku")
            .param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).param("sku",sku).update();return Map.of("skuId",sku.toString());}
    public record CartQuantity(@Min(1) @Max(99) int quantity){}

    @GetMapping("/me/favorites")
    List<Map<String,Object>> favorites(){var a=actors.requireCustomer();return jdbc.sql("""
            SELECT f.product_id::text,p.name,p.product_type,p.tea_type,p.status product_status,f.created_at,
                   s.id::text sku_id,s.name sku_name,s.price_fen,(s.id IS NOT NULL) can_view
            FROM customer_favorite f JOIN product p ON p.id=f.product_id AND p.tenant_id=f.tenant_id
            LEFT JOIN LATERAL (SELECT s.id,s.name,s.price_fen FROM sku s JOIN stock_balance b ON b.sku_id=s.id AND b.tenant_id=s.tenant_id
                WHERE s.product_id=p.id AND s.tenant_id=p.tenant_id AND s.status='ACTIVE' AND p.status='PUBLISHED'
                  AND b.store_id=:s::uuid ORDER BY s.price_fen,s.id LIMIT 1) s ON true
            WHERE f.tenant_id=:t::uuid AND f.customer_id=:c::uuid ORDER BY f.created_at DESC
            """).param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).query().listOfRows();}
    @PutMapping("/me/favorites/{product}")
    Map<String,Object> favorite(@PathVariable UUID product){var a=actors.requireCustomer();jdbc.sql("INSERT INTO customer_favorite(tenant_id,customer_id,product_id) SELECT :t::uuid,:c::uuid,id FROM product WHERE id=:p AND tenant_id=:t::uuid AND status='PUBLISHED' ON CONFLICT DO NOTHING")
            .param("t",a.tenantId()).param("c",a.actorId()).param("p",product).update();return Map.of("productId",product.toString());}
    @DeleteMapping("/me/favorites/{product}")
    Map<String,Object> unfavorite(@PathVariable UUID product){var a=actors.requireCustomer();jdbc.sql("DELETE FROM customer_favorite WHERE tenant_id=:t::uuid AND customer_id=:c::uuid AND product_id=:p")
            .param("t",a.tenantId()).param("c",a.actorId()).param("p",product).update();return Map.of("productId",product.toString());}
    @GetMapping("/me/browse-history")
    List<Map<String,Object>> history(){var a=actors.requireCustomer();return jdbc.sql("""
            SELECT b.product_id::text,p.name,p.product_type,p.tea_type,p.status product_status,b.viewed_at,
                   s.id::text sku_id,s.name sku_name,s.price_fen,(s.id IS NOT NULL) can_view
            FROM customer_browse b JOIN product p ON p.id=b.product_id AND p.tenant_id=b.tenant_id
            LEFT JOIN LATERAL (SELECT s.id,s.name,s.price_fen FROM sku s JOIN stock_balance stock ON stock.sku_id=s.id AND stock.tenant_id=s.tenant_id
                WHERE s.product_id=p.id AND s.tenant_id=p.tenant_id AND s.status='ACTIVE' AND p.status='PUBLISHED'
                  AND stock.store_id=:s::uuid ORDER BY s.price_fen,s.id LIMIT 1) s ON true
            WHERE b.tenant_id=:t::uuid AND b.customer_id=:c::uuid ORDER BY b.viewed_at DESC LIMIT 100
            """).param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).query().listOfRows();}
    @PostMapping("/me/browse-history/{product}")
    Map<String,Object> viewed(@PathVariable UUID product){var a=actors.requireCustomer();jdbc.sql("INSERT INTO customer_browse(tenant_id,customer_id,product_id) SELECT :t::uuid,:c::uuid,id FROM product WHERE id=:p AND tenant_id=:t::uuid AND status='PUBLISHED' ON CONFLICT(tenant_id,customer_id,product_id) DO UPDATE SET viewed_at=now()")
            .param("t",a.tenantId()).param("c",a.actorId()).param("p",product).update();return Map.of("productId",product.toString());}

    @GetMapping("/me/coupons")
    List<Map<String,Object>> coupons(){var a=actors.requireCustomer();return jdbc.sql("SELECT cc.id::text,cc.campaign_id::text,cc.status,c.name,c.threshold_fen,c.discount_fen,c.points_cost,c.starts_at,c.ends_at,c.status campaign_status,cc.issued_at,cc.used_at FROM customer_coupon cc JOIN coupon_campaign c ON c.id=cc.campaign_id WHERE cc.tenant_id=:t::uuid AND cc.store_id=:s::uuid AND cc.customer_id=:c::uuid ORDER BY cc.issued_at DESC")
            .param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).query().listOfRows();}
    @GetMapping("/public/coupons")
    List<Map<String,Object>> availableCoupons(@RequestParam UUID storeId){var a=actors.requireCustomer();if(!a.storeId().equals(storeId.toString()))throw bad("STORE_SCOPE","请先切换到该门店");return jdbc.sql("SELECT c.id::text,c.name,c.threshold_fen,c.discount_fen,c.points_cost,c.starts_at,c.ends_at,c.total_limit-c.issued remaining,cc.id::text owned_coupon_id,cc.status owned_status FROM coupon_campaign c LEFT JOIN customer_coupon cc ON cc.campaign_id=c.id AND cc.customer_id=:customer::uuid WHERE c.tenant_id=:t::uuid AND c.store_id=:s AND c.status='ACTIVE' AND c.starts_at<=now() AND c.ends_at>now() AND (c.issued<c.total_limit OR cc.id IS NOT NULL) ORDER BY c.ends_at")
            .param("t",a.tenantId()).param("s",storeId).param("customer",a.actorId()).query().listOfRows();}
    @PostMapping("/me/coupons/{campaignId}/claim") @Transactional
    Map<String,Object> claim(@PathVariable UUID campaignId){ActorPrincipal a=actors.requireCustomer();var replay=jdbc.sql("SELECT cc.id::text,c.points_cost FROM customer_coupon cc JOIN coupon_campaign c ON c.id=cc.campaign_id WHERE cc.campaign_id=:id AND cc.tenant_id=:t::uuid AND cc.store_id=:s::uuid AND cc.customer_id=:c::uuid").param("id",campaignId).param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).query().listOfRows();if(!replay.isEmpty())return Map.of("id",replay.getFirst().get("id"),"pointsCost",replay.getFirst().get("points_cost"),"replayed",true);
        var c=jdbc.sql("SELECT points_cost,issued,total_limit FROM coupon_campaign WHERE id=:id AND tenant_id=:t::uuid AND store_id=:s::uuid AND status='ACTIVE' AND starts_at<=now() AND ends_at>now() FOR UPDATE")
            .param("id",campaignId).param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows().stream().findFirst().orElseThrow(()->bad("COUPON_UNAVAILABLE","优惠券不可领取"));
        var owned=jdbc.sql("SELECT id::text FROM customer_coupon WHERE campaign_id=:id AND customer_id=:c::uuid")
                .param("id",campaignId).param("c",a.actorId()).query(String.class).list();if(!owned.isEmpty())return Map.of("id",owned.getFirst(),"pointsCost",c.get("points_cost"),"replayed",true);
        if(((Number)c.get("issued")).intValue()>=((Number)c.get("total_limit")).intValue())throw bad("COUPON_SOLD_OUT","优惠券已领完");
        long cost=((Number)c.get("points_cost")).longValue();if(cost>0){int changed=jdbc.sql("UPDATE membership SET points_balance=points_balance-:cost,revision=revision+1 WHERE tenant_id=:t::uuid AND customer_id=:c::uuid AND status='ACTIVE' AND points_adjustment_debt=0 AND points_balance>=:cost RETURNING points_balance")
                .param("cost",cost).param("t",a.tenantId()).param("c",a.actorId()).query().listOfRows().size();if(changed!=1)throw bad("POINTS_INSUFFICIENT","积分不足、存在待补扣积分或会员账户不可用，请刷新积分账户");
            long balance=jdbc.sql("SELECT points_balance FROM membership WHERE tenant_id=:t::uuid AND customer_id=:c::uuid")
                    .param("t",a.tenantId()).param("c",a.actorId()).query(Long.class).single();
            jdbc.sql("INSERT INTO points_ledger(tenant_id,customer_id,points,reason,balance_after) VALUES (:t::uuid,:c::uuid,:points,'COUPON_EXCHANGE',:balance)")
                    .param("t",a.tenantId()).param("c",a.actorId()).param("points",-cost).param("balance",balance).update();}
        UUID id=UUID.randomUUID();jdbc.sql("INSERT INTO customer_coupon(id,tenant_id,store_id,customer_id,campaign_id) VALUES (:id,:t::uuid,:s::uuid,:c::uuid,:campaign)")
                .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("c",a.actorId()).param("campaign",campaignId).update();
        jdbc.sql("UPDATE coupon_campaign SET issued=issued+1 WHERE id=:id").param("id",campaignId).update();return Map.of("id",id.toString(),"pointsCost",cost,"replayed",false);}

    @GetMapping("/merchant/coupons")
    List<Map<String,Object>> merchantCoupons(){var a=actors.requireMerchant();return jdbc.sql("SELECT id::text,name,threshold_fen,discount_fen,points_cost,total_limit,issued,starts_at,ends_at,status FROM coupon_campaign WHERE tenant_id=:t::uuid AND store_id=:s::uuid ORDER BY created_at DESC")
            .param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows();}
    @PostMapping("/merchant/coupons")
    Map<String,Object> createCoupon(@Valid @RequestBody CouponCampaign r){var a=actors.requireOwner();if(!r.endsAt().isAfter(r.startsAt()))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_PERIOD","结束时间必须晚于开始时间");UUID id=UUID.randomUUID();jdbc.sql("INSERT INTO coupon_campaign(id,tenant_id,store_id,name,threshold_fen,discount_fen,points_cost,total_limit,starts_at,ends_at) VALUES (:id,:t::uuid,:s::uuid,:name,:threshold,:discount,:points,:limit,:starts,:ends)")
            .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("name",r.name()).param("threshold",r.thresholdFen())
            .param("discount",r.discountFen()).param("points",r.pointsCost()).param("limit",r.totalLimit())
            .param("starts",java.sql.Timestamp.from(r.startsAt())).param("ends",java.sql.Timestamp.from(r.endsAt())).update();return Map.of("id",id.toString());}
    public record CouponCampaign(@NotBlank @Size(max=100) String name,@Min(0) long thresholdFen,@Min(1) long discountFen,
                                 @Min(0) long pointsCost,@Min(1) int totalLimit,@NotNull java.time.Instant startsAt,@NotNull java.time.Instant endsAt){}
}
