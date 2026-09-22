package com.cloudtea.operations;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/merchant")
public class MerchantController {
    private final JdbcClient jdbc;
    private final ActorContext actors;

    public MerchantController(JdbcClient jdbc, ActorContext actors) { this.jdbc = jdbc; this.actors = actors; }

    @GetMapping("/dashboard")
    Map<String, Object> dashboard() {
        ActorPrincipal actor = actors.requireMerchant();
        Map<String, Object> values = jdbc.sql("""
                SELECT
                  (SELECT count(*) FROM product WHERE tenant_id=:tenant::uuid AND status='PUBLISHED') published_products,
                  (SELECT count(*) FROM stock_balance WHERE tenant_id=:tenant::uuid AND store_id=:store::uuid AND on_hand-reserved<=3) low_stock_skus,
                  ((SELECT count(*) FROM booking WHERE tenant_id=:tenant::uuid AND store_id=:store::uuid AND status='CONFIRMED') +
                   (SELECT count(*) FROM tasting_registration WHERE tenant_id=:tenant::uuid AND store_id=:store::uuid AND status='CONFIRMED')) upcoming_bookings,
                  (SELECT count(*) FROM service_ticket WHERE tenant_id=:tenant::uuid AND store_id=:store::uuid AND status IN ('OPEN','IN_PROGRESS')) open_tickets
                """).param("tenant", actor.tenantId()).param("store", actor.storeId()).query().singleRow();
        return Map.of("metricVersion", "merchant-dashboard-v2", "asOf", Instant.now(), "values", values,
                "limitations", "演示环境仅含已标记的种子数据；不代表真实经营结果");
    }
}
