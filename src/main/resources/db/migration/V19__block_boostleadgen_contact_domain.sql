-- Preserve administrator-configured domains when adding the new blocked sender.
INSERT INTO config (entry_key, entry_value)
VALUES ('contact.blacklistedEmailDomains', 'boostleadgen.com')
ON CONFLICT (entry_key) DO UPDATE
SET entry_value = CASE
    WHEN EXISTS (
        SELECT 1
        FROM regexp_split_to_table(COALESCE(config.entry_value, ''), ',') AS domain(value)
        WHERE lower(trim(trailing '.' FROM trim(leading '@' FROM btrim(domain.value)))) = 'boostleadgen.com'
    ) THEN config.entry_value
    WHEN btrim(COALESCE(config.entry_value, '')) = '' THEN EXCLUDED.entry_value
    ELSE config.entry_value || ',' || EXCLUDED.entry_value
END;
