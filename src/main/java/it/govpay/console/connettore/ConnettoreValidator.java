package it.govpay.console.connettore;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

import it.govpay.console.connettoredominio.ConnettoreDominioCanale;
import it.govpay.console.web.BadRequestException;

/**
 * Validazione della configurazione dei connettori con le stesse regole del core
 * (api-backoffice: {@code ConnettorePagopa*}, {@code ConnettoreNotificaPagamenti*},
 * {@code ConnettoreSend}, {@code Connector}, {@code TipoAutenticazione}).
 *
 * <p>Lavora sulla rappresentazione JSON del DTO, cosi' una sola classe copre tutti
 * i canali. Le violazioni producono 400 con il campo in errore.
 *
 * <p>Differenza voluta rispetto al core: nelle api-console le credenziali
 * (password, chiavi, segreti) si impostano su un endpoint separato, quindi qui si
 * controllano solo i campi di configurazione. Delle credenziali si controlla la
 * lunghezza in {@link #validaCredenziali(JsonNode)}.
 */
public final class ConnettoreValidator {

    /** URL come nel core ({@code https?://...}, controllo su tutta la stringa; tolta la {@code /} ripetuta nella classe). */
    private static final Pattern URL = Pattern.compile(
            "https?:\\/\\/(www\\.)?[-a-zA-Z0-9@:%._\\+~#=]{2,256}\\b([-a-zA-Z0-9@:%_\\+.~#?&/=]*)");
    /**
     * Caratteri ammessi da {@code CostantiValidazione.PATTERN_EMAIL} del core. La
     * struttura del dominio (segmenti separati da un punto) si controlla in
     * {@link #emailValida(String)}, senza gruppi ripetuti nella regex: stessi
     * valori ammessi, niente backtracking ne' stack overflow su input lunghi.
     */
    private static final Pattern EMAIL = Pattern.compile("^[a-zA-Z0-9_.+-]++@[a-zA-Z0-9.-]++$");
    /** {@code CostantiValidazione.PATTERN_ID_TIPO_VERSAMENTO} del core. */
    private static final Pattern ID_TIPO_PENDENZA = Pattern.compile("^[a-zA-Z0-9\\-_\\.]{1,35}$");
    private static final String STAR = "*";
    /** Valori di {@code KeystoreType} del core. */
    private static final Set<String> KEYSTORE_TYPES = Set.of("JKS");
    /** Valori di {@code SslConfigType} del core. */
    private static final Set<String> SSL_TYPES = Set.of("SSL", "SSLv3", "TLS", "TLSv1", "TLSv1.1", "TLSv1.2");
    private static final List<String> CREDENZIALI = List.of(
            "subscriptionKey", "password", "ksPassword", "tsPassword", "ksPKeyPasswd",
            "headerValue", "apiKey", "clientSecret");

    // nomi dei campi
    private static final String ABILITATO = "abilitato";
    private static final String TIPO_AUTENTICAZIONE = "tipoAutenticazione";
    private static final String USERNAME = "username";
    private static final String VERSIONE_ZIP = "versioneZip";
    private static final String FILE_SYSTEM_PATH = "fileSystemPath";
    private static final String AUTH_USERNAME = "auth.username";
    private static final String HEADER_NAME = "headerName";
    private static final String API_ID = "apiId";
    private static final String CLIENT_ID = "clientId";
    private static final String URL_TOKEN_ENDPOINT = "urlTokenEndpoint";
    private static final String TS_LOCATION = "tsLocation";
    private static final String KS_LOCATION = "ksLocation";
    private static final String INTERVALLO_CREAZIONE_TRACCIATO = "intervalloCreazioneTracciato";
    private static final String EMAIL_INDIRIZZI = "emailIndirizzi";
    private static final String EMAIL_ALLEGATO = "emailAllegato";

    private static final int MAX_255 = 255;
    private static final int MAX_4000 = 4000;

    private ConnettoreValidator() {
    }

