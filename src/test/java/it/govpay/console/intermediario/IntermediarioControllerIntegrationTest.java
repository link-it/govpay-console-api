package it.govpay.console.intermediario;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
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
import it.govpay.console.entity.Intermediario;
import it.govpay.console.entity.Operatore;
import it.govpay.console.entity.Utenza;
import it.govpay.console.repository.AclRepository;
import it.govpay.console.repository.GpAuditRepository;
import it.govpay.console.repository.IntermediarioRepository;
import it.govpay.console.repository.OperatoreRepository;
import it.govpay.console.repository.UtenzaRepository;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class IntermediarioControllerIntegrationTest {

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

        newIntermediario("01234567890", "Alfa SPA", "p-alfa", "CONN-PDD-1", true);
        newIntermediario("01234567891", "Beta SRL", "p-beta", "CONN-PDD-2", false);
        newIntermediario("01234567892", "Gamma SCARL", "p-gamma", "CONN-PDD-3", true);
    }

    private void newIntermediario(String cod, String denom, String principal, String pdd, boolean abilitato) {
        Intermediario i = new Intermediario();
        i.setCodIntermediario(cod);
        i.setDenominazione(denom);
        i.setPrincipal(principal);
        i.setPrincipalOriginale(principal);
        i.setCodConnettorePdd(pdd);
        i.setAbilitato(abilitato);
        intermediarioRepository.save(i);
    }

    // --- List ---

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(get("/intermediari"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void listDefaultIsSliceWithoutTotals() throws Exception {
        mvc.perform(get("/intermediari").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(3)))
                .andExpect(jsonPath("$.pagination.page", is(1)))
                .andExpect(jsonPath("$.pagination.limit", is(25)))
                .andExpect(jsonPath("$.pagination.hasNextPage", is(false)))
                .andExpect(jsonPath("$.pagination.totalResults").doesNotExist())
                .andExpect(jsonPath("$.pagination.totalPages").doesNotExist());
    }

    @Test
    void listTotalTrueIncludesCount() throws Exception {
        mvc.perform(get("/intermediari").param("total", "true").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.totalResults", is(3)))
                .andExpect(jsonPath("$.pagination.totalPages", is(1)));
    }

    @Test
    void listSliceSignalsHasNextPage() throws Exception {
        mvc.perform(get("/intermediari").param("limit", "2").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(2)))
                .andExpect(jsonPath("$.pagination.hasNextPage", is(true)));
    }

    @Test
    void filterByCodIntermediarioPartial() throws Exception {
        mvc.perform(get("/intermediari").param("idIntermediario", "7890").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idIntermediario", is("01234567890")));
    }

    @Test
    void filterByDenominazionePartialCaseInsensitive() throws Exception {
        mvc.perform(get("/intermediari").param("denominazione", "alf").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idIntermediario", is("01234567890")));
    }

    @Test
    void filterByAbilitato() throws Exception {
        mvc.perform(get("/intermediari").param("abilitato", "false").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idIntermediario", is("01234567891")));
    }

    @Test
    void defaultSortByIdIntermediarioAsc() throws Exception {
        mvc.perform(get("/intermediari").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[*].idIntermediario",
                        contains("01234567890", "01234567891", "01234567892")));
    }

    @Test
    void customSortDesc() throws Exception {
        mvc.perform(get("/intermediari").param("sort", "-idIntermediario").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[*].idIntermediario",
                        contains("01234567892", "01234567891", "01234567890")));
    }

    @Test
    void sortSulNomeInternoDellaColonnaReturns400() throws Exception {
        // codIntermediario era il nome accettato prima: ora il campo pubblico e'
        // uno solo, e il messaggio di errore indica quali sono.
        mvc.perform(get("/intermediari").param("sort", "codIntermediario").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("idIntermediario")));
    }

    @Test
    void unknownSortFieldReturns400() throws Exception {
        mvc.perform(get("/intermediari").param("sort", "-bogus").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.detail", containsString("bogus")));
    }

    // --- Get detail + ETag ---

    @Test
    void getExistingReturnsDetailWithEtag() throws Exception {
        mvc.perform(get("/intermediari/01234567890").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andExpect(jsonPath("$.idIntermediario", is("01234567890")))
                .andExpect(jsonPath("$.denominazione", is("Alfa SPA")))
                .andExpect(jsonPath("$.principalPagoPa", is("p-alfa")))
                .andExpect(jsonPath("$.abilitato", is(true)))
                .andExpect(jsonPath("$.codConnettorePagoPa").doesNotExist());
    }

    @Test
    void getUnknownReturns404() throws Exception {
        mvc.perform(get("/intermediari/99999999999").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType("application/problem+json"));
    }

    // --- Create ---

    @Test
    void createReturns201WithLocationAndEtag() throws Exception {
        String body = """
                {"idIntermediario":"01234567894","denominazione":"Delta","principalPagoPa":"p-delta","abilitato":true}""";
        mvc.perform(post("/intermediari").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/intermediari/01234567894")))
                .andExpect(header().exists("ETag"))
                .andExpect(jsonPath("$.idIntermediario", is("01234567894")))
                .andExpect(jsonPath("$.denominazione", is("Delta")));
    }

    @Test
    void createDuplicateReturns409() throws Exception {
        String body = """
                {"idIntermediario":"01234567890","denominazione":"Dup","principalPagoPa":"p","abilitato":true}""";
        mvc.perform(post("/intermediari").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void createWithIdIntermediarioNonNumericoReturns400() throws Exception {
        String body = """
                {"idIntermediario":"INT-001","denominazione":"Delta","principalPagoPa":"p-delta","abilitato":true}""";
        mvc.perform(post("/intermediari").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.errors[0].field", is("idIntermediario")));
    }

    @Test
    void createWithIdIntermediarioDi10CifreReturns400() throws Exception {
        String body = """
                {"idIntermediario":"0123456789","denominazione":"Delta","principalPagoPa":"p-delta","abilitato":true}""";
        mvc.perform(post("/intermediari").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("idIntermediario")));
    }

    @Test
    void getWithIdIntermediarioNonNumericoReturns400() throws Exception {
        mvc.perform(get("/intermediari/INT-001").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void createWithMissingFieldReturns400() throws Exception {
        String body = """
                {"idIntermediario":"01234567894","principalPagoPa":"p","abilitato":true}""";
        mvc.perform(post("/intermediari").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void createWritesAudit() throws Exception {
        long before = countAudit("INTERMEDIARIO_CREATE");
        String body = """
                {"idIntermediario":"01234567893","denominazione":"Aud","principalPagoPa":"p","abilitato":true}""";
        mvc.perform(post("/intermediari").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        org.assertj.core.api.Assertions.assertThat(countAudit("INTERMEDIARIO_CREATE")).isEqualTo(before + 1);
    }

    // --- Replace (PUT) ---

    @Test
    void replaceWithCorrectIfMatchSucceeds() throws Exception {
        String etag = currentEtag("01234567890");
        String body = """
                {"denominazione":"Alfa Aggiornata","principalPagoPa":"p-alfa2","abilitato":false}""";
        String newEtag = mvc.perform(put("/intermediari/01234567890").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.denominazione", is("Alfa Aggiornata")))
                .andExpect(jsonPath("$.abilitato", is(false)))
                .andReturn().getResponse().getHeader("ETag");
        org.assertj.core.api.Assertions.assertThat(newEtag).isNotEqualTo(etag);
    }

    @Test
    void replaceWithWrongIfMatchReturns412() throws Exception {
        String body = """
                {"denominazione":"X","principalPagoPa":"p","abilitato":true}""";
        mvc.perform(put("/intermediari/01234567890").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", "\"deadbeef\"")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionFailed())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void replaceWithoutIfMatchReturns428() throws Exception {
        String body = """
                {"denominazione":"X","principalPagoPa":"p","abilitato":true}""";
        mvc.perform(put("/intermediari/01234567890").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionRequired())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void replaceUnknownReturns404() throws Exception {
        String body = """
                {"denominazione":"X","principalPagoPa":"p","abilitato":true}""";
        mvc.perform(put("/intermediari/99999999999").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", "*")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }

    @Test
    void replaceWritesAudit() throws Exception {
        long before = countAudit("INTERMEDIARIO_MODIFICA");
        String etag = currentEtag("01234567890");
        String body = """
                {"denominazione":"Alfa Mod","principalPagoPa":"p","abilitato":true}""";
        mvc.perform(put("/intermediari/01234567890").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        org.assertj.core.api.Assertions.assertThat(countAudit("INTERMEDIARIO_MODIFICA")).isEqualTo(before + 1);
    }

    // --- Patch (JSON Patch) ---

    @Test
    void patchReplaceFieldSucceeds() throws Exception {
        String etag = currentEtag("01234567890");
        String patch = """
                [{"op":"replace","path":"/denominazione","value":"Alfa Patchata"}]""";
        mvc.perform(patch("/intermediari/01234567890").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(patch))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.denominazione", is("Alfa Patchata")))
                .andExpect(jsonPath("$.principalPagoPa", is("p-alfa")));
    }

    @Test
    void patchChangingIdIntermediarioReturns400() throws Exception {
        String etag = currentEtag("01234567890");
        String patch = """
                [{"op":"replace","path":"/idIntermediario","value":"01234567899"}]""";
        mvc.perform(patch("/intermediari/01234567890").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(patch))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("idIntermediario")));
    }

    @Test
    void patchRemovingRequiredFieldReturns400() throws Exception {
        String etag = currentEtag("01234567890");
        String patch = """
                [{"op":"remove","path":"/principalPagoPa"}]""";
        mvc.perform(patch("/intermediari/01234567890").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(patch))
                .andExpect(status().isBadRequest());
    }

    @Test
    void patchWithWrongIfMatchReturns412() throws Exception {
        String patch = """
                [{"op":"replace","path":"/denominazione","value":"X"}]""";
        mvc.perform(patch("/intermediari/01234567890").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", "\"deadbeef\"")
                        .contentType(JSON_PATCH).content(patch))
                .andExpect(status().isPreconditionFailed());
    }

    @Test
    void patchUnsupportedPointerReturns400() throws Exception {
        String etag = currentEtag("01234567890");
        String patch = """
                [{"op":"replace","path":"/nested/field","value":"X"}]""";
        mvc.perform(patch("/intermediari/01234567890").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(patch))
                .andExpect(status().isBadRequest());
    }

    private String currentEtag(String cod) throws Exception {
        return mvc.perform(get("/intermediari/" + cod).with(httpBasic(PRINCIPAL, PASSWORD)))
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

        mvc.perform(get("/intermediari").with(httpBasic("senza-diritto", PASSWORD)))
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
                {"idIntermediario":"01234567894","denominazione":"Delta","principalPagoPa":"p-delta","abilitato":true}""";
        mvc.perform(post("/intermediari").with(httpBasic("senza-diritto", PASSWORD))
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

        mvc.perform(get("/intermediari").with(httpBasic("solo-lettura", PASSWORD)))
                .andExpect(status().isOk());

        String body = """
                {"idIntermediario":"01234567895","denominazione":"Epsilon","principalPagoPa":"p-epsilon","abilitato":true}""";
        mvc.perform(post("/intermediari").with(httpBasic("solo-lettura", PASSWORD))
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

        mvc.perform(get("/intermediari/99999999999").with(httpBasic("senza-diritto-404", PASSWORD)))
                .andExpect(status().isForbidden());
    }
}
