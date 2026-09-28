package com.cloudtea.commerce;

import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Stock mutation and its ledger entry must commit with the owning business command. */
@Service
public class InventoryService {
    private final JdbcClient jdbc;
    public InventoryService(JdbcClient jdbc) { this.jdbc = jdbc; }

    @Transactional(propagation = Propagation.MANDATORY)
    public void change(String tenant, String store, String sku, int onHand, int reserved,
                       String reason, UUID order, String actor) {
        var balances = jdbc.sql("""
                UPDATE stock_balance SET on_hand=on_hand+:hand,reserved=reserved+:reserved,
                    revision=revision+1,updated_at=now()
                WHERE tenant_id=:t::uuid AND store_id=:s::uuid AND sku_id=:sku::uuid
                  AND on_hand+:hand>=0 AND reserved+:reserved>=0
                  AND on_hand+:hand>=reserved+:reserved
                RETURNING on_hand
                """).param("hand", onHand).param("reserved", reserved).param("t", tenant)
                .param("s", store).param("sku", sku).query(Integer.class).list();
        if (balances.size() != 1)
            throw new ApiException(HttpStatus.CONFLICT, "OUT_OF_STOCK", "库存状态已变化，请刷新后重试");
        jdbc.sql("""
                INSERT INTO stock_ledger(tenant_id,store_id,sku_id,change_on_hand,change_reserved,
                    reason,reference_type,reference_id,actor_id,balance_after)
                VALUES (:t::uuid,:s::uuid,:sku::uuid,:hand,:reserved,:reason,'ORDER',:order,:actor::uuid,:balance)
                """).param("t", tenant).param("s", store).param("sku", sku).param("hand", onHand)
                .param("reserved", reserved).param("reason", reason).param("order", order)
                .param("actor", actor).param("balance", balances.getFirst()).update();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void release(String tenant, UUID order, String actor, boolean expired) {
        var rows = jdbc.sql("""
                SELECT id,store_id::text,sku_id::text,quantity FROM stock_reservation
                WHERE tenant_id=:t::uuid AND owner_type='ORDER' AND owner_id=:o AND status='ACTIVE'
                ORDER BY sku_id FOR UPDATE
                """).param("t", tenant).param("o", order).query().listOfRows();
        for (var row : rows) {
            change(tenant, (String) row.get("store_id"), (String) row.get("sku_id"), 0,
                    -((Number) row.get("quantity")).intValue(), expired ? "ORDER_EXPIRED" : "ORDER_RELEASED", order, actor);
            jdbc.sql("UPDATE stock_reservation SET status=:status,revision=revision+1,updated_at=now() WHERE id=:id")
                    .param("status", expired ? "EXPIRED" : "RELEASED").param("id", row.get("id")).update();
        }
    }
}
