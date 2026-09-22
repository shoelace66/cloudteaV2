package com.cloudtea.commerce;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OrderExpiryWorker {
    private final JdbcClient jdbc;
    public OrderExpiryWorker(JdbcClient jdbc){this.jdbc=jdbc;}
    @Scheduled(fixedDelayString="${cloudtea.orders.expiry-poll-ms:30000}")
    @Transactional
    public void expire(){
        // Online payment orders require provider reconciliation before closing.
        var orders=jdbc.sql("SELECT id,tenant_id,store_id FROM customer_order WHERE payment_status='PENDING' AND payment_mode IN ('DEMO','EXTERNAL_CASHIER') AND created_at<now()-interval '30 minutes' ORDER BY id LIMIT 100 FOR UPDATE SKIP LOCKED").query().listOfRows();
        for(var order:orders){
            var reservations=jdbc.sql("SELECT id,sku_id,quantity FROM stock_reservation WHERE owner_id=:id AND tenant_id=:t AND status='ACTIVE' ORDER BY sku_id FOR UPDATE")
                    .param("id",order.get("id")).param("t",order.get("tenant_id")).query().listOfRows();
            for(var r:reservations){
                jdbc.sql("UPDATE stock_balance SET reserved=reserved-:q,revision=revision+1,updated_at=now() WHERE tenant_id=:t AND store_id=:s AND sku_id=:sku")
                        .param("q",r.get("quantity")).param("t",order.get("tenant_id")).param("s",order.get("store_id")).param("sku",r.get("sku_id")).update();
                jdbc.sql("UPDATE stock_reservation SET status='EXPIRED',updated_at=now() WHERE id=:id").param("id",r.get("id")).update();
            }
            jdbc.sql("UPDATE customer_order SET payment_status='CLOSED',fulfillment_status='CANCELLED',updated_at=now(),revision=revision+1 WHERE id=:id").param("id",order.get("id")).update();
        }
    }
}
