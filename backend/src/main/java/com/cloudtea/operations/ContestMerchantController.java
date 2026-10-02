package com.cloudtea.operations;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.shared.api.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/v1/merchant")
public class ContestMerchantController {
    private final JdbcClient jdbc;private final ActorContext actors;
    public ContestMerchantController(JdbcClient jdbc,ActorContext actors){this.jdbc=jdbc;this.actors=actors;}
    @GetMapping("/members")
    List<Map<String,Object>> members(){var a=actors.requireMerchant();return jdbc.sql("""
            SELECT u.id::text,u.display_name,m.level,m.points_balance,m.status,m.joined_at,
              (SELECT count(*) FROM customer_order o WHERE o.tenant_id=m.tenant_id AND o.store_id=:s::uuid AND o.customer_id=u.id) store_orders
            FROM membership m JOIN platform_user u ON u.id=m.customer_id
            WHERE m.tenant_id=:t::uuid AND EXISTS(SELECT 1 FROM customer_order o WHERE o.tenant_id=m.tenant_id AND o.store_id=:s::uuid AND o.customer_id=u.id)
            ORDER BY m.joined_at DESC LIMIT 500
            """).param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows();}
    @GetMapping("/discounts")
    List<Map<String,Object>> discounts(){var a=actors.requireMerchant();return jdbc.sql("SELECT id::text,product_id::text,percent_off,starts_at,ends_at,status FROM product_discount WHERE tenant_id=:t::uuid AND store_id=:s::uuid ORDER BY starts_at DESC")
            .param("t",a.tenantId()).param("s",a.storeId()).query().listOfRows();}
    @PostMapping("/discounts")
    Map<String,Object> discount(@Valid @RequestBody Discount r){var a=actors.requireOwner();if(!r.endsAt().isAfter(r.startsAt()))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_PERIOD","结束时间必须晚于开始时间");UUID id=UUID.randomUUID();int changed=jdbc.sql("INSERT INTO product_discount(id,tenant_id,store_id,product_id,percent_off,starts_at,ends_at) SELECT :id,:t::uuid,:s::uuid,p.id,:percent,:starts,:ends FROM product p WHERE p.id=:product AND p.tenant_id=:t::uuid AND p.status='PUBLISHED'")
            .param("id",id).param("t",a.tenantId()).param("s",a.storeId()).param("product",r.productId()).param("percent",r.percentOff())
            .param("starts",java.sql.Timestamp.from(r.startsAt())).param("ends",java.sql.Timestamp.from(r.endsAt())).update();if(changed!=1)throw new ApiException(HttpStatus.NOT_FOUND,"PRODUCT_NOT_FOUND","当前商家的上架商品不存在");return Map.of("id",id.toString());}
    public record Discount(@NotNull UUID productId,@Min(1)@Max(99)int percentOff,@NotNull Instant startsAt,@NotNull Instant endsAt){}
    @GetMapping("/contest-metrics")
    Map<String,Object> metrics(){var a=actors.requireMerchant();var data=jdbc.sql("""
            SELECT count(*) FILTER(WHERE payment_mode='DEMO') demo_orders,
              coalesce(sum(total_fen) FILTER(WHERE payment_mode='DEMO' AND payment_status IN ('EXTERNAL_CONFIRMED','REFUNDING','REFUNDED')),0) demo_order_fen,
              count(*) FILTER(WHERE delivery_mode='EXPRESS' AND fulfillment_status='READY') awaiting_shipment,
              count(*) FILTER(WHERE delivery_mode='EXPRESS' AND fulfillment_status='SHIPPED') awaiting_receipt,
              (SELECT count(*) FROM refund_record r JOIN customer_order o ON o.id=r.order_id WHERE o.tenant_id=:t::uuid AND o.store_id=:s::uuid AND r.status='SUCCEEDED') completed_refunds,
              (SELECT count(*) FROM coupon_campaign WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND status='ACTIVE') coupon_campaigns,
              (SELECT count(DISTINCT customer_id) FROM customer_order WHERE tenant_id=:t::uuid AND store_id=:s::uuid) customers,
              (SELECT count(*) FROM ai_run WHERE tenant_id=:t::uuid AND store_id=:s::uuid) ai_runs
            FROM customer_order WHERE tenant_id=:t::uuid AND store_id=:s::uuid
            """).param("t",a.tenantId()).param("s",a.storeId()).query().singleRow();
        data.put("definition","参赛模拟订单，不代表真实收款");return data;}
}
