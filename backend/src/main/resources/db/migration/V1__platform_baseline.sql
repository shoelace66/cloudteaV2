CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE tenant (
    id uuid PRIMARY KEY,
    name varchar(120) NOT NULL,
    status varchar(20) NOT NULL CHECK (status IN ('ACTIVE','DISABLED')),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE store (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    name varchar(120) NOT NULL,
    address varchar(300) NOT NULL,
    latitude numeric(10,7),
    longitude numeric(10,7),
    status varchar(20) NOT NULL CHECK (status IN ('ACTIVE','DISABLED')),
    UNIQUE (tenant_id, id)
);
CREATE TABLE platform_user (
    id uuid PRIMARY KEY,
    wechat_openid varchar(128) UNIQUE,
    display_name varchar(80) NOT NULL,
    status varchar(20) NOT NULL CHECK (status IN ('ACTIVE','DISABLED')),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE staff_membership (
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    user_id uuid NOT NULL REFERENCES platform_user(id),
    role varchar(20) NOT NULL CHECK (role IN ('OWNER','STAFF')),
    status varchar(20) NOT NULL CHECK (status IN ('ACTIVE','DISABLED')),
    PRIMARY KEY (tenant_id, store_id, user_id),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);

CREATE TABLE product (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    name varchar(160) NOT NULL,
    tea_type varchar(40) NOT NULL,
    flavor_tags text[] NOT NULL DEFAULT '{}',
    origin_claim varchar(200),
    status varchar(20) NOT NULL CHECK (status IN ('DRAFT','PUBLISHED','WITHDRAWN')),
    revision bigint NOT NULL DEFAULT 1,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, id)
);
CREATE TABLE sku (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    product_id uuid NOT NULL,
    name varchar(180) NOT NULL,
    net_content_grams numeric(10,2) NOT NULL CHECK (net_content_grams > 0),
    price_fen bigint NOT NULL CHECK (price_fen >= 0),
    currency char(3) NOT NULL DEFAULT 'CNY',
    status varchar(20) NOT NULL CHECK (status IN ('ACTIVE','INACTIVE')),
    revision bigint NOT NULL DEFAULT 1,
    UNIQUE (tenant_id, id),
    FOREIGN KEY (tenant_id, product_id) REFERENCES product(tenant_id, id)
);
CREATE TABLE stock_balance (
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    sku_id uuid NOT NULL,
    on_hand integer NOT NULL CHECK (on_hand >= 0),
    reserved integer NOT NULL DEFAULT 0 CHECK (reserved >= 0 AND reserved <= on_hand),
    revision bigint NOT NULL DEFAULT 1,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, store_id, sku_id),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id),
    FOREIGN KEY (tenant_id, sku_id) REFERENCES sku(tenant_id, id)
);

CREATE TABLE knowledge_scope (
    id uuid PRIMARY KEY,
    kind varchar(20) NOT NULL CHECK (kind IN ('PUBLIC','TENANT')),
    owner_tenant_id uuid REFERENCES tenant(id),
    kb_revision bigint NOT NULL DEFAULT 0,
    CHECK ((kind = 'PUBLIC' AND owner_tenant_id IS NULL) OR (kind = 'TENANT' AND owner_tenant_id IS NOT NULL))
);
CREATE UNIQUE INDEX uq_public_scope ON knowledge_scope(kind) WHERE kind = 'PUBLIC';
CREATE UNIQUE INDEX uq_tenant_scope ON knowledge_scope(owner_tenant_id) WHERE kind = 'TENANT';
CREATE TABLE document (
    id uuid PRIMARY KEY,
    scope_id uuid NOT NULL REFERENCES knowledge_scope(id),
    title varchar(200) NOT NULL,
    visibility varchar(30) NOT NULL CHECK (visibility IN ('CUSTOMER_PUBLIC','STAFF_ONLY')),
    product_id uuid,
    active_version_id uuid,
    withdrawn_at timestamptz,
    revision bigint NOT NULL DEFAULT 1,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (scope_id, id)
);
CREATE TABLE document_version (
    id uuid PRIMARY KEY,
    scope_id uuid NOT NULL,
    document_id uuid NOT NULL,
    version_no integer NOT NULL CHECK (version_no > 0),
    status varchar(20) NOT NULL CHECK (status IN ('DRAFT','REVIEWING','READY','PUBLISHED','INVALID')),
    source_sha256 char(64) NOT NULL,
    reviewed_by uuid REFERENCES platform_user(id),
    reviewed_at timestamptz,
    embedding_model varchar(100) NOT NULL,
    preprocess_version varchar(60) NOT NULL,
    chunk_count integer NOT NULL DEFAULT 0 CHECK (chunk_count >= 0),
    reviewed_facts jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (scope_id, document_id, id),
    UNIQUE (scope_id, document_id, version_no),
    FOREIGN KEY (scope_id, document_id) REFERENCES document(scope_id, id)
);
ALTER TABLE document ADD CONSTRAINT fk_document_active_version
    FOREIGN KEY (scope_id, id, active_version_id) REFERENCES document_version(scope_id, document_id, id);
