package it.govpay.console.avviso;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import it.govpay.common.auth.GovpayPasswordEncoder;
import it.govpay.console.entity.Operatore;
import it.govpay.console.entity.Utenza;
import it.govpay.console.repository.OperatoreRepository;
import it.govpay.console.repository.UtenzaRepository;

/**
 * La stampa dell'avviso in {@code POST}: con autenticazione a sessione e' soggetta al controllo
 * CSRF, con autenticazione Basic no. Su server reale: MockMvc non popola l'identificativo di
 * sessione richiesto, da cui dipende il controllo. La pendenza non esiste: il 404 indica che la
 * richiesta ha superato il controllo.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class StampaAvvisoCsrfIntegrationTest {

    private static final String PRINCIPAL = "stampa-csrf";
    private static final String PASSWORD = "secret";
    private static final String AVVISO = "/pendenze/APP-CSRF/INESISTENTE/avviso";

    @LocalServerPort
    private int port;
    @Autowired
    private GovpayPasswordEncoder encoder;
    @Autowired
    private UtenzaRepository utenzaRepository;
    @Autowired
    private OperatoreRepository operatoreRepository;

    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void setupUtenza() {
        Utenza utenza = new Utenza();
        utenza.setPrincipal(PRINCIPAL);
        utenza.setPrincipalOriginale(PRINCIPAL);
        utenza.setPassword(encoder.encode(PASSWORD));
        utenza.setAbilitato(true);
        utenza.setAutorizzazioneDominiStar(true);
        utenza.setAutorizzazioneTipiVersStar(true);
        utenza.setRuoli("AMMINISTRATORE");
        utenza = utenzaRepository.save(utenza);

        Operatore operatore = new Operatore();
        operatore.setIdUtenza(utenza.getId());
        operatore.setNome("Stampa CSRF");
        operatoreRepository.save(operatore);
    }

    @AfterEach
    void cleanup() {
        utenzaRepository.findByPrincipal(PRINCIPAL).ifPresent(u -> {
            operatoreRepository.findAll().stream()
                    .filter(o -> u.getId().equals(o.getIdUtenza()))
                    .forEach(operatoreRepository::delete);
            utenzaRepository.delete(u);
        });
    }

    @Test
    void conLaSessioneSenzaTokenCsrfLaRichiestaERifiutata() throws Exception {
        HttpResponse<String> login = client.send(HttpRequest.newBuilder(uri("/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"" + PRINCIPAL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(login.statusCode()).isEqualTo(200);
        String cookie = login.headers().allValues("Set-Cookie").stream()
                .map(c -> c.substring(0, c.indexOf(';')))
                .collect(Collectors.joining("; "));

        assertThat(stato(richiesta().header("Cookie", cookie))).isEqualTo(403);
    }

    @Test
    void conLAutenticazioneBasicIlTokenNonServe() throws Exception {
        String credenziali = java.util.Base64.getEncoder()
                .encodeToString((PRINCIPAL + ":" + PASSWORD).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertThat(stato(richiesta().header("Authorization", "Basic " + credenziali))).isEqualTo(404);
    }

    private HttpRequest.Builder richiesta() {
        return HttpRequest.newBuilder(uri(AVVISO)).header("Accept", "application/pdf")
                .POST(HttpRequest.BodyPublishers.noBody());
    }

    private int stato(HttpRequest.Builder richiesta) throws Exception {
        return client.send(richiesta.build(), HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
