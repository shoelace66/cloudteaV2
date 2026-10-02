package com.cloudtea.commerce;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.identity.ActorPrincipal;
import com.cloudtea.integration.wechat.WechatPaymentGateway;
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
public class RefundController {
    private final PointsService points;
    private final InventoryService inventory;
    private final JdbcClient jdbc;
    private final ActorContext actors;
    private final WechatPaymentGateway wechat;

    public RefundController(JdbcClient jdbc, ActorContext actors, WechatPaymentGateway wechat, PointsService points, InventoryService inventory) {
        this.points=points;
        this.inventory=inventory;
        this.jdbc = jdbc;
        this.actors = actors;
        this.wechat = wechat;
    }

    @GetMapping("/orders/{orderId}/refunds")
    List<Map<String, Object>> mine(@PathVariable UUID orderId) {
        ActorPrincipal a = actors.requireCustomer();
        requireOwnedOrder(orderId, a);
        return jdbc.sql("SELECT id::text,amount_fen,reason,status,channel_reference,processing_note,created_at,updated_at FROM refund_record WHERE tenant_id=:t::uuid AND order_id=:o ORDER BY created_at DESC")
                .param("t", a.tenantId()).param("o", orderId).query().listOfRows();
    }

    @PostMapping("/orders/{orderId}/refunds")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, Object> request(@PathVariable UUID orderId, @Valid @RequestBody RefundRequest request) {
        ActorPrincipal a = actors.requireCustomer();
        var order = jdbc.sql("SELECT total_fen,payment_status FROM customer_order WHERE id=:o AND tenant_id=:t::uuid AND store_id=:s::uuid AND customer_id=:c::uuid FOR UPDATE")
                .param("o", orderId).param("t", a.tenantId()).param("s",a.storeId()).param("c", a.actorId()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "订单不存在"));
        String payment = Objects.toString(order.get("payment_status"));
        if (!Set.of("PAID", "EXTERNAL_CONFIRMED").contains(payment)) {
            throw new ApiException(HttpStatus.CONFLICT, "REFUND_NOT_ALLOWED", "仅已确认收款的订单可申请退款");
        }
        long total = ((Number) order.get("total_fen")).longValue();
        long refunded = jdbc.sql("SELECT coalesce(sum(amount_fen),0) FROM refund_record WHERE tenant_id=:t::uuid AND order_id=:o AND status='SUCCEEDED'")
                .param("t", a.tenantId()).param("o", orderId).query(Long.class).single();
        long amount = request.amountFen() == null ? total - refunded : request.amountFen();
        if (amount <= 0 || refunded + amount > total) {
            throw new ApiException(HttpStatus.CONFLICT, "REFUND_AMOUNT_INVALID", "退款金额超过订单剩余可退金额");
        }
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("INSERT INTO refund_record(id,tenant_id,order_id,amount_fen,reason,status,requested_by,previous_payment_status) VALUES (:id,:t::uuid,:o,:amount,:reason,'REQUESTED',:actor::uuid,:previous)")
                    .param("id", id).param("t", a.tenantId()).param("o", orderId).param("amount", amount)
                    .param("reason", request.reason()).param("actor", a.actorId()).param("previous", payment).update();
        } catch (org.springframework.dao.DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "REFUND_ALREADY_ACTIVE", "该订单已有退款申请正在处理");
        }
        audit(a, "REFUND_REQUESTED", id, "{\"orderId\":\"" + orderId + "\",\"amountFen\":" + amount + "}");
        return Map.of("id", id.toString(), "orderId", orderId.toString(), "amountFen", amount, "status", "REQUESTED");
    }

    @GetMapping("/refunds/merchant")
    List<Map<String, Object>> merchant() {
        ActorPrincipal a = actors.requireMerchant();
        return jdbc.sql("""
                SELECT r.id::text,r.order_id::text,o.order_no,o.customer_id::text,r.amount_fen,r.reason,r.status,
                       r.channel_reference,r.processing_note,r.created_at,r.updated_at,o.payment_mode,o.fulfillment_status
                FROM refund_record r JOIN customer_order o ON o.tenant_id=r.tenant_id AND o.id=r.order_id
                WHERE r.tenant_id=:t::uuid AND o.store_id=:s::uuid ORDER BY r.created_at DESC
                """).param("t", a.tenantId()).param("s", a.storeId()).query().listOfRows();
    }

    @PostMapping("/refunds/{id}/approve")
    @Transactional
    Map<String, Object> approve(@PathVariable UUID id) {
        ActorPrincipal a = actors.requireOwner();
        var refund = merchantRefund(id, a, true);
        if (!"REQUESTED".equals(refund.get("status"))) throw stateConflict();
        if("EXPRESS".equals(refund.get("delivery_mode"))&&Set.of("SHIPPED","FULFILLED").contains(refund.get("fulfillment_status"))){
            boolean received=jdbc.sql("SELECT count(*)>0 FROM order_shipment WHERE order_id=:id::uuid AND return_received_at IS NOT NULL")
                    .param("id",refund.get("order_id")).query(Boolean.class).single();
            if(!received)throw new ApiException(HttpStatus.CONFLICT,"RETURN_NOT_RECEIVED","请先登记退货收件与是否回库");
        }
        String mode = Objects.toString(refund.get("payment_mode"));
        if ("WECHAT".equals(mode) && !wechat.configured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "WECHAT_REFUND_NOT_CONFIGURED", "微信退款尚未配置，申请保持待审核状态");
        }
        jdbc.sql("UPDATE refund_record SET status='PROCESSING',processed_by=:actor::uuid,revision=revision+1,updated_at=now() WHERE id=:id")
                .param("actor", a.actorId()).param("id", id).update();
        jdbc.sql("UPDATE customer_order SET payment_status='REFUNDING',revision=revision+1,updated_at=now() WHERE id=:o::uuid")
                .param("o", refund.get("order_id")).update();
        if ("WECHAT".equals(mode)) {
            var result = wechat.refund(Objects.toString(refund.get("order_no")), id.toString(), ((Number) refund.get("amount_fen")).longValue(), ((Number) refund.get("total_fen")).longValue(), Objects.toString(refund.get("reason")));
            jdbc.sql("UPDATE refund_record SET channel_reference=:ref,processing_note=:note,updated_at=now() WHERE id=:id")
                    .param("ref", result.channelRefundId()).param("note", "微信退款已受理：" + result.status()).param("id", id).update();
        }
        audit(a, "REFUND_APPROVED", id, "{\"paymentMode\":\"" + mode + "\"}");
        return Map.of("id", id.toString(), "status", "PROCESSING", "manualConfirmationRequired", !"WECHAT".equals(mode));
    }

    @PostMapping("/refunds/{id}/complete")
    @Transactional
    Map<String, Object> complete(@PathVariable UUID id, @Valid @RequestBody CompleteRefund request) {
        ActorPrincipal a = actors.requireOwner();
        var refund = merchantRefund(id, a, true);
        if ("WECHAT".equals(refund.get("payment_mode")))
            throw new ApiException(HttpStatus.CONFLICT, "WECHAT_REFUND_REQUIRES_VERIFICATION", "Online refunds require provider verification");
        if (!"PROCESSING".equals(refund.get("status"))) throw stateConflict();
        String next = request.succeeded() ? "SUCCEEDED" : "FAILED";
        jdbc.sql("UPDATE refund_record SET status=:status,channel_reference=:ref,processing_note=:note,processed_by=:actor::uuid,revision=revision+1,updated_at=now() WHERE id=:id")
                .param("status", next).param("ref", request.channelReference()).param("note", request.note())
                .param("actor", a.actorId()).param("id", id).update();
        String orderPayment;
        if (request.succeeded()) {
            long succeeded = jdbc.sql("SELECT coalesce(sum(amount_fen),0) FROM refund_record WHERE tenant_id=:t::uuid AND order_id=:o::uuid AND status='SUCCEEDED'")
                    .param("t", a.tenantId()).param("o", refund.get("order_id")).query(Long.class).single();
            orderPayment = succeeded >= ((Number) refund.get("total_fen")).longValue() ? "REFUNDED" : Objects.toString(refund.get("previous_payment_status"));
        } else orderPayment = Objects.toString(refund.get("previous_payment_status"));
        jdbc.sql("UPDATE customer_order SET payment_status=:status,revision=revision+1,updated_at=now() WHERE id=:o::uuid")
                .param("status", orderPayment).param("o", refund.get("order_id")).update();
        if(request.succeeded()) {
            UUID orderId=UUID.fromString(refund.get("order_id").toString());
            points.reconcile(a.tenantId(),orderId,"REFUND:"+id,null);
            if("REFUNDED".equals(orderPayment)) {
                inventory.release(a.tenantId(),orderId,a.actorId(),false);
                jdbc.sql("UPDATE customer_order SET fulfillment_status='CANCELLED' WHERE id=:id")
                        .param("id",orderId).update();
                // Keep ownership and brewing history, but retire assets from a fully refunded order.
                jdbc.sql("UPDATE owned_tea tea SET status='ARCHIVED',remaining_grams=0,revision=tea.revision+1 FROM order_item item WHERE tea.order_item_id=item.id AND tea.tenant_id=item.tenant_id AND item.tenant_id=:t::uuid AND item.order_id=:id")
                        .param("t",a.tenantId()).param("id",orderId).update();
                jdbc.sql("UPDATE brew_plan plan SET status='SUPERSEDED' FROM owned_tea tea JOIN order_item item ON item.id=tea.order_item_id AND item.tenant_id=tea.tenant_id WHERE plan.owned_tea_id=tea.id AND plan.tenant_id=tea.tenant_id AND item.tenant_id=:t::uuid AND item.order_id=:id AND plan.status='ACTIVE'")
                        .param("t",a.tenantId()).param("id",orderId).update();
                jdbc.sql("UPDATE brew_session session SET status='CANCELLED',ended_at=now() FROM owned_tea tea JOIN order_item item ON item.id=tea.order_item_id AND item.tenant_id=tea.tenant_id WHERE session.owned_tea_id=tea.id AND session.tenant_id=tea.tenant_id AND item.tenant_id=:t::uuid AND item.order_id=:id AND session.status='RUNNING'")
                        .param("t",a.tenantId()).param("id",orderId).update();
                jdbc.sql("UPDATE customer_coupon cc SET status='AVAILABLE',order_id=NULL,used_at=NULL FROM coupon_campaign c WHERE cc.order_id=:id AND cc.campaign_id=c.id AND cc.status='USED' AND c.status='ACTIVE' AND c.ends_at>now()")
                        .param("id",orderId).update();
            }
        }
        audit(a, request.succeeded() ? "REFUND_SUCCEEDED" : "REFUND_FAILED", id, "{\"orderPaymentStatus\":\"" + orderPayment + "\"}");
        return Map.of("id", id.toString(), "status", next, "orderPaymentStatus", orderPayment,
                "inventoryRestored", false, "notice", "退款与退货入库分离，库存不会自动增加");
    }

    private void requireOwnedOrder(UUID orderId, ActorPrincipal a) {
        boolean exists = jdbc.sql("SELECT count(*)>0 FROM customer_order WHERE id=:o AND tenant_id=:t::uuid AND store_id=:s::uuid AND customer_id=:c::uuid")
                .param("o", orderId).param("t", a.tenantId()).param("s",a.storeId()).param("c", a.actorId()).query(Boolean.class).single();
        if (!exists) throw new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "订单不存在");
    }
    private Map<String, Object> merchantRefund(UUID id, ActorPrincipal a, boolean lock) {
        String sql = "SELECT r.id::text,r.order_id::text,r.amount_fen,r.reason,r.status,r.previous_payment_status,o.order_no,o.total_fen,o.payment_mode,o.delivery_mode,o.fulfillment_status FROM refund_record r JOIN customer_order o ON o.tenant_id=r.tenant_id AND o.id=r.order_id WHERE r.id=:id AND r.tenant_id=:t::uuid AND o.store_id=:s::uuid" + (lock ? " FOR UPDATE OF r,o" : "");
        return jdbc.sql(sql).param("id", id).param("t", a.tenantId()).param("s", a.storeId()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "REFUND_NOT_FOUND", "退款申请不存在"));
    }
    private ApiException stateConflict() { return new ApiException(HttpStatus.CONFLICT, "REFUND_STATE_CONFLICT", "退款申请状态已变化，请刷新后重试"); }
    private void audit(ActorPrincipal a, String action, UUID id, String detail) {
        jdbc.sql("INSERT INTO audit_log(tenant_id,actor_id,action,resource_type,resource_id,detail) VALUES (:t::uuid,:a::uuid,:action,'refund',:id,CAST(:detail AS jsonb))")
                .param("t", a.tenantId()).param("a", a.actorId()).param("action", action).param("id", id.toString()).param("detail", detail).update();
    }

    public record RefundRequest(@Positive Long amountFen, @NotBlank @Size(max = 300) String reason) {}
    public record CompleteRefund(boolean succeeded, @Size(max = 120) String channelReference, @NotBlank @Size(max = 500) String note) {}
}
