CREATE TABLE business_command (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    actor_id uuid NOT NULL REFERENCES platform_user(id),
    operation varchar(100) NOT NULL,
    resource_id varchar(100) NOT NULL,
    idempotency_key varchar(100) NOT NULL,
    request_hash char(64) NOT NULL,
    response jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY(tenant_id,store_id) REFERENCES store(tenant_id,id),
    UNIQUE(tenant_id,store_id,actor_id,operation,resource_id,idempotency_key)
);
