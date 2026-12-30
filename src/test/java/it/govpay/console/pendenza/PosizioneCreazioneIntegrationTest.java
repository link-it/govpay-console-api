package it.govpay.console.pendenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import it.govpay.common.auth.GovpayPasswordEncoder;
import it.govpay.console.entity.Acl;
import it.govpay.console.entity.Applicazione;
import it.govpay.console.entity.Dominio;
import it.govpay.console.entity.GpAudit;
import it.govpay.console.entity.Operatore;
import it.govpay.console.entity.TipoTributo;
import it.govpay.console.entity.TipoVersamento;
import it.govpay.console.entity.TipoVersamentoDominio;
import it.govpay.console.entity.Tributo;
import it.govpay.console.entity.UnitaOperativa;
import it.govpay.console.entity.Utenza;
import it.govpay.console.entity.UtenzaDominio;
import it.govpay.console.entity.UtenzaTipoVersamento;
import it.govpay.console.repository.AclRepository;
import it.govpay.console.repository.ConsoleApplicazioneRepository;
import it.govpay.console.repository.ConsoleDominioRepository;
import it.govpay.console.repository.GpAuditRepository;
import it.govpay.console.repository.OperatoreRepository;
import it.govpay.console.repository.TipoTributoRepository;
import it.govpay.console.repository.TipoVersamentoDominioRepository;
import it.govpay.console.repository.TipoVersamentoRepository;
import it.govpay.console.repository.TributoRepository;
import it.govpay.console.repository.UnitaOperativaRepository;
import it.govpay.console.repository.UtenzaDominioRepository;
import it.govpay.console.repository.UtenzaRepository;
import it.govpay.console.repository.UtenzaTipoVersamentoRepository;

