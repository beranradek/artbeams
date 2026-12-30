-- Formatting of the default e-mails for mail clients that remove the margins of paragraphs: inline styles, the link as a button.
-- The wording is the same. Only release-notification-confirmation had the name of the sender twice in the signature, now it is there once.
-- A body that was edited in the administration stays as it is, only the exact former default body is replaced.

UPDATE email_templates SET modified = now(), modified_by = 'SYSTEM', body_html = '<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0"><tr><td align="center" style="padding:16px">
<!--[if mso]><table role="presentation" width="600" cellpadding="0" cellspacing="0" border="0"><tr><td><![endif]-->
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="max-width:600px"><tr><td align="left" style="font-family:Arial,Helvetica,sans-serif;font-size:16px;line-height:1.5;color:#333333">
<p style="margin:0 0 16px 0">Dobrý den,</p>
<p style="margin:0 0 16px 0">pro obnovu hesla na webu {{webName}} klikněte na tento odkaz:</p>
<table role="presentation" align="center" cellpadding="0" cellspacing="0" border="0" style="margin:0 auto"><tr><td align="center" style="padding:12px 0 28px 0">
<table role="presentation" cellpadding="0" cellspacing="0" border="0"><tr><td align="center" style="background-color:#1a3b5c;border-radius:6px;mso-padding-alt:14px 24px"><a style="display:inline-block;padding:14px 24px;color:#ffffff;font-family:Arial,Helvetica,sans-serif;font-size:16px;font-weight:bold;line-height:1.4;text-align:center;text-decoration:none" href="{{tokenUrl}}">Obnovit heslo</a></td></tr></table>
</td></tr></table>
<p style="margin:0">{{senderName}}</p>
</td></tr></table>
<!--[if mso]></td></tr></table><![endif]-->
</td></tr></table>'
WHERE template_key = 'password-recovery' AND body_html = '<p>Dobrý den,</p><p>pro obnovu hesla na webu {{webName}} klikněte na tento odkaz:</p><p><a href="{{tokenUrl}}">Obnovit heslo</a></p><p>{{senderName}}</p>';

UPDATE email_templates SET modified = now(), modified_by = 'SYSTEM', body_html = '<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0"><tr><td align="center" style="padding:16px">
<!--[if mso]><table role="presentation" width="600" cellpadding="0" cellspacing="0" border="0"><tr><td><![endif]-->
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="max-width:600px"><tr><td align="left" style="font-family:Arial,Helvetica,sans-serif;font-size:16px;line-height:1.5;color:#333333">
<p style="margin:0 0 16px 0">Dobrý den,</p>
<p style="margin:0 0 16px 0">pro nastavení hesla na webu {{webName}} klikněte na tento odkaz:</p>
<table role="presentation" align="center" cellpadding="0" cellspacing="0" border="0" style="margin:0 auto"><tr><td align="center" style="padding:12px 0 28px 0">
<table role="presentation" cellpadding="0" cellspacing="0" border="0"><tr><td align="center" style="background-color:#1a3b5c;border-radius:6px;mso-padding-alt:14px 24px"><a style="display:inline-block;padding:14px 24px;color:#ffffff;font-family:Arial,Helvetica,sans-serif;font-size:16px;font-weight:bold;line-height:1.4;text-align:center;text-decoration:none" href="{{tokenUrl}}">Nastavit heslo</a></td></tr></table>
</td></tr></table>
<p style="margin:0">{{senderName}}</p>
</td></tr></table>
<!--[if mso]></td></tr></table><![endif]-->
</td></tr></table>'
WHERE template_key = 'password-setup' AND body_html = '<p>Dobrý den,</p><p>pro nastavení hesla na webu {{webName}} klikněte na tento odkaz:</p><p><a href="{{tokenUrl}}">Nastavit heslo</a></p><p>{{senderName}}</p>';