    /**
     * Connettori dell'intermediario. Abilitato, l'URL e' obbligatorio come nel core
     * ({@code urlRPT} per il connettore pagoPA, {@code url} per gli altri).
     */
    public static void validaIntermediario(JsonNode dto, ConnettoreCanale canale) {
        String campoUrl = canale.isPagopaShape() ? "urlRPT" : "url";
        boolean abilitato = bool(dto, ABILITATO);
        if (abilitato) {
            richiesto(dto, campoUrl);
        }
        url(dto, campoUrl, MAX_255);
        validaAuth(dto.get("auth"), "auth");
    }

    /** Connettori del dominio (notifica pagamenti, Maggioli JPPA, SEND). */
    public static void validaDominio(JsonNode dto, ConnettoreDominioCanale canale) {
        switch (canale) {
            case GOVPAY -> validaNotifica(dto, true, false);
            case MYPIVOT -> {
                validaNotifica(dto, false, true);
                if (bool(dto, ABILITATO)) {
                    richiesto(dto, "codiceIPA");
                    lunghezza(dto, "codiceIPA", MAX_4000);
                }
            }
            case SECIM -> {
                validaNotifica(dto, false, true);
                if (bool(dto, ABILITATO)) {
                    richiesto(dto, "codiceCliente");
                    lunghezza(dto, "codiceCliente", 7);
                    lunghezza(dto, "codiceIstituto", 5);
                }
            }
            case HYPER_SIC_APKAPPA -> validaNotifica(dto, false, true);
            case MAGGIOLI_JPPA -> validaMaggioli(dto);
            case SEND -> {
                richiesto(dto, "url");
                url(dto, "url", MAX_255);
                validaAuth(dto.get("auth"), "auth");
            }
        }
    }

    /**
     * Connettore di integrazione dell'applicazione ({@code Connector} del core):
     * URL nel formato del core e, se abilitato, versione obbligatoria.
     */
    public static void validaIntegrazione(JsonNode dto) {
        url(dto, "url", MAX_255);
        if (bool(dto, ABILITATO)) {
            richiesto(dto, "versione");
        }
        String tipo = text(dto, TIPO_AUTENTICAZIONE);
        if ("BASIC".equals(tipo)) {
            richiesto(dto, USERNAME);
        } else if ("SSL".equals(tipo)) {
            validaSsl(dto, "");
        }
    }

    /** Credenziali: al massimo 255 caratteri ciascuna, come nel core. */
    public static void validaCredenziali(JsonNode credenziali) {
        if (credenziali == null) {
            return;
        }
        for (String campo : CREDENZIALI) {
            lunghezza(credenziali, campo, MAX_255);
        }
    }

    // --- notifica pagamenti (GovPay, MyPivot, Secim, HyperSic APKappa) ---

    private static void validaNotifica(JsonNode dto, boolean govpay, boolean versioneCsv) {
        if (!bool(dto, ABILITATO)) {
            return;
        }
        String tipo = richiesto(dto, "tipoConnettore");
        richiesto(dto, INTERVALLO_CREAZIONE_TRACCIATO);
        if (dto.get(INTERVALLO_CREAZIONE_TRACCIATO).asInt() < 1) {
            throw new BadRequestException(
                    "Il campo 'intervalloCreazioneTracciato' deve essere almeno 1.", INTERVALLO_CREAZIONE_TRACCIATO);
        }
        if (versioneCsv) {
            richiesto(dto, "versioneCsv");
            lunghezza(dto, "versioneCsv", MAX_255);
        }
        switch (tipo) {
            case "EMAIL" -> {
                if (govpay) {
                    richiesto(dto, VERSIONE_ZIP);
                    lunghezza(dto, VERSIONE_ZIP, MAX_255);
                }
                validaEmail(dto);
            }
            case "FILESYSTEM" -> {
                if (govpay) {
                    richiesto(dto, VERSIONE_ZIP);
                    lunghezza(dto, VERSIONE_ZIP, MAX_255);
                }
                richiesto(dto, FILE_SYSTEM_PATH);
                lunghezza(dto, FILE_SYSTEM_PATH, MAX_4000);
            }
            case "REST" -> {
                richiesto(dto, "url");
                url(dto, "url", null);
                richiesto(dto, "versioneApi");
                validaAuth(dto.get("auth"), "auth");
                JsonNode contenuti = dto.get("contenuti");
                if (contenuti == null || !contenuti.isArray() || contenuti.isEmpty()) {
                    throw new BadRequestException("Selezionare almeno un valore per il campo 'contenuti'.", "contenuti");
                }
            }
            default -> {
                // valori ammessi gia' controllati dall'enum dello schema
            }
        }
        validaTipiPendenza(dto);
    }

