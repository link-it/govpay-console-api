package it.govpay.console.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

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
 * Cookie di sessione con nome personalizzato (issue #183): serve quando
 * console-api e portal-api sono pubblicate sullo stesso host e con il default
 * JSESSIONID (Path=/) le due sessioni si sovrascrivono. Server reale: MockMvc
 * non applica {@code server.servlet.session.cookie.*}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.servlet.session.cookie.name=" + SessionCookieNameIntegrationTest.NOME)
@ActiveProfiles("test")
class SessionCookieNameIntegrationTest {

    static final String NOME = "GOVPAY_CONSOLE_SESSIONID";
    private static final String PRINCIPAL = "cookie-nome";
    private static final String PASSWORD = "secret";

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
        operatore.setNome("Cookie nome");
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
    void laSessioneViaggiaSulCookieConIlNomeConfigurato() throws Exception {
        HttpResponse<String> login = client.send(HttpRequest.newBuilder(uri("/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"" + PRINCIPAL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());

        assertThat(login.statusCode()).isEqualTo(200);
        List<String> cookies = login.headers().allValues("Set-Cookie");
        String setCookie = cookie(cookies, NOME);
        assertThat(setCookie).contains("Path=/").containsIgnoringCase("HttpOnly").containsIgnoringCase("SameSite=Lax");
        assertThat(cookies).noneMatch(c -> c.startsWith("JSESSIONID="));

        String id = setCookie.substring(NOME.length() + 1, setCookie.indexOf(';'));
        assertThat(get("/profilo", NOME + "=" + id).statusCode()).isEqualTo(200);
        // Lo stesso id con il nome di default non e' la sessione della console
        assertThat(get("/profilo", "JSESSIONID=" + id).statusCode()).isEqualTo(401);

        // Logout con il token CSRF del cookie, come la console Angular: cancella il
        // cookie con il nome configurato e non un JSESSIONID di altre applicazioni
        String xsrf = cookie(cookies, "XSRF-TOKEN");
        String token = xsrf.substring("XSRF-TOKEN=".length(), xsrf.indexOf(';'));
        HttpResponse<String> logout = client.send(HttpRequest.newBuilder(uri("/auth/logout"))
                .header("Cookie", NOME + "=" + id + "; XSRF-TOKEN=" + token)
                .header("X-XSRF-TOKEN", token)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());

        assertThat(logout.statusCode()).isEqualTo(204);
        List<String> rimossi = logout.headers().allValues("Set-Cookie");
        assertThat(cookie(rimossi, NOME)).contains("Path=/").satisfiesAnyOf(
                c -> assertThat(c).contains("Max-Age=0"),
                c -> assertThat(c).contains("Expires=Thu, 01 Jan 1970"));
        assertThat(rimossi).noneMatch(c -> c.startsWith("JSESSIONID="));
        assertThat(get("/profilo", NOME + "=" + id).statusCode()).isEqualTo(401);
    }

    private HttpResponse<String> get(String path, String cookie) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path)).header("Cookie", cookie).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static String cookie(List<String> setCookies, String name) {
        return setCookies.stream().filter(c -> c.startsWith(name + "=")).findFirst()
                .orElseThrow(() -> new AssertionError("Cookie " + name + " assente in " + setCookies));
    }
}