/**
 * {@code POST /posizioni-debitorie/{idA2A}} (issue #193, fase 3): i tre esempi di
 * pendenze-api v3, con IUV e numero avviso generati, e i rifiuti 400, 403, 404 e 409.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PosizioneCreazioneIntegrationTest {

    private static final String PRINCIPAL = "operatore-pos-crea";
    private static final String SOLO_LETTURA = "operatore-pos-crea-r";
    private static final String PASSWORD = "secret";
    private static final String APP_COD = "APP-POS-CREA";
    /** Il dominio degli esempi di v3. */
    private static final String DOMINIO = "12345678901";
    private static final String DOMINIO_INVISIBILE = "12345678902";
    private static final String URL = "/posizioni-debitorie/" + APP_COD;

    @Autowired private MockMvc mvc;
    @Autowired private GovpayPasswordEncoder encoder;
    @Autowired private UtenzaRepository utenzaRepository;
    @Autowired private UtenzaDominioRepository utenzaDominioRepository;
    @Autowired private UtenzaTipoVersamentoRepository utenzaTipoVersamentoRepository;
    @Autowired private OperatoreRepository operatoreRepository;
    @Autowired private ConsoleDominioRepository dominioRepository;
    @Autowired private UnitaOperativaRepository unitaOperativaRepository;
    @Autowired private ConsoleApplicazioneRepository applicazioneRepository;
    @Autowired private TipoVersamentoRepository tipoVersamentoRepository;
    @Autowired private TipoVersamentoDominioRepository tipoVersamentoDominioRepository;
    @Autowired private TipoTributoRepository tipoTributoRepository;
    @Autowired private TributoRepository tributoRepository;
    @Autowired private AclRepository aclRepository;
    @Autowired private GpAuditRepository gpAuditRepository;

    private Operatore operatore;
    private Dominio dominio;
    private Dominio dominioInvisibile;

    @BeforeEach
    void setup() {
        Utenza u = utenza(PRINCIPAL);
        operatore = new Operatore();
        operatore.setNome("Op Pos Crea");
        operatore.setIdUtenza(u.getId());
        operatoreRepository.save(operatore);
        acl(u, "RW");
        Utenza lettura = utenza(SOLO_LETTURA);
        acl(lettura, "R");

        dominio = dominio(DOMINIO);
        dominioInvisibile = dominio(DOMINIO_INVISIBILE);
        visibile(u, dominio);
        visibile(lettura, dominio);

        Applicazione app = new Applicazione();
        app.setCodApplicazione(APP_COD);
        applicazioneRepository.save(app);

        for (String codice : List.of("DIRITTI_SEGRETERIA", "IMU", "SANZIONE_CDS", "TARI")) {
            TipoVersamento tipo = new TipoVersamento();
            tipo.setCodTipoVersamento(codice);
            tipo.setDescrizione(codice);
            tipo.setAbilitato(true);
            tipoVersamentoRepository.save(tipo);
            for (Dominio d : List.of(dominio, dominioInvisibile)) {
                TipoVersamentoDominio tvd = new TipoVersamentoDominio();
                tvd.setDominio(d);
                tvd.setTipoVersamento(tipo);
                tipoVersamentoDominioRepository.save(tvd);
            }
            // TARI esiste ma l'operatore non ne vede le pendenze.
            if (!"TARI".equals(codice)) {
                for (Utenza utenza : List.of(u, lettura)) {
                    UtenzaTipoVersamento utv = new UtenzaTipoVersamento();
                    utv.setIdUtenza(utenza.getId());
                    utv.setIdTipoVersamento(tipo.getId());
                    utenzaTipoVersamentoRepository.save(utv);
                }
            }

            TipoTributo tipoTributo = new TipoTributo();
            tipoTributo.setCodTributo(codice);
            tipoTributo.setDescrizione(codice);
            tipoTributoRepository.save(tipoTributo);
            for (Dominio d : List.of(dominio, dominioInvisibile)) {
                Tributo tributo = new Tributo();
                tributo.setDominio(d);
                tributo.setTipoTributo(tipoTributo);
                tributoRepository.save(tributo);
            }
        }
    }

    private Utenza utenza(String principal) {
        Utenza u = new Utenza();
        u.setPrincipal(principal);
        u.setPrincipalOriginale(principal);
        u.setAbilitato(true);
        u.setAutorizzazioneDominiStar(false);
        u.setAutorizzazioneTipiVersStar(false);
        u.setRuoli("OPERATORE");
        u.setPassword(encoder.encode(PASSWORD));
        return utenzaRepository.save(u);
    }

    private void acl(Utenza u, String diritti) {
        Acl acl = new Acl();
        acl.setIdUtenza(u.getId());
        acl.setServizio("Pendenze");
        acl.setDiritti(diritti);
        aclRepository.save(acl);
    }

    /** Dominio con aux digit 3 e codice di segregazione, per generare IUV senza stazione, e la sua UO EC. */
    private Dominio dominio(String codDominio) {
        Dominio d = new Dominio();
        d.setCodDominio(codDominio);
        d.setRagioneSociale("Comune " + codDominio);
        d.setAuxDigit(3);
        d.setSegregationCode(1);
        d.setAbilitato(true);
        dominioRepository.save(d);
        UnitaOperativa ec = new UnitaOperativa();
        ec.setCodUo(PosizioneComandiMapper.COD_UNITA_OPERATIVA_EC);
        ec.setUoDenominazione("Ente creditore");
        ec.setAbilitato(true);
        ec.setDominio(d);
        unitaOperativaRepository.save(ec);
        return d;
    }

    private void visibile(Utenza u, Dominio d) {
        UtenzaDominio ud = new UtenzaDominio();
        ud.setIdUtenza(u.getId());
        ud.setIdDominio(d.getId());
        utenzaDominioRepository.save(ud);
    }

    private static String esempio(String nome) throws IOException {
        return new ClassPathResource("posizioni/" + nome + ".json").getContentAsString(StandardCharsets.UTF_8);
    }

    private ResultActions crea(String body, String principal) throws Exception {
        return mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Forwarded-For", "1.2.3.4")
                .with(httpBasic(principal, PASSWORD)));
    }

    private ResultActions crea(String body) throws Exception {
        return crea(body, PRINCIPAL);
    }

    private static String iupd(String codDocumento) {
        return APP_COD + DOMINIO + codDocumento;
    }

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(esempio("unica-soluzione")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void creaLaSoluzioneUnicaConIuvGeneratoEScriveLAudit() throws Exception {
        crea(esempio("unica-soluzione"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith(URL + "/" + iupd("CERT2026-000058"))))
                .andExpect(jsonPath("$.idA2A", is(APP_COD)))
                .andExpect(jsonPath("$.idPosizioneDebitoria", is(iupd("CERT2026-000058"))))
                .andExpect(jsonPath("$.dominio.idDominio", is(DOMINIO)))
                .andExpect(jsonPath("$.descrizione", is("Diritti di segreteria - certificato di residenza")))
                .andExpect(jsonPath("$.debitori", hasSize(1)))
                .andExpect(jsonPath("$.debitori[0].soggetto.identificativo", is("FRRPLA90C41H501Y")))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento", hasSize(1)))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento[0].tipologia", is("SOLUZIONE_UNICA")))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento[0].stato", is("DISPONIBILE")))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento[0].pendenze[0].idPendenza",
                        is("CERT2026-000058-UNICA")))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento[0].pendenze[0].numeroAvviso",
                        matchesPattern("3\\d{17}")));

        List<GpAudit> audit = gpAuditRepository.findAll().stream()
                .filter(a -> PosizioneScritturaService.AZIONE_AUDIT_CREATE.equals(a.getTipoOggetto())
                        && operatore.getId().equals(a.getIdOperatore()))
                .toList();
        assertThat(audit).hasSize(1);
        assertThat(audit.get(0).getIpRichiedente()).isEqualTo("1.2.3.4");
        assertThat(audit.get(0).getOggetto())
                .contains("\"idPosizioneDebitoria\":\"" + iupd("CERT2026-000058") + "\"")
                .contains("FRRPLA90C41H501Y")
                .contains("CERT2026-000058-UNICA");
    }

    @Test
    void creaLUnicaSoluzioneOIlPianoRateale() throws Exception {
        crea(esempio("unica-o-rateale"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento", hasSize(2)))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento[0].tipologia", is("SOLUZIONE_UNICA")))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento[0].pendenze", hasSize(1)))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento[1].tipologia", is("PIANO_RATEALE")))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento[1].pendenze", hasSize(3)))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento[1].pendenze[0].idPendenza",
                        is("IMU2026-000017-R1")))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento[1].pendenze[2].idPendenza",
                        is("IMU2026-000017-R3")));
    }

    @Test
    void creaLaMultaConRiduzione() throws Exception {
        crea(esempio("multa-con-riduzione"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento", hasSize(2)))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento[0].tipologia", is("SOLUZIONE_UNICA_ENTRO")))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento[0].giorni", is(5)))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento[1].tipologia", is("SOLUZIONE_UNICA_OLTRE")));
    }

    @Test
    void rifiutaIlCodDocumentoDuplicato() throws Exception {
        crea(esempio("unica-soluzione")).andExpect(status().isCreated());
        crea(esempio("unica-soluzione").replace("CERT2026-000058-UNICA", "CERT2026-000058-BIS"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("CERT2026-000058")));
    }

    @Test
    void rifiutaLOperatoreSenzaScrittura() throws Exception {
        crea(esempio("unica-soluzione"), SOLO_LETTURA).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", containsString("scrittura")));
    }

    @Test
    void rifiutaDominioETipoPendenzaNonVisibili() throws Exception {
        crea(esempio("unica-soluzione").replace(DOMINIO, DOMINIO_INVISIBILE)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", containsString(DOMINIO_INVISIBILE)));
        crea(esempio("unica-soluzione").replace("\"idTipoPendenza\": \"DIRITTI_SEGRETERIA\"",
                "\"idTipoPendenza\": \"TARI\"")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", containsString("TARI")));
    }

    @Test
    void rispondeNotFoundPerAnagraficheSconosciute() throws Exception {
        mvc.perform(post("/posizioni-debitorie/APP-SCONOSCIUTA").contentType(MediaType.APPLICATION_JSON)
                        .content(esempio("unica-soluzione")).with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail", containsString("APP-SCONOSCIUTA")));
        crea(esempio("unica-soluzione").replace("\"codEntrata\": \"DIRITTI_SEGRETERIA\"",
                "\"codEntrata\": \"SCONOSCIUTA\"")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail", containsString("SCONOSCIUTA")));
        crea(esempio("unica-soluzione").replace("\"idTipoPendenza\": \"DIRITTI_SEGRETERIA\"",
                "\"idTipoPendenza\": \"SCONOSCIUTO\"")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail", containsString("SCONOSCIUTO")));
    }

    @Test
    void rifiutaLePendenzeNonValide() throws Exception {
        // Importo della pendenza diverso dalla somma delle voci: lo rifiuta la libreria.
        crea(esempio("unica-soluzione").replaceFirst("\"importo\": 16\\.0,", "\"importo\": 20.0,"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("importo")));
        // Campo obbligatorio mancante: lo rifiuta la validazione del contratto.
        crea(esempio("unica-soluzione").replace("\"codDocumento\": \"CERT2026-000058\",", ""))
                .andExpect(status().isBadRequest());
        // sendNav senza sendAbilitato.
        crea(esempio("unica-soluzione").replace("\"tipologia\": \"SOLUZIONE_UNICA\",",
                "\"tipologia\": \"SOLUZIONE_UNICA\", \"sendNav\": \"301000000000000001\","))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("sendNav")));
    }
}