    private static void validaMaggioli(JsonNode dto) {
        if (bool(dto, ABILITATO)) {
            richiesto(dto, "url");
            JsonNode auth = dto.get("auth");
            if (auth == null || auth.isNull()) {
                throw new BadRequestException("Il campo 'auth' e' obbligatorio.", "auth");
            }
            richiesto(auth, USERNAME, AUTH_USERNAME);
            lunghezza(auth, USERNAME, MAX_255, AUTH_USERNAME);
            if (bool(dto, "inviaTracciatoEsito")) {
                richiesto(dto, FILE_SYSTEM_PATH);
                lunghezza(dto, FILE_SYSTEM_PATH, MAX_4000);
                validaEmail(dto);
            }
        } else {
            JsonNode auth = dto.get("auth");
            if (auth != null && !auth.isNull()) {
                lunghezza(auth, USERNAME, MAX_255, AUTH_USERNAME);
            }
        }
        url(dto, "url", null);
    }

    private static void validaEmail(JsonNode dto) {
        JsonNode indirizzi = dto.get(EMAIL_INDIRIZZI);
        if (indirizzi == null || !indirizzi.isArray() || indirizzi.isEmpty()) {
            throw new BadRequestException("Il campo 'emailIndirizzi' non deve essere vuoto.", EMAIL_INDIRIZZI);
        }
        List<String> valori = new ArrayList<>();
        for (int i = 0; i < indirizzi.size(); i++) {
            String indirizzo = indirizzi.get(i).asString("");
            if (!emailValida(indirizzo)) {
                throw new BadRequestException(
                        "Il campo 'emailIndirizzi' contiene un indirizzo non valido: '" + indirizzo + "'.",
                        "emailIndirizzi[" + i + "]");
            }
            valori.add(indirizzo);
        }
        if (String.join(",", valori).length() > MAX_4000) {
            throw new BadRequestException(
                    "Il campo 'emailIndirizzi' supera i " + MAX_4000 + " caratteri.", EMAIL_INDIRIZZI);
        }
        lunghezza(dto, "emailSubject", MAX_4000);
        if (!dto.hasNonNull(EMAIL_ALLEGATO)) {
            throw new BadRequestException("Il campo 'emailAllegato' e' obbligatorio.", EMAIL_ALLEGATO);
        }
        if (!dto.get(EMAIL_ALLEGATO).asBoolean()) {
            richiesto(dto, "downloadBaseUrl");
            url(dto, "downloadBaseUrl", null);
        }
    }

    private static void validaTipiPendenza(JsonNode dto) {
        JsonNode tipi = dto.get("tipiPendenza");
        if (tipi == null || !tipi.isArray() || tipi.isEmpty()) {
            throw new BadRequestException("Indicare almeno un valore nel campo 'tipiPendenza'.", "tipiPendenza");
        }
        for (int i = 0; i < tipi.size(); i++) {
            String id = tipi.get(i).asString("");
            if (!STAR.equals(id) && !ID_TIPO_PENDENZA.matcher(id).matches()) {
                throw new BadRequestException(
                        "Il campo 'tipiPendenza' contiene un identificativo non valido: '" + id + "'.",
                        "tipiPendenza[" + i + "]");
            }
        }
    }

    // --- autenticazione ---

