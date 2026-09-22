-- P0/P1 business tables which turn the initial AI skeleton into an operable service loop.
ALTER TABLE product ADD COLUMN description text NOT NULL DEFAULT '';
ALTER TABLE product ADD COLUMN published_at timestamptz;

CREATE TABLE product_batch (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    product_id uuid NOT NULL,
    batch_code varchar(80) NOT NULL,
    origin_claim varchar(200),
    produced_on date,
    expires_on date,
    status varchar(20) NOT NULL CHECK (status IN ('ACTIVE','RECALLED','EXPIRED')),
    revision bigint NOT NULL DEFAULT 1,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, id), UNIQUE (tenant_id, product_id, batch_code),
    FOREIGN KEY (tenant_id, product_id) REFERENCES product(tenant_id, id)
);

CREATE TABLE price_history (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    sku_id uuid NOT NULL,
    price_fen bigint NOT NULL CHECK (price_fen >= 0),
    currency char(3) NOT NULL DEFAULT 'CNY',
    valid_from timestamptz NOT NULL DEFAULT now(),
    valid_until timestamptz,
    changed_by uuid REFERENCES platform_user(id),
    FOREIGN KEY (tenant_id, sku_id) REFERENCES sku(tenant_id, id)
);

CREATE TABLE stock_reservation (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    sku_id uuid NOT NULL,
    owner_type varchar(30) NOT NULL CHECK (owner_type IN ('ORDER','MANUAL')),
    owner_id uuid NOT NULL,
    quantity integer NOT NULL CHECK (quantity > 0),
    status varchar(20) NOT NULL CHECK (status IN ('ACTIVE','CONSUMED','RELEASED','EXPIRED')),
    expires_at timestamptz NOT NULL,
    revision bigint NOT NULL DEFAULT 1,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, owner_type, owner_id, sku_id),
    FOREIGN KEY (tenant_id, store_id, sku_id) REFERENCES stock_balance(tenant_id, store_id, sku_id)
);

CREATE TABLE stock_ledger (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    sku_id uuid NOT NULL,
    change_on_hand integer NOT NULL,
    change_reserved integer NOT NULL,
    reason varchar(40) NOT NULL,
    reference_type varchar(30),
    reference_id uuid,
    actor_id uuid REFERENCES platform_user(id),
    balance_after integer NOT NULL CHECK (balance_after >= 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (tenant_id, store_id, sku_id) REFERENCES stock_balance(tenant_id, store_id, sku_id)
);

CREATE TABLE source_file (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    uploader_id uuid NOT NULL REFERENCES platform_user(id),
    original_name varchar(240) NOT NULL,
    media_type varchar(100) NOT NULL,
    byte_size bigint NOT NULL CHECK (byte_size BETWEEN 1 AND 20971520),
    sha256 char(64) NOT NULL,
    storage_key varchar(400) NOT NULL,
    scan_status varchar(20) NOT NULL CHECK (scan_status IN ('PENDING','SAFE','REJECTED')),
    purpose varchar(30) NOT NULL CHECK (purpose IN ('CATALOG_IMPORT','ASSISTANT_INPUT')),
    expires_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, sha256, purpose)
);

CREATE TABLE catalog_import_job (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    source_file_id uuid REFERENCES source_file(id),
    title varchar(200) NOT NULL,
    status varchar(30) NOT NULL CHECK (status IN ('RECEIVED','PARSING','EXTRACTED','REVIEW_REQUIRED','APPROVED','INDEXING','READY','PUBLISHED','FAILED')),
    extracted_fields jsonb NOT NULL DEFAULT '{}'::jsonb,
    warnings jsonb NOT NULL DEFAULT '[]'::jsonb,
    error_code varchar(80),
    document_id uuid,
    revision bigint NOT NULL DEFAULT 1,
    created_by uuid NOT NULL REFERENCES platform_user(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);
ALTER TABLE document_version ADD COLUMN source_file_id uuid REFERENCES source_file(id);
ALTER TABLE document_version ADD COLUMN source_text text NOT NULL DEFAULT '';
ALTER TABLE document_version ADD COLUMN revision bigint NOT NULL DEFAULT 1;

CREATE TABLE conversation_message (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    conversation_id uuid NOT NULL,
    seq bigint NOT NULL CHECK (seq > 0),
    role varchar(20) NOT NULL CHECK (role IN ('USER','ASSISTANT','TOOL')),
    content jsonb NOT NULL,
    run_id uuid REFERENCES ai_run(id),
    tool_call_id varchar(100),
    visibility varchar(20) NOT NULL CHECK (visibility IN ('USER','INTERNAL')),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (conversation_id, seq),
    FOREIGN KEY (tenant_id, conversation_id) REFERENCES conversation(tenant_id, id)
);

CREATE TABLE ai_tool_call (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    run_id uuid NOT NULL REFERENCES ai_run(id),
    provider_call_id varchar(100) NOT NULL,
    tool_name varchar(80) NOT NULL,
    arguments jsonb NOT NULL,
    result_ref jsonb,
    status varchar(20) NOT NULL CHECK (status IN ('STARTED','SUCCEEDED','FAILED','REJECTED')),
    duration_ms integer CHECK (duration_ms >= 0),
    error_code varchar(80),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (run_id, provider_call_id)
);

CREATE TABLE ai_evidence (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    run_id uuid NOT NULL REFERENCES ai_run(id),
    evidence_key varchar(32) NOT NULL,
    scope_id uuid NOT NULL,
    document_id uuid NOT NULL,
    version_id uuid NOT NULL,
    chunk_id uuid NOT NULL,
    scope_revision bigint NOT NULL,
    excerpt text NOT NULL,
    content_hash char(64) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (run_id, evidence_key),
    FOREIGN KEY (scope_id, chunk_id) REFERENCES knowledge_chunk(scope_id, id)
);

CREATE TABLE customer_preference (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    preference_key varchar(80) NOT NULL,
    preference_value jsonb NOT NULL,
    source_type varchar(30) NOT NULL CHECK (source_type IN ('USER_CONFIRMED','FEEDBACK','ORDER','INFERRED')),
    source_id uuid,
    confirmed boolean NOT NULL DEFAULT false,
    active boolean NOT NULL DEFAULT true,
    revision bigint NOT NULL DEFAULT 1,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, customer_id, preference_key)
);

