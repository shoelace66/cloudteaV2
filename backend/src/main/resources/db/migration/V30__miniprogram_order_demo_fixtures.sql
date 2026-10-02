-- Stable order, shipment, review and after-sale rows for repeated mini-program demonstrations.
INSERT INTO order_quote(id,tenant_id,store_id,customer_id,items,total_fen,price_revisions,expires_at,address_snapshot,discount_fen)
VALUES
('88000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','20000000-0000-0000-0000-000000000001','30000000-0000-0000-0000-000000000003',
 '[{"skuId":"50000000-0000-0000-0000-000000000001","productId":"40000000-0000-0000-0000-000000000001","name":"云岭蜜香红茶 100g","unitPriceFen":15800,"quantity":1,"totalFen":15800,"priceRevision":1}]',
 15800,'[{"skuId":"50000000-0000-0000-0000-000000000001","revision":1}]',now()-interval '2 days',
 '{"recipient":"演示茶友","phone":"13800138000","province":"四川省","city":"成都市","district":"锦江区","detail":"云茶社演示路 18 号"}',0),
('88000000-0000-0000-0000-000000000002','10000000-0000-0000-0000-000000000001','20000000-0000-0000-0000-000000000001','30000000-0000-0000-0000-000000000003',
 '[{"skuId":"50000000-0000-0000-0000-000000000002","productId":"40000000-0000-0000-0000-000000000002","name":"清香高山乌龙 80g","unitPriceFen":19800,"quantity":1,"totalFen":19800,"priceRevision":1}]',
 19800,'[{"skuId":"50000000-0000-0000-0000-000000000002","revision":1}]',now()-interval '5 days',
 '{"recipient":"演示茶友","phone":"13800138000","province":"四川省","city":"成都市","district":"锦江区","detail":"云茶社演示路 18 号"}',0);

INSERT INTO customer_order(id,tenant_id,store_id,customer_id,quote_id,order_no,payment_status,fulfillment_status,total_fen,payment_mode,idempotency_key,request_hash,delivery_mode,address_snapshot,discount_fen,created_at,updated_at)
VALUES
('88100000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','20000000-0000-0000-0000-000000000001','30000000-0000-0000-0000-000000000003','88000000-0000-0000-0000-000000000001','CT-DEMO-SHIPPED','EXTERNAL_CONFIRMED','SHIPPED',15800,'DEMO','demo-shipped-v1',repeat('a',64),'EXPRESS',
 '{"recipient":"演示茶友","phone":"13800138000","province":"四川省","city":"成都市","district":"锦江区","detail":"云茶社演示路 18 号"}',0,now()-interval '2 days',now()-interval '1 day'),
('88100000-0000-0000-0000-000000000002','10000000-0000-0000-0000-000000000001','20000000-0000-0000-0000-000000000001','30000000-0000-0000-0000-000000000003','88000000-0000-0000-0000-000000000002','CT-DEMO-REFUNDED','REFUNDED','FULFILLED',19800,'DEMO','demo-refunded-v1',repeat('b',64),'EXPRESS',
 '{"recipient":"演示茶友","phone":"13800138000","province":"四川省","city":"成都市","district":"锦江区","detail":"云茶社演示路 18 号"}',0,now()-interval '5 days',now()-interval '3 days');

INSERT INTO order_item(id,tenant_id,order_id,sku_id,product_id,name_snapshot,unit_price_fen,quantity,total_fen,coupon_allocation_fen)
VALUES
('88200000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','88100000-0000-0000-0000-000000000001','50000000-0000-0000-0000-000000000001','40000000-0000-0000-0000-000000000001','云岭蜜香红茶 100g',15800,1,15800,0),
('88200000-0000-0000-0000-000000000002','10000000-0000-0000-0000-000000000001','88100000-0000-0000-0000-000000000002','50000000-0000-0000-0000-000000000002','40000000-0000-0000-0000-000000000002','清香高山乌龙 80g',19800,1,19800,0);

INSERT INTO payment_record(id,tenant_id,order_id,channel,channel_transaction_id,amount_fen,status,verified_by,verified_at,raw_reference,created_at)
VALUES
('88300000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','88100000-0000-0000-0000-000000000001','DEMO','DEMO-SHIPPED-V1',15800,'CONFIRMED','30000000-0000-0000-0000-000000000003',now()-interval '2 days','{"simulation":true,"outcome":"SUCCESS"}',now()-interval '2 days'),
('88300000-0000-0000-0000-000000000002','10000000-0000-0000-0000-000000000001','88100000-0000-0000-0000-000000000002','DEMO','DEMO-REFUNDED-V1',19800,'CONFIRMED','30000000-0000-0000-0000-000000000003',now()-interval '5 days','{"simulation":true,"outcome":"SUCCESS"}',now()-interval '5 days');

INSERT INTO order_shipment(order_id,tenant_id,store_id,carrier,tracking_no,shipped_at,received_at,return_received_at,restocked,tracking_events)
VALUES
('88100000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','20000000-0000-0000-0000-000000000001','云茶演示快递','DEMO-SHIPPED-001',now()-interval '1 day',NULL,NULL,NULL,
 '[{"detail":"商家已发货（演示轨迹）","time":"2026-09-29T09:00:00Z"},{"detail":"成都演示仓已揽收","time":"2026-09-29T11:00:00Z"},{"detail":"正在派送","time":"2026-09-30T09:00:00Z"}]'),
('88100000-0000-0000-0000-000000000002','10000000-0000-0000-0000-000000000001','20000000-0000-0000-0000-000000000001','云茶演示快递','DEMO-REFUNDED-001',now()-interval '4 days',now()-interval '3 days',now()-interval '2 days',true,
 '[{"detail":"商家已发货（演示轨迹）","time":"2026-09-26T09:00:00Z"},{"detail":"顾客已确认收货（演示轨迹）","time":"2026-09-27T15:00:00Z"},{"detail":"商家已收到退货并回库","time":"2026-09-28T10:00:00Z"}]');

INSERT INTO order_review(id,tenant_id,order_id,customer_id,rating,content,created_at)
VALUES('88400000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','88100000-0000-0000-0000-000000000002','30000000-0000-0000-0000-000000000003',5,'兰花香清楚，入口柔和，包装完整。这是可复用的演示茶评。',now()-interval '3 days');

INSERT INTO refund_record(id,tenant_id,order_id,amount_fen,reason,status,requested_by,processed_by,previous_payment_status,channel_reference,processing_note,created_at,updated_at)
VALUES('88500000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','88100000-0000-0000-0000-000000000002',19800,'演示退货退款','SUCCEEDED','30000000-0000-0000-0000-000000000003','30000000-0000-0000-0000-000000000001','EXTERNAL_CONFIRMED','DEMO-REFUND-001','演示退款已完成',now()-interval '3 days',now()-interval '2 days');

INSERT INTO owned_tea(id,tenant_id,store_id,customer_id,product_id,sku_id,order_item_id,display_name,remaining_grams,status,acquired_at)
VALUES('88600000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','20000000-0000-0000-0000-000000000001','30000000-0000-0000-0000-000000000003','40000000-0000-0000-0000-000000000002','50000000-0000-0000-0000-000000000002','88200000-0000-0000-0000-000000000002','清香高山乌龙 80g',72,'ACTIVE',now()-interval '3 days');
