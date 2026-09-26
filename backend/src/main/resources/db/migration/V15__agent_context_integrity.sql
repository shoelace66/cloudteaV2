ALTER TABLE conversation_message ADD COLUMN customer_agent_run_id uuid REFERENCES customer_agent_run(id);
CREATE INDEX ix_conversation_agent_answer ON conversation_message(customer_agent_run_id) WHERE customer_agent_run_id IS NOT NULL;
ALTER TABLE customer_agent_run ADD COLUMN context_fingerprint varchar(64) NOT NULL DEFAULT '';
