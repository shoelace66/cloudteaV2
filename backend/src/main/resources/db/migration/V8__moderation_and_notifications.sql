CREATE TABLE content_moderation (
    id uuid PRIMARY KEY,
    tenant_id uuid REFERENCES tenant(id),
    actor_id uuid REFERENCES platform_user(id),
    resource_type varchar(40) NOT NULL,
    resource_id uuid,
    decision varchar(20) NOT NULL CHECK (decision IN ('APPROVED','REVIEW_REQUIRED','REJECTED')),
    reasons jsonb NOT NULL DEFAULT '[]'::jsonb,
    policy_version varchar(40) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE webhook_event (
    id uuid PRIMARY KEY,
    provider varchar(30) NOT NULL,
    external_event_id varchar(120) NOT NULL,
    event_type varchar(80) NOT NULL,
    signature_verified boolean NOT NULL,
    payload_hash char(64) NOT NULL,
    processing_status varchar(20) NOT NULL CHECK (processing_status IN ('RECEIVED','PROCESSED','REJECTED','FAILED')),
    error_code varchar(80),
    created_at timestamptz NOT NULL DEFAULT now(),
    processed_at timestamptz,
    UNIQUE(provider,external_event_id)
);
