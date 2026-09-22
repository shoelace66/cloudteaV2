package com.cloudtea.operations;

import com.cloudtea.integration.wechat.WechatNotificationGateway;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Component
public class NotificationDispatcher {
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final WechatNotificationGateway gateway;

    public NotificationDispatcher(JdbcClient jdbc, ObjectMapper json, WechatNotificationGateway gateway) {
        this.jdbc = jdbc;
        this.json = json;
        this.gateway = gateway;
    }

    @Scheduled(fixedDelayString = "${cloudtea.notifications.dispatch-delay-ms:5000}")
    @Transactional
    public void dispatchOne() {
        if (!gateway.configured()) return;
        var row = jdbc.sql("""
                SELECT d.id::text,d.tenant_id::text,d.customer_id::text,d.template_key,d.payload::text,u.wechat_openid
                FROM notification_delivery d JOIN platform_user u ON u.id=d.customer_id
                WHERE d.status='PENDING' ORDER BY d.created_at FOR UPDATE OF d SKIP LOCKED LIMIT 1
                """).query().listOfRows().stream().findFirst();
        if (row.isEmpty()) return;
        var value = row.get();
        String openId = String.valueOf(value.get("wechat_openid"));
        if (value.get("wechat_openid") == null || openId.isBlank()) {
            fail(value, "顾客账号未绑定微信 openid");
            return;
        }
        try {
            Map<String, Object> payload = json.readValue((String) value.get("payload"), new TypeReference<>() {});
            gateway.send(openId, (String) value.get("template_key"), payload);
            jdbc.sql("UPDATE notification_delivery SET status='SENT',sent_at=now(),revision=revision+1 WHERE id=:id::uuid")
                    .param("id", value.get("id")).update();
            jdbc.sql("UPDATE notification_consent SET remaining_uses=remaining_uses-1,status=CASE WHEN remaining_uses=1 THEN 'EXHAUSTED' ELSE status END,updated_at=now() WHERE tenant_id=:t::uuid AND customer_id=:c::uuid AND template_key=:template AND remaining_uses>0")
                    .param("t", value.get("tenant_id")).param("c", value.get("customer_id")).param("template", value.get("template_key")).update();
            jdbc.sql("UPDATE outbox_event SET status='PUBLISHED',published_at=now(),attempts=attempts+1 WHERE aggregate_type='notification' AND aggregate_id=:id::uuid AND status='PENDING'")
                    .param("id", value.get("id")).update();
        } catch (Exception ex) {
            fail(value, ex.getMessage() == null ? "消息渠道返回未知错误" : ex.getMessage());
        }
    }

    private void fail(Map<String, Object> value, String reason) {
        String safe = reason.length() > 300 ? reason.substring(0, 300) : reason;
        jdbc.sql("UPDATE notification_delivery SET status='FAILED',failure_reason=:reason,revision=revision+1 WHERE id=:id::uuid")
                .param("reason", safe).param("id", value.get("id")).update();
        jdbc.sql("UPDATE outbox_event SET status='FAILED',attempts=attempts+1 WHERE aggregate_type='notification' AND aggregate_id=:id::uuid AND status='PENDING'")
                .param("id", value.get("id")).update();
    }
}
