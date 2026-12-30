-- Confirmation of an e-mail address in the form "let me know when it is released". Texts can be edited in the administration.

-- The identifier of the owner of a code can be an e-mail address, it has up to 254 characters.
ALTER TABLE auth_code ALTER COLUMN user_id TYPE VARCHAR(254);

INSERT INTO email_templates (id, created, created_by, modified, modified_by, template_key, subject, body_html, system_template) VALUES
('email-release-notification-confirmation', now(), 'SYSTEM', now(), 'SYSTEM', 'release-notification-confirmation', 'Potvrďte prosím svůj e-mail', '<p>Dobrý den,</p><p>na webu {{webName}} jste požádali o zprávu, až vyjde e-book {{productTitle}}.</p><p>Potvrďte prosím, že je tento e-mail váš: <a href="{{tokenUrl}}">Potvrdit e-mail</a></p><p>Odkaz platí 2 dny. Pokud jste o zprávu nežádali, nemusíte nic dělat. Bez potvrzení vám nic dalšího nepošlu.</p><p>{{senderName}}</p>', true)
ON CONFLICT (template_key) DO NOTHING;

INSERT INTO localisation (entry_key, entry_value) VALUES
('release-notification.confirmation.title', 'Potvrzení e-mailu'),
('release-notification.confirmation.question', 'Chcete dostat zprávu, až e-book vyjde?'),
('release-notification.confirmation.button', 'Potvrdit'),
('release-notification.confirmation.done', 'Děkuji. Ozvu se, jakmile bude e-book připravený.'),
('release-notification.confirmation.invalid', 'Odkaz už neplatí. Zadejte prosím svůj e-mail na stránce e-booku znovu.')
ON CONFLICT (entry_key) DO NOTHING;
