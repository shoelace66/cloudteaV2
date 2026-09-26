-- A private graph projection, with immutable source identities and forget tombstones.
-- Existing knowledge_chunk.embedding contains legacy hash vectors. It is deliberately
-- not copied here and must never be used as a semantic embedding.
-- Legacy preferences were tenant-wide. Only verifiable store provenance may be
-- imported into a store-private graph; unknown historical origins remain NULL.
ALTER TABLE customer_preference ADD COLUMN source_store_id uuid;
ALTER TABLE customer_preference ADD CONSTRAINT fk_preference_source_store
    FOREIGN KEY(tenant_id,source_store_id) REFERENCES store(tenant_id,id);
UPDATE customer_preference p SET source_store_id=o.store_id
FROM feedback f JOIN owned_tea o ON o.tenant_id=f.tenant_id AND o.id=f.owned_tea_id AND o.customer_id=f.customer_id
WHERE p.source_type='FEEDBACK' AND p.source_id=f.id AND p.tenant_id=f.tenant_id AND p.customer_id=f.customer_id;

CREATE TABLE customer_memory_policy (
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    enabled boolean NOT NULL DEFAULT false,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id,store_id,customer_id),
    FOREIGN KEY (tenant_id,store_id) REFERENCES store(tenant_id,id)
);

CREATE TABLE customer_graph_memory (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenant(id),
    store_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    memory_key varchar(80) NOT NULL,
    memory_value jsonb NOT NULL,
    status varchar(20) NOT NULL CHECK (status IN ('PENDING','CONFIRMED','SUPERSEDED','DELETED')),
    source_type varchar(30) NOT NULL CHECK (source_type IN ('USER_MESSAGE','PREFERENCE')),
    source_id uuid NOT NULL,
    source_revision bigint NOT NULL DEFAULT 1,
    source_conversation_id uuid,
    revision bigint NOT NULL DEFAULT 1,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id,store_id,customer_id,source_type,source_id,source_revision,memory_key),
    FOREIGN KEY (tenant_id,store_id) REFERENCES store(tenant_id,id),
    FOREIGN KEY (tenant_id,source_conversation_id) REFERENCES conversation(tenant_id,id)
);
CREATE UNIQUE INDEX uq_graph_confirmed_memory ON customer_graph_memory(tenant_id,store_id,customer_id,memory_key) WHERE status='CONFIRMED';
CREATE INDEX ix_graph_memory_owner ON customer_graph_memory(tenant_id,store_id,customer_id,status);

CREATE TABLE customer_graph_forgotten_conversation (
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    conversation_id uuid NOT NULL,
    forgotten_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id,store_id,customer_id,conversation_id),
    FOREIGN KEY (tenant_id,store_id) REFERENCES store(tenant_id,id),
    FOREIGN KEY (tenant_id,conversation_id) REFERENCES conversation(tenant_id,id)
);

CREATE TABLE customer_graph_node (
    id uuid NOT NULL,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    customer_id uuid NOT NULL REFERENCES platform_user(id),
    node_type varchar(30) NOT NULL CHECK (node_type IN ('CUSTOMER','CONVERSATION','PRODUCT','TEA_TYPE','FLAVOR','PREFERENCE','CHUNK')),
    entity_key varchar(160) NOT NULL,
    label varchar(240) NOT NULL,
    PRIMARY KEY (tenant_id,store_id,customer_id,id),
    UNIQUE (tenant_id,store_id,customer_id,node_type,entity_key),
    FOREIGN KEY (tenant_id,store_id) REFERENCES store(tenant_id,id)
);

CREATE TABLE customer_graph_edge (
    id uuid NOT NULL,
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    customer_id uuid NOT NULL,
    from_id uuid NOT NULL,
    to_id uuid NOT NULL,
    relation varchar(30) NOT NULL CHECK (relation IN ('LIKES','AVOIDS','PREFERS','OWNS','MENTIONS','HAS_TYPE','HAS_FLAVOR','HAS_KNOWLEDGE')),
    source_type varchar(30) NOT NULL CHECK (source_type IN ('MEMORY','OWNED_TEA','USER_MESSAGE','PRODUCT','DOCUMENT')),
    source_id uuid NOT NULL,
    source_revision bigint NOT NULL DEFAULT 1,
    conversation_id uuid,
    PRIMARY KEY (tenant_id,store_id,customer_id,id),
    FOREIGN KEY (tenant_id,store_id,customer_id,from_id) REFERENCES customer_graph_node(tenant_id,store_id,customer_id,id) ON DELETE CASCADE,
    FOREIGN KEY (tenant_id,store_id,customer_id,to_id) REFERENCES customer_graph_node(tenant_id,store_id,customer_id,id) ON DELETE CASCADE,
    FOREIGN KEY (tenant_id,conversation_id) REFERENCES conversation(tenant_id,id)
);
CREATE INDEX ix_graph_walk_forward ON customer_graph_edge(tenant_id,store_id,customer_id,from_id,relation);
CREATE INDEX ix_graph_walk_reverse ON customer_graph_edge(tenant_id,store_id,customer_id,to_id,relation);

CREATE TABLE knowledge_semantic_embedding (
    chunk_id uuid NOT NULL REFERENCES knowledge_chunk(id) ON DELETE CASCADE,
    model varchar(120) NOT NULL,
    dimensions integer NOT NULL CHECK (dimensions=1024),
    content_hash char(64) NOT NULL,
    embedding vector(1024) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (chunk_id,model)
);
CREATE INDEX ix_semantic_embedding_model ON knowledge_semantic_embedding(model,content_hash);
