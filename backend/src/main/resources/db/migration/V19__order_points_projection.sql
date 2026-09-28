-- Preserve prior awarded points when upgrading V18. Refund corrections are cumulative.
CREATE TABLE points_order_projection (
    tenant_id uuid NOT NULL,
    order_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    net_points bigint NOT NULL DEFAULT 0 CHECK (net_points >= 0),
    revision bigint NOT NULL DEFAULT 1,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id,order_id),
    FOREIGN KEY (tenant_id,order_id) REFERENCES customer_order(tenant_id,id)
);
INSERT INTO points_order_projection(tenant_id,order_id,customer_id,net_points)
SELECT o.tenant_id,o.id,o.customer_id,coalesce(sum(l.points),0)
FROM customer_order o JOIN business_event e ON e.tenant_id=o.tenant_id AND e.resource_id=o.id AND e.event_type='ORDER_FULFILLED'
JOIN points_ledger l ON l.tenant_id=e.tenant_id AND l.business_event_id=e.id AND l.reason='ORDER_FULFILLED'
GROUP BY o.tenant_id,o.id,o.customer_id;

ALTER TABLE membership ADD COLUMN points_adjustment_debt bigint NOT NULL DEFAULT 0 CHECK (points_adjustment_debt >= 0);
ALTER TABLE points_ledger ADD COLUMN order_id uuid;
ALTER TABLE points_ledger ADD COLUMN adjustment_key varchar(100);
ALTER TABLE points_ledger ADD COLUMN debt_change bigint NOT NULL DEFAULT 0;
CREATE UNIQUE INDEX uq_points_adjustment ON points_ledger(tenant_id,order_id,adjustment_key)
WHERE adjustment_key IS NOT NULL;
