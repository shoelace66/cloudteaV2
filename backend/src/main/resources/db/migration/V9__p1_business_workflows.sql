ALTER TABLE refund_record
    ADD COLUMN requested_by uuid REFERENCES platform_user(id),
    ADD COLUMN processed_by uuid REFERENCES platform_user(id),
    ADD COLUMN previous_payment_status varchar(30),
    ADD COLUMN channel_reference varchar(120),
    ADD COLUMN processing_note varchar(500),
    ADD COLUMN revision bigint NOT NULL DEFAULT 1;

CREATE UNIQUE INDEX ux_refund_one_active_per_order
    ON refund_record(tenant_id, order_id)
    WHERE status IN ('REQUESTED', 'PROCESSING');

ALTER TABLE notification_delivery
    ADD COLUMN payload jsonb NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN idempotency_key varchar(100),
    ADD COLUMN revision bigint NOT NULL DEFAULT 1;

CREATE UNIQUE INDEX ux_notification_delivery_idempotency
    ON notification_delivery(tenant_id, customer_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

ALTER TABLE campaign
    ADD COLUMN approved_by uuid REFERENCES platform_user(id),
    ADD COLUMN approved_at timestamptz,
    ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now();

ALTER TABLE experiment
    ADD COLUMN store_id uuid,
    ADD COLUMN created_by uuid REFERENCES platform_user(id),
    ADD CONSTRAINT fk_experiment_store FOREIGN KEY (tenant_id, store_id) REFERENCES store(tenant_id, id);

CREATE INDEX ix_refund_merchant_queue ON refund_record(tenant_id, status, created_at);
CREATE INDEX ix_notification_delivery_queue ON notification_delivery(status, created_at);
CREATE INDEX ix_experiment_store_status ON experiment(tenant_id, store_id, status);

ALTER TABLE source_file DROP CONSTRAINT source_file_scan_status_check;
ALTER TABLE source_file ADD CONSTRAINT source_file_scan_status_check
    CHECK (scan_status IN ('PENDING','STRUCTURE_VALIDATED','SAFE','REJECTED'));
