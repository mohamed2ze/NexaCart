-- Unit prices remain NUMERIC(12,2), bounded by the product DTO's ten integer digits.
-- Aggregates need room for multiplication and summation; existing V1 data is preserved.
ALTER TABLE orders
    ALTER COLUMN subtotal TYPE NUMERIC(18,2),
    ALTER COLUMN shipping_cost TYPE NUMERIC(18,2),
    ALTER COLUMN discount_amount TYPE NUMERIC(18,2),
    ALTER COLUMN total_amount TYPE NUMERIC(18,2);

ALTER TABLE order_items ALTER COLUMN line_total TYPE NUMERIC(18,2);
ALTER TABLE payments ALTER COLUMN amount TYPE NUMERIC(18,2);
