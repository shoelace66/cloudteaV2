CREATE TABLE marketing_event (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    event_id uuid NOT NULL,
    release_id uuid NOT NULL,
    placement_id uuid NOT NULL,
    creative_id uuid NOT NULL,
    type varchar(20) NOT NULL CHECK (type IN ('IMPRESSION','CLICK')),
    session_id uuid NOT NULL,
    received_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id,store_id,event_id),
    FOREIGN KEY (tenant_id,store_id,release_id) REFERENCES campaign_release(tenant_id,store_id,id),
    FOREIGN KEY (tenant_id,store_id,placement_id) REFERENCES campaign_placement(tenant_id,store_id,id),
    FOREIGN KEY (tenant_id,store_id,creative_id) REFERENCES campaign_creative(tenant_id,store_id,id)
);
CREATE INDEX ix_marketing_event_metrics ON marketing_event(tenant_id,store_id,release_id,received_at);

CREATE TABLE marketing_touch (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    campaign_id uuid NOT NULL,
    release_id uuid NOT NULL,
    sku_id uuid NOT NULL,
    action varchar(30) NOT NULL CHECK (action IN ('VIEW_PRODUCT','BOOK_TASTING')),
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL DEFAULT now()+interval '24 hours',
    UNIQUE (tenant_id,store_id,id),
    FOREIGN KEY (tenant_id,store_id,campaign_id,release_id) REFERENCES campaign_release(tenant_id,store_id,campaign_id,id),
    FOREIGN KEY (tenant_id,sku_id) REFERENCES sku(tenant_id,id)
);
ALTER TABLE order_quote ADD COLUMN marketing_touch_id uuid;
ALTER TABLE order_quote ADD FOREIGN KEY (tenant_id,store_id,marketing_touch_id) REFERENCES marketing_touch(tenant_id,store_id,id);

CREATE TABLE marketing_conversion (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    touch_id uuid NOT NULL,
    business_type varchar(20) NOT NULL CHECK (business_type IN ('ORDER','BOOKING')),
    business_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id,business_type,business_id),
    FOREIGN KEY (tenant_id,store_id,touch_id) REFERENCES marketing_touch(tenant_id,store_id,id)
);
CREATE INDEX ix_marketing_conversion_metrics ON marketing_conversion(tenant_id,store_id,created_at);
