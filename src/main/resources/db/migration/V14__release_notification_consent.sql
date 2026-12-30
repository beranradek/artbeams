-- Consent under the form for a message about the release of a product. A text already edited in the administration stays.
INSERT INTO localisation (entry_key, entry_value) VALUES
('release-notification.consent', '<p><em>Vaše e-mailová adresa je u mě v bezpečí a budu ji na základě vašeho souhlasu zpracovávat podle&nbsp;<a href="/ochrana-osobnich-udaju" target="_blank">zásad ochrany osobních údajů</a>.</em></p><p><em>Stisknutím tlačítka souhlasíte se zasláním zprávy o vydání e-booku a dalších novinek k tématu zdravého životního stylu.</em></p><p><em>Souhlas můžete kdykoli odvolat odhlašovacím odkazem v každém e-mailu.</em></p>')
ON CONFLICT (entry_key) DO NOTHING;
