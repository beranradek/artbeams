-- An e-mail address has up to 254 characters. Longer columns need no rewrite of the tables.
ALTER TABLE users ALTER COLUMN login TYPE VARCHAR(254), ALTER COLUMN email TYPE VARCHAR(254);
ALTER TABLE comments ALTER COLUMN email TYPE VARCHAR(254);
ALTER TABLE news_subscription ALTER COLUMN email TYPE VARCHAR(254);