UPDATE email_templates SET modified = now(), modified_by = 'SYSTEM', body_html = '<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0"><tr><td align="center" style="padding:16px">
<!--[if mso]><table role="presentation" width="600" cellpadding="0" cellspacing="0" border="0"><tr><td><![endif]-->
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="max-width:600px"><tr><td align="left" style="font-family:Arial,Helvetica,sans-serif;font-size:16px;line-height:1.5;color:#333333">
<p style="margin:0 0 16px 0">Děkujeme za platbu.</p>
<p style="margin:0 0 16px 0">Do členské sekce se přihlásíte zde: <a href="{{memberLoginUrl}}">Přihlásit se</a>.</p>
<p style="margin:0 0 16px 0">Pokud heslo neznáte, nastavte jej zde: <a href="{{forgottenPasswordUrl}}">Nastavit heslo</a>.</p>
<p style="margin:0">{{senderName}}</p>
</td></tr></table>
<!--[if mso]></td></tr></table><![endif]-->
</td></tr></table>'
WHERE template_key = 'member-section-access' AND body_html = '<p>Děkujeme za platbu.</p><p>Do členské sekce se přihlásíte zde: <a href="{{memberLoginUrl}}">Přihlásit se</a>.</p><p>Pokud heslo neznáte, nastavte jej zde: <a href="{{forgottenPasswordUrl}}">Nastavit heslo</a>.</p><p>{{senderName}}</p>';

UPDATE email_templates SET modified = now(), modified_by = 'SYSTEM', body_html = '<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0"><tr><td align="center" style="padding:16px">
<!--[if mso]><table role="presentation" width="600" cellpadding="0" cellspacing="0" border="0"><tr><td><![endif]-->
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="max-width:600px"><tr><td align="left" style="font-family:Arial,Helvetica,sans-serif;font-size:16px;line-height:1.5;color:#333333">
<p style="margin:0 0 16px 0">Dobrý den,</p>
<p style="margin:0 0 16px 0">potvrzujeme vrácení peněz za objednávku {{orderNumber}} na webu {{webName}}. Přístup k produktům z této objednávky byl ukončen a další e-maily k nim už nedostanete.</p>
<p style="margin:0">{{senderName}}</p>
</td></tr></table>
<!--[if mso]></td></tr></table><![endif]-->
</td></tr></table>'
WHERE template_key = 'order-refunded' AND body_html = '<p>Dobrý den,</p><p>potvrzujeme vrácení peněz za objednávku {{orderNumber}} na webu {{webName}}. Přístup k produktům z této objednávky byl ukončen a další e-maily k nim už nedostanete.</p><p>{{senderName}}</p>';

