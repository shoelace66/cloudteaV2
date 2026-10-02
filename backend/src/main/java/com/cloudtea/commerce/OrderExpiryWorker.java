package com.cloudtea.commerce;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OrderExpiryWorker {
    private final JdbcClient jdbc;
    private final InventoryService inventory;
    public OrderExpiryWorker(JdbcClient jdbc,InventoryService inventory){this.jdbc=jdbc;this.inventory=inventory;}
    @Scheduled(fixedDelayString="${cloudtea.orders.expiry-poll-ms:30000}")
    @Transactional
    public void expire(){
        // Online payment orders require provider reconciliation before closing.
        var orders=jdbc.sql("SELECT id,tenant_id,store_id FROM customer_order WHERE payment_status='PENDING' AND payment_mode IN ('DEMO','EXTERNAL_CASHIER') AND created_at<now()-interval '30 minutes' ORDER BY id LIMIT 100 FOR UPDATE SKIP LOCKED").query().listOfRows();
        for(var order:orders){
            inventory.release(order.get("tenant_id").toString(),(java.util.UUID)order.get("id"),null,true);
            jdbc.sql("UPDATE customer_order SET payment_status='CLOSED',fulfillment_status='CANCELLED',updated_at=now(),revision=revision+1 WHERE id=:id").param("id",order.get("id")).update();
            jdbc.sql("UPDATE customer_coupon SET status='AVAILABLE',order_id=NULL WHERE order_id=:id AND status='LOCKED'").param("id",order.get("id")).update();
        }
    }
}
