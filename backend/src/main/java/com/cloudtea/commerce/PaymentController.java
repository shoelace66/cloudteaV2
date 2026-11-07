package com.cloudtea.commerce;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.integration.wechat.WechatPaymentGateway;
import com.cloudtea.shared.api.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@RestController
@RequestMapping("/api/v1/payments/wechat")
public class PaymentController {
    private final JdbcClient jdbc;
    private final ActorContext actors;
    private final WechatPaymentGateway gateway;

    public PaymentController(JdbcClient jdbc, ActorContext actors, WechatPaymentGateway gateway) {
        this.jdbc = jdbc;
        this.actors = actors;
        this.gateway = gateway;
    }

    @PostMapping("/prepay")
    @Transactional
    Map<String, Object> prepay(@Valid @RequestBody PrepayRequest request) {
        ActorPrincipal actor = actors.requireCustomer();
        if (!gateway.configured()) throw notConfigured();
        var order = jdbc.sql("""
                SELECT o.id::text,o.order_no,o.total_fen,u.wechat_openid
                FROM customer_order o JOIN platform_user u ON u.id=o.customer_id
                WHERE o.id=:id::uuid AND o.tenant_id=:t::uuid AND o.customer_id=:c::uuid
                  AND o.payment_mode='WECHAT' AND o.payment_status='PENDING'
                FOR UPDATE
                """).param("id", request.orderId()).param("t", actor.tenantId()).param("c", actor.actorId())
                .query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_PREPAYABLE", "订单不存在或当前状态不能发起微信支付"));
        String openId = Objects.toString(order.get("wechat_openid"), "");
        if (openId.isBlank()) throw new ApiException(HttpStatus.CONFLICT, "WECHAT_IDENTITY_REQUIRED", "当前账号未绑定微信身份");
        var result = gateway.createPrepay(Objects.toString(order.get("order_no")), ((Number) order.get("total_fen")).longValue(), openId, "知茶智坊门店订单");
        jdbc.sql("INSERT INTO payment_record(id,tenant_id,order_id,channel,channel_transaction_id,amount_fen,status,raw_reference) VALUES (:id,:t::uuid,:o::uuid,'WECHAT',:prepay,:amount,'PENDING',CAST(:raw AS jsonb))")
                .param("id", UUID.randomUUID()).param("t", actor.tenantId()).param("o", order.get("id"))
                .param("prepay", result.prepayId()).param("amount", order.get("total_fen")).param("raw", "{\"kind\":\"prepay\"}").update();
        return Map.of("orderId", order.get("id"), "payment", result.miniProgramPayment(), "environment", "WECHAT_LIVE");
    }

    @PostMapping("/notify")
    @Transactional
    Map<String, String> notify(HttpServletRequest request, @RequestBody byte[] body) throws IOException {
        if (!gateway.configured()) throw notConfigured();
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Collections.list(request.getHeaderNames()).forEach(name -> headers.put(name, request.getHeader(name)));
        var event = gateway.verifyAndDecodeNotification(headers, body);
        String payloadHash = sha(body);
        int inserted = jdbc.sql("""
                INSERT INTO webhook_event(id,provider,external_event_id,event_type,signature_verified,payload_hash,processing_status)
                VALUES (:id,'WECHAT_PAY',:external,'TRANSACTION.SUCCESS',true,:hash,'RECEIVED')
                ON CONFLICT(provider,external_event_id) DO NOTHING
                """).param("id", UUID.randomUUID()).param("external", event.eventId()).param("hash", payloadHash).update();
        if (inserted == 0) return Map.of("code", "SUCCESS", "message", "duplicate accepted");
        var order = jdbc.sql("SELECT id::text,tenant_id::text,total_fen,payment_status FROM customer_order WHERE order_no=:no FOR UPDATE")
                .param("no", event.orderNo()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "支付通知对应订单不存在"));
        if (((Number) order.get("total_fen")).longValue() != event.amountFen()) {
            jdbc.sql("UPDATE webhook_event SET processing_status='REJECTED',error_code='AMOUNT_MISMATCH',processed_at=now() WHERE provider='WECHAT_PAY' AND external_event_id=:id")
                    .param("id", event.eventId()).update();
            throw new ApiException(HttpStatus.BAD_REQUEST, "PAYMENT_AMOUNT_MISMATCH", "支付通知金额与订单不一致");
        }
        if ("PENDING".equals(order.get("payment_status"))) {
            jdbc.sql("UPDATE customer_order SET payment_status='PAID',revision=revision+1,updated_at=now() WHERE id=:id::uuid")
                    .param("id", order.get("id")).update();
            jdbc.sql("UPDATE payment_record SET channel_transaction_id=:tx,status='CONFIRMED',verified_at=now() WHERE tenant_id=:t::uuid AND order_id=:o::uuid AND channel='WECHAT' AND status='PENDING'")
                    .param("tx", event.transactionId()).param("t", order.get("tenant_id")).param("o", order.get("id")).update();
        }
        jdbc.sql("UPDATE webhook_event SET processing_status='PROCESSED',processed_at=now() WHERE provider='WECHAT_PAY' AND external_event_id=:id")
                .param("id", event.eventId()).update();
        return Map.of("code", "SUCCESS", "message", "成功");
    }

    private ApiException notConfigured() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "WECHAT_PAY_NOT_CONFIGURED",
                "当前环境未配置微信商户号、证书与 APIv3 密钥，请使用门店外部收银流程");
    }
    private String sha(byte[] value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    public record PrepayRequest(@NotBlank @Pattern(regexp = "[0-9a-fA-F-]{36}") String orderId) {}
}
