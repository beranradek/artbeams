-- MailerLite group for visitors who want a message when the product is released. NULL = the page of the product has no such form.
ALTER TABLE products ADD COLUMN IF NOT EXISTS waitlist_mailing_group_id VARCHAR(128) DEFAULT NULL;
