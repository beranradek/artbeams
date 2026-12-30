-- Message for a person whose address cannot get e-mails (not delivered or marked as spam). A text already edited in the administration stays.
INSERT INTO localisation (entry_key, entry_value) VALUES
('release-notification.confirmation.refused', 'Na tento e-mail vám bohužel nemohu psát. Dřívější zprávy se na něj nepodařilo doručit, nebo byly označeny jako nevyžádané. Zadejte prosím na stránce e-booku jiný e-mail.')
ON CONFLICT (entry_key) DO NOTHING;