CREATE TABLE order_quote (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    items jsonb NOT NULL,
    total_fen bigint NOT NULL CHECK (total_fen >= 0),
    currency char(3) NOT NULL DEFAULT 'CNY',
    price_revisions jsonb NOT NULL,
    expires_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);

CREATE TABLE customer_order (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    quote_id uuid NOT NULL REFERENCES order_quote(id),
    order_no varchar(32) NOT NULL UNIQUE,
    payment_status varchar(30) NOT NULL CHECK (payment_status IN ('PENDING','EXTERNAL_CONFIRMED','PAID','REFUNDING','REFUNDED','CLOSED')),
    fulfillment_status varchar(30) NOT NULL CHECK (fulfillment_status IN ('PENDING','READY','FULFILLED','CANCELLED')),
    total_fen bigint NOT NULL CHECK (total_fen >= 0),
    currency char(3) NOT NULL DEFAULT 'CNY',
    payment_mode varchar(30) NOT NULL CHECK (payment_mode IN ('WECHAT','EXTERNAL_CASHIER','DEMO')),
    external_trade_ref varchar(100),
    idempotency_key varchar(80) NOT NULL,
    request_hash char(64) NOT NULL,
    revision bigint NOT NULL DEFAULT 1,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, customer_id, idempotency_key),
    UNIQUE (tenant_id, id),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);

CREATE TABLE order_item (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    order_id uuid NOT NULL,
    sku_id uuid NOT NULL,
    product_id uuid NOT NULL,
    name_snapshot varchar(180) NOT NULL,
    unit_price_fen bigint NOT NULL CHECK (unit_price_fen >= 0),
    quantity integer NOT NULL CHECK (quantity > 0),
    total_fen bigint NOT NULL CHECK (total_fen >= 0),
    UNIQUE (tenant_id, order_id, sku_id),
    FOREIGN KEY (tenant_id, order_id) REFERENCES customer_order(tenant_id, id),
    FOREIGN KEY (tenant_id, sku_id) REFERENCES sku(tenant_id, id),
    FOREIGN KEY (tenant_id, product_id) REFERENCES product(tenant_id, id)
);

CREATE TABLE payment_record (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    order_id uuid NOT NULL,
    channel varchar(30) NOT NULL CHECK (channel IN ('WECHAT','EXTERNAL_CASHIER','DEMO')),
    channel_transaction_id varchar(120),
    amount_fen bigint NOT NULL CHECK (amount_fen >= 0),
    status varchar(30) NOT NULL CHECK (status IN ('PENDING','CONFIRMED','FAILED','CLOSED')),
    verified_by uuid REFERENCES platform_user(id),
    verified_at timestamptz,
    raw_reference jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, channel, channel_transaction_id),
    FOREIGN KEY (tenant_id, order_id) REFERENCES customer_order(tenant_id, id)
);

