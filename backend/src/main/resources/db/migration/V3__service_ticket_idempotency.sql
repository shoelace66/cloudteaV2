ALTER TABLE service_ticket ADD COLUMN idempotency_key varchar(80);
ALTER TABLE service_ticket ADD COLUMN source_run_id uuid REFERENCES ai_run(id);
ALTER TABLE service_ticket ADD COLUMN request_hash char(64);
UPDATE service_ticket SET idempotency_key = id::text WHERE idempotency_key IS NULL;
UPDATE service_ticket SET request_hash = encode(digest(id::text, 'sha256'), 'hex') WHERE request_hash IS NULL;
ALTER TABLE service_ticket ALTER COLUMN idempotency_key SET NOT NULL;
ALTER TABLE service_ticket ALTER COLUMN request_hash SET NOT NULL;
CREATE UNIQUE INDEX uq_service_ticket_idempotency
    ON service_ticket(tenant_id, customer_id, idempotency_key);

ALTER TABLE booking ADD COLUMN request_hash char(64);
UPDATE booking SET request_hash = encode(digest(slot_id::text || ':' || party_size::text, 'sha256'), 'hex')
WHERE request_hash IS NULL;
ALTER TABLE booking ALTER COLUMN request_hash SET NOT NULL;
