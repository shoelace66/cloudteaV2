ALTER TABLE order_review ADD CONSTRAINT order_review_tenant_id_unique UNIQUE (tenant_id,id);

CREATE TABLE review_reply_policy (
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    enabled boolean NOT NULL DEFAULT false,
    revision bigint NOT NULL DEFAULT 0,
    updated_by uuid REFERENCES platform_user(id),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id,store_id),
    FOREIGN KEY (tenant_id,store_id) REFERENCES store(tenant_id,id)
);
CREATE TABLE review_reply (
    review_id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    content varchar(1000) NOT NULL CHECK (length(trim(content)) > 0),
    source varchar(12) NOT NULL CHECK (source IN ('AI','MANUAL')),
    revision bigint NOT NULL CHECK (revision > 0),
    replied_by uuid REFERENCES platform_user(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (tenant_id,review_id) REFERENCES order_review(tenant_id,id),
    FOREIGN KEY (tenant_id,store_id) REFERENCES store(tenant_id,id)
);
CREATE TABLE review_reply_history (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    review_id uuid NOT NULL REFERENCES review_reply(review_id),
    revision bigint NOT NULL,
    content varchar(1000) NOT NULL,
    source varchar(12) NOT NULL,
    replied_by uuid REFERENCES platform_user(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (review_id,revision)
);
CREATE TABLE review_reply_job (
    review_id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    policy_revision bigint NOT NULL,
    status varchar(12) NOT NULL CHECK (status IN ('QUEUED','RUNNING','SUCCEEDED','FAILED','CANCELLED')),
    attempt integer NOT NULL DEFAULT 0,
    fence bigint NOT NULL DEFAULT 0,
    lease_until timestamptz,
    next_attempt_at timestamptz NOT NULL DEFAULT now(),
    error_message varchar(200),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (tenant_id,review_id) REFERENCES order_review(tenant_id,id),
    FOREIGN KEY (tenant_id,store_id) REFERENCES store(tenant_id,id)
);
CREATE INDEX review_reply_job_due ON review_reply_job(next_attempt_at) WHERE status IN ('QUEUED','RUNNING');
CREATE TABLE review_reply_attempt (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    review_id uuid NOT NULL REFERENCES review_reply_job(review_id),
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    fence bigint NOT NULL,
    status varchar(12) NOT NULL DEFAULT 'RESERVED' CHECK (status IN ('RESERVED','SUCCEEDED','FAILED','DISCARDED')),
    model varchar(120),
    created_at timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz,
    UNIQUE (review_id,fence),
    FOREIGN KEY (tenant_id,store_id) REFERENCES store(tenant_id,id)
);
CREATE INDEX review_reply_attempt_quota ON review_reply_attempt(tenant_id,store_id,created_at);
