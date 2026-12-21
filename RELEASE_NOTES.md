# Release Notes

## 1.0.2 — 2026-12-21

Versione correttiva per la linea GovPay 3.10: il cookie di sessione puo' avere un nome proprio, cosi' console e portale pubblicati sullo stesso host non si sovrascrivono la sessione, e con govpay-common-auth 1.0.4 il logout dalla console funziona.

### Correzioni — cookie di sessione configurabile (#183)
- Nuova proprieta' `server.servlet.session.cookie.name` (variabile `SESSION_COOKIE_NAME`, default `JSESSIONID`). Con console-api e portal-api sullo stesso host dietro un reverse proxy i due cookie `JSESSIONID` con `Path=/` coincidevano e il login in un'applicazione chiudeva la sessione dell'altra (`401` o `403`).
- Nome, path e dominio del cookie di sessione valgono anche nel deploy war (`SessionCookieConfigInitializer`).
- Il logout cancella il cookie di sessione con il nome, il path e il dominio configurati e non tocca il `JSESSIONID` di altre applicazioni.

### Correzioni — logout e scritture con sessione (govpay-common-auth 1.0.4)
- Il token CSRF rimandato dalla console Angular con il valore del cookie `XSRF-TOKEN` e' accettato: prima logout e scritture con sessione rispondevano `403` e il logout non invalidava la sessione.

### Compatibilita'
- govpay-common-auth 1.0.4 (era 1.0.3). Nessun cambio di Java, Spring Boot (parent govpay-bom 2.0.6) e govpay-common 2.0.5.
- Senza configurazione il cookie si chiama ancora `JSESSIONID`: nulla cambia per chi pubblica la console da sola.

### Migrazione
- Se sullo stesso host ci sono anche govpay-portal-api o altre applicazioni con il cookie `JSESSIONID` alla radice, impostare un nome proprio, per esempio `SESSION_COOKIE_NAME=GOVPAY_CONSOLE_SESSIONID` (README, "Cookie di sessione con piu' API sullo stesso host").

## 1.0.1 — 2026-12-16

Versione correttiva per la linea GovPay 3.10: risolve le segnalazioni della scansione ZAP e allinea alle regole del core (API Backoffice) le validazioni di anagrafiche e connettori.

### Correzioni — segnalazioni ZAP (#178)
- Un metodo HTTP non supportato (es. GET su `.../credenziali` o `.../password`) risponde 405 `application/problem+json` con l'header `Allow` invece di 500.
- `idEntrata` e `idRuolo` validati con i pattern del core: un valore come `<script>` viene rifiutato con 400 invece di essere salvato.
- `idIntermediario` (11 cifre) e `idStazione` (`<idIntermediario>_<2 cifre>`) con i pattern del core, in creazione, nelle rappresentazioni e nei parametri di percorso.

### Correzioni — validazioni allineate al core (#182)
- Identificativi: `idTipoPendenza` in creazione e nel percorso, `idEntrata` e `idRuolo` anche nel percorso, `inoltro` dei portali del tipo pendenza, `idStazione` del dominio.
- Campi di anagrafica: `codiceContabilita` (da 3 a 138 caratteri senza spazi), `email` e `pec` di domini e unita' operative, `bic` del conto di accredito, `apiKey` App IO fino a 35 caratteri. `codificaIUV` del tipo pendenza ammette 4 cifre come il core. Le regole valgono anche per i PATCH.
- Connettori di intermediario, dominio e applicazione: URL nel formato del core, campi obbligatori quando il connettore e' abilitato (secondo il tipo: email, file system, REST), indirizzi email, tipi pendenza, campi dell'autenticazione, lunghezza delle credenziali. Gli errori rispondono 400 con il campo.

### Compatibilita'
- Nessun cambio di Java, Spring Boot (parent govpay-bom 2.0.6), govpay-common 2.0.5 e govpay-common-auth 1.0.3.
- Richieste che prima venivano accettate ora rispondono 400: identificativi fuori dai pattern del core, keystore e truststore dei connettori diversi da `JKS` (come il core, `PKCS12` non e' piu' accettato), URL con host di un solo carattere, connettori abilitati con configurazione incompleta.
- I dati gia' salvati non cambiano: quelli creati dal core rispettano gia' queste regole.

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
