-- A platform-wide knowledge scope is required for administrator-managed tea facts.
INSERT INTO knowledge_scope(id,kind,owner_tenant_id,kb_revision)
SELECT gen_random_uuid(),'PUBLIC',NULL,0
WHERE NOT EXISTS (SELECT 1 FROM knowledge_scope WHERE kind='PUBLIC');
CREATE UNIQUE INDEX one_public_knowledge_scope ON knowledge_scope(kind) WHERE kind='PUBLIC';
