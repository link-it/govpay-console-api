# Release Notes

## 1.0.0 — 2026-12-11

Prima versione stabile di GovPay Console API, le API REST di backend della console di gestione ([govpay-console](https://github.com/link-it/govpay-console)) per la linea GovPay 3.10. Sostituisce le API Backoffice del core (#2) e lavora direttamente sul database di GovPay.

### Novita' — API della console
- Autenticazione e profilo dell'operatore (Basic e FORM di default, gli altri metodi di govpay-common-auth da configurazione), con le ACL ereditate dai ruoli (#122) e le preferenze dell'operatore (#80).
- Pendenze: ricerca, dettaglio, stampa dell'avviso PDF tramite govpay-stampe-api; caricamento massivo di tracciati JSON e CSV.
- Ricevute: ricerca, RPT e RT, caricamento manuale di una RT e recupero puntuale da pagoPA (#59); stampa della ricevuta PDF.
- Rendicontazioni e riconciliazioni, con stato di rendicontazione, rendicontazione e riconciliazione per singola voce (#119).
- Giornale degli Eventi (tramite govpay-gde-api), anagrafiche con controllo delle ACL sulle modifiche (#81), dati pagoPA (enti creditori e IBAN), impostazioni generali.
- Operazioni: catalogo dei batch, avvio manuale ed esecuzioni.
- Metriche SLA pagoPA lette da Prometheus (#36).
- Audit delle operazioni di scrittura e delle consultazioni dei dati sensibili nella tabella `gp_audit`.

### Correzioni — avvisi e ricevute PDF
- Data di scadenza dell'avviso con la stessa precedenza del core (govpay#898): `nascondiDataScadenzaAvviso`, `dataScandenzaAvviso`, `dataValidita`, `dataScadenza`, poi data di creazione piu' `govpay.stampe.giorni-validita-pendenza` (#171).
- Dicitura «oppure sul sito di <ente>» dell'avviso da configurazione con `govpay.stampe.pay-on-website` (#169).
- Loghi della ricevuta PDF inviati a govpay-stampe come immagine binaria: la stampa non fallisce piu' con il logo in data URI (#165).
- Logo del dominio: verifica di stampabilita' al caricamento e gestione dei loghi SVG gia' in archivio (#124).
- Pool Hikari con isolamento READ_COMMITTED e variabile del timeout corretta (#146).
- Causale del versamento letta in chiaro, senza decodifica (#161, govpay#929).

### Compatibilita'
- Java 21, Spring Boot 4.1.3 (parent govpay-bom 2.0.6), govpay-common 2.0.5, govpay-common-auth 1.0.3.
- Database di GovPay alla patch 3.10.0 o successiva (con la conversione della causale di govpay#929).
- govpay-stampe-api della linea 3.10.x (loghi della ricevuta come campi binari).

### Database
- Tabelle proprie `pagopa_ec_cache`, `pagopa_iban_cache` e `rt_recuperi`, create da `console-api-schema.sql` del pacchetto `sql.zip`, da applicare dopo lo schema del core.

### Docker
- Immagine [linkitaly/govpay-console-api](https://hub.docker.com/r/linkitaly/govpay-console-api), API sulla porta 8080 e actuator sulla 9090; configurazione con le variabili `GOVPAY_*` descritte nel README.
