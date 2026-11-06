-- Simulated payments contribute membership growth immediately, never spendable points.
-- Recover historical purchases from confirmed payment evidence, net of successful refunds.
INSERT INTO points_order_projection(tenant_id,order_id,customer_id,net_paid_fen)
SELECT o.tenant_id,o.id,o.customer_id,
       greatest(0,o.total_fen-coalesce((SELECT sum(r.amount_fen) FROM refund_record r
          WHERE r.tenant_id=o.tenant_id AND r.order_id=o.id AND r.status='SUCCEEDED'),0))
FROM customer_order o WHERE o.payment_mode='DEMO'
    AND EXISTS(SELECT 1 FROM payment_record p WHERE p.tenant_id=o.tenant_id AND p.order_id=o.id
        AND p.channel='DEMO' AND p.status='CONFIRMED' AND p.amount_fen=o.total_fen)
ON CONFLICT(tenant_id,order_id) DO UPDATE
    SET net_paid_fen=excluded.net_paid_fen,revision=points_order_projection.revision+1,updated_at=now();

INSERT INTO membership(id,tenant_id,customer_id,status)
SELECT gen_random_uuid(),tenant_id,customer_id,'ACTIVE' FROM points_order_projection WHERE net_paid_fen>0
GROUP BY tenant_id,customer_id ON CONFLICT(tenant_id,customer_id) DO NOTHING;
UPDATE membership m SET growth_fen=coalesce((SELECT sum(p.net_paid_fen) FROM points_order_projection p
    WHERE p.tenant_id=m.tenant_id AND p.customer_id=m.customer_id),0),revision=revision+1;
UPDATE membership SET level=CASE WHEN growth_fen>=200000 THEN 'TEA_MASTER' WHEN growth_fen>=50000 THEN 'TEA_REGULAR' ELSE 'TEA_FRIEND' END;
