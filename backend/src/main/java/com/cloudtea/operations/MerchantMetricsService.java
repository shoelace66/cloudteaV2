package com.cloudtea.operations;

import com.cloudtea.identity.ActorPrincipal;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
public class MerchantMetricsService {
    private final JdbcClient jdbc;

    public MerchantMetricsService(JdbcClient jdbc) { this.jdbc = jdbc; }

    public Map<String, Object> salesSummary(ActorPrincipal actor, int days) {
        Map<String, Object> values = jdbc.sql("""
                SELECT count(*) paid_orders,coalesce(sum(total_fen),0) verified_revenue_fen,
                       coalesce(round(avg(total_fen)),0) average_order_fen,
                       count(DISTINCT customer_id) purchasing_customers
                FROM customer_order
                WHERE tenant_id=:t::uuid AND store_id=:s::uuid
                  AND payment_status IN ('EXTERNAL_CONFIRMED','PAID','REFUNDING','REFUNDED')
                  AND payment_mode<>'DEMO' AND created_at>=now()-make_interval(days=>:days)
                """).param("t", actor.tenantId()).param("s", actor.storeId()).param("days", days).query().singleRow();
        return envelope("sales-summary-v1", days, values,
                List.of("仅统计服务端确认的非演示收款订单", "退款金额尚未从毛成交额中扣除，需结合退款台账查看"));
    }

    public Map<String, Object> serviceFunnel(ActorPrincipal actor, int days) {
        Map<String, Object> values = jdbc.sql("""
                SELECT
                  (SELECT count(*) FROM ai_run WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND scene='GUIDE' AND created_at>=now()-make_interval(days=>:days)) consultations,
                  ((SELECT count(*) FROM booking WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND created_at>=now()-make_interval(days=>:days)) +
                   (SELECT count(*) FROM tasting_registration WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND status<>'CANCELLED' AND created_at>=now()-make_interval(days=>:days))) bookings,
                  ((SELECT count(*) FROM booking WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND status='CHECKED_IN' AND checked_in_at>=now()-make_interval(days=>:days)) +
                   (SELECT count(*) FROM tasting_registration WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND status='CHECKED_IN' AND checked_in_at>=now()-make_interval(days=>:days))) checkins,
                  (SELECT count(*) FROM customer_order WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND payment_status IN ('EXTERNAL_CONFIRMED','PAID','REFUNDING','REFUNDED') AND created_at>=now()-make_interval(days=>:days)) paid_orders,
                  (SELECT coalesce(sum(total_fen),0) FROM customer_order WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND payment_status IN ('EXTERNAL_CONFIRMED','PAID','REFUNDING','REFUNDED') AND payment_mode<>'DEMO' AND created_at>=now()-make_interval(days=>:days)) verified_revenue_fen
                """).param("t", actor.tenantId()).param("s", actor.storeId()).param("days", days).query().singleRow();
        return envelope("service-funnel-v4", days, values,
                List.of("咨询按 GUIDE 任务计数", "预约与到店包含日常试饮及主题品鉴活动", "外部收银金额由店员人工登记", "漏斗阶段为独立事件计数，不将其解释为同一批顾客的严格转化率"));
    }

    public Map<String, Object> stockAlerts(ActorPrincipal actor) {
        var values = jdbc.sql("SELECT s.id::text sku_id,s.name,(b.on_hand-b.reserved) available,b.on_hand,b.reserved,b.updated_at FROM stock_balance b JOIN sku s ON s.id=b.sku_id AND s.tenant_id=b.tenant_id WHERE b.tenant_id=:t::uuid AND b.store_id=:st::uuid AND b.on_hand-b.reserved<=3 ORDER BY available,s.name")
                .param("t", actor.tenantId()).param("st", actor.storeId()).query().listOfRows();
        return Map.of("metricVersion", "stock-alert-v1", "asOf", Instant.now(), "storeId", actor.storeId(),
                "values", values, "limitations", List.of("安全库存阈值固定为 3，可在后续按 SKU 配置"));
    }

    private Map<String, Object> envelope(String version, int days, Map<String, Object> values, List<String> limitations) {
        return Map.of("metricVersion", version, "asOf", Instant.now(),
                "window", Map.of("days", days, "timezone", "Asia/Shanghai"),
                "filters", Map.of("excludeTestRevenue", true), "values", values, "limitations", limitations);
    }
}
