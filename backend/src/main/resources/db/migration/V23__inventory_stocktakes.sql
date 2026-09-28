CREATE TABLE inventory_stocktake (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    created_by uuid NOT NULL REFERENCES platform_user(id),
    status varchar(20) NOT NULL DEFAULT 'DRAFT' CHECK(status IN ('DRAFT','CONFIRMED')),
    revision bigint NOT NULL DEFAULT 1,
    created_at timestamptz NOT NULL DEFAULT now(),
    confirmed_at timestamptz,
    FOREIGN KEY(tenant_id,store_id) REFERENCES store(tenant_id,id)
);
CREATE TABLE inventory_stocktake_line (
    stocktake_id uuid NOT NULL REFERENCES inventory_stocktake(id),
    sku_id uuid NOT NULL REFERENCES sku(id),
    snapshot_on_hand integer NOT NULL,
    snapshot_reserved integer NOT NULL,
    stock_revision bigint NOT NULL,
    counted_on_hand integer,
    PRIMARY KEY(stocktake_id,sku_id)
);
