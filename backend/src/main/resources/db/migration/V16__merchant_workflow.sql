CREATE TABLE merchant_workflow_run (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    created_by uuid NOT NULL REFERENCES platform_user(id),
    template_key varchar(60) NOT NULL DEFAULT 'PRODUCT_LAUNCH_V1',
    template_version integer NOT NULL DEFAULT 1 CHECK (template_version = 1),
    mode varchar(30) NOT NULL CHECK (mode IN ('NEW_PRODUCT','REFRESH_MARKETING')),
    parent_run_id uuid,
    status varchar(30) NOT NULL CHECK (status IN ('DRAFT','RUNNING','WAITING_INPUT','WAITING_REVIEW','SUCCEEDED','FAILED','CANCELLED')),
    phase varchar(80) NOT NULL DEFAULT 'DRAFT',
    draft jsonb NOT NULL DEFAULT '{}',
    revision bigint NOT NULL DEFAULT 1,
    draft_revision bigint NOT NULL DEFAULT 1,
    prepared_revision bigint NOT NULL DEFAULT 0,
    prepared_fingerprint varchar(64),
    product_id uuid,
    sku_id uuid,
    knowledge_scope_id uuid,
    document_id uuid,
    document_version_id uuid,
    campaign_id uuid,
    source_versions jsonb NOT NULL DEFAULT '{}',
    result jsonb NOT NULL DEFAULT '{}',
    warnings jsonb NOT NULL DEFAULT '[]',
    error_code varchar(80),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id,store_id,id),
    FOREIGN KEY (tenant_id,store_id) REFERENCES store(tenant_id,id),
    FOREIGN KEY (tenant_id,store_id,parent_run_id) REFERENCES merchant_workflow_run(tenant_id,store_id,id),
    FOREIGN KEY (tenant_id,product_id) REFERENCES product(tenant_id,id),
    FOREIGN KEY (tenant_id,sku_id) REFERENCES sku(tenant_id,id),
    FOREIGN KEY (knowledge_scope_id,document_id,document_version_id) REFERENCES document_version(scope_id,document_id,id)
);
CREATE INDEX ix_merchant_workflow_list ON merchant_workflow_run(tenant_id,store_id,status,updated_at DESC,id);
CREATE UNIQUE INDEX uq_merchant_workflow_active_campaign ON merchant_workflow_run(campaign_id)
    WHERE campaign_id IS NOT NULL AND status IN ('DRAFT','RUNNING','WAITING_INPUT','WAITING_REVIEW','FAILED');

CREATE TABLE merchant_workflow_step (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    run_id uuid NOT NULL,
    step_key varchar(100) NOT NULL,
    generation integer NOT NULL DEFAULT 1,
    input_revision bigint NOT NULL,
    input_hash char(64) NOT NULL,
    input jsonb NOT NULL DEFAULT '{}',
    output jsonb NOT NULL DEFAULT '{}',
    status varchar(20) NOT NULL CHECK (status IN ('PENDING','RUNNING','SUCCEEDED','FAILED','SKIPPED','CANCELLED')),
    requested_by uuid NOT NULL REFERENCES platform_user(id),
    attempt integer NOT NULL DEFAULT 0,
    fence bigint NOT NULL DEFAULT 0,
    lease_owner varchar(100),
    lease_until timestamptz,
    deadline_at timestamptz,
    next_attempt_at timestamptz NOT NULL DEFAULT now(),
    error_code varchar(80),
    error_message varchar(500),
    started_at timestamptz,
    finished_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (run_id,step_key,generation),
    UNIQUE (tenant_id,store_id,id),
    FOREIGN KEY (tenant_id,store_id,run_id) REFERENCES merchant_workflow_run(tenant_id,store_id,id)
);
CREATE INDEX ix_merchant_workflow_queue ON merchant_workflow_step(status,next_attempt_at,created_at);

CREATE TABLE merchant_workflow_attempt (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    step_id uuid NOT NULL,
    attempt_no integer NOT NULL,
    fence bigint NOT NULL,
    kind varchar(30) NOT NULL,
    status varchar(20) NOT NULL CHECK (status IN ('RESERVED','SUCCEEDED','FAILED','DISCARDED')),
    reserved_at timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz,
    provider_request_id varchar(200),
    input_tokens integer,
    output_tokens integer,
    error_code varchar(80),
    UNIQUE (step_id,attempt_no),
    FOREIGN KEY (tenant_id,store_id,step_id) REFERENCES merchant_workflow_step(tenant_id,store_id,id)
);
CREATE INDEX ix_workflow_attempt_quota ON merchant_workflow_attempt(tenant_id,store_id,kind,reserved_at);

CREATE TABLE merchant_workflow_review (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    run_id uuid NOT NULL,
    draft_revision bigint NOT NULL,
    snapshot jsonb NOT NULL,
    snapshot_hash char(64) NOT NULL,
    status varchar(20) NOT NULL CHECK (status IN ('PENDING','APPROVED','REJECTED','INVALIDATED','EXPIRED')),
    submitted_by uuid NOT NULL REFERENCES platform_user(id),
    reviewed_by uuid REFERENCES platform_user(id),
    reason varchar(500) NOT NULL DEFAULT '',
    expires_at timestamptz NOT NULL DEFAULT now()+interval '7 days',
    reviewed_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id,store_id,id),
    FOREIGN KEY (tenant_id,store_id,run_id) REFERENCES merchant_workflow_run(tenant_id,store_id,id)
);
CREATE UNIQUE INDEX uq_merchant_workflow_pending_review ON merchant_workflow_review(run_id) WHERE status='PENDING';

CREATE TABLE merchant_workflow_command (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    actor_id uuid NOT NULL REFERENCES platform_user(id),
    operation varchar(100) NOT NULL,
    resource_id uuid NOT NULL,
    idempotency_key varchar(80) NOT NULL,
    request_hash char(64) NOT NULL,
    response_status integer NOT NULL,
    response_body jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id,store_id,actor_id,operation,resource_id,idempotency_key),
    FOREIGN KEY (tenant_id,store_id) REFERENCES store(tenant_id,id)
);

ALTER TABLE source_file ADD COLUMN store_id uuid;
ALTER TABLE source_file ADD FOREIGN KEY (tenant_id,store_id) REFERENCES store(tenant_id,id);
ALTER TABLE source_file DROP CONSTRAINT source_file_purpose_check;
ALTER TABLE source_file ADD CONSTRAINT source_file_purpose_check CHECK (purpose IN ('CATALOG_IMPORT','ASSISTANT_INPUT','WORKFLOW_SOURCE'));
ALTER TABLE source_file ADD CONSTRAINT source_file_workflow_scope CHECK (purpose<>'WORKFLOW_SOURCE' OR store_id IS NOT NULL);
ALTER TABLE source_file DROP CONSTRAINT source_file_tenant_id_sha256_purpose_key;
CREATE UNIQUE INDEX uq_source_file_legacy ON source_file(tenant_id,sha256,purpose) WHERE purpose<>'WORKFLOW_SOURCE';
CREATE UNIQUE INDEX uq_source_file_workflow ON source_file(tenant_id,store_id,sha256,purpose) WHERE purpose='WORKFLOW_SOURCE';
