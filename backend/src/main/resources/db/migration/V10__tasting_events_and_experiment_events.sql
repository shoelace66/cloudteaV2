CREATE TABLE tasting_event (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    title varchar(120) NOT NULL,
    description text NOT NULL DEFAULT '',
    starts_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL,
    capacity integer NOT NULL CHECK (capacity BETWEEN 1 AND 200),
    reserved integer NOT NULL DEFAULT 0 CHECK (reserved >= 0 AND reserved <= capacity),
    waitlist_enabled boolean NOT NULL DEFAULT true,
    status varchar(20) NOT NULL CHECK (status IN ('DRAFT','PUBLISHED','CANCELLED','COMPLETED')),
    created_by uuid NOT NULL REFERENCES platform_user(id),
    approved_by uuid REFERENCES platform_user(id),
    revision bigint NOT NULL DEFAULT 1,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, store_id, id),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id),
    CHECK (ends_at > starts_at)
);

CREATE TABLE tasting_registration (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    event_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    party_size integer NOT NULL CHECK (party_size BETWEEN 1 AND 8),
    status varchar(20) NOT NULL CHECK (status IN ('CONFIRMED','WAITLISTED','CHECKED_IN','CANCELLED','NO_SHOW')),
    waitlist_rank bigint,
    source_code varchar(64),
    idempotency_key varchar(80) NOT NULL,
    request_hash char(64) NOT NULL,
    checked_in_by uuid REFERENCES platform_user(id),
    checked_in_at timestamptz,
    cancelled_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, customer_id, idempotency_key),
    UNIQUE (tenant_id, store_id, id),
    FOREIGN KEY (tenant_id, store_id, event_id) REFERENCES tasting_event(tenant_id, store_id, id),
    CHECK ((status = 'WAITLISTED' AND waitlist_rank IS NOT NULL) OR status <> 'WAITLISTED')
);

CREATE UNIQUE INDEX ux_tasting_registration_active_customer
    ON tasting_registration(tenant_id, event_id, customer_id)
    WHERE status IN ('CONFIRMED','WAITLISTED','CHECKED_IN');
CREATE UNIQUE INDEX ux_tasting_waitlist_rank
    ON tasting_registration(event_id, waitlist_rank)
    WHERE status = 'WAITLISTED';
CREATE INDEX ix_tasting_event_public
    ON tasting_event(tenant_id, store_id, status, starts_at);
CREATE INDEX ix_tasting_registration_queue
    ON tasting_registration(tenant_id, event_id, status, waitlist_rank);

CREATE TABLE experiment_event (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    experiment_id uuid NOT NULL REFERENCES experiment(id),
    actor_id uuid NOT NULL REFERENCES platform_user(id),
    variant varchar(40) NOT NULL,
    event_type varchar(20) NOT NULL CHECK (event_type IN ('EXPOSURE','OUTCOME')),
    metric_key varchar(80) NOT NULL,
    metric_value numeric(14,4) NOT NULL DEFAULT 1 CHECK (metric_value >= 0),
    idempotency_key varchar(80) NOT NULL,
    request_hash char(64) NOT NULL,
    occurred_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, actor_id, idempotency_key),
    FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id)
);
CREATE INDEX ix_experiment_event_summary
    ON experiment_event(tenant_id, store_id, experiment_id, event_type, variant, occurred_at);
