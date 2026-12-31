package it.govpay.console.pendenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import it.govpay.console.entity.Acl;
import it.govpay.console.entity.Applicazione;
import it.govpay.console.entity.Dominio;
import it.govpay.console.entity.GpAudit;
import it.govpay.console.entity.Operatore;
import it.govpay.console.entity.TipoVersamento;
import it.govpay.console.entity.TipoVersamentoDominio;
import it.govpay.console.entity.UnitaOperativa;
import it.govpay.console.entity.Utenza;
import it.govpay.console.entity.UtenzaDominio;
import it.govpay.console.entity.UtenzaTipoVersamento;
import it.govpay.console.repository.AclRepository;
import it.govpay.console.repository.ConsoleApplicazioneRepository;
import it.govpay.console.repository.ConsoleDominioRepository;
import it.govpay.console.repository.GpAuditRepository;
import it.govpay.console.repository.OperatoreRepository;
import it.govpay.console.repository.TipoVersamentoDominioRepository;
import it.govpay.console.repository.TipoVersamentoRepository;
import it.govpay.console.repository.UnitaOperativaRepository;
import it.govpay.console.repository.UtenzaDominioRepository;
import it.govpay.console.repository.UtenzaRepository;
import it.govpay.console.repository.UtenzaTipoVersamentoRepository;
import it.govpay.console.pendenza.PendenzaV3Fixtures.Dati;
import it.govpay.pendenze.entity.Pendenza;
import it.govpay.pendenze.model.StatoPendenza;
import it.govpay.pendenze.model.TipologiaOpzionePagamento;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import it.govpay.common.auth.GovpayPasswordEncoder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
/**
 * {@code GET /posizioni-debitorie}: filtri, visibilita', paginazione e audit della ricerca
 * per debitore (issue #193, fase 2).
 */
class PosizioneListIntegrationTest {

    private static final String PRINCIPAL = "operatore-pos-lista";
    private static final String PASSWORD = "secret";
    private static final String APP_COD = "APP-POS-LISTA";
    private static final String DOM_VISIBILE = "77777777777";
    private static final String DOM_INVISIBILE = "88888888888";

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
    @PersistenceContext private EntityManager em;
    @Autowired private AclRepository aclRepository;
    @Autowired private GpAuditRepository gpAuditRepository;

    private Dominio domVisibile;
    private Dominio domInvisibile;
    private TipoVersamento tvVisibile;
    private TipoVersamento tvInvisibile;
    private TipoVersamentoDominio tvdVisibile;
    private TipoVersamentoDominio tvdInvisibile;
    private Applicazione app;
    private Operatore operatore;

    @BeforeEach
    void setup() {
        Utenza u = new Utenza();
        u.setPrincipal(PRINCIPAL);
        u.setPrincipalOriginale(PRINCIPAL);
        u.setAbilitato(true);
        u.setAutorizzazioneDominiStar(false);
        u.setAutorizzazioneTipiVersStar(false);
        u.setRuoli("OPERATORE");
        u.setPassword(encoder.encode(PASSWORD));
        utenzaRepository.save(u);

        operatore = new Operatore();
        operatore.setNome("Op Pos");
        operatore.setIdUtenza(u.getId());
        operatoreRepository.save(operatore);

        domVisibile = new Dominio();
        domVisibile.setCodDominio(DOM_VISIBILE);
        domVisibile.setRagioneSociale("Comune visibile");
        domVisibile.setAuxDigit(0);
        dominioRepository.save(domVisibile);

        domInvisibile = new Dominio();
        domInvisibile.setCodDominio(DOM_INVISIBILE);
        domInvisibile.setRagioneSociale("Comune invisibile");
        domInvisibile.setAuxDigit(0);
        dominioRepository.save(domInvisibile);

        UtenzaDominio ud = new UtenzaDominio();
        ud.setIdUtenza(u.getId());
        ud.setIdDominio(domVisibile.getId());
        utenzaDominioRepository.save(ud);

        app = new Applicazione();
        app.setCodApplicazione(APP_COD);
        applicazioneRepository.save(app);

        tvVisibile = new TipoVersamento();
        tvVisibile.setCodTipoVersamento("TARI");
        tvVisibile.setDescrizione("TARI");
        tipoVersamentoRepository.save(tvVisibile);

        tvInvisibile = new TipoVersamento();
        tvInvisibile.setCodTipoVersamento("IMU");
        tvInvisibile.setDescrizione("IMU");
        tipoVersamentoRepository.save(tvInvisibile);

        UtenzaTipoVersamento utv = new UtenzaTipoVersamento();
        utv.setIdUtenza(u.getId());
        utv.setIdTipoVersamento(tvVisibile.getId());
        utenzaTipoVersamentoRepository.save(utv);

        tvdVisibile = new TipoVersamentoDominio();
        tvdVisibile.setDominio(domVisibile);
        tvdVisibile.setTipoVersamento(tvVisibile);
        tipoVersamentoDominioRepository.save(tvdVisibile);

        tvdInvisibile = new TipoVersamentoDominio();
        tvdInvisibile.setDominio(domVisibile);
        tvdInvisibile.setTipoVersamento(tvInvisibile);
        tipoVersamentoDominioRepository.save(tvdInvisibile);

        // ACL minima per la lettura
        Acl acl = new Acl();
        acl.setIdUtenza(u.getId());
        acl.setRuolo("OPERATORE");
        acl.setServizio("PENDENZE");
        acl.setDiritti("R");
        aclRepository.save(acl);
    }

