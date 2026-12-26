-- Existing rows are deliberately left with NULL parts/labour costs. The historical
-- aggregate unit_price/line_total remains authoritative for legacy rows.
ALTER TABLE work_order_item
    ADD COLUMN parts_cost DECIMAL(10, 2) NULL,
    ADD COLUMN labour_cost DECIMAL(10, 2) NULL;
