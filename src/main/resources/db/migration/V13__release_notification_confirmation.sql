-- Confirmation of an e-mail address in the form "let me know when it is released". Texts can be edited in the administration.

-- The identifier of the owner of a code can be an e-mail address, it has up to 254 characters.
ALTER TABLE auth_code ALTER COLUMN user_id TYPE VARCHAR(254);

-- The confirmation is also written to consents, with the same address.
ALTER TABLE consents ALTER COLUMN login TYPE VARCHAR(254);

-- Postal address of the sender for e-mail templates ({{senderAddress}}). Fill it in the administration, an empty one is left out.
INSERT INTO config (entry_key, entry_value) VALUES ('mailer.sender.address', '') ON CONFLICT (entry_key) DO NOTHING;

INSERT INTO email_templates (id, created, created_by, modified, modified_by, template_key, subject, body_html, system_template) VALUES
('email-release-notification-confirmation', now(), 'SYSTEM', now(), 'SYSTEM', 'release-notification-confirmation', 'Potvrďte prosím svůj e-mail', '<p>Krásný den,</p><p>na mém webu <a href="{{webUrl}}">{{webUrl}}</a> jste projevili zájem o zprávu, až vyjde e-book {{productTitle}}.</p><p>Tento e-mail Vám zasílám pro potvrzení Vaší e-mailové adresy a Vašeho souhlasu se zasíláním obchodních sdělení a zpracováním Vašich osobních údajů. Abych Vám mohl dát vědět o vydání e-booku a kontaktovat Vás s dalšími novinkami k tématu zdravého životního stylu, budu já{{#senderName}} ({{senderName}}{{#senderAddress}}, {{senderAddress}}{{/senderAddress}}){{/senderName}} v souladu s mými <a href="{{privacyUrl}}">zásadami ochrany osobních údajů</a> zpracovávat Vaši e-mailovou adresu.</p><p>Svůj souhlas prosím potvrďte kliknutím na následující odkaz:</p><p><a href="{{confirmationUrl}}">Chci potvrdit souhlas a dostat zprávu o vydání e-booku &gt;&gt;</a></p><p>Odkaz platí 2 dny.</p><p>S Vašimi osobními údaji budu nakládat zodpovědně v souladu s platnou českou legislativou a budu je zpracovávat po dobu, kdy budu nabízet mé služby.</p><p>Svůj souhlas mi poskytujete dobrovolně. Můžete ho kdykoli odvolat prostřednictvím odhlašovacího odkazu, který je v každé zaslané zprávě. Máte právo na přístup a opravu údajů, které zpracovávám. Pokud máte pochybnosti o tom, že Vaše údaje zpracovávám v souladu se zákonem, můžete mě požádat o vysvětlení nebo o nápravu závadného stavu, zejména požadovat blokování, provedení opravy, doplnění nebo likvidaci osobních údajů, případně i kompletní výmaz těchto údajů.</p><p>S pozdravem{{#senderName}}<br>{{senderName}}{{/senderName}}</p>{{#senderName}}<p>{{senderName}}{{#senderAddress}}<br>{{senderAddress}}{{/senderAddress}}</p>{{/senderName}}<p>Pokud jste se nepřihlašovali, můžete tento e-mail smazat. K odběru novinek nebudete přihlášeni, dokud nepotvrdíte tento souhlas.</p>', true)
ON CONFLICT (template_key) DO NOTHING;

INSERT INTO localisation (entry_key, entry_value) VALUES
('release-notification.confirmation.title', 'Potvrzení e-mailu'),
('release-notification.confirmation.question', 'Chcete dostat zprávu, až e-book vyjde?'),
('release-notification.confirmation.button', 'Potvrdit souhlas'),
('release-notification.confirmation.done', 'Děkuji. Ozvu se, jakmile bude e-book připravený.'),
('release-notification.confirmation.invalid', 'Odkaz už neplatí. Zadejte prosím svůj e-mail na stránce e-booku znovu.')
ON CONFLICT (entry_key) DO NOTHING;