    private static final String MARIO = "RSSMRA80A01H501U";
    private static final String LUIGI = "VRDLGI90B02H501T";
    private static final String LISTA = "/posizioni-debitorie";

    private String iupd(String idPendenza) {
        return APP_COD + DOM_VISIBILE + "DOC-" + idPendenza;
    }

    private Dati dati(String idPendenza, Dominio dominio, TipoVersamento tv, TipoVersamentoDominio tvd,
                      String debitore, String numeroAvviso, int oreDaOra) {
        return new Dati(app.getId(), dominio.getId(), tv.getId(), tvd.getId(), null, idPendenza,
                numeroAvviso, debitore, 100.0, StatoPendenza.NON_ESEGUITO, oreDaOra);
    }

    private Dati dati(String idPendenza, String debitore, String numeroAvviso, int oreDaOra) {
        return dati(idPendenza, domVisibile, tvVisibile, tvdVisibile, debitore, numeroAvviso, oreDaOra);
    }

    private List<GpAudit> auditRicerca() {
        return gpAuditRepository.findAll().stream()
                .filter(a -> PosizioneService.AZIONE_AUDIT_RICERCA.equals(a.getTipoOggetto())
                        && operatore.getId().equals(a.getIdOperatore()))
                .toList();
    }

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(get(LISTA)).andExpect(status().isUnauthorized());
    }

    @Test
    void elencaLePosizioniVisibiliConIDebitoriAttivi() throws Exception {
        PendenzaV3Fixtures.pendenzaDelSecondoDebitore(em, dati("L-1", MARIO, null, 1), LUIGI, false);
        PendenzaV3Fixtures.pendenzaDelSecondoDebitore(em, dati("L-RIM", MARIO, null, 2), LUIGI, true);

        mvc.perform(get(LISTA).param("idA2A", APP_COD).with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(2)))
                .andExpect(jsonPath("$.results[0].idA2A", is(APP_COD)))
                .andExpect(jsonPath("$.results[0].idPosizioneDebitoria", is(iupd("L-1"))))
                .andExpect(jsonPath("$.results[0].dominio.idDominio", is(DOM_VISIBILE)))
                .andExpect(jsonPath("$.results[0].descrizione", is("Posizione L-1")))
                .andExpect(jsonPath("$.results[0]._links.avviso.href",
                        is(LISTA + "/" + APP_COD + "/" + iupd("L-1") + "/avviso")))
                .andExpect(jsonPath("$.results[0].debitori", hasSize(2)))
                .andExpect(jsonPath("$.results[0].debitori[0].identificativo", is(LUIGI)))
                .andExpect(jsonPath("$.results[0].debitori[1].identificativo", is(MARIO)))
                .andExpect(jsonPath("$.results[0].debitori[1].tipo", is("G")))
                // Il debitore rimosso non compare tra i debitori della posizione.
                .andExpect(jsonPath("$.results[1].idPosizioneDebitoria", is(iupd("L-RIM"))))
                .andExpect(jsonPath("$.results[1].debitori", hasSize(1)))
                .andExpect(jsonPath("$.results[1].debitori[0].identificativo", is(LUIGI)))
                .andExpect(jsonPath("$.pagination.hasNextPage", is(false)));
        assertThat(auditRicerca()).isEmpty();
    }

    @Test
    void filtraPerDebitoreInSolidoEScriveLAudit() throws Exception {
        // Luigi e' il primo debitore, in solido, senza pendenze proprie: la posizione si trova.
        PendenzaV3Fixtures.pendenzaDelSecondoDebitore(em, dati("L-SOL", MARIO, null, 1), LUIGI, false);
        PendenzaV3Fixtures.pendenza(em, dati("L-ALTRA", "BNCGVN70C03H501Z", null, 2));

        mvc.perform(get(LISTA).param("identificativoDebitore", LUIGI.toLowerCase())
                        .header("X-Forwarded-For", "1.2.3.4")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idPosizioneDebitoria", is(iupd("L-SOL"))));

        List<GpAudit> audit = auditRicerca();
        assertThat(audit).hasSize(1);
        assertThat(audit.get(0).getIpRichiedente()).isEqualTo("1.2.3.4");
        assertThat(audit.get(0).getOggetto())
                .contains("\"identificativoDebitore\":\"" + LUIGI.toLowerCase() + "\"")
                .contains("\"totaleRisultati\":1");
    }

    @Test
    void ilDebitoreRimossoNonTrovaLaPosizione() throws Exception {
        PendenzaV3Fixtures.pendenzaDelSecondoDebitore(em,
                dati("L-RIM2", MARIO, "301000000000000001", 1), LUIGI, true);

        mvc.perform(get(LISTA).param("identificativoDebitore", MARIO).with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(0)));
        // Anche il numero avviso della pendenza del debitore rimosso non la trova.
        mvc.perform(get(LISTA).param("numeroAvviso", "301000000000000001").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(0)));
        mvc.perform(get(LISTA).param("identificativoDebitore", LUIGI).with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)));
    }

    @Test
    void filtraPerNumeroAvvisoDiUnaRata() throws Exception {
        Pendenza prima = PendenzaV3Fixtures.pendenza(em, dati("L-RATE", MARIO, "301000000000000011", 1)
                .conTipologia(TipologiaOpzionePagamento.PIANO_RATEALE));
        PendenzaV3Fixtures.rataNellaStessaOpzione(em, prima, dati("L-RATE-2", MARIO, "301000000000000012", 1), 2);
        PendenzaV3Fixtures.rataNellaStessaOpzione(em, prima, dati("L-RATE-3", MARIO, "301000000000000013", 1), 3);
        PendenzaV3Fixtures.pendenza(em, dati("L-NO", MARIO, "301000000000000014", 2));

        mvc.perform(get(LISTA).param("numeroAvviso", "301000000000000012").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idPosizioneDebitoria", is(iupd("L-RATE"))));
        // Filtri in AND: stesso debitore, piu' posizioni, una sola con quel numero avviso.
        mvc.perform(get(LISTA).param("identificativoDebitore", MARIO).param("numeroAvviso", "301000000000000014")
                        .param("total", "true").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idPosizioneDebitoria", is(iupd("L-NO"))))
                .andExpect(jsonPath("$.pagination.totalResults", is(1)));
    }

    @Test
    void escludeLePosizioniNonVisibili() throws Exception {
        PendenzaV3Fixtures.pendenza(em, dati("L-DOM", domInvisibile, tvVisibile, tvdVisibile, MARIO, null, 1));
        PendenzaV3Fixtures.pendenza(em, dati("L-IMU", domVisibile, tvInvisibile, tvdInvisibile, MARIO, null, 2));
        Pendenza mista = PendenzaV3Fixtures.pendenza(em, dati("L-MISTA", MARIO, null, 3));
        PendenzaV3Fixtures.pendenzaNellaStessaPosizione(em, mista,
                dati("L-MISTA-IMU", domVisibile, tvInvisibile, tvdInvisibile, MARIO, null, 3));

        mvc.perform(get(LISTA).param("identificativoDebitore", MARIO).param("total", "true")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idPosizioneDebitoria", is(iupd("L-MISTA"))))
                .andExpect(jsonPath("$.pagination.totalResults", is(1)));
    }

    @Test
    void paginaAOffsetConTotaleEACursore() throws Exception {
        PendenzaV3Fixtures.pendenza(em, dati("L-P1", MARIO, null, 1));
        PendenzaV3Fixtures.pendenza(em, dati("L-P2", MARIO, null, 2));
        PendenzaV3Fixtures.pendenza(em, dati("L-P3", MARIO, null, 3));
        // Il cursore va costruito sulle date rilette dal database (arrotondate ai microsecondi),
        // non su quelle in memoria con i nanosecondi.
        em.flush();
        em.clear();

        mvc.perform(get(LISTA).param("idA2A", APP_COD).param("limit", "2").param("total", "true")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(2)))
                .andExpect(jsonPath("$.results[0].idPosizioneDebitoria", is(iupd("L-P1"))))
                .andExpect(jsonPath("$.results[1].idPosizioneDebitoria", is(iupd("L-P2"))))
                .andExpect(jsonPath("$.pagination.totalResults", is(3)))
                .andExpect(jsonPath("$.pagination.totalPages", is(2)))
                .andExpect(jsonPath("$.pagination.hasNextPage", is(true)));
        mvc.perform(get(LISTA).param("idA2A", APP_COD).param("sort", "dataCreazione")
                        .param("page", "2").param("limit", "2").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idPosizioneDebitoria", is(iupd("L-P1"))))
                .andExpect(jsonPath("$.pagination.hasNextPage", is(false)));

        String prima = mvc.perform(get(LISTA).param("idA2A", APP_COD).param("limit", "2").param("cursor", "")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(2)))
                .andReturn().getResponse().getContentAsString();
        String cursor = JsonPath.read(prima, "$.nextCursor");
        mvc.perform(get(LISTA).param("idA2A", APP_COD).param("limit", "2").param("cursor", cursor)
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idPosizioneDebitoria", is(iupd("L-P3"))));
    }

    @Test
    void rifiutaOrdinamentoEParametriNonAmmessi() throws Exception {
        mvc.perform(get(LISTA).param("sort", "idPosizioneDebitoria").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest());
        mvc.perform(get(LISTA).param("cursor", "").param("sort", "-dataCreazione")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest());
        mvc.perform(get(LISTA).param("idDominio", DOM_VISIBILE).with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest());
        mvc.perform(get(LISTA).param("numeroAvviso", "123").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest());
    }
}
