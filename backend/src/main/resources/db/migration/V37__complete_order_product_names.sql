-- Product (160) plus SKU (180) can exceed the old SKU-only snapshot limit.
-- Preserve complete names both in the order and when tea enters the cabinet.
ALTER TABLE order_item ALTER COLUMN name_snapshot TYPE text;
ALTER TABLE owned_tea ALTER COLUMN display_name TYPE text;