    /**
     * Campi di configurazione richiesti per ciascun tipo di autenticazione, come
     * {@code TipoAutenticazione.validate()} del core (le credenziali sono a parte).
     */
    private static void validaAuth(JsonNode auth, String prefisso) {
        if (auth == null || auth.isNull()) {
            return;
        }
        String p = prefisso + ".";
        switch (text(auth, TIPO_AUTENTICAZIONE) == null ? "NONE" : text(auth, TIPO_AUTENTICAZIONE)) {
            case "HTTPBASIC" -> richiesto(auth, USERNAME, p + USERNAME);
            case "HEADER" -> richiesto(auth, HEADER_NAME, p + HEADER_NAME);
            case "APIKEY" -> richiesto(auth, API_ID, p + API_ID);
            case "OAUTH2" -> {
                richiesto(auth, CLIENT_ID, p + CLIENT_ID);
                richiesto(auth, URL_TOKEN_ENDPOINT, p + URL_TOKEN_ENDPOINT);
                url(auth, URL_TOKEN_ENDPOINT, null, p + URL_TOKEN_ENDPOINT);
            }
            case "SSL" -> validaSsl(auth, p);
            default -> {
                // NONE: nessun campo richiesto
            }
        }
        for (String campo : List.of(USERNAME, HEADER_NAME, API_ID, CLIENT_ID, "scope",
                KS_LOCATION, TS_LOCATION)) {
            lunghezza(auth, campo, MAX_255, p + campo);
        }
    }

    private static void validaSsl(JsonNode node, String p) {
        String sslTipo = richiesto(node, "sslTipo", p + "sslTipo");
        richiesto(node, TS_LOCATION, p + TS_LOCATION);
        valoreAmmesso(node, "tsType", KEYSTORE_TYPES, p + "tsType");
        valoreAmmesso(node, "sslType", SSL_TYPES, p + "sslType");
        if ("CLIENT".equals(sslTipo)) {
            richiesto(node, KS_LOCATION, p + KS_LOCATION);
            valoreAmmesso(node, "ksType", KEYSTORE_TYPES, p + "ksType");
        }
    }

    // --- primitive ---

    /**
     * Come {@code ^[a-zA-Z0-9_.+-]+@[a-zA-Z0-9-]+(\\.[a-zA-Z0-9-]+)*$} del core: dominio
     * senza punto iniziale o finale e senza due punti di seguito.
     */
    static boolean emailValida(String indirizzo) {
        if (!EMAIL.matcher(indirizzo).matches()) {
            return false;
        }
        String dominio = indirizzo.substring(indirizzo.indexOf('@') + 1);
        return !dominio.startsWith(".") && !dominio.endsWith(".") && !dominio.contains("..");
    }

    private static String richiesto(JsonNode node, String campo) {
        return richiesto(node, campo, campo);
    }

    private static String richiesto(JsonNode node, String campo, String nome) {
        JsonNode v = node.get(campo);
        if (v == null || v.isNull() || (v.isString() && v.asString().isBlank())) {
            throw new BadRequestException("Il campo '" + nome + "' e' obbligatorio.", nome);
        }
        return v.asString();
    }

    private static void valoreAmmesso(JsonNode node, String campo, Set<String> ammessi, String nome) {
        String v = richiesto(node, campo, nome);
        if (!ammessi.contains(v)) {
            throw new BadRequestException(
                    "Valore non ammesso per il campo '" + nome + "': '" + v + "'. Valori ammessi: " + ammessi + ".",
                    nome);
        }
    }

    private static void lunghezza(JsonNode node, String campo, int max) {
        lunghezza(node, campo, max, campo);
    }

    private static void lunghezza(JsonNode node, String campo, int max, String nome) {
        String v = text(node, campo);
        if (v != null && v.length() > max) {
            throw new BadRequestException("Il campo '" + nome + "' supera i " + max + " caratteri.", nome);
        }
    }

    private static void url(JsonNode node, String campo, Integer max) {
        url(node, campo, max, campo);
    }

    private static void url(JsonNode node, String campo, Integer max, String nome) {
        String v = text(node, campo);
        if (v == null) {
            return;
        }
        if (!URL.matcher(v).matches()) {
            throw new BadRequestException("Il campo '" + nome + "' non contiene una URL valida.", nome);
        }
        if (max != null && v.length() > max) {
            throw new BadRequestException("Il campo '" + nome + "' supera i " + max + " caratteri.", nome);
        }
    }

    private static boolean bool(JsonNode node, String campo) {
        JsonNode v = node.get(campo);
        return v != null && v.asBoolean(false);
    }

    private static String text(JsonNode node, String campo) {
        JsonNode v = node == null ? null : node.get(campo);
        return v == null || v.isNull() ? null : v.asString();
    }
}
