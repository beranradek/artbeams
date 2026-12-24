-- Adds sale availability and return period to products. Run it BEFORE the deploy of the application version that uses the columns.
-- The previous version of the application works with the new columns too. The script can be run repeatedly.
-- Run by hand: psql "$DATABASE_URL" --single-transaction -v ON_ERROR_STOP=1 -f add_product_availability_and_returns.sql

-- Paid products stay "not available yet" until they are switched on in administration. Free products do not use the column.
ALTER TABLE products ADD COLUMN IF NOT EXISTS available_for_sale boolean NOT NULL DEFAULT FALSE;

-- 30 days for all existing and new products. NULL or 0 = the product cannot be returned.
ALTER TABLE products ADD COLUMN IF NOT EXISTS return_period_days integer DEFAULT 30;

-- Takes over the former configuration key with comma-separated slugs (if it was filled in) and removes it.
UPDATE products SET available_for_sale = TRUE
WHERE slug IN (
    SELECT trim(s) FROM config, unnest(string_to_array(entry_value, ',')) AS s WHERE entry_key = 'products.available.slugs'
);
DELETE FROM config WHERE entry_key = 'products.available.slugs';
