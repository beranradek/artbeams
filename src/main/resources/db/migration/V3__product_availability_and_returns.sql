-- Sale availability and return period of products, edited at the product in administration.

-- Paid products stay "not available yet" until they are switched on in administration. Free products do not use the column.
ALTER TABLE products ADD COLUMN IF NOT EXISTS available_for_sale boolean NOT NULL DEFAULT FALSE;

-- 30 days for all existing and new products. NULL or 0 = the product cannot be returned.
ALTER TABLE products ADD COLUMN IF NOT EXISTS return_period_days integer DEFAULT 30;
