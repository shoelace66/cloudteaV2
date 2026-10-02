-- Spendable points and verified net spending are different measures.
ALTER TABLE membership ADD COLUMN growth_fen bigint NOT NULL DEFAULT 0 CHECK (growth_fen>=0);
ALTER TABLE points_order_projection ADD COLUMN net_paid_fen bigint NOT NULL DEFAULT 0 CHECK (net_paid_fen>=0);
CREATE UNIQUE INDEX uq_points_daily_check_in ON points_ledger(tenant_id,customer_id,adjustment_key)
    WHERE reason='DAILY_CHECK_IN';

-- Withdraw only the still-outstanding order awards from simulated payments.
-- Keep the explicitly labelled DEMO_SEED fixture. Previously spent awards become
-- adjustment debt, just like refunds; do not confiscate an exchanged coupon too.
DO $$
DECLARE award record; account record; deduct bigint;
BEGIN
    FOR award IN SELECT p.* FROM points_order_projection p
        JOIN customer_order o ON o.tenant_id=p.tenant_id AND o.id=p.order_id
        WHERE o.payment_mode='DEMO' AND p.net_points>0 ORDER BY p.tenant_id,p.customer_id,p.order_id
    LOOP
        SELECT points_balance,points_adjustment_debt INTO STRICT account FROM membership
            WHERE tenant_id=award.tenant_id AND customer_id=award.customer_id FOR UPDATE;
        deduct:=least(account.points_balance,award.net_points);
        UPDATE membership SET points_balance=points_balance-deduct,
            points_adjustment_debt=points_adjustment_debt+award.net_points-deduct,revision=revision+1
            WHERE tenant_id=award.tenant_id AND customer_id=award.customer_id;
        INSERT INTO points_ledger(tenant_id,customer_id,points,reason,balance_after,order_id,adjustment_key,debt_change)
            VALUES(award.tenant_id,award.customer_id,-deduct,'DEMO_POINTS_CORRECTION',account.points_balance-deduct,
                   award.order_id,'VERIFIED_NET_PAID_V2',award.net_points-deduct);
        UPDATE points_order_projection SET net_points=0,revision=revision+1,updated_at=now()
            WHERE tenant_id=award.tenant_id AND order_id=award.order_id;
    END LOOP;
END $$;

-- Recover growth from confirmed payment evidence without minting new points.
INSERT INTO points_order_projection(tenant_id,order_id,customer_id,net_paid_fen)
SELECT o.tenant_id,o.id,o.customer_id,
       greatest(0,o.total_fen-coalesce((SELECT sum(r.amount_fen) FROM refund_record r
          WHERE r.tenant_id=o.tenant_id AND r.order_id=o.id AND r.status='SUCCEEDED'),0))
FROM customer_order o WHERE o.payment_mode<>'DEMO' AND o.fulfillment_status='FULFILLED'
    AND EXISTS(SELECT 1 FROM payment_record p WHERE p.tenant_id=o.tenant_id AND p.order_id=o.id
        AND p.channel=o.payment_mode AND p.status='CONFIRMED' AND p.amount_fen=o.total_fen)
ON CONFLICT(tenant_id,order_id) DO UPDATE SET net_paid_fen=excluded.net_paid_fen;
INSERT INTO membership(id,tenant_id,customer_id,status)
SELECT gen_random_uuid(),tenant_id,customer_id,'ACTIVE' FROM points_order_projection WHERE net_paid_fen>0
GROUP BY tenant_id,customer_id ON CONFLICT(tenant_id,customer_id) DO NOTHING;
UPDATE membership m SET growth_fen=coalesce((SELECT sum(p.net_paid_fen) FROM points_order_projection p
    WHERE p.tenant_id=m.tenant_id AND p.customer_id=m.customer_id),0);
UPDATE membership SET level=CASE WHEN growth_fen>=200000 THEN 'TEA_MASTER' WHEN growth_fen>=50000 THEN 'TEA_REGULAR' ELSE 'TEA_FRIEND' END;
