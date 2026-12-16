package it.govpay.console.connettore;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import it.govpay.console.connettoredominio.ConnettoreDominioCanale;
import it.govpay.console.web.BadRequestException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Regole del core sui connettori (#182): campi obbligatori se abilitato, URL,
 * email, tipi pendenza, autenticazione.
 */
class ConnettoreValidatorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static JsonNode json(String s) {
        return JSON.readTree(s);
    }

    private static void campoInErrore(Runnable r, String campo) {
        assertThatThrownBy(r::run)
                .isInstanceOf(BadRequestException.class)
                .extracting(e -> ((BadRequestException) e).getField())
                .isEqualTo(campo);
    }

    // --- intermediario ---

    @Test
    void intermediarioAbilitatoSenzaUrlRifiutato() {
        campoInErrore(() -> ConnettoreValidator.validaIntermediario(
                json("{\"abilitato\":true}"), ConnettoreCanale.ACA), "url");
        campoInErrore(() -> ConnettoreValidator.validaIntermediario(
                json("{\"abilitato\":true}"), ConnettoreCanale.PAGOPA), "urlRPT");
    }

    @Test
    void intermediarioDisabilitatoSenzaUrlAccettato() {
        assertThatCode(() -> ConnettoreValidator.validaIntermediario(
                json("{\"abilitato\":false}"), ConnettoreCanale.ACA)).doesNotThrowAnyException();
    }

    @Test
    void urlNonConformeAlCoreRifiutata() {
        campoInErrore(() -> ConnettoreValidator.validaIntermediario(
                json("{\"abilitato\":true,\"url\":\"ftp://host.example.org\"}"), ConnettoreCanale.GPD), "url");
        campoInErrore(() -> ConnettoreValidator.validaIntermediario(
                json("{\"abilitato\":true,\"url\":\"https://x\"}"), ConnettoreCanale.GPD), "url");
    }

    @Test
    void urlOltre255CaratteriRifiutata() {
        String url = "https://host.example.org/" + "a".repeat(240);
        campoInErrore(() -> ConnettoreValidator.validaIntermediario(
                json("{\"abilitato\":true,\"url\":\"" + url + "\"}"), ConnettoreCanale.FR), "url");
    }

    // --- autenticazione ---

    @Test
    void autenticazioneBasicSenzaUsernameRifiutata() {
        campoInErrore(() -> ConnettoreValidator.validaIntermediario(json(
                "{\"abilitato\":true,\"url\":\"https://aca.example.org\",\"auth\":{\"tipoAutenticazione\":\"HTTPBASIC\"}}"),
                ConnettoreCanale.ACA), "auth.username");
    }

    @Test
    void autenticazioneSslClientRichiedeKeystoreJks() {
        String base = "{\"abilitato\":true,\"url\":\"https://aca.example.org\",\"auth\":{\"tipoAutenticazione\":\"SSL\","
                + "\"sslTipo\":\"CLIENT\",\"tsLocation\":\"/ts\",\"tsType\":\"JKS\",\"sslType\":\"TLSv1.2\"";
        campoInErrore(() -> ConnettoreValidator.validaIntermediario(json(base + "}}"), ConnettoreCanale.ACA),
                "auth.ksLocation");
        campoInErrore(() -> ConnettoreValidator.validaIntermediario(
                json(base + ",\"ksLocation\":\"/ks\",\"ksType\":\"PKCS12\"}}"), ConnettoreCanale.ACA), "auth.ksType");
        assertThatCode(() -> ConnettoreValidator.validaIntermediario(
                json(base + ",\"ksLocation\":\"/ks\",\"ksType\":\"JKS\"}}"), ConnettoreCanale.ACA))
                .doesNotThrowAnyException();
    }

    @Test
    void autenticazioneSslConProtocolloNonAmmessoRifiutata() {
        campoInErrore(() -> ConnettoreValidator.validaIntermediario(json(
                "{\"abilitato\":true,\"url\":\"https://aca.example.org\",\"auth\":{\"tipoAutenticazione\":\"SSL\","
                        + "\"sslTipo\":\"SERVER\",\"tsLocation\":\"/ts\",\"tsType\":\"JKS\",\"sslType\":\"TLSv9\"}}"),
                ConnettoreCanale.ACA), "auth.sslType");
    }

    @Test
    void autenticazioneOauth2RichiedeClientIdEUrlToken() {
        campoInErrore(() -> ConnettoreValidator.validaIntermediario(json(
                "{\"abilitato\":true,\"url\":\"https://aca.example.org\",\"auth\":{\"tipoAutenticazione\":\"OAUTH2\","
                        + "\"urlTokenEndpoint\":\"https://token.example.org\"}}"),
                ConnettoreCanale.ACA), "auth.clientId");
    }

    // --- dominio: notifica pagamenti ---

    private static final String MYPIVOT_EMAIL = "{\"abilitato\":true,\"tipoConnettore\":\"EMAIL\","
            + "\"intervalloCreazioneTracciato\":24,\"versioneCsv\":\"1.0\",\"codiceIPA\":\"IPA1\","
            + "\"emailAllegato\":true,\"tipiPendenza\":[\"*\"]";

    @Test
    void notificaEmailCompletaAccettata() {
        assertThatCode(() -> ConnettoreValidator.validaDominio(
                json(MYPIVOT_EMAIL + ",\"emailIndirizzi\":[\"a@b.it\"]}"), ConnettoreDominioCanale.MYPIVOT))
                .doesNotThrowAnyException();
    }

    @Test
    void notificaEmailSenzaIndirizziRifiutata() {
        campoInErrore(() -> ConnettoreValidator.validaDominio(json(MYPIVOT_EMAIL + "}"),
                ConnettoreDominioCanale.MYPIVOT), "emailIndirizzi");
    }

    @Test
    void notificaEmailConIndirizzoNonValidoRifiutata() {
        campoInErrore(() -> ConnettoreValidator.validaDominio(
                json(MYPIVOT_EMAIL + ",\"emailIndirizzi\":[\"a@b.it\",\"non-una-mail\"]}"),
                ConnettoreDominioCanale.MYPIVOT), "emailIndirizzi[1]");
    }

    @Test
    void emailValidaComeIlPatternDelCore() {
        java.util.regex.Pattern core = java.util.regex.Pattern.compile("^[a-zA-Z0-9_.+-]+@[a-zA-Z0-9-]+(\\.[a-zA-Z0-9-]+)*$");
        for (String s : new String[] {"a@b", "a@b.it", "a.b+c_d-e@x-y.z.it", "a@b..it", "a@.b", "a@b.", "a@",
                "@b.it", "a@@b", "a@b@c", "a b@c.it", "a@b_c.it", ".a@b.it", "a@-b-.it", "a@b.c-"}) {
            org.assertj.core.api.Assertions.assertThat(ConnettoreValidator.emailValida(s))
                    .as(s).isEqualTo(core.matcher(s).matches());
        }
    }

    @Test
    void notificaEmailConIndirizzoMoltoLungoRifiutataSenzaStackOverflow() {
        String lungo = "a@" + "b.".repeat(20_000) + "it";
        campoInErrore(() -> ConnettoreValidator.validaDominio(
                json(MYPIVOT_EMAIL + ",\"emailIndirizzi\":[\"" + lungo + "\"]}"),
                ConnettoreDominioCanale.MYPIVOT), "emailIndirizzi");
    }

    @Test
    void notificaEmailSenzaAllegatoRichiedeDownloadBaseUrl() {
        String body = MYPIVOT_EMAIL.replace("\"emailAllegato\":true", "\"emailAllegato\":false")
                + ",\"emailIndirizzi\":[\"a@b.it\"]}";
        campoInErrore(() -> ConnettoreValidator.validaDominio(json(body), ConnettoreDominioCanale.MYPIVOT),
                "downloadBaseUrl");
    }

    @Test
    void notificaSenzaTipiPendenzaRifiutata() {
        String body = MYPIVOT_EMAIL.replace(",\"tipiPendenza\":[\"*\"]", "") + ",\"emailIndirizzi\":[\"a@b.it\"]}";
        campoInErrore(() -> ConnettoreValidator.validaDominio(json(body), ConnettoreDominioCanale.MYPIVOT),
                "tipiPendenza");
    }

    @Test
    void notificaConTipoPendenzaNonValidoRifiutata() {
        String body = MYPIVOT_EMAIL.replace("[\"*\"]", "[\"TARI\",\"TA RI\"]") + ",\"emailIndirizzi\":[\"a@b.it\"]}";
        campoInErrore(() -> ConnettoreValidator.validaDominio(json(body), ConnettoreDominioCanale.MYPIVOT),
                "tipiPendenza[1]");
    }

    @Test
    void notificaConIntervalloZeroRifiutata() {
        String body = MYPIVOT_EMAIL.replace("24", "0") + ",\"emailIndirizzi\":[\"a@b.it\"]}";
        campoInErrore(() -> ConnettoreValidator.validaDominio(json(body), ConnettoreDominioCanale.MYPIVOT),
                "intervalloCreazioneTracciato");
    }

    @Test
    void myPivotSenzaCodiceIpaRifiutato() {
        String body = MYPIVOT_EMAIL.replace(",\"codiceIPA\":\"IPA1\"", "") + ",\"emailIndirizzi\":[\"a@b.it\"]}";
        campoInErrore(() -> ConnettoreValidator.validaDominio(json(body), ConnettoreDominioCanale.MYPIVOT),
                "codiceIPA");
    }

    @Test
    void secimConCodiceClienteOltre7CaratteriRifiutato() {
        String body = "{\"abilitato\":true,\"tipoConnettore\":\"FILESYSTEM\",\"intervalloCreazioneTracciato\":1,"
                + "\"versioneCsv\":\"1.0\",\"fileSystemPath\":\"/tmp\",\"tipiPendenza\":[\"*\"],"
                + "\"codiceCliente\":\"12345678\"}";
        campoInErrore(() -> ConnettoreValidator.validaDominio(json(body), ConnettoreDominioCanale.SECIM),
                "codiceCliente");
    }

    @Test
    void govpayRestSenzaContenutiRifiutato() {
        String body = "{\"abilitato\":true,\"tipoConnettore\":\"REST\",\"intervalloCreazioneTracciato\":1,"
                + "\"url\":\"https://rest.example.org\",\"versioneApi\":\"REST v1\",\"tipiPendenza\":[\"*\"]}";
        campoInErrore(() -> ConnettoreValidator.validaDominio(json(body), ConnettoreDominioCanale.GOVPAY),
                "contenuti");
    }

    @Test
    void govpayFilesystemRichiedeVersioneZip() {
        String body = "{\"abilitato\":true,\"tipoConnettore\":\"FILESYSTEM\",\"intervalloCreazioneTracciato\":1,"
                + "\"fileSystemPath\":\"/tmp\",\"tipiPendenza\":[\"*\"]}";
        campoInErrore(() -> ConnettoreValidator.validaDominio(json(body), ConnettoreDominioCanale.GOVPAY),
                "versioneZip");
    }

    @Test
    void notificaDisabilitataNonRichiedeNulla() {
        assertThatCode(() -> ConnettoreValidator.validaDominio(json("{\"abilitato\":false}"),
                ConnettoreDominioCanale.GOVPAY)).doesNotThrowAnyException();
    }

    // --- dominio: Maggioli JPPA e SEND ---

    @Test
    void maggioliAbilitatoRichiedeUsername() {
        campoInErrore(() -> ConnettoreValidator.validaDominio(json(
                "{\"abilitato\":true,\"url\":\"https://jppa.example.org\",\"auth\":{\"tipoAutenticazione\":\"NONE\"}}"),
                ConnettoreDominioCanale.MAGGIOLI_JPPA), "auth.username");
    }

    @Test
    void sendSenzaUrlRifiutato() {
        campoInErrore(() -> ConnettoreValidator.validaDominio(json("{\"abilitaGDE\":false}"),
                ConnettoreDominioCanale.SEND), "url");
    }

    // --- integrazione applicazione e credenziali ---

    @Test
    void integrazioneAbilitataSenzaVersioneRifiutata() {
        campoInErrore(() -> ConnettoreValidator.validaIntegrazione(
                json("{\"abilitato\":true,\"url\":\"https://a2a.example.org\"}")), "versione");
    }

    @Test
    void credenzialeOltre255CaratteriRifiutata() {
        campoInErrore(() -> ConnettoreValidator.validaCredenziali(
                json("{\"password\":\"" + "p".repeat(256) + "\"}")), "password");
    }
}
