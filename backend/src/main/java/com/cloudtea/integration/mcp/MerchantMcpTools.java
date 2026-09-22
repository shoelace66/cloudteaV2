package com.cloudtea.integration.mcp;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.operations.MerchantMetricsService;
import org.springaicommunity.mcp.annotation.McpTool;
import org.springaicommunity.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@ConditionalOnProperty(name = "cloudtea.mcp.tools-enabled", havingValue = "true")
public class MerchantMcpTools {
    private final ActorContext actors;
    private final MerchantMetricsService metrics;
    private final JdbcClient jdbc;

    public MerchantMcpTools(ActorContext actors, MerchantMetricsService metrics, JdbcClient jdbc) {
        this.actors = actors;
        this.metrics = metrics;
        this.jdbc = jdbc;
    }

    @McpTool(name = "get_sales_summary", description = "读取当前已认证商户和门店的核验销售汇总；不接受租户参数，不执行任意 SQL",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public Map<String, Object> getSalesSummary(
            @McpToolParam(required = true, description = "统计最近天数，范围 1 到 31") int days) {
        ActorPrincipal actor = actor(days);
        audit(actor, "MCP_GET_SALES_SUMMARY", days);
        return metrics.salesSummary(actor, days);
    }

    @McpTool(name = "get_stock_alerts", description = "读取当前已认证商户和门店的低库存 SKU，只返回可售数量等非敏感经营字段",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public Map<String, Object> getStockAlerts() {
        ActorPrincipal actor = actors.requireMerchant();
        audit(actor, "MCP_GET_STOCK_ALERTS", null);
        return metrics.stockAlerts(actor);
    }

    @McpTool(name = "get_service_funnel", description = "读取当前已认证商户和门店的咨询、预约、到店和成交事件汇总",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public Map<String, Object> getServiceFunnel(
            @McpToolParam(required = true, description = "统计最近天数，范围 1 到 31") int days) {
        ActorPrincipal actor = actor(days);
        audit(actor, "MCP_GET_SERVICE_FUNNEL", days);
        return metrics.serviceFunnel(actor, days);
    }

    private ActorPrincipal actor(int days) {
        if (days < 1 || days > 31) throw new IllegalArgumentException("days 必须在 1 到 31 之间");
        return actors.requireMerchant();
    }
    private void audit(ActorPrincipal actor, String action, Integer days) {
        String detail = days == null ? "{}" : "{\"days\":" + days + "}";
        jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id,detail) VALUES (:t::uuid,:a::uuid,:action,'mcp_tool',:store,CAST(:detail AS jsonb))")
                .param("t", actor.tenantId()).param("a", actor.actorId()).param("action", action)
                .param("store", actor.storeId()).param("detail", detail).update();
    }
}