CREATE TABLE knowledge_chunk (
    id uuid PRIMARY KEY,
    scope_id uuid NOT NULL,
    document_id uuid NOT NULL,
    version_id uuid NOT NULL,
    ordinal integer NOT NULL,
    content text NOT NULL,
    heading_path text NOT NULL DEFAULT '',
    locator jsonb NOT NULL,
    content_hash char(64) NOT NULL,
    embedding vector(1024) NOT NULL,
    UNIQUE (version_id, ordinal),
    UNIQUE (scope_id, id),
    FOREIGN KEY (scope_id, document_id, version_id) REFERENCES document_version(scope_id, document_id, id)
);
CREATE INDEX ix_chunk_scope_version ON knowledge_chunk(scope_id, document_id, version_id);

CREATE TABLE conversation (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    owner_id uuid NOT NULL REFERENCES platform_user(id),
    scene varchar(30) NOT NULL CHECK (scene IN ('GUIDE','BREW_SUPPORT','MERCHANT_INSIGHT')),
    revision bigint NOT NULL DEFAULT 1,
    closed_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, id),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);
CREATE TABLE ai_run (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    actor_id uuid NOT NULL REFERENCES platform_user(id),
    conversation_id uuid NOT NULL,
    client_message_id uuid NOT NULL,
    request_hash char(64) NOT NULL,
    request_payload jsonb NOT NULL,
    scene varchar(30) NOT NULL,
    status varchar(30) NOT NULL CHECK (status IN ('QUEUED','RUNNING','SUCCEEDED','NEED_MORE_INFO','HANDOFF','FAILED','CANCELLED')),
    phase varchar(30) NOT NULL,
    deadline_at timestamptz NOT NULL,
    lease_owner varchar(100),
    lease_until timestamptz,
    fence bigint NOT NULL DEFAULT 0,
    policy_versions jsonb NOT NULL DEFAULT '{}'::jsonb,
    result jsonb,
    error_code varchar(80),
    revision bigint NOT NULL DEFAULT 1,
    trace_id varchar(80) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, actor_id, client_message_id),
    FOREIGN KEY (tenant_id, conversation_id) REFERENCES conversation(tenant_id, id),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);
CREATE UNIQUE INDEX uq_conversation_active_run ON ai_run(tenant_id, conversation_id)
    WHERE status IN ('QUEUED','RUNNING');
CREATE INDEX ix_ai_run_queue ON ai_run(status, created_at);
CREATE TABLE ai_step (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    run_id uuid NOT NULL REFERENCES ai_run(id),
    phase varchar(30) NOT NULL,
    attempt integer NOT NULL,
    status varchar(20) NOT NULL,
    input_hash char(64) NOT NULL,
    output_ref jsonb,
    started_at timestamptz NOT NULL,
    finished_at timestamptz,
    fence bigint NOT NULL,
    UNIQUE (run_id, phase, attempt)
);
CREATE TABLE assistant_action_draft (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    actor_id uuid NOT NULL REFERENCES platform_user(id),
    run_id uuid NOT NULL REFERENCES ai_run(id),
    action_type varchar(30) NOT NULL CHECK (action_type IN ('BOOK_TRIAL','CREATE_ORDER','CREATE_TICKET')),
    payload jsonb NOT NULL,
    status varchar(20) NOT NULL CHECK (status IN ('PENDING','CONFIRMED','EXPIRED','CANCELLED')),
    expires_at timestamptz NOT NULL,
    revision bigint NOT NULL DEFAULT 1,
    business_resource_id uuid,
    UNIQUE (run_id, action_type)
);

CREATE TABLE booking_slot (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    starts_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL,
    capacity integer NOT NULL CHECK (capacity > 0),
    reserved integer NOT NULL DEFAULT 0 CHECK (reserved >= 0 AND reserved <= capacity),
    status varchar(20) NOT NULL CHECK (status IN ('OPEN','CLOSED')),
    revision bigint NOT NULL DEFAULT 1,
    UNIQUE (tenant_id, id),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id),
    CHECK (ends_at > starts_at)
);
CREATE TABLE booking (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    slot_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    party_size integer NOT NULL CHECK (party_size BETWEEN 1 AND 8),
    status varchar(20) NOT NULL CHECK (status IN ('CONFIRMED','CHECKED_IN','CANCELLED','NO_SHOW')),
    idempotency_key varchar(80) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, customer_id, idempotency_key),
    FOREIGN KEY (tenant_id, slot_id) REFERENCES booking_slot(tenant_id, id),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);
CREATE TABLE service_ticket (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    subject varchar(160) NOT NULL,
    description text NOT NULL,
    status varchar(20) NOT NULL CHECK (status IN ('OPEN','IN_PROGRESS','RESOLVED','CLOSED')),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE audit_log (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid,
    actor_id uuid,
    action varchar(80) NOT NULL,
    resource_type varchar(80) NOT NULL,
    resource_id varchar(80),
    detail jsonb NOT NULL DEFAULT '{}'::jsonb,
    trace_id varchar(80),
    created_at timestamptz NOT NULL DEFAULT now()
);
