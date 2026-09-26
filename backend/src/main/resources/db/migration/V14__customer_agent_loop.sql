ALTER TABLE conversation DROP CONSTRAINT conversation_scene_check;
ALTER TABLE conversation ADD CONSTRAINT conversation_scene_check CHECK (scene IN ('GUIDE','BREW_SUPPORT','MERCHANT_INSIGHT','CUSTOMER_AGENT'));

CREATE TABLE customer_agent_run (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    conversation_id uuid NOT NULL,
    client_message_id uuid NOT NULL,
    request_hash varchar(64) NOT NULL,
    request jsonb NOT NULL,
    status varchar(30) NOT NULL CHECK (status IN ('QUEUED','RUNNING','WAITING_CONFIRMATION','SUCCEEDED','HANDOFF','FAILED','CANCELLED')),
    phase varchar(80) NOT NULL DEFAULT 'QUEUED',
    transcript jsonb NOT NULL DEFAULT '[]',
    evidence jsonb NOT NULL DEFAULT '[]',
    warnings jsonb NOT NULL DEFAULT '[]',
    answer text NOT NULL DEFAULT '',
    error_code varchar(80) NOT NULL DEFAULT '',
    model_rounds integer NOT NULL DEFAULT 0,
    tool_calls integer NOT NULL DEFAULT 0,
    revision bigint NOT NULL DEFAULT 1,
    fence bigint NOT NULL DEFAULT 0,
    lease_until timestamptz,
    deadline_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id,store_id,customer_id,client_message_id),
    UNIQUE (tenant_id,store_id,customer_id,id),
    FOREIGN KEY (tenant_id,conversation_id) REFERENCES conversation(tenant_id,id),
    FOREIGN KEY (tenant_id,store_id) REFERENCES store(tenant_id,id)
);
CREATE UNIQUE INDEX uq_customer_agent_active ON customer_agent_run(conversation_id)
    WHERE status IN ('QUEUED','RUNNING','WAITING_CONFIRMATION');
CREATE INDEX ix_customer_agent_queue ON customer_agent_run(status,created_at);

CREATE TABLE customer_agent_tool_call (
    id uuid PRIMARY KEY,
    run_id uuid NOT NULL REFERENCES customer_agent_run(id),
    provider_call_id varchar(100) NOT NULL,
    tool_name varchar(80) NOT NULL,
    arguments jsonb NOT NULL,
    observation jsonb NOT NULL,
    status varchar(30) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(run_id,provider_call_id)
);
CREATE TABLE customer_agent_action (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    customer_id uuid NOT NULL,
    conversation_id uuid NOT NULL,
    run_id uuid,
    provider_call_id varchar(100),
    type varchar(30) NOT NULL CHECK(type IN ('NAVIGATE','ORDER_PREFILL','CREATE_TICKET','REQUEST_HANDOFF')),
    payload jsonb NOT NULL,
    result jsonb NOT NULL DEFAULT '{}',
    status varchar(20) NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING','CONFIRMED','DISMISSED','EXPIRED')),
    expires_at timestamptz NOT NULL DEFAULT now()+interval '15 minutes',
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(run_id,provider_call_id),
    FOREIGN KEY(tenant_id,store_id,customer_id,run_id) REFERENCES customer_agent_run(tenant_id,store_id,customer_id,id),
    FOREIGN KEY(tenant_id,conversation_id) REFERENCES conversation(tenant_id,id),
    FOREIGN KEY(tenant_id,store_id) REFERENCES store(tenant_id,id)
);
CREATE TABLE customer_agent_handoff (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    conversation_id uuid NOT NULL,
    ticket_id uuid NOT NULL UNIQUE REFERENCES service_ticket(id),
    context jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id,store_id,id),
    FOREIGN KEY(tenant_id,conversation_id) REFERENCES conversation(tenant_id,id),
    FOREIGN KEY(tenant_id,store_id) REFERENCES store(tenant_id,id)
);
CREATE TABLE customer_agent_handoff_message (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    handoff_id uuid NOT NULL,
    actor_id uuid NOT NULL REFERENCES platform_user(id),
    client_message_id uuid NOT NULL,
    request_hash varchar(64) NOT NULL,
    text varchar(2000) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(handoff_id,actor_id,client_message_id),
    FOREIGN KEY(tenant_id,store_id,handoff_id) REFERENCES customer_agent_handoff(tenant_id,store_id,id)
);