CREATE TABLE refund_record (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    order_id uuid NOT NULL,
    amount_fen bigint NOT NULL CHECK (amount_fen > 0),
    reason varchar(300) NOT NULL,
    status varchar(30) NOT NULL CHECK (status IN ('REQUESTED','PROCESSING','SUCCEEDED','FAILED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (tenant_id, order_id) REFERENCES customer_order(tenant_id, id)
);

CREATE TABLE owned_tea (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    product_id uuid NOT NULL,
    sku_id uuid NOT NULL,
    order_item_id uuid REFERENCES order_item(id),
    display_name varchar(180) NOT NULL,
    remaining_grams numeric(10,2) CHECK (remaining_grams >= 0),
    acquired_at timestamptz NOT NULL DEFAULT now(),
    status varchar(20) NOT NULL CHECK (status IN ('ACTIVE','FINISHED','ARCHIVED')),
    revision bigint NOT NULL DEFAULT 1,
    UNIQUE (tenant_id, id),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id),
    FOREIGN KEY (tenant_id, product_id) REFERENCES product(tenant_id, id),
    FOREIGN KEY (tenant_id, sku_id) REFERENCES sku(tenant_id, id)
);

CREATE TABLE brew_plan (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    owned_tea_id uuid NOT NULL,
    version integer NOT NULL CHECK (version > 0),
    vessel varchar(50) NOT NULL,
    water_ml integer NOT NULL CHECK (water_ml BETWEEN 20 AND 5000),
    tea_grams numeric(8,2) NOT NULL CHECK (tea_grams > 0),
    water_temp_c integer NOT NULL CHECK (water_temp_c BETWEEN 1 AND 100),
    steep_seconds integer NOT NULL CHECK (steep_seconds BETWEEN 1 AND 3600),
    steps jsonb NOT NULL,
    evidence jsonb NOT NULL DEFAULT '[]'::jsonb,
    status varchar(20) NOT NULL CHECK (status IN ('ACTIVE','SUPERSEDED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (owned_tea_id, version),
    FOREIGN KEY (tenant_id, owned_tea_id) REFERENCES owned_tea(tenant_id, id)
);

CREATE TABLE brew_session (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    owned_tea_id uuid NOT NULL,
    plan_id uuid NOT NULL REFERENCES brew_plan(id),
    started_at timestamptz NOT NULL,
    ended_at timestamptz,
    status varchar(20) NOT NULL CHECK (status IN ('RUNNING','COMPLETED','CANCELLED')),
    FOREIGN KEY (tenant_id, owned_tea_id) REFERENCES owned_tea(tenant_id, id)
);

CREATE TABLE feedback (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    owned_tea_id uuid NOT NULL,
    brew_session_id uuid REFERENCES brew_session(id),
    rating integer CHECK (rating BETWEEN 1 AND 5),
    taste_tags text[] NOT NULL DEFAULT '{}',
    comment varchar(1000) NOT NULL DEFAULT '',
    preference_consent boolean NOT NULL DEFAULT false,
    moderation_status varchar(20) NOT NULL CHECK (moderation_status IN ('PENDING','APPROVED','REJECTED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (tenant_id, owned_tea_id) REFERENCES owned_tea(tenant_id, id)
);

ALTER TABLE booking ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE booking ADD COLUMN cancelled_at timestamptz;
ALTER TABLE booking ADD COLUMN checked_in_at timestamptz;
ALTER TABLE booking ADD COLUMN checked_in_by uuid REFERENCES platform_user(id);
ALTER TABLE service_ticket ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE service_ticket ADD COLUMN assigned_to uuid REFERENCES platform_user(id);
ALTER TABLE service_ticket ADD COLUMN resolution_note varchar(2000);

CREATE TABLE consent_record (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    consent_type varchar(50) NOT NULL,
    granted boolean NOT NULL,
    source varchar(50) NOT NULL,
    policy_version varchar(40) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE business_event (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    actor_id uuid REFERENCES platform_user(id),
    event_type varchar(60) NOT NULL,
    resource_type varchar(40),
    resource_id uuid,
    attributes jsonb NOT NULL DEFAULT '{}'::jsonb,
    is_test boolean NOT NULL DEFAULT false,
    occurred_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);
CREATE INDEX ix_business_event_funnel ON business_event(tenant_id, store_id, event_type, occurred_at);

CREATE TABLE outbox_event (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid REFERENCES tenant(id),
    aggregate_type varchar(50) NOT NULL,
    aggregate_id uuid NOT NULL,
    event_type varchar(80) NOT NULL,
    payload jsonb NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','PUBLISHED','FAILED')),
    attempts integer NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz
);

CREATE TABLE store_scene_code (
    id varchar(32) PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    target_type varchar(30) NOT NULL CHECK (target_type IN ('STORE','PRODUCT','CAMPAIGN','BREW_CARD')),
    target_id uuid,
    expires_at timestamptz,
    active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);

CREATE TABLE share_card (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    creator_id uuid NOT NULL REFERENCES platform_user(id),
    card_type varchar(30) NOT NULL CHECK (card_type IN ('PRODUCT','BREW_EXPERIENCE','EVENT')),
    title varchar(120) NOT NULL,
    content jsonb NOT NULL,
    visibility varchar(20) NOT NULL CHECK (visibility IN ('PUBLIC','PRIVATE')),
    moderation_status varchar(20) NOT NULL CHECK (moderation_status IN ('PENDING','APPROVED','REJECTED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);

CREATE INDEX ix_preference_owner ON customer_preference(tenant_id, customer_id, active);
CREATE INDEX ix_order_customer ON customer_order(tenant_id, customer_id, created_at DESC);
CREATE INDEX ix_booking_customer ON booking(tenant_id, customer_id, created_at DESC);
CREATE INDEX ix_ticket_store_status ON service_ticket(tenant_id, store_id, status, created_at);
CREATE INDEX ix_owned_tea_customer ON owned_tea(tenant_id, customer_id, status);
CREATE INDEX ix_document_status ON document_version(scope_id, status, created_at DESC);
