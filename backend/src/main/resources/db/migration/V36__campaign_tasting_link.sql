ALTER TABLE campaign ADD COLUMN tasting_event_id uuid;
ALTER TABLE campaign ADD CONSTRAINT campaign_tasting_scope
    FOREIGN KEY (tenant_id,store_id,tasting_event_id) REFERENCES tasting_event(tenant_id,store_id,id);
CREATE UNIQUE INDEX campaign_one_active_tasting
    ON campaign(tasting_event_id) WHERE tasting_event_id IS NOT NULL AND status='ACTIVE';