UPDATE email_templates SET modified = now(), modified_by = 'SYSTEM', body_html = '<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0"><tr><td align="center" style="padding:16px">
<!--[if mso]><table role="presentation" width="600" cellpadding="0" cellspacing="0" border="0"><tr><td><![endif]-->
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="max-width:600px"><tr><td align="left" style="font-family:Arial,Helvetica,sans-serif;font-size:16px;line-height:1.5;color:#333333">
<p style="margin:0 0 16px 0">Krásný den,</p>
<p style="margin:0 0 16px 0">na mém webu <a href="{{webUrl}}">{{webUrl}}</a> jste projevili zájem o zprávu, až vyjde e-book {{productTitle}}.</p>
<p style="margin:0 0 16px 0">Tento e-mail Vám zasílám pro potvrzení Vaší e-mailové adresy a Vašeho souhlasu se zasíláním obchodních sdělení a zpracováním Vašich osobních údajů. Abych Vám mohl dát vědět o vydání e-booku a kontaktovat Vás s dalšími novinkami k tématu zdravého životního stylu, budu já{{#senderName}} ({{senderName}}{{#senderAddress}}, {{senderAddress}}{{/senderAddress}}){{/senderName}} v souladu s mými <a href="{{privacyUrl}}">zásadami ochrany osobních údajů</a> zpracovávat Vaši e-mailovou adresu.</p>
<p style="margin:0 0 16px 0">Svůj souhlas prosím potvrďte kliknutím na následující odkaz:</p>
<table role="presentation" align="center" cellpadding="0" cellspacing="0" border="0" style="margin:0 auto"><tr><td align="center" style="padding:12px 0 28px 0">
<table role="presentation" cellpadding="0" cellspacing="0" border="0"><tr><td align="center" style="background-color:#1a3b5c;border-radius:6px;mso-padding-alt:14px 24px"><a style="display:inline-block;padding:14px 24px;color:#ffffff;font-family:Arial,Helvetica,sans-serif;font-size:16px;font-weight:bold;line-height:1.4;text-align:center;text-decoration:none" href="{{confirmationUrl}}">Chci potvrdit souhlas a dostat zprávu o vydání e-booku &gt;&gt;</a></td></tr></table>
</td></tr></table>
<p style="margin:0 0 16px 0">Odkaz platí 2 dny.</p>
<p style="margin:0 0 16px 0">S Vašimi osobními údaji budu nakládat zodpovědně v souladu s platnou českou legislativou a budu je zpracovávat po dobu, kdy budu nabízet mé služby.</p>
<p style="margin:0 0 16px 0">Svůj souhlas mi poskytujete dobrovolně. Můžete ho kdykoli odvolat prostřednictvím odhlašovacího odkazu, který je v každé zaslané zprávě. Máte právo na přístup a opravu údajů, které zpracovávám. Pokud máte pochybnosti o tom, že Vaše údaje zpracovávám v souladu se zákonem, můžete mě požádat o vysvětlení nebo o nápravu závadného stavu, zejména požadovat blokování, provedení opravy, doplnění nebo likvidaci osobních údajů, případně i kompletní výmaz těchto údajů.</p>
<p style="margin:0 0 16px 0">S pozdravem{{#senderName}}<br>{{senderName}}{{#senderAddress}}<br>{{senderAddress}}{{/senderAddress}}{{/senderName}}</p>
<p style="margin:0">Pokud jste se nepřihlašovali, můžete tento e-mail smazat. K odběru novinek nebudete přihlášeni, dokud nepotvrdíte tento souhlas.</p>
</td></tr></table>
<!--[if mso]></td></tr></table><![endif]-->
</td></tr></table>'
WHERE template_key = 'release-notification-confirmation' AND body_html = '<p>Krásný den,</p><p>na mém webu <a href="{{webUrl}}">{{webUrl}}</a> jste projevili zájem o zprávu, až vyjde e-book {{productTitle}}.</p><p>Tento e-mail Vám zasílám pro potvrzení Vaší e-mailové adresy a Vašeho souhlasu se zasíláním obchodních sdělení a zpracováním Vašich osobních údajů. Abych Vám mohl dát vědět o vydání e-booku a kontaktovat Vás s dalšími novinkami k tématu zdravého životního stylu, budu já{{#senderName}} ({{senderName}}{{#senderAddress}}, {{senderAddress}}{{/senderAddress}}){{/senderName}} v souladu s mými <a href="{{privacyUrl}}">zásadami ochrany osobních údajů</a> zpracovávat Vaši e-mailovou adresu.</p><p>Svůj souhlas prosím potvrďte kliknutím na následující odkaz:</p><p><a href="{{confirmationUrl}}">Chci potvrdit souhlas a dostat zprávu o vydání e-booku &gt;&gt;</a></p><p>Odkaz platí 2 dny.</p><p>S Vašimi osobními údaji budu nakládat zodpovědně v souladu s platnou českou legislativou a budu je zpracovávat po dobu, kdy budu nabízet mé služby.</p><p>Svůj souhlas mi poskytujete dobrovolně. Můžete ho kdykoli odvolat prostřednictvím odhlašovacího odkazu, který je v každé zaslané zprávě. Máte právo na přístup a opravu údajů, které zpracovávám. Pokud máte pochybnosti o tom, že Vaše údaje zpracovávám v souladu se zákonem, můžete mě požádat o vysvětlení nebo o nápravu závadného stavu, zejména požadovat blokování, provedení opravy, doplnění nebo likvidaci osobních údajů, případně i kompletní výmaz těchto údajů.</p><p>S pozdravem{{#senderName}}<br>{{senderName}}{{/senderName}}</p>{{#senderName}}<p>{{senderName}}{{#senderAddress}}<br>{{senderAddress}}{{/senderAddress}}</p>{{/senderName}}<p>Pokud jste se nepřihlašovali, můžete tento e-mail smazat. K odběru novinek nebudete přihlášeni, dokud nepotvrdíte tento souhlas.</p>';
