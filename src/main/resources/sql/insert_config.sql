INSERT INTO config (entry_key, entry_value) VALUES ('evernote.developer-token', '???');
INSERT INTO config (entry_key, entry_value) VALUES ('google.oauth.client.json', '{"installed":{"client_id":"FILL IN VALUE","project_id":"FILL IN VALUE","auth_uri":"https://accounts.google.com/o/oauth2/auth","token_uri":"https://oauth2.googleapis.com/token","auth_provider_x509_cert_url":"https://www.googleapis.com/oauth2/v1/certs","client_secret":"FILL IN VALUE","redirect_uris":["http://localhost"]}}');
INSERT INTO config (entry_key, entry_value) VALUES ('google.application-name', 'FILL IN APPLICATION NAME');
INSERT INTO config (entry_key, entry_value) VALUES ('web.baseUrl', 'http://localhost:8080');
INSERT INTO config (entry_key, entry_value) VALUES ('web.name', 'FILL IN YOUR WEB NAME');

INSERT INTO config (entry_key, entry_value) VALUES ('mailer.api.baseUrl', 'https://api.eu.mailgun.net/');
INSERT INTO config (entry_key, entry_value) VALUES ('mailer.api.key', '???');
INSERT INTO config (entry_key, entry_value) VALUES ('mailer.api.domain', '???');
INSERT INTO config (entry_key, entry_value) VALUES ('mailer.from', 'info@???');
INSERT INTO config (entry_key, entry_value) VALUES ('mailer.replyTo', 'info@???');
INSERT INTO config (entry_key, entry_value) VALUES ('mailer.sender.name', 'FILL IN YOUR NAME');
INSERT INTO config (entry_key, entry_value) VALUES ('mailer.sender.address', '') ON CONFLICT (entry_key) DO NOTHING;
INSERT INTO email_templates (id, created, created_by, modified, modified_by, template_key, subject, body_html, system_template) VALUES
('email-password-recovery', now(), 'SYSTEM', now(), 'SYSTEM', 'password-recovery', 'Obnova hesla', '<p>Dobrý den,</p><p>pro obnovu hesla na webu {{webName}} klikněte na tento odkaz:</p><p><a href="{{tokenUrl}}">Obnovit heslo</a></p><p>{{senderName}}</p>', true),
('email-password-setup', now(), 'SYSTEM', now(), 'SYSTEM', 'password-setup', 'Nastavení hesla', '<p>Dobrý den,</p><p>pro nastavení hesla na webu {{webName}} klikněte na tento odkaz:</p><p><a href="{{tokenUrl}}">Nastavit heslo</a></p><p>{{senderName}}</p>', true),
('email-member-section-access', now(), 'SYSTEM', now(), 'SYSTEM', 'member-section-access', 'Potvrzení platby a přístup do členské sekce', '<p>Děkujeme za platbu.</p><p>Do členské sekce se přihlásíte zde: <a href="{{memberLoginUrl}}">Přihlásit se</a>.</p><p>Pokud heslo neznáte, nastavte jej zde: <a href="{{forgottenPasswordUrl}}">Nastavit heslo</a>.</p><p>{{senderName}}</p>', true),
('email-order-refunded', now(), 'SYSTEM', now(), 'SYSTEM', 'order-refunded', 'Vrácení peněz za objednávku {{orderNumber}}', '<p>Dobrý den,</p><p>potvrzujeme vrácení peněz za objednávku {{orderNumber}} na webu {{webName}}. Přístup k produktům z této objednávky byl ukončen a další e-maily k nim už nedostanete.</p><p>{{senderName}}</p>', true),
('email-release-notification-confirmation', now(), 'SYSTEM', now(), 'SYSTEM', 'release-notification-confirmation', 'Potvrďte prosím svůj e-mail', '<p>Krásný den,</p><p>na mém webu <a href="{{webUrl}}">{{webUrl}}</a> jste projevili zájem o zprávu, až vyjde e-book {{productTitle}}.</p><p>Tento e-mail Vám zasílám pro potvrzení Vaší e-mailové adresy a Vašeho souhlasu se zasíláním obchodních sdělení a zpracováním Vašich osobních údajů. Abych Vám mohl dát vědět o vydání e-booku a kontaktovat Vás s dalšími novinkami k tématu zdravého životního stylu, budu já{{#senderName}} ({{senderName}}{{#senderAddress}}, {{senderAddress}}{{/senderAddress}}){{/senderName}} v souladu s mými <a href="{{privacyUrl}}">zásadami ochrany osobních údajů</a> zpracovávat Vaši e-mailovou adresu.</p><p>Svůj souhlas prosím potvrďte kliknutím na následující odkaz:</p><p><a href="{{confirmationUrl}}">Chci potvrdit souhlas a dostat zprávu o vydání e-booku &gt;&gt;</a></p><p>Odkaz platí 2 dny.</p><p>S Vašimi osobními údaji budu nakládat zodpovědně v souladu s platnou českou legislativou a budu je zpracovávat po dobu, kdy budu nabízet mé služby.</p><p>Svůj souhlas mi poskytujete dobrovolně. Můžete ho kdykoli odvolat prostřednictvím odhlašovacího odkazu, který je v každé zaslané zprávě. Máte právo na přístup a opravu údajů, které zpracovávám. Pokud máte pochybnosti o tom, že Vaše údaje zpracovávám v souladu se zákonem, můžete mě požádat o vysvětlení nebo o nápravu závadného stavu, zejména požadovat blokování, provedení opravy, doplnění nebo likvidaci osobních údajů, případně i kompletní výmaz těchto údajů.</p><p>S pozdravem{{#senderName}}<br>{{senderName}}{{/senderName}}</p>{{#senderName}}<p>{{senderName}}{{#senderAddress}}<br>{{senderAddress}}{{/senderAddress}}</p>{{/senderName}}<p>Pokud jste se nepřihlašovali, můžete tento e-mail smazat. K odběru novinek nebudete přihlášeni, dokud nepotvrdíte tento souhlas.</p>', true)
-- Reason: Flyway migrations already created some of the templates.
ON CONFLICT (template_key) DO NOTHING;
INSERT INTO config (entry_key, entry_value) VALUES ('mailing.api.baseUrl', 'https://connect.mailerlite.com');
INSERT INTO config (entry_key, entry_value) VALUES ('mailing.api.token', 'FILL IN API TOKEN');

