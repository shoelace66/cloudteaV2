ALTER TABLE order_shipment ADD COLUMN tracking_events jsonb NOT NULL DEFAULT '[]'::jsonb;
ALTER TABLE order_item ADD COLUMN coupon_allocation_fen bigint NOT NULL DEFAULT 0 CHECK (coupon_allocation_fen >= 0);
