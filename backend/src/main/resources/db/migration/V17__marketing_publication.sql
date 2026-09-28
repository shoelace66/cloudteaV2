ALTER TABLE campaign ADD COLUMN managed_by_workflow boolean NOT NULL DEFAULT false;
ALTER TABLE campaign ADD COLUMN active_release_id uuid;
ALTER TABLE campaign ADD UNIQUE (tenant_id,store_id,id);
ALTER TABLE merchant_workflow_run ADD FOREIGN KEY (tenant_id,store_id,campaign_id) REFERENCES campaign(tenant_id,store_id,id);

CREATE TABLE marketing_asset (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    created_by uuid NOT NULL REFERENCES platform_user(id),
    kind varchar(30) NOT NULL CHECK (kind IN ('PRODUCT_IMAGE','BANNER','CARD','POSTER')),
    storage_key varchar(400) NOT NULL,
    sha256 char(64) NOT NULL,
    media_type varchar(100) NOT NULL,
    width integer NOT NULL CHECK (width>0),
    height integer NOT NULL CHECK (height>0),
    byte_size bigint NOT NULL CHECK (byte_size>0),
    state varchar(20) NOT NULL CHECK (state IN ('PROCESSING','READY','FAILED','REVOKED')),
    source_asset_id uuid,
    render_spec jsonb NOT NULL DEFAULT '{}',
    render_hash char(64),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id,store_id,id),
    FOREIGN KEY (tenant_id,store_id) REFERENCES store(tenant_id,id),
    FOREIGN KEY (tenant_id,store_id,source_asset_id) REFERENCES marketing_asset(tenant_id,store_id,id)
);
CREATE INDEX ix_marketing_asset_render ON marketing_asset(tenant_id,store_id,render_hash) WHERE state='READY';

CREATE TABLE campaign_creative (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    campaign_id uuid NOT NULL,
    run_id uuid NOT NULL,
    channel varchar(30) NOT NULL CHECK (channel IN ('MINIPROGRAM','WECHAT_MOMENTS','SOCIAL_GENERIC')),
    version_no integer NOT NULL,
    content jsonb NOT NULL,
    rendered_content jsonb NOT NULL DEFAULT '{}',
    generation_mode varchar(20) NOT NULL CHECK (generation_mode IN ('MODEL','TEMPLATE','MANUAL')),
    model varchar(120),
    prompt_version varchar(60) NOT NULL DEFAULT 'launch-copy-v1',
    source_fingerprint char(64) NOT NULL,
    state varchar(20) NOT NULL CHECK (state IN ('DRAFT','RENDERING','READY','FAILED','STALE')),
    asset_ids jsonb NOT NULL DEFAULT '{}',
    warnings jsonb NOT NULL DEFAULT '[]',
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (run_id,channel,version_no),
    UNIQUE (tenant_id,store_id,id),
    FOREIGN KEY (tenant_id,store_id,run_id) REFERENCES merchant_workflow_run(tenant_id,store_id,id),
    FOREIGN KEY (tenant_id,store_id,campaign_id) REFERENCES campaign(tenant_id,store_id,id)
);

CREATE TABLE campaign_release (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    campaign_id uuid NOT NULL,
    run_id uuid NOT NULL UNIQUE,
    review_id uuid NOT NULL,
    product_id uuid NOT NULL,
    sku_id uuid NOT NULL,
    knowledge_scope_id uuid NOT NULL,
    document_id uuid NOT NULL,
    document_version_id uuid NOT NULL,
    source_versions jsonb NOT NULL,
    manifest jsonb NOT NULL,
    manifest_hash char(64) NOT NULL,
    approved_by uuid NOT NULL REFERENCES platform_user(id),
    approved_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id,store_id,id),
    UNIQUE (tenant_id,store_id,campaign_id,id),
    FOREIGN KEY (tenant_id,store_id,campaign_id) REFERENCES campaign(tenant_id,store_id,id),
    FOREIGN KEY (tenant_id,store_id,run_id) REFERENCES merchant_workflow_run(tenant_id,store_id,id),
    FOREIGN KEY (tenant_id,store_id,review_id) REFERENCES merchant_workflow_review(tenant_id,store_id,id),
    FOREIGN KEY (tenant_id,product_id) REFERENCES product(tenant_id,id),
    FOREIGN KEY (tenant_id,sku_id) REFERENCES sku(tenant_id,id),
    FOREIGN KEY (knowledge_scope_id,document_id,document_version_id) REFERENCES document_version(scope_id,document_id,id)
);
ALTER TABLE campaign ADD FOREIGN KEY (tenant_id,store_id,id,active_release_id) REFERENCES campaign_release(tenant_id,store_id,campaign_id,id);

CREATE TABLE campaign_placement (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    campaign_id uuid NOT NULL,
    release_id uuid NOT NULL,
    slot varchar(30) NOT NULL CHECK (slot IN ('HOME_HERO','HOME_NEW')),
    starts_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL,
    priority integer NOT NULL DEFAULT 50 CHECK (priority BETWEEN 0 AND 100),
    enabled boolean NOT NULL DEFAULT true,
    UNIQUE (release_id,slot),
    UNIQUE (tenant_id,store_id,id),
    CHECK (starts_at<ends_at),
    FOREIGN KEY (tenant_id,store_id,campaign_id,release_id) REFERENCES campaign_release(tenant_id,store_id,campaign_id,id)
);
CREATE INDEX ix_campaign_placement_active ON campaign_placement(store_id,slot,enabled,starts_at,ends_at);
