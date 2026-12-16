package it.govpay.console.stazione;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import it.govpay.common.auth.GovpayPasswordEncoder;
import it.govpay.console.entity.Acl;
import it.govpay.console.entity.Dominio;
import it.govpay.console.entity.Intermediario;
import it.govpay.console.entity.Operatore;
import it.govpay.console.entity.Stazione;
import it.govpay.console.entity.Utenza;
import it.govpay.console.repository.AclRepository;
import it.govpay.console.repository.ConsoleDominioRepository;
import it.govpay.console.repository.GpAuditRepository;
import it.govpay.console.repository.IntermediarioRepository;
import it.govpay.console.repository.OperatoreRepository;
import it.govpay.console.repository.StazioneRepository;
import it.govpay.console.repository.UtenzaRepository;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class StazioneControllerIntegrationTest {

    private static final String PRINCIPAL = "operatore1";
    private static final String PASSWORD = "secret";

    private static final MediaType JSON_PATCH = MediaType.valueOf("application/json-patch+json");

    @Autowired
    private MockMvc mvc;
    @Autowired
    private GovpayPasswordEncoder encoder;
    @Autowired
    private UtenzaRepository utenzaRepository;
    @Autowired
    private OperatoreRepository operatoreRepository;
    @Autowired
    private IntermediarioRepository intermediarioRepository;
    @Autowired
    private StazioneRepository stazioneRepository;
    @Autowired
    private ConsoleDominioRepository dominioRepository;
    @Autowired
    private AclRepository aclRepository;
    @Autowired
    private GpAuditRepository gpAuditRepository;

    @BeforeEach
    void setup() {
        Utenza utenza = new Utenza();
        utenza.setPrincipal(PRINCIPAL);
        utenza.setPrincipalOriginale(PRINCIPAL);
        utenza.setAbilitato(true);
        utenza.setAutorizzazioneDominiStar(true);
        utenza.setAutorizzazioneTipiVersStar(true);
        utenza.setRuoli("OPERATORE");
        utenza.setPassword(encoder.encode(PASSWORD));
        utenzaRepository.save(utenza);

        Operatore op = new Operatore();
        op.setNome("Operatore Uno");
        op.setIdUtenza(utenza.getId());
        operatoreRepository.save(op);
        grantScrittura(PRINCIPAL);

        Intermediario int1 = newIntermediario("01234567890");
        Intermediario int2 = newIntermediario("01234567891");

        Stazione s1 = newStazione("01234567890_01", 1, "V2", true, int1);
        newStazione("01234567890_02", 2, "V1", false, int1);
        newStazione("01234567890_03", 3, "V2", true, int1);
        newStazione("01234567891_01", 1, "V2", true, int2);

        Dominio dom = new Dominio();
        dom.setCodDominio("11111111111");
        dom.setRagioneSociale("Comune di Test");
        dom.setAuxDigit(0);
        dom.setStazione(s1);
        dominioRepository.save(dom);
    }

    private Intermediario newIntermediario(String cod) {
        Intermediario i = new Intermediario();
        i.setCodIntermediario(cod);
        i.setDenominazione("Denom " + cod);
        i.setPrincipal("p-" + cod);
        i.setPrincipalOriginale("p-" + cod);
        i.setCodConnettorePdd("CONN-" + cod);
        i.setAbilitato(true);
        return intermediarioRepository.save(i);
    }

    private Stazione newStazione(String cod, int appCode, String versione, boolean abilitato, Intermediario parent) {
        Stazione s = new Stazione();
        s.setCodStazione(cod);
        s.setApplicationCode(appCode);
        s.setVersione(versione);
        s.setAbilitato(abilitato);
        s.setPassword("");
        s.setIntermediario(parent);
        return stazioneRepository.save(s);
    }

    // --- List ---

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(get("/intermediari/01234567890/stazioni"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void listDefaultIsSliceWithoutTotals() throws Exception {
        mvc.perform(get("/intermediari/01234567890/stazioni").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(3)))
                .andExpect(jsonPath("$.pagination.hasNextPage", is(false)))
                .andExpect(jsonPath("$.pagination.totalResults").doesNotExist());
    }

    @Test
    void listOnlyReturnsStazioniOfThatIntermediario() throws Exception {
        mvc.perform(get("/intermediari/01234567891/stazioni").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idStazione", is("01234567891_01")));
    }

    @Test
    void listTotalTrueIncludesCount() throws Exception {
        mvc.perform(get("/intermediari/01234567890/stazioni").param("total", "true")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.totalResults", is(3)))
                .andExpect(jsonPath("$.pagination.totalPages", is(1)));
    }

    @Test
    void listSliceSignalsHasNextPage() throws Exception {
        mvc.perform(get("/intermediari/01234567890/stazioni").param("limit", "2")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(2)))
                .andExpect(jsonPath("$.pagination.hasNextPage", is(true)));
    }

    @Test
    void filterByCodStazionePartial() throws Exception {
        mvc.perform(get("/intermediari/01234567890/stazioni").param("idStazione", "_02")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idStazione", is("01234567890_02")));
    }

    @Test
    void filterByAbilitato() throws Exception {
        mvc.perform(get("/intermediari/01234567890/stazioni").param("abilitato", "false")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idStazione", is("01234567890_02")));
    }

    @Test
    void defaultSortByIdStazioneAsc() throws Exception {
        mvc.perform(get("/intermediari/01234567890/stazioni").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[*].idStazione",
                        contains("01234567890_01", "01234567890_02", "01234567890_03")));
    }

    @Test
    void customSortDesc() throws Exception {
        mvc.perform(get("/intermediari/01234567890/stazioni").param("sort", "-idStazione")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[*].idStazione",
                        contains("01234567890_03", "01234567890_02", "01234567890_01")));
    }

    @Test
    void sortSulNomeInternoDellaColonnaReturns400() throws Exception {
        // codStazione era il nome accettato prima: ora il campo pubblico e' idStazione,
        // lo stesso della rappresentazione e del path.
        mvc.perform(get("/intermediari/01234567890/stazioni").param("sort", "codStazione")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("idStazione")));
    }

    @Test
    void unknownSortFieldReturns400() throws Exception {
        mvc.perform(get("/intermediari/01234567890/stazioni").param("sort", "-bogus")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("bogus")));
    }

    @Test
    void listUnknownIntermediarioReturns404() throws Exception {
        mvc.perform(get("/intermediari/99999999998/stazioni").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType("application/problem+json"));
    }

    // --- Get detail ---

    @Test
    void getExistingReturnsDetailWithEtagAndDomini() throws Exception {
        mvc.perform(get("/intermediari/01234567890/stazioni/01234567890_01").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andExpect(jsonPath("$.idStazione", is("01234567890_01")))
                .andExpect(jsonPath("$.versione", is("V2")))
                .andExpect(jsonPath("$.abilitato", is(true)))
                .andExpect(jsonPath("$.domini", hasSize(1)))
                .andExpect(jsonPath("$.domini[0].idDominio", is("11111111111")))
                .andExpect(jsonPath("$.domini[0].ragioneSociale", is("Comune di Test")))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void getUnknownReturns404() throws Exception {
        mvc.perform(get("/intermediari/01234567890/stazioni/01234567890_99").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isNotFound());
    }

    @Test
    void getStazioneUnderWrongParentReturns404() throws Exception {
        mvc.perform(get("/intermediari/01234567891/stazioni/01234567890_01").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isNotFound());
    }

    // --- Create ---

    @Test
    void createReturns201WithLocationAndEtag() throws Exception {
        String body = """
                {"idStazione":"01234567890_07","versione":"V2","abilitato":true}""";
        mvc.perform(post("/intermediari/01234567890/stazioni").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/stazioni/01234567890_07")))
                .andExpect(header().exists("ETag"))
                .andExpect(jsonPath("$.idStazione", is("01234567890_07")))
                .andExpect(jsonPath("$.versione", is("V2")));
    }

    @Test
    void createDuplicateReturns409() throws Exception {
        String body = """
                {"idStazione":"01234567890_01","versione":"V2","abilitato":true}""";
        mvc.perform(post("/intermediari/01234567890/stazioni").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }

    @Test
    void createWithPrefixMismatchReturns422() throws Exception {
        String body = """
                {"idStazione":"01234567891_05","versione":"V2","abilitato":true}""";
        mvc.perform(post("/intermediari/01234567890/stazioni").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void createWithApplicationCodeOutOfRangeReturns422() throws Exception {
        String body = """
                {"idStazione":"01234567890_00","versione":"V2","abilitato":true}""";
        mvc.perform(post("/intermediari/01234567890/stazioni").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void createWithApplicationCodeDiUnaCifraReturns400() throws Exception {
        String body = """
                {"idStazione":"01234567890_1","versione":"V2","abilitato":true}""";
        mvc.perform(post("/intermediari/01234567890/stazioni").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("idStazione")));
    }

    @Test
    void createWithApplicationCodeDiTreCifreReturns400() throws Exception {
        String body = """
                {"idStazione":"01234567890_001","versione":"V2","abilitato":true}""";
        mvc.perform(post("/intermediari/01234567890/stazioni").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("idStazione")));
    }

    @Test
    void getWithIdStazioneFuoriPatternReturns400() throws Exception {
        mvc.perform(get("/intermediari/01234567890/stazioni/STAZ-01").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void createWithMissingFieldReturns400() throws Exception {
        String body = """
                {"idStazione":"01234567890_08","abilitato":true}""";
        mvc.perform(post("/intermediari/01234567890/stazioni").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createUnderUnknownIntermediarioReturns404() throws Exception {
        String body = """
                {"idStazione":"99999999998_01","versione":"V2","abilitato":true}""";
        mvc.perform(post("/intermediari/99999999998/stazioni").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }

    @Test
    void createWritesAudit() throws Exception {
        long before = countAudit("STAZIONE_CREATE");
        String body = """
                {"idStazione":"01234567890_09","versione":"V1","abilitato":true}""";
        mvc.perform(post("/intermediari/01234567890/stazioni").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        org.assertj.core.api.Assertions.assertThat(countAudit("STAZIONE_CREATE")).isEqualTo(before + 1);
    }

    // --- Replace ---

    @Test
    void replaceWithCorrectIfMatchSucceeds() throws Exception {
        String etag = currentEtag("01234567890", "01234567890_01");
        String body = """
                {"versione":"V1","abilitato":false}""";
        String newEtag = mvc.perform(put("/intermediari/01234567890/stazioni/01234567890_01")
                        .with(httpBasic(PRINCIPAL, PASSWORD)).header("If-Match", etag)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versione", is("V1")))
                .andExpect(jsonPath("$.abilitato", is(false)))
                .andReturn().getResponse().getHeader("ETag");
        org.assertj.core.api.Assertions.assertThat(newEtag).isNotEqualTo(etag);
    }

    @Test
    void replaceWithWrongIfMatchReturns412() throws Exception {
        String body = """
                {"versione":"V1","abilitato":false}""";
        mvc.perform(put("/intermediari/01234567890/stazioni/01234567890_01").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", "\"deadbeef\"")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionFailed());
    }

    @Test
    void replaceWithoutIfMatchReturns428() throws Exception {
        String body = """
                {"versione":"V1","abilitato":false}""";
        mvc.perform(put("/intermediari/01234567890/stazioni/01234567890_01").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionRequired());
    }

    @Test
    void replaceUnknownReturns404() throws Exception {
        String body = """
                {"versione":"V1","abilitato":false}""";
        mvc.perform(put("/intermediari/01234567890/stazioni/01234567890_99").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", "*")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }

    @Test
    void replaceWritesAudit() throws Exception {
        long before = countAudit("STAZIONE_MODIFICA");
        String etag = currentEtag("01234567890", "01234567890_01");
        String body = """
                {"versione":"V1","abilitato":true}""";
        mvc.perform(put("/intermediari/01234567890/stazioni/01234567890_01").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        org.assertj.core.api.Assertions.assertThat(countAudit("STAZIONE_MODIFICA")).isEqualTo(before + 1);
    }

    // --- Patch ---

    @Test
    void patchReplaceVersioneSucceeds() throws Exception {
        String etag = currentEtag("01234567890", "01234567890_01");
        String patchDoc = """
                [{"op":"replace","path":"/versione","value":"V1"}]""";
        mvc.perform(patch("/intermediari/01234567890/stazioni/01234567890_01").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(patchDoc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versione", is("V1")))
                .andExpect(jsonPath("$.abilitato", is(true)));
    }

    @Test
    void patchChangingIdStazioneReturns400() throws Exception {
        String etag = currentEtag("01234567890", "01234567890_01");
        String patchDoc = """
                [{"op":"replace","path":"/idStazione","value":"01234567890_77"}]""";
        mvc.perform(patch("/intermediari/01234567890/stazioni/01234567890_01").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(patchDoc))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("idStazione")));
    }

    @Test
    void patchModifyingDominiReturns400() throws Exception {
        String etag = currentEtag("01234567890", "01234567890_01");
        String patchDoc = """
                [{"op":"replace","path":"/domini","value":[]}]""";
        mvc.perform(patch("/intermediari/01234567890/stazioni/01234567890_01").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(patchDoc))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("domini")));
    }

    @Test
    void patchWithWrongIfMatchReturns412() throws Exception {
        String patchDoc = """
                [{"op":"replace","path":"/versione","value":"V1"}]""";
        mvc.perform(patch("/intermediari/01234567890/stazioni/01234567890_01").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", "\"deadbeef\"")
                        .contentType(JSON_PATCH).content(patchDoc))
                .andExpect(status().isPreconditionFailed());
    }

    @Test
    void patchUnsupportedPointerReturns400() throws Exception {
        String etag = currentEtag("01234567890", "01234567890_01");
        String patchDoc = """
                [{"op":"replace","path":"/nested/x","value":"V1"}]""";
        mvc.perform(patch("/intermediari/01234567890/stazioni/01234567890_01").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(patchDoc))
                .andExpect(status().isBadRequest());
    }

    @Test
    void etagReflectsDominiChanges() throws Exception {
        String etagBefore = currentEtag("01234567890", "01234567890_01");

        Stazione s1 = stazioneRepository.findByCodStazione("01234567890_01").orElseThrow();
        Dominio extra = new Dominio();
        extra.setCodDominio("22222222222");
        extra.setRagioneSociale("Secondo Comune");
        extra.setAuxDigit(0);
        extra.setStazione(s1);
        dominioRepository.save(extra);

        String etagAfter = currentEtag("01234567890", "01234567890_01");
        org.assertj.core.api.Assertions.assertThat(etagAfter).isNotEqualTo(etagBefore);
    }

    private String currentEtag(String idIntermediario, String idStazione) throws Exception {
        return mvc.perform(get("/intermediari/" + idIntermediario + "/stazioni/" + idStazione)
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader("ETag");
    }

    private long countAudit(String azione) {
        return gpAuditRepository.findAll().stream()
                .filter(a -> azione.equals(a.getTipoOggetto()))
                .count();
    }

    private void grantScrittura(String principal) {
        grant(principal, "RW");
    }

    private void grantLettura(String principal) {
        grant(principal, "R");
    }

    private void grant(String principal, String diritti) {
        Utenza u = utenzaRepository.findByPrincipal(principal).orElseThrow();
        Acl acl = new Acl();
        acl.setIdUtenza(u.getId());
        acl.setServizio("Anagrafica PagoPA");
        acl.setDiritti(diritti);
        aclRepository.save(acl);
    }

    // --- ACL enforcement (issue #81) ---

    @Test
    void senzaDirittoLetturaReturns403() throws Exception {
        Utenza utenza = new Utenza();
        utenza.setPrincipal("senza-diritto");
        utenza.setPrincipalOriginale("senza-diritto");
        utenza.setAbilitato(true);
        utenza.setAutorizzazioneDominiStar(true);
        utenza.setAutorizzazioneTipiVersStar(true);
        utenza.setRuoli("OPERATORE");
        utenza.setPassword(encoder.encode(PASSWORD));
        utenzaRepository.save(utenza);

        mvc.perform(get("/intermediari/01234567890/stazioni").with(httpBasic("senza-diritto", PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void senzaDirittoScritturaReturns403() throws Exception {
        Utenza utenza = new Utenza();
        utenza.setPrincipal("senza-diritto");
        utenza.setPrincipalOriginale("senza-diritto");
        utenza.setAbilitato(true);
        utenza.setAutorizzazioneDominiStar(true);
        utenza.setAutorizzazioneTipiVersStar(true);
        utenza.setRuoli("OPERATORE");
        utenza.setPassword(encoder.encode(PASSWORD));
        utenzaRepository.save(utenza);

        String body = """
                {"idStazione":"01234567890_07","versione":"V2","abilitato":true}""";
        mvc.perform(post("/intermediari/01234567890/stazioni").with(httpBasic("senza-diritto", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType("application/problem+json"));
    }

    /**
     * Distingue R da W: senza questo test un requireLettura scambiato per
     * requireScrittura (o viceversa) passerebbe comunque, perche' il principal
     * condiviso ha sempre RW. Qui l'operatore ha SOLO R: il GET deve riuscire,
     * la scrittura no.
     */
    @Test
    void soloDirittoDiLetturaConsenteGetENonScrittura() throws Exception {
        Utenza utenza = new Utenza();
        utenza.setPrincipal("solo-lettura");
        utenza.setPrincipalOriginale("solo-lettura");
        utenza.setAbilitato(true);
        utenza.setAutorizzazioneDominiStar(true);
        utenza.setAutorizzazioneTipiVersStar(true);
        utenza.setRuoli("OPERATORE");
        utenza.setPassword(encoder.encode(PASSWORD));
        utenzaRepository.save(utenza);
        grantLettura("solo-lettura");

        mvc.perform(get("/intermediari/01234567890/stazioni").with(httpBasic("solo-lettura", PASSWORD)))
                .andExpect(status().isOk());

        String body = """
                {"idStazione":"01234567890_08","versione":"V2","abilitato":true}""";
        mvc.perform(post("/intermediari/01234567890/stazioni").with(httpBasic("solo-lettura", PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    /** Il 403 deve precedere il 404: un id inesistente non deve trapelare a chi non ha diritti. */
    @Test
    void getInesistenteSenzaDirittoReturns403NonRivela404() throws Exception {
        Utenza utenza = new Utenza();
        utenza.setPrincipal("senza-diritto-404");
        utenza.setPrincipalOriginale("senza-diritto-404");
        utenza.setAbilitato(true);
        utenza.setAutorizzazioneDominiStar(true);
        utenza.setAutorizzazioneTipiVersStar(true);
        utenza.setRuoli("OPERATORE");
        utenza.setPassword(encoder.encode(PASSWORD));
        utenzaRepository.save(utenza);

        mvc.perform(get("/intermediari/01234567890/stazioni/01234567890_99").with(httpBasic("senza-diritto-404", PASSWORD)))
                .andExpect(status().isForbidden());
    }
}
