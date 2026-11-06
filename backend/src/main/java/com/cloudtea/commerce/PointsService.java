package com.cloudtea.commerce;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

/** Reconciles the order's cumulative net award, including refunds before fulfillment. */
@Service
public class PointsService {
    private final JdbcClient jdbc;
    public PointsService(JdbcClient jdbc) { this.jdbc=jdbc; }

    @Transactional(propagation=Propagation.MANDATORY)
    public void reconcile(String tenant, UUID orderId, String adjustmentKey, UUID event) {
        var order=jdbc.sql("SELECT customer_id::text,total_fen,payment_mode,fulfillment_status FROM customer_order WHERE tenant_id=:t::uuid AND id=:o FOR UPDATE")
                .param("t",tenant).param("o",orderId).query().singleRow();
        boolean demo="DEMO".equals(order.get("payment_mode"));
        String customer=(String)order.get("customer_id");
        jdbc.sql("INSERT INTO points_order_projection(tenant_id,order_id,customer_id) VALUES (:t::uuid,:o,:c::uuid) ON CONFLICT DO NOTHING")
                .param("t",tenant).param("o",orderId).param("c",customer).update();
        var projection=jdbc.sql("SELECT net_points,net_paid_fen FROM points_order_projection WHERE tenant_id=:t::uuid AND order_id=:o FOR UPDATE")
                .param("t",tenant).param("o",orderId).query().singleRow();
        long previous=((Number)projection.get("net_points")).longValue();
        long refunds=jdbc.sql("SELECT coalesce(sum(amount_fen),0) FROM refund_record WHERE tenant_id=:t::uuid AND order_id=:o AND status='SUCCEEDED'")
                .param("t",tenant).param("o",orderId).query(Long.class).single();
        boolean verified=jdbc.sql("SELECT EXISTS(SELECT 1 FROM payment_record WHERE tenant_id=:t::uuid AND order_id=:o AND status='CONFIRMED' AND channel=:mode AND amount_fen=:amount)")
                .param("t",tenant).param("o",orderId).param("mode",order.get("payment_mode")).param("amount",order.get("total_fen")).query(Boolean.class).single();
        // Demo purchases grow membership as soon as payment succeeds, without minting spendable points.
        long netPaid=verified&&(demo||"FULFILLED".equals(order.get("fulfillment_status")))
                ? Math.max(0,((Number)order.get("total_fen")).longValue()-refunds) : 0;
        long target=demo?0:netPaid/100;
        long delta=target-previous;
        if(delta==0&&netPaid==((Number)projection.get("net_paid_fen")).longValue())return;
        jdbc.sql("INSERT INTO membership(id,tenant_id,customer_id,level,status) VALUES (:id,:t::uuid,:c::uuid,'TEA_FRIEND','ACTIVE') ON CONFLICT(tenant_id,customer_id) DO NOTHING")
                .param("id",UUID.randomUUID()).param("t",tenant).param("c",customer).update();
        var account=jdbc.sql("SELECT points_balance,points_adjustment_debt FROM membership WHERE tenant_id=:t::uuid AND customer_id=:c::uuid FOR UPDATE")
                .param("t",tenant).param("c",customer).query().singleRow();
        long balance=((Number)account.get("points_balance")).longValue();
        long debt=((Number)account.get("points_adjustment_debt")).longValue();
        long balanceDelta, debtDelta;
        if(delta>0){long offset=Math.min(debt,delta);balanceDelta=delta-offset;debtDelta=-offset;}
        else {long deduct=Math.min(balance,-delta);balanceDelta=-deduct;debtDelta=-delta-deduct;}
        // Every operation locks the customer's wallet before updating its projection and growth.
        // Two different orders cannot overwrite one another's membership progress.
        jdbc.sql("UPDATE points_order_projection SET net_points=:target,net_paid_fen=:paid,revision=revision+1,updated_at=now() WHERE tenant_id=:t::uuid AND order_id=:o")
                .param("target",target).param("paid",netPaid).param("t",tenant).param("o",orderId).update();
        long growth=jdbc.sql("SELECT coalesce(sum(net_paid_fen),0) FROM points_order_projection WHERE tenant_id=:t::uuid AND customer_id=:c::uuid")
                .param("t",tenant).param("c",customer).query(Long.class).single();
        jdbc.sql("UPDATE membership SET points_balance=:balance,points_adjustment_debt=:debt,growth_fen=:growth,level=:level,revision=revision+1 WHERE tenant_id=:t::uuid AND customer_id=:c::uuid")
                .param("balance",Math.addExact(balance,balanceDelta)).param("debt",Math.addExact(debt,debtDelta)).param("growth",growth).param("level",MembershipService.level(growth)).param("t",tenant).param("c",customer).update();
        if(delta!=0)jdbc.sql("INSERT INTO points_ledger(tenant_id,customer_id,points,reason,business_event_id,balance_after,order_id,adjustment_key,debt_change) VALUES (:t::uuid,:c::uuid,:delta,:reason,:event,:balance,:o,:key,:debt)")
                .param("t",tenant).param("c",customer).param("delta",balanceDelta).param("reason",delta>0?"ORDER_FULFILLED":"REFUND_REVERSAL")
                .param("event",event).param("balance",balance+balanceDelta).param("o",orderId).param("key",adjustmentKey).param("debt",debtDelta).update();
    }
}