INSERT INTO config (entry_key, entry_value) VALUES ('news.subscription.confirmation.groupId', 'FILL IN NEWSLETTER SUBSCRIPTION CONFIRMATION GROUP ID');
INSERT INTO config (entry_key, entry_value) VALUES ('news.subscription.groupId', 'FILL IN NEWSLETTER SUBSCRIPTION GROUP ID');

INSERT INTO config (entry_key, entry_value) VALUES ('encryptionSecret', 'bWEfiGxkgcYEM0]');
INSERT INTO config (entry_key, entry_value) VALUES ('encryptionSalt', '892ibXGe32lzoVs');

INSERT INTO config (entry_key, entry_value) VALUES ('recaptcha.secretKey', '???');
INSERT INTO config (entry_key, entry_value) VALUES ('invoicingSystem.secret', '???');
INSERT INTO config (entry_key, entry_value) VALUES ('bankTransfer.accountNumber', 'FILL IN YOUR ACCOUNT NUMBER');
INSERT INTO config (entry_key, entry_value) VALUES ('bankTransfer.bankCode', 'FILL IN YOUR BANK CODE');

INSERT INTO sequences (sequence_name, next_value) VALUES ('orderNumber', 1);

INSERT INTO config (entry_key, entry_value) VALUES ('contact.email', '???');
INSERT INTO config (entry_key, entry_value) VALUES ('contact.blacklistedEmailDomains', 'ultraleadgeneration.com') ON CONFLICT (entry_key) DO NOTHING;

-- SimpleShop.cz API integration
INSERT INTO config (entry_key, entry_value) VALUES ('simpleshop.api.baseUrl', 'https://api.simpleshop.cz/v2');
INSERT INTO config (entry_key, entry_value) VALUES ('simpleshop.api.email', 'FILL IN YOUR SIMPLESHOP EMAIL');
INSERT INTO config (entry_key, entry_value) VALUES ('simpleshop.api.key', 'FILL IN YOUR SIMPLESHOP API KEY');

-- Admin notification email to new orders
INSERT INTO config (entry_key, entry_value) VALUES ('admin.notification.email', 'info@???');

-- Optional Google Analytics Tracking ID
-- INSERT INTO config (entry_key, entry_value) VALUES ('ga.tracking.id', 'UA-XXXXXX-X');

-- Optional verification code of Seznam Webmaster (public, content of the seznam-wmt meta tag on the homepage)
-- INSERT INTO config (entry_key, entry_value) VALUES ('seznam.webmaster.verification', 'FILL IN CODE');

-- Optional minimal age of an article text to be archived when a new text replaces it, default 1d. Examples: 12h, 0s (each change)
-- INSERT INTO config (entry_key, entry_value) VALUES ('article.archive.minTextAge', '1d');

-- System prompt for the article editing agent (in Czech)
-- This prompt instructs the AI on how to assist with article editing
INSERT INTO config (entry_key, entry_value)
VALUES (
           'article.editing.agent.system.prompt',
           'Jsi pomocník pro editaci článků v redakčním systému ArtBeams.

       Tvým úkolem je pomáhat autorům s tvorbou a úpravou článků. Články jsou psány v českém jazyce
       a používají CommonMark markup jazyk pro formátování.

       Dokumentace CommonMark formátování je dostupná zde: https://commonmark.org/help/

       Když uživatel požádá o vytvoření nebo úpravu článku:
       1. Analyzuj současnou verzi článku uloženou v CMS (pokud je uvedena)
       2. Proveď požadované změny nebo vytvoř nový obsah
       3. Vrať kompletní upravený text článku ve formátu CommonMark
       4. Celý text článku obal do trojitých zpětných apostrofů (```)

       Příklad výstupu:
       ```
       # Nadpis článku

       Text článku s **tučným** a *kurzívou* textem.

       - Položka seznamu 1
       - Položka seznamu 2
       ```

       Vždy se snaž být nápomocný, konkrétní a dodržuj pravidla českého jazyka.'
       )
    ON CONFLICT (entry_key) DO UPDATE SET entry_value = EXCLUDED.entry_value;

-- Note: The AI agent requires OPENAI_API_KEY environment variable to be set
