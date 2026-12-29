-- Texts of readers about a product, shown on its page. They are written only in the administration: a migration must not contain
-- names and texts of real people.
CREATE TABLE IF NOT EXISTS testimonials (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    created timestamp NOT NULL,
    created_by VARCHAR(40) NOT NULL,
    modified timestamp NOT NULL,
    modified_by VARCHAR(40) NOT NULL,
    product_id VARCHAR(40) NOT NULL,
    author_name VARCHAR(128) NOT NULL,
    text TEXT NOT NULL,
    photo VARCHAR(255) DEFAULT NULL,
    published boolean NOT NULL DEFAULT TRUE,
    sort_order integer NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_testimonials_product_sort ON testimonials (product_id, sort_order);
