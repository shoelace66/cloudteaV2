package com.cloudtea.operations;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.integration.wechat.WechatNotificationGateway;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
public class NotificationController {
    private final JdbcClient jdbc;
    private final ActorContext actors;
    private final ObjectMapper json;
    private final WechatNotificationGateway gateway;

    public NotificationController(JdbcClient jdbc, ActorContext actors, ObjectMapper json, WechatNotificationGateway gateway) {
        this.jdbc = jdbc;
        this.actors = actors;
        this.json = json;
        this.gateway = gateway;
    }

    @GetMapping("/api/v1/me/notification-consents")
    List<Map<String, Object>> consents() {
        ActorPrincipal a = actors.requireCustomer();
        return jdbc.sql("SELECT template_key,status,remaining_uses,updated_at FROM notification_consent WHERE tenant_id=:t::uuid AND customer_id=:c::uuid ORDER BY template_key")
                .param("t", a.tenantId()).param("c", a.actorId()).query().listOfRows();
    }

    @PutMapping("/api/v1/me/notification-consents/{templateKey}")
    @Transactional
    Map<String, Object> consent(@PathVariable @Pattern(regexp = "[A-Z0-9_]{3,80}") String templateKey,
                                @Valid @RequestBody ConsentRequest request) {
        ActorPrincipal a = actors.requireCustomer();
        int uses = "ACCEPTED".equals(request.status()) ? 1 : 0;
        jdbc.sql("""
                INSERT INTO notification_consent(tenant_id,customer_id,template_key,status,remaining_uses)
                VALUES (:t::uuid,:c::uuid,:template,:status,:uses)
                ON CONFLICT(tenant_id,customer_id,template_key)
                DO UPDATE SET status=EXCLUDED.status,remaining_uses=EXCLUDED.remaining_uses,updated_at=now()
                """).param("t", a.tenantId()).param("c", a.actorId()).param("template", templateKey)
                .param("status", request.status()).param("uses", uses).update();
        return Map.of("templateKey", templateKey, "status", request.status(), "remainingUses", uses,
                "notice", "一次同意仅记录一次可用发送机会，不作为永久营销授权");
    }

    @GetMapping("/api/v1/me/notifications")
    List<Map<String, Object>> deliveries() {
        ActorPrincipal a = actors.requireCustomer();
        return jdbc.sql("SELECT id::text,template_key,status,failure_reason,payload::text,created_at,sent_at FROM notification_delivery WHERE tenant_id=:t::uuid AND customer_id=:c::uuid ORDER BY created_at DESC LIMIT 100")
                .param("t", a.tenantId()).param("c", a.actorId()).query().listOfRows();
    }

    @GetMapping("/api/v1/merchant/notifications")
    List<Map<String, Object>> merchantDeliveries() {
        ActorPrincipal a = actors.requireMerchant();
        return jdbc.sql("""
                SELECT d.id::text,d.customer_id::text,u.display_name,d.template_key,d.status,d.failure_reason,d.created_at,d.sent_at
                FROM notification_delivery d JOIN platform_user u ON u.id=d.customer_id
                WHERE d.tenant_id=:t::uuid ORDER BY d.created_at DESC LIMIT 100
                """).param("t", a.tenantId()).query().listOfRows();
    }

    @PostMapping("/api/v1/merchant/notifications")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Transactional
    Map<String, Object> queue(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String idempotencyKey,
                              @Valid @RequestBody QueueRequest request) {
        ActorPrincipal a = actors.requireMerchant();
        UUID customer = parse(request.customerId());
        boolean related = jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM membership WHERE tenant_id=:t::uuid AND customer_id=:c)
                    OR EXISTS(SELECT 1 FROM customer_order WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND customer_id=:c)
                    OR EXISTS(SELECT 1 FROM booking WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND customer_id=:c)
                """).param("t", a.tenantId()).param("s", a.storeId()).param("c", customer).query(Boolean.class).single();
        if (!related) throw new ApiException(HttpStatus.NOT_FOUND, "CUSTOMER_NOT_IN_STORE_SCOPE", "当前门店没有该顾客的服务关系");
        var consent = jdbc.sql("SELECT status,remaining_uses FROM notification_consent WHERE tenant_id=:t::uuid AND customer_id=:c AND template_key=:template FOR UPDATE")
                .param("t", a.tenantId()).param("c", customer).param("template", request.templateKey()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NOTIFICATION_CONSENT_REQUIRED", "顾客尚未主动订阅该消息"));
        if (!"ACCEPTED".equals(consent.get("status")) || ((Number) consent.get("remaining_uses")).intValue() < 1) {
            throw new ApiException(HttpStatus.CONFLICT, "NOTIFICATION_CONSENT_EXHAUSTED", "顾客授权已拒绝或发送次数已用完");
        }
        var replay = jdbc.sql("SELECT id::text,status FROM notification_delivery WHERE tenant_id=:t::uuid AND customer_id=:c AND idempotency_key=:key")
                .param("t", a.tenantId()).param("c", customer).param("key", idempotencyKey).query().listOfRows().stream().findFirst();
        if (replay.isPresent()) return replay.get();
        UUID delivery = UUID.randomUUID();
        String payload = write(request.payload());
        jdbc.sql("INSERT INTO notification_delivery(id,tenant_id,customer_id,template_key,status,payload,idempotency_key) VALUES (:id,:t::uuid,:c,:template,'PENDING',CAST(:payload AS jsonb),:key)")
                .param("id", delivery).param("t", a.tenantId()).param("c", customer).param("template", request.templateKey())
                .param("payload", payload).param("key", idempotencyKey).update();
        jdbc.sql("INSERT INTO outbox_event(tenant_id,aggregate_type,aggregate_id,event_type,payload) VALUES (:t::uuid,'notification',:id,'NOTIFICATION_REQUESTED',CAST(:payload AS jsonb))")
                .param("t", a.tenantId()).param("id", delivery).param("payload", payload).update();
        return Map.of("id", delivery.toString(), "status", "PENDING", "providerConfigured", gateway.configured(),
                "notice", gateway.configured() ? "消息已进入投递队列" : "授权与投递记录已保存；配置微信模板后才能发送");
    }

    private UUID parse(String value) {
        try { return UUID.fromString(value); }
        catch (Exception e) { throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CUSTOMER_ID", "customerId 必须是 UUID"); }
    }
    private String write(Object value) {
        try { return json.writeValueAsString(value == null ? Map.of() : value); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }
    public record ConsentRequest(@Pattern(regexp = "ACCEPTED|REJECTED") String status) {}
    public record QueueRequest(@NotBlank String customerId,
                               @NotBlank @Pattern(regexp = "[A-Z0-9_]{3,80}") String templateKey,
                               @NotNull @Size(max = 20) Map<String, Object> payload) {}
}
