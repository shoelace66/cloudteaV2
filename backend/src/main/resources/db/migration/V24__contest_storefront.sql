-- Contest storefront: all money movement remains explicitly simulated.
ALTER TABLE product ADD COLUMN product_type varchar(12) NOT NULL DEFAULT 'TEA'
    CHECK (product_type IN ('TEA','TEAWARE','GIFT'));
ALTER TABLE platform_user ADD COLUMN avatar_url varchar(500);
CREATE TABLE customer_credential (
    user_id uuid PRIMARY KEY REFERENCES platform_user(id),username varchar(64) NOT NULL UNIQUE,
    password_hash varchar(100) NOT NULL,failed_attempts integer NOT NULL DEFAULT 0,
    locked_until timestamptz,updated_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE order_quote ADD COLUMN address_snapshot jsonb;
ALTER TABLE order_quote ADD COLUMN coupon_id uuid;
ALTER TABLE order_quote ADD COLUMN discount_fen bigint NOT NULL DEFAULT 0;
ALTER TABLE customer_order ADD COLUMN address_snapshot jsonb;
ALTER TABLE customer_order ADD COLUMN coupon_id uuid;
ALTER TABLE customer_order ADD COLUMN discount_fen bigint NOT NULL DEFAULT 0;
ALTER TABLE customer_order ADD COLUMN delivery_mode varchar(12) NOT NULL DEFAULT 'PICKUP'
    CHECK (delivery_mode IN ('PICKUP','EXPRESS'));
ALTER TABLE customer_order DROP CONSTRAINT customer_order_fulfillment_status_check;
ALTER TABLE customer_order ADD CONSTRAINT customer_order_fulfillment_status_check
    CHECK (fulfillment_status IN ('PENDING','READY','SHIPPED','FULFILLED','CANCELLED'));

CREATE TABLE customer_address (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(), tenant_id uuid NOT NULL REFERENCES tenant(id),
    customer_id uuid NOT NULL REFERENCES platform_user(id), recipient varchar(80) NOT NULL,
    phone varchar(30) NOT NULL, province varchar(80) NOT NULL, city varchar(80) NOT NULL,
    district varchar(80) NOT NULL DEFAULT '', detail varchar(300) NOT NULL,
    is_default boolean NOT NULL DEFAULT false, created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id,id)
);
CREATE UNIQUE INDEX customer_address_default ON customer_address(tenant_id,customer_id) WHERE is_default;
CREATE TABLE customer_favorite (
    tenant_id uuid NOT NULL REFERENCES tenant(id),customer_id uuid NOT NULL REFERENCES platform_user(id),
    product_id uuid NOT NULL,created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(tenant_id,customer_id,product_id),FOREIGN KEY(tenant_id,product_id) REFERENCES product(tenant_id,id)
);
CREATE TABLE customer_browse (
    tenant_id uuid NOT NULL REFERENCES tenant(id),customer_id uuid NOT NULL REFERENCES platform_user(id),
    product_id uuid NOT NULL,viewed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(tenant_id,customer_id,product_id),FOREIGN KEY(tenant_id,product_id) REFERENCES product(tenant_id,id)
);
CREATE TABLE cart_item (
    tenant_id uuid NOT NULL,store_id uuid NOT NULL,customer_id uuid NOT NULL REFERENCES platform_user(id),
    sku_id uuid NOT NULL,quantity integer NOT NULL CHECK(quantity BETWEEN 1 AND 99),
    updated_at timestamptz NOT NULL DEFAULT now(),PRIMARY KEY(tenant_id,store_id,customer_id,sku_id),
    FOREIGN KEY(tenant_id,store_id) REFERENCES store(tenant_id,id),
    FOREIGN KEY(tenant_id,sku_id) REFERENCES sku(tenant_id,id)
);
CREATE TABLE coupon_campaign (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,store_id uuid NOT NULL,
    name varchar(100) NOT NULL,threshold_fen bigint NOT NULL CHECK(threshold_fen >= 0),
    discount_fen bigint NOT NULL CHECK(discount_fen > 0),points_cost bigint NOT NULL DEFAULT 0 CHECK(points_cost >= 0),
    total_limit integer NOT NULL CHECK(total_limit > 0),issued integer NOT NULL DEFAULT 0 CHECK(issued >= 0),
    starts_at timestamptz NOT NULL,ends_at timestamptz NOT NULL,status varchar(12) NOT NULL DEFAULT 'ACTIVE'
    CHECK(status IN ('ACTIVE','ENDED')),created_at timestamptz NOT NULL DEFAULT now(),
    CHECK(ends_at > starts_at),CHECK(issued <= total_limit),
    FOREIGN KEY(tenant_id,store_id) REFERENCES store(tenant_id,id)
);
CREATE TABLE customer_coupon (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,store_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),campaign_id uuid NOT NULL REFERENCES coupon_campaign(id),
    status varchar(12) NOT NULL DEFAULT 'AVAILABLE' CHECK(status IN ('AVAILABLE','LOCKED','USED')),
    order_id uuid,issued_at timestamptz NOT NULL DEFAULT now(),used_at timestamptz,
    FOREIGN KEY(tenant_id,store_id) REFERENCES store(tenant_id,id),
    FOREIGN KEY(tenant_id,order_id) REFERENCES customer_order(tenant_id,id)
);
CREATE UNIQUE INDEX one_coupon_per_campaign_customer ON customer_coupon(campaign_id,customer_id);
CREATE TABLE product_discount (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,store_id uuid NOT NULL,
    product_id uuid NOT NULL,percent_off integer NOT NULL CHECK(percent_off BETWEEN 1 AND 99),
    starts_at timestamptz NOT NULL,ends_at timestamptz NOT NULL,status varchar(12) NOT NULL DEFAULT 'ACTIVE'
    CHECK(status IN ('ACTIVE','ENDED')),CHECK(ends_at > starts_at),
    FOREIGN KEY(tenant_id,store_id) REFERENCES store(tenant_id,id),
    FOREIGN KEY(tenant_id,product_id) REFERENCES product(tenant_id,id)
);
CREATE TABLE order_shipment (
    order_id uuid PRIMARY KEY REFERENCES customer_order(id),tenant_id uuid NOT NULL,store_id uuid NOT NULL,
    carrier varchar(80) NOT NULL,tracking_no varchar(100) NOT NULL,shipped_at timestamptz NOT NULL DEFAULT now(),
    received_at timestamptz,return_received_at timestamptz,restocked boolean,
    FOREIGN KEY(tenant_id,store_id) REFERENCES store(tenant_id,id)
);
CREATE TABLE order_review (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,order_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),rating integer NOT NULL CHECK(rating BETWEEN 1 AND 5),
    content varchar(1000) NOT NULL,created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(order_id,customer_id),FOREIGN KEY(tenant_id,order_id) REFERENCES customer_order(tenant_id,id)
);
CREATE TABLE customer_complaint (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,customer_id uuid NOT NULL REFERENCES platform_user(id),
    kind varchar(12) NOT NULL CHECK(kind IN ('COMPLAINT','SUGGESTION')),
    content varchar(2000) NOT NULL,status varchar(12) NOT NULL DEFAULT 'OPEN'
    CHECK(status IN ('OPEN','HANDLING','CLOSED')),reply varchar(2000),
    created_at timestamptz NOT NULL DEFAULT now(),updated_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY(tenant_id,store_id) REFERENCES store(tenant_id,id)
);
CREATE TABLE external_service_config (
    service_key varchar(30) PRIMARY KEY CHECK(service_key IN ('TEXT_AI','VISION_AI','ASR')),
    enabled boolean NOT NULL DEFAULT false,base_url varchar(500) NOT NULL DEFAULT '',
    model varchar(120) NOT NULL DEFAULT '',credential_env varchar(120) NOT NULL DEFAULT '',
    updated_at timestamptz NOT NULL DEFAULT now()
);
