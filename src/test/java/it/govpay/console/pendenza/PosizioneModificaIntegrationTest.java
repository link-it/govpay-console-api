package it.govpay.console.pendenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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

import com.jayway.jsonpath.JsonPath;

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
import it.govpay.pendenze.model.StatoOpzionePagamento;
import jakarta.persistence.EntityManager;

/**
 * Scritture su una posizione esistente (issue #193, fasi 4 e 5): PATCH della posizione, aggiunta e
 * PATCH delle opzioni di pagamento, aggiunta di una pendenza, aggiunta, PATCH e rimozione dei
 * debitori. Le posizioni si creano con la {@code POST} della fase 3.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PosizioneModificaIntegrationTest {

    private static final String PRINCIPAL = "operatore-pos-mod";
    private static final String SOLO_LETTURA = "operatore-pos-mod-r";
    /** Vede tutti i tipi pendenza, anche TARI: crea le posizioni miste. */
    private static final String TUTTI_I_TIPI = "operatore-pos-mod-star";
    private static final String PASSWORD = "secret";
    private static final String APP_COD = "APP-POS-MOD";
    private static final String DOMINIO = "12345678901";
    private static final String URL = "/posizioni-debitorie/" + APP_COD;
    private static final MediaType JSON_PATCH = MediaType.valueOf("application/json-patch+json");

    private static final String CERT = APP_COD + DOMINIO + "CERT2026-000058";
    private static final String IMU = APP_COD + DOMINIO + "IMU2026-000017";
    private static final String MULTA = APP_COD + DOMINIO + "VERBALE2026-000123";

    @Autowired private MockMvc mvc;
    @Autowired private EntityManager entityManager;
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

    @BeforeEach
    void setup() {
        Utenza u = utenza(PRINCIPAL, false);
        operatore = new Operatore();
        operatore.setNome("Op Pos Mod");
        operatore.setIdUtenza(u.getId());
        operatoreRepository.save(operatore);
        acl(u, "RW");
        Utenza lettura = utenza(SOLO_LETTURA, false);
        acl(lettura, "R");
        Utenza star = utenza(TUTTI_I_TIPI, true);
        acl(star, "RW");

        Dominio dominio = new Dominio();
        dominio.setCodDominio(DOMINIO);
        dominio.setRagioneSociale("Comune " + DOMINIO);
        dominio.setAuxDigit(3);
        dominio.setSegregationCode(1);
        dominio.setAbilitato(true);
        dominioRepository.save(dominio);
        UnitaOperativa ec = new UnitaOperativa();
        ec.setCodUo(PosizioneComandiMapper.COD_UNITA_OPERATIVA_EC);
        ec.setUoDenominazione("Ente creditore");
        ec.setAbilitato(true);
        ec.setDominio(dominio);
        unitaOperativaRepository.save(ec);
        for (Utenza utenza : List.of(u, lettura, star)) {
            UtenzaDominio ud = new UtenzaDominio();
            ud.setIdUtenza(utenza.getId());
            ud.setIdDominio(dominio.getId());
            utenzaDominioRepository.save(ud);
        }

        Applicazione app = new Applicazione();
        app.setCodApplicazione(APP_COD);
        applicazioneRepository.save(app);

        for (String codice : List.of("DIRITTI_SEGRETERIA", "IMU", "SANZIONE_CDS", "TARI")) {
            TipoVersamento tipo = new TipoVersamento();
            tipo.setCodTipoVersamento(codice);
            tipo.setDescrizione(codice);
            tipo.setAbilitato(true);
            tipoVersamentoRepository.save(tipo);
            TipoVersamentoDominio tvd = new TipoVersamentoDominio();
            tvd.setDominio(dominio);
            tvd.setTipoVersamento(tipo);
            tipoVersamentoDominioRepository.save(tvd);
            // TARI esiste ma gli operatori senza "tutti i tipi" non ne vedono le pendenze.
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
            Tributo tributo = new Tributo();
            tributo.setDominio(dominio);
            tributo.setTipoTributo(tipoTributo);
            tributoRepository.save(tributo);
        }
    }

    private Utenza utenza(String principal, boolean tuttiITipi) {
        Utenza u = new Utenza();
        u.setPrincipal(principal);
        u.setPrincipalOriginale(principal);
        u.setAbilitato(true);
        u.setAutorizzazioneDominiStar(false);
        u.setAutorizzazioneTipiVersStar(tuttiITipi);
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

    // ── Richieste ───────────────────────────────────────────────────────────────

    private static String esempio(String nome) throws IOException {
        return new ClassPathResource("posizioni/" + nome + ".json").getContentAsString(StandardCharsets.UTF_8);
    }

    private String crea(String body, String principal) throws Exception {
        return mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body)
                        .with(httpBasic(principal, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private String crea(String body) throws Exception {
        return crea(body, PRINCIPAL);
    }

    private ResultActions patchPosizione(String iupd, String body, String principal) throws Exception {
        return mvc.perform(patch(URL + "/" + iupd).contentType(JSON_PATCH).content(body)
                .header("X-Forwarded-For", "1.2.3.4")
                .with(httpBasic(principal, PASSWORD)));
    }

    private ResultActions aggiungiOpzione(String iupd, String body, String principal) throws Exception {
        return mvc.perform(post(URL + "/" + iupd + "/opzioni-pagamento").contentType(MediaType.APPLICATION_JSON)
                .content(body).with(httpBasic(principal, PASSWORD)));
    }

    private ResultActions patchOpzione(String iupd, String idOpzione, String body) throws Exception {
        return mvc.perform(patch(URL + "/" + iupd + "/opzioni-pagamento/" + idOpzione).contentType(JSON_PATCH)
                .content(body).with(httpBasic(PRINCIPAL, PASSWORD)));
    }

    private ResultActions aggiungiPendenza(String iupd, String idOpzione, String body) throws Exception {
        return mvc.perform(post(URL + "/" + iupd + "/opzioni-pagamento/" + idOpzione + "/pendenze")
                .contentType(MediaType.APPLICATION_JSON).content(body).with(httpBasic(PRINCIPAL, PASSWORD)));
    }

    private static String idOpzione(String posizione, int indice) {
        return JsonPath.read(posizione, "$.debitori[0].opzioniPagamento[" + indice + "].idOpzionePagamento");
    }

    /** Pagamento simulato: l'opzione passa ad ATTIVATA come dopo una ricevuta. */
    private void attiva(String idOpzione) {
        entityManager.flush();
        entityManager.createQuery("update OpzionePagamento o set o.stato = :stato "
                        + "where o.idOpzionePagamento = :id")
                .setParameter("stato", StatoOpzionePagamento.ATTIVATA)
                .setParameter("id", java.util.UUID.fromString(idOpzione))
                .executeUpdate();
        entityManager.clear();
    }

    private static String pendenza(String idPendenza, String tipo, String importo) {
        return """
                {"idPendenza": "%1$s", "idTipoPendenza": "%2$s", "importo": %3$s,
                 "voci": [{"idVocePendenza": "%1$s_1", "importo": %3$s, "descrizione": "Voce %1$s",
                           "tipoRiferimento": "RIFERIMENTO_ENTRATA", "codEntrata": "%2$s"}]}
                """.formatted(idPendenza, tipo, importo);
    }

    private static String opzione(String identificativoDebitore, String idPendenza, String tipo) {
        return """
                [{"identificativoDebitore": "%s",
                  "opzionePagamento": {"tipologia": "SOLUZIONE_UNICA", "pendenze": [%s]}}]
                """.formatted(identificativoDebitore, pendenza(idPendenza, tipo, "16.0"));
    }

    private List<GpAudit> audit(String azione) {
        return gpAuditRepository.findAll().stream()
                .filter(a -> azione.equals(a.getTipoOggetto()) && operatore.getId().equals(a.getIdOperatore()))
                .toList();
    }

    // ── PATCH della posizione ───────────────────────────────────────────────────

    @Test
    void aggiornaDescrizioneEDataPubblicazioneEScriveLAudit() throws Exception {
        crea(esempio("unica-soluzione"));
        patchPosizione(CERT, """
                [{"op": "replace", "path": "/descrizione", "value": "Certificato di residenza storico"},
                 {"op": "add", "path": "/dataPubblicazione", "value": "2020-01-01"}]
                """, PRINCIPAL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idPosizioneDebitoria", is(CERT)))
                .andExpect(jsonPath("$.descrizione", is("Certificato di residenza storico")))
                .andExpect(jsonPath("$.dataPubblicazione", is("2020-01-01")))
                .andExpect(jsonPath("$.debitori[0].opzioniPagamento", hasSize(1)));

        List<GpAudit> audit = audit(PosizioneScritturaService.AZIONE_AUDIT_MODIFICA);
        assertThat(audit).hasSize(1);
        assertThat(audit.get(0).getIpRichiedente()).isEqualTo("1.2.3.4");
        assertThat(audit.get(0).getOggetto()).contains(CERT).contains("/descrizione").contains("/dataPubblicazione");
    }

    @Test
    void rifiutaLePatchDellaPosizioneNonAmmesse() throws Exception {
        crea(esempio("unica-soluzione"));
        patchPosizione(CERT, "[{\"op\": \"remove\", \"path\": \"/descrizione\"}]", PRINCIPAL)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("descrizione")));
        patchPosizione(CERT, "[{\"op\": \"replace\", \"path\": \"/codDocumento\", \"value\": \"X\"}]", PRINCIPAL)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("/codDocumento")));
        patchPosizione(CERT, "[{\"op\": \"replace\", \"path\": \"/dataPubblicazione\", \"value\": \"01/01/2020\"}]",
                PRINCIPAL)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("dataPubblicazione")));
        patchPosizione(CERT, "[{\"op\": \"replace\", \"path\": \"/descrizione\", \"value\": \"x\"}]", SOLO_LETTURA)
                .andExpect(status().isForbidden());
        patchPosizione(APP_COD + DOMINIO + "INESISTENTE",
                "[{\"op\": \"replace\", \"path\": \"/descrizione\", \"value\": \"x\"}]", PRINCIPAL)
                .andExpect(status().isNotFound());
    }

    /** Posizione con un'opzione TARI (la prima) e una DIRITTI_SEGRETERIA, creata da chi vede tutti i tipi. */
    private String creaPosizioneMista() throws Exception {
        return crea(esempio("unica-soluzione").replace("\"opzioniPagamento\": [",
                "\"opzioniPagamento\": [{\"tipologia\": \"SOLUZIONE_UNICA\", \"pendenze\": ["
                        + pendenza("CERT2026-000058-TARI", "TARI", "16.0") + "]},"), TUTTI_I_TIPI);
    }

    @Test
    void lOperatoreDeveVedereTutteLePendenzePerAggiornareLaPosizione() throws Exception {
        String posizione = creaPosizioneMista();
        assertThat(JsonPath.<List<?>>read(posizione, "$.debitori[0].opzioniPagamento")).hasSize(2);

        patchPosizione(CERT, "[{\"op\": \"replace\", \"path\": \"/descrizione\", \"value\": \"x\"}]", PRINCIPAL)
                .andExpect(status().isNotFound());
        // L'opzione TARI non e' visibile: non si modifica, come se non esistesse.
        patchOpzione(CERT, idOpzione(posizione, 0),
                "[{\"op\": \"replace\", \"path\": \"/stato\", \"value\": \"ANNULLATA\"}]")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail", containsString(idOpzione(posizione, 0))));
        // Quella visibile si'.
        patchOpzione(CERT, idOpzione(posizione, 1),
                "[{\"op\": \"replace\", \"path\": \"/stato\", \"value\": \"ANNULLATA\"}]")
                .andExpect(status().isOk());
    }

    // ── Opzioni di pagamento ────────────────────────────────────────────────────

    @Test
    void aggiungeUnOpzionePerDebitoreEScriveLAudit() throws Exception {
        crea(esempio("unica-soluzione"));
        aggiungiOpzione(CERT, opzione("FRRPLA90C41H501Y", "CERT2026-000058-ALT", "DIRITTI_SEGRETERIA"), PRINCIPAL)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].tipologia", is("SOLUZIONE_UNICA")))
                .andExpect(jsonPath("$[0].stato", is("DISPONIBILE")))
                .andExpect(jsonPath("$[0].pendenze[0].idPendenza", is("CERT2026-000058-ALT")))
                .andExpect(jsonPath("$[0].pendenze[0].numeroAvviso", matchesPattern("3\\d{17}")));

        List<GpAudit> audit = audit(PosizioneScritturaService.AZIONE_AUDIT_OPZIONE_CREATE);
        assertThat(audit).hasSize(1);
        assertThat(audit.get(0).getOggetto()).contains(CERT).contains("CERT2026-000058-ALT");
    }

    @Test
    void rifiutaLeOpzioniNonAmmesse() throws Exception {
        String posizione = crea(esempio("unica-soluzione"));
        // idPendenza gia' usato dalla stessa applicazione.
        aggiungiOpzione(CERT, opzione("FRRPLA90C41H501Y", "CERT2026-000058-UNICA", "DIRITTI_SEGRETERIA"), PRINCIPAL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("idPendenza")));
        // Debitore che non appartiene alla posizione.
        aggiungiOpzione(CERT, opzione("RSSMRA30A01H501I", "CERT2026-000058-ALT", "DIRITTI_SEGRETERIA"), PRINCIPAL)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("RSSMRA30A01H501I")));
        // Tipo pendenza non visibile.
        aggiungiOpzione(CERT, opzione("FRRPLA90C41H501Y", "CERT2026-000058-ALT", "TARI"), PRINCIPAL)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", containsString("TARI")));
        aggiungiOpzione(CERT, opzione("FRRPLA90C41H501Y", "CERT2026-000058-ALT", "DIRITTI_SEGRETERIA"), SOLO_LETTURA)
                .andExpect(status().isForbidden());
        // Opzione gia' ATTIVATA.
        attiva(idOpzione(posizione, 0));
        aggiungiOpzione(CERT, opzione("FRRPLA90C41H501Y", "CERT2026-000058-ALT", "DIRITTI_SEGRETERIA"), PRINCIPAL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("ATTIVATA")));
    }

    @Test
    void annullaERipristinaUnOpzioneEScriveLAudit() throws Exception {
        String idOpzione = idOpzione(crea(esempio("unica-soluzione")), 0);
        patchOpzione(CERT, idOpzione, "[{\"op\": \"replace\", \"path\": \"/stato\", \"value\": \"ANNULLATA\"}]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idOpzionePagamento", is(idOpzione)))
                .andExpect(jsonPath("$.stato", is("ANNULLATA")))
                .andExpect(jsonPath("$.pendenze[0].stato", is("ANNULLATO")));
        patchOpzione(CERT, idOpzione, "[{\"op\": \"replace\", \"path\": \"/stato\", \"value\": \"DISPONIBILE\"}]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato", is("DISPONIBILE")))
                .andExpect(jsonPath("$.pendenze[0].stato", is("NON_ESEGUITO")));

        List<GpAudit> audit = audit(PosizioneScritturaService.AZIONE_AUDIT_OPZIONE_MODIFICA);
        assertThat(audit).hasSize(2);
        assertThat(audit.get(0).getOggetto()).contains(idOpzione).contains("/stato").contains("CERT2026-000058-UNICA");
    }

    @Test
    void aggiornaLaNotificaSend() throws Exception {
        String idOpzione = idOpzione(crea(esempio("unica-soluzione")), 0);
        patchOpzione(CERT, idOpzione, "[{\"op\": \"replace\", \"path\": \"/sendAbilitato\", \"value\": true}]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sendAbilitato", is(true)));
        patchOpzione(CERT, idOpzione, "[{\"op\": \"replace\", \"path\": \"/sendAbilitato\", \"value\": false}]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sendAbilitato", is(false)));
    }

    @Test
    void rifiutaLePatchDellOpzioneNonAmmesse() throws Exception {
        String idOpzione = idOpzione(crea(esempio("unica-soluzione")), 0);
        patchOpzione(CERT, idOpzione, """
                [{"op": "replace", "path": "/stato", "value": "ANNULLATA"},
                 {"op": "replace", "path": "/sendAbilitato", "value": true}]
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("stessa richiesta")));
        patchOpzione(CERT, idOpzione, "[{\"op\": \"replace\", \"path\": \"/stato\", \"value\": \"ATTIVATA\"}]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("ANNULLATA")));
        patchOpzione(CERT, idOpzione, "[{\"op\": \"replace\", \"path\": \"/sendNav\", \"value\": \"301000000000000001\"}]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("sendNav")));
        patchOpzione(CERT, "00000000-0000-0000-0000-000000000000",
                "[{\"op\": \"replace\", \"path\": \"/stato\", \"value\": \"ANNULLATA\"}]")
                .andExpect(status().isNotFound());
        attiva(idOpzione);
        patchOpzione(CERT, idOpzione, "[{\"op\": \"replace\", \"path\": \"/stato\", \"value\": \"ANNULLATA\"}]")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("ATTIVATA")));
    }

    // ── Pendenze ────────────────────────────────────────────────────────────────

    @Test
    void aggiungeUnaRataAlPianoRatealeEScriveLAudit() throws Exception {
        String posizione = crea(esempio("unica-o-rateale"));
        String idRateale = idOpzione(posizione, 1);
        aggiungiPendenza(IMU, idRateale, pendenza("IMU2026-000017-R4", "IMU", "100.0"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/pendenze/" + APP_COD + "/IMU2026-000017-R4")))
                .andExpect(jsonPath("$.idA2A", is(APP_COD)))
                .andExpect(jsonPath("$.idPendenza", is("IMU2026-000017-R4")))
                .andExpect(jsonPath("$.numeroAvviso", matchesPattern("3\\d{17}")))
                .andExpect(jsonPath("$.opzionePagamento.idOpzionePagamento", is(idRateale)))
                .andExpect(jsonPath("$.opzionePagamento.numeroRata", is(4)))
                .andExpect(jsonPath("$.posizioneDebitoria.idPosizioneDebitoria", is(IMU)));

        List<GpAudit> audit = audit(PosizioneScritturaService.AZIONE_AUDIT_PENDENZA_CREATE);
        assertThat(audit).hasSize(1);
        assertThat(audit.get(0).getOggetto()).contains(IMU).contains(idRateale).contains("IMU2026-000017-R4");
    }

    @Test
    void rifiutaLePendenzeNonAmmesse() throws Exception {
        String posizione = crea(esempio("unica-o-rateale"));
        String idRateale = idOpzione(posizione, 1);
        // idPendenza gia' usato.
        aggiungiPendenza(IMU, idRateale, pendenza("IMU2026-000017-R1", "IMU", "100.0"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("idPendenza")));
        // Tipo pendenza non visibile.
        aggiungiPendenza(IMU, idRateale, pendenza("IMU2026-000017-R4", "TARI", "100.0"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", containsString("TARI")));
        // Opzione di un'altra posizione o inesistente.
        aggiungiPendenza(IMU, "00000000-0000-0000-0000-000000000000", pendenza("IMU2026-000017-R4", "IMU", "100.0"))
                .andExpect(status().isNotFound());
        // Opzione non DISPONIBILE.
        patchOpzione(IMU, idRateale, "[{\"op\": \"replace\", \"path\": \"/stato\", \"value\": \"ANNULLATA\"}]")
                .andExpect(status().isOk());
        aggiungiPendenza(IMU, idRateale, pendenza("IMU2026-000017-R4", "IMU", "100.0"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("DISPONIBILE")));
    }

    @Test
    void rifiutaLaPendenzaSuUnaTipologiaConUnaSolaRata() throws Exception {
        String posizione = crea(esempio("multa-con-riduzione"));
        aggiungiPendenza(MULTA, idOpzione(posizione, 0), pendenza("VERBALE2026-000123-BIS", "SANZIONE_CDS", "10.0"))
                .andExpect(status().isBadRequest());
    }

    // ── Debitori ────────────────────────────────────────────────────────────────

    private static final String PAOLA = "FRRPLA90C41H501Y";
    private static final String MARIO = "RSSMRA30A01H501I";

    private static String debitore(String identificativo, String idPendenza, String tipo) {
        return """
                {"soggetto": {"tipo": "F", "identificativo": "%s", "anagrafica": "Mario Rossi"},
                 "opzioniPagamento": [{"tipologia": "SOLUZIONE_UNICA", "pendenze": [%s]}]}
                """.formatted(identificativo, pendenza(idPendenza, tipo, "16.0"));
    }

    private ResultActions aggiungiDebitore(String body, String principal) throws Exception {
        return mvc.perform(post(URL + "/" + CERT + "/debitori").contentType(MediaType.APPLICATION_JSON)
                .content(body).with(httpBasic(principal, PASSWORD)));
    }

    private ResultActions patchDebitore(String identificativo, String body) throws Exception {
        return mvc.perform(patch(URL + "/" + CERT + "/debitori/" + identificativo).contentType(JSON_PATCH)
                .content(body).with(httpBasic(PRINCIPAL, PASSWORD)));
    }

    private ResultActions rimuoviDebitore(String identificativo, String principal) throws Exception {
        return mvc.perform(delete(URL + "/" + CERT + "/debitori/" + identificativo)
                .with(httpBasic(principal, PASSWORD)));
    }

    @Test
    void aggiungeAggiornaERimuoveUnDebitoreEScriveLAudit() throws Exception {
        crea(esempio("unica-soluzione"));
        aggiungiDebitore(debitore(MARIO, "CERT2026-000058-MARIO", "DIRITTI_SEGRETERIA"), PRINCIPAL)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.soggetto.identificativo", is(MARIO)))
                .andExpect(jsonPath("$.rimosso", is(false)))
                .andExpect(jsonPath("$.opzioniPagamento[0].pendenze[0].idPendenza", is("CERT2026-000058-MARIO")))
                .andExpect(jsonPath("$.opzioniPagamento[0].pendenze[0].numeroAvviso", matchesPattern("3\\d{17}")));

        patchDebitore(MARIO, """
                [{"op": "replace", "path": "/soggetto/anagrafica", "value": "Mario Rossi Bianchi"},
                 {"op": "add", "path": "/soggetto/email", "value": "mario@example.org"}]
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.soggetto.anagrafica", is("Mario Rossi Bianchi")))
                .andExpect(jsonPath("$.soggetto.email", is("mario@example.org")));

        rimuoviDebitore(MARIO, PRINCIPAL).andExpect(status().isNoContent());

        // Il dettaglio lo mostra rimosso, con le pendenze annullate; la lista non lo trova piu'.
        mvc.perform(get(URL + "/" + CERT).with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.debitori", hasSize(2)))
                .andExpect(jsonPath("$.debitori[1].soggetto.identificativo", is(MARIO)))
                .andExpect(jsonPath("$.debitori[1].rimosso", is(true)))
                .andExpect(jsonPath("$.debitori[1].opzioniPagamento[0].stato", is("ANNULLATA")))
                .andExpect(jsonPath("$.debitori[1].opzioniPagamento[0].pendenze[0].stato", is("ANNULLATO")));
        mvc.perform(get("/posizioni-debitorie").param("identificativoDebitore", MARIO)
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(0)));
        mvc.perform(get("/posizioni-debitorie").param("identificativoDebitore", PAOLA)
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)));
        // Un debitore rimosso non si aggiorna e non si rimuove di nuovo.
        patchDebitore(MARIO, "[{\"op\": \"replace\", \"path\": \"/soggetto/anagrafica\", \"value\": \"x\"}]")
                .andExpect(status().isNotFound());
        rimuoviDebitore(MARIO, PRINCIPAL).andExpect(status().isNotFound());

        assertThat(audit(PosizioneScritturaService.AZIONE_AUDIT_DEBITORE_CREATE)).hasSize(1);
        List<GpAudit> modifica = audit(PosizioneScritturaService.AZIONE_AUDIT_DEBITORE_MODIFICA);
        assertThat(modifica).hasSize(1);
        assertThat(modifica.get(0).getOggetto()).contains(MARIO).contains("/soggetto/anagrafica");
        List<GpAudit> elimina = audit(PosizioneScritturaService.AZIONE_AUDIT_DEBITORE_ELIMINA);
        assertThat(elimina).hasSize(1);
        assertThat(elimina.get(0).getOggetto()).contains(MARIO).contains("CERT2026-000058-MARIO");
    }

    @Test
    void rifiutaIDebitoriNonAmmessi() throws Exception {
        String posizione = crea(esempio("unica-soluzione"));
        // identificativo gia' di un debitore attivo: regola di validazione della libreria, come in v3.
        aggiungiDebitore(debitore(PAOLA, "CERT2026-000058-BIS", "DIRITTI_SEGRETERIA"), PRINCIPAL)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString(PAOLA)));
        // La libreria aggiunge il debitore all'aggregato prima di validarlo: in esercizio il rifiuto
        // annulla la transazione, qui le richieste condividono quella del test.
        entityManager.clear();
        // Tipo pendenza non visibile, operatore senza scrittura.
        aggiungiDebitore(debitore(MARIO, "CERT2026-000058-MARIO", "TARI"), PRINCIPAL)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", containsString("TARI")));
        aggiungiDebitore(debitore(MARIO, "CERT2026-000058-MARIO", "DIRITTI_SEGRETERIA"), SOLO_LETTURA)
                .andExpect(status().isForbidden());
        // Unico debitore della posizione.
        rimuoviDebitore(PAOLA, PRINCIPAL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("unico")));
        // PATCH non ammesse.
        patchDebitore(PAOLA, "[{\"op\": \"remove\", \"path\": \"/soggetto/identificativo\"}]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("identificativo")));
        patchDebitore(PAOLA, "[{\"op\": \"replace\", \"path\": \"/soggetto/nazione\", \"value\": \"italia\"}]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("nazione")));
        patchDebitore(PAOLA, "[{\"op\": \"replace\", \"path\": \"/opzioniPagamento\", \"value\": []}]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("/opzioniPagamento")));
        patchDebitore(MARIO, "[{\"op\": \"replace\", \"path\": \"/soggetto/anagrafica\", \"value\": \"x\"}]")
                .andExpect(status().isNotFound());
        // Posizione gia' pagata.
        attiva(idOpzione(posizione, 0));
        aggiungiDebitore(debitore(MARIO, "CERT2026-000058-MARIO", "DIRITTI_SEGRETERIA"), PRINCIPAL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("ATTIVATA")));
    }

    @Test
    void lOperatoreDeveVedereLePendenzeDelDebitore() throws Exception {
        crea(esempio("unica-soluzione"));
        // Debitore con una pendenza TARI, aggiunto da chi vede tutti i tipi.
        aggiungiDebitore(debitore(MARIO, "CERT2026-000058-MARIO", "TARI"), TUTTI_I_TIPI)
                .andExpect(status().isCreated());
        patchDebitore(MARIO, "[{\"op\": \"replace\", \"path\": \"/soggetto/anagrafica\", \"value\": \"x\"}]")
                .andExpect(status().isNotFound());
        rimuoviDebitore(MARIO, PRINCIPAL).andExpect(status().isNotFound());
        rimuoviDebitore(MARIO, TUTTI_I_TIPI).andExpect(status().isNoContent());
    }
}
