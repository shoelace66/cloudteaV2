ALTER TABLE store ADD COLUMN phone varchar(40);
ALTER TABLE store ADD COLUMN business_hours varchar(120) NOT NULL DEFAULT '10:00-20:00';
ALTER TABLE store ADD COLUMN settings jsonb NOT NULL DEFAULT '{}'::jsonb;

CREATE TABLE staff_invitation (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    role varchar(20) NOT NULL CHECK (role IN ('OWNER','STAFF')),
    token_hash char(64) NOT NULL UNIQUE,
    status varchar(20) NOT NULL CHECK (status IN ('PENDING','ACCEPTED','EXPIRED','REVOKED')),
    expires_at timestamptz NOT NULL,
    invited_by uuid NOT NULL REFERENCES platform_user(id),
    accepted_by uuid REFERENCES platform_user(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);

CREATE TABLE membership (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    level varchar(30) NOT NULL DEFAULT 'TEA_FRIEND',
    points_balance bigint NOT NULL DEFAULT 0 CHECK (points_balance >= 0),
    status varchar(20) NOT NULL CHECK (status IN ('ACTIVE','DISABLED')),
    joined_at timestamptz NOT NULL DEFAULT now(),
    revision bigint NOT NULL DEFAULT 1,
    UNIQUE (tenant_id, customer_id)
);

CREATE TABLE points_ledger (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    points bigint NOT NULL,
    reason varchar(50) NOT NULL,
    business_event_id uuid,
    reversed_entry_id uuid REFERENCES points_ledger(id),
    balance_after bigint NOT NULL CHECK (balance_after >= 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, business_event_id, reason)
);

CREATE TABLE campaign (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    name varchar(120) NOT NULL,
    content_draft text NOT NULL,
    status varchar(20) NOT NULL CHECK (status IN ('DRAFT','APPROVED','ACTIVE','ENDED')),
    starts_at timestamptz,
    ends_at timestamptz,
    created_by uuid NOT NULL REFERENCES platform_user(id),
    revision bigint NOT NULL DEFAULT 1,
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);

CREATE TABLE notification_consent (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    template_key varchar(80) NOT NULL,
    status varchar(20) NOT NULL CHECK (status IN ('ACCEPTED','REJECTED','EXHAUSTED')),
    remaining_uses integer NOT NULL DEFAULT 0 CHECK (remaining_uses >= 0),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, customer_id, template_key)
);

CREATE TABLE notification_delivery (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    template_key varchar(80) NOT NULL,
    business_event_id uuid,
    status varchar(20) NOT NULL CHECK (status IN ('PENDING','SENT','FAILED','SKIPPED')),
    failure_reason varchar(300),
    created_at timestamptz NOT NULL DEFAULT now(),
    sent_at timestamptz
);

CREATE TABLE experiment (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    name varchar(100) NOT NULL,
    hypothesis varchar(500) NOT NULL,
    status varchar(20) NOT NULL CHECK (status IN ('DRAFT','RUNNING','STOPPED','COMPLETED')),
    variants jsonb NOT NULL,
    primary_metric varchar(80) NOT NULL,
    starts_at timestamptz,
    ends_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE experiment_assignment (
    experiment_id uuid NOT NULL REFERENCES experiment(id),
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    actor_id uuid NOT NULL REFERENCES platform_user(id),
    variant varchar(40) NOT NULL,
    assigned_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (experiment_id, actor_id)
);

CREATE TABLE business_session (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES platform_user(id),
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    token_hash char(64) NOT NULL UNIQUE,
    client_type varchar(20) NOT NULL CHECK (client_type IN ('MINIPROGRAM','WEB')),
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    last_seen_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);

INSERT INTO membership(id,tenant_id,customer_id,level,status) VALUES
('b0000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','30000000-0000-0000-0000-000000000003','TEA_FRIEND','ACTIVE');
