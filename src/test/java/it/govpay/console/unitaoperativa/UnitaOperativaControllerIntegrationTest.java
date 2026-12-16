package it.govpay.console.unitaoperativa;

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
import it.govpay.console.entity.Operatore;
import it.govpay.console.entity.UnitaOperativa;
import it.govpay.console.entity.Utenza;
import it.govpay.console.entity.UtenzaDominio;
import it.govpay.console.repository.AclRepository;
import it.govpay.console.repository.ConsoleDominioRepository;
import it.govpay.console.repository.GpAuditRepository;
import it.govpay.console.repository.OperatoreRepository;
import it.govpay.console.repository.UnitaOperativaRepository;
import it.govpay.console.repository.UtenzaDominioRepository;
import it.govpay.console.repository.UtenzaRepository;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class UnitaOperativaControllerIntegrationTest {

    private static final String PRINCIPAL = "operatore1";
    private static final String PASSWORD = "secret";
    private static final String ID_DOMINIO = "12345678901";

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
    private ConsoleDominioRepository dominioRepository;
    @Autowired
    private UnitaOperativaRepository uoRepository;
    @Autowired
    private UtenzaDominioRepository utenzaDominioRepository;
    @Autowired
    private GpAuditRepository gpAuditRepository;
    @Autowired
    private AclRepository aclRepository;

    private Dominio dominio;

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

        dominio = new Dominio();
        dominio.setCodDominio(ID_DOMINIO);
        dominio.setRagioneSociale("Comune Alfa");
        dominio.setAuxDigit(0);
        dominio.setAbilitato(true);
        dominio.setIntermediato(true);
        dominio.setScaricaFr(true);
        dominioRepository.save(dominio);

        // EC: anagrafica del dominio, NON una unita' operativa della sub-resource.
        newUo("EC", "Comune Alfa", true);
        newUo("UO-A", "Ufficio Tributi", true);
        newUo("UO-B", "Ufficio Anagrafe", false);
        newUo("UO-C", "Ufficio Tecnico", true);
    }

    private void newUo(String codUo, String denominazione, boolean abilitato) {
        UnitaOperativa uo = new UnitaOperativa();
        uo.setCodUo(codUo);
        uo.setUoCodiceIdentificativo(codUo);
        uo.setUoDenominazione(denominazione);
        uo.setUoIndirizzo("Via Roma");
        uo.setUoEmail(codUo.toLowerCase() + "@alfa.it");
        uo.setAbilitato(abilitato);
        uo.setDominio(dominio);
        uoRepository.save(uo);
    }

    // --- List ---

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void listExcludesEcAndReturnsOperatingUnits() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(3)))
                .andExpect(jsonPath("$.results[*].idUnitaOperativa", contains("UO-A", "UO-B", "UO-C")));
    }

    @Test
    void listTotalTrueIncludesCount() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative").param("total", "true")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.totalResults", is(3)));
    }

    @Test
    void listFilterByRagioneSociale() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative").param("ragioneSociale", "anagrafe")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idUnitaOperativa", is("UO-B")));
    }

    @Test
    void listFilterByAbilitato() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative").param("abilitato", "false")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idUnitaOperativa", is("UO-B")));
    }

    @Test
    void unknownSortFieldReturns400() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative").param("sort", "-bogus")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("bogus")));
    }

    @Test
    void listUnknownDominioReturns404() throws Exception {
        mvc.perform(get("/domini/99999999999/unitaOperative").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isNotFound());
    }

    @Test
    void listUngrantedDominioForNonStarOperatorReturns404() throws Exception {
        String principaleRistretto = creaOperatoreRistretto();
        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(principaleRistretto, PASSWORD)))
                .andExpect(status().isNotFound());
    }

    /**
     * Regressione: un operatore con solo un grant parziale su una UO (nessun
     * dominio "intero") deve comunque raggiungere il dominio e vedere
     * esclusivamente quella UO, non l'intera lista.
     */
    @Test
    void listRestrictsToGrantedUoForPartialOperator() throws Exception {
        String principaleRistretto = creaOperatoreRistretto();
        UnitaOperativa uoA = uoRepository.findByDominio_IdAndCodUo(dominio.getId(), "UO-A").orElseThrow();
        grantUo(principaleRistretto, dominio.getId(), uoA.getId());

        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(principaleRistretto, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idUnitaOperativa", is("UO-A")));
    }

    @Test
    void getUngrantedUoForPartialOperatorReturns404() throws Exception {
        String principaleRistretto = creaOperatoreRistretto();
        UnitaOperativa uoA = uoRepository.findByDominio_IdAndCodUo(dominio.getId(), "UO-A").orElseThrow();
        grantUo(principaleRistretto, dominio.getId(), uoA.getId());

        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative/UO-B").with(httpBasic(principaleRistretto, PASSWORD)))
                .andExpect(status().isNotFound());
    }

    @Test
    void getGrantedUoForPartialOperatorSucceeds() throws Exception {
        String principaleRistretto = creaOperatoreRistretto();
        UnitaOperativa uoA = uoRepository.findByDominio_IdAndCodUo(dominio.getId(), "UO-A").orElseThrow();
        grantUo(principaleRistretto, dominio.getId(), uoA.getId());

        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative/UO-A").with(httpBasic(principaleRistretto, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idUnitaOperativa", is("UO-A")));
    }

    private String creaOperatoreRistretto() {
        String principale = "operatoreRistretto";
        Utenza ristretta = new Utenza();
        ristretta.setPrincipal(principale);
        ristretta.setPrincipalOriginale(principale);
        ristretta.setAbilitato(true);
        ristretta.setAutorizzazioneDominiStar(false);
        ristretta.setAutorizzazioneTipiVersStar(true);
        ristretta.setRuoli("OPERATORE");
        ristretta.setPassword(encoder.encode(PASSWORD));
        utenzaRepository.save(ristretta);

        Operatore op = new Operatore();
        op.setNome("Operatore Ristretto");
        op.setIdUtenza(ristretta.getId());
        operatoreRepository.save(op);
        grantLettura(principale);
        return principale;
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
        acl.setServizio("Anagrafica Creditore");
        acl.setDiritti(diritti);
        aclRepository.save(acl);
    }

    private void grantUo(String principale, Long idDominio, Long idUo) {
        Utenza utenza = utenzaRepository.findByPrincipal(principale).orElseThrow();
        UtenzaDominio grant = new UtenzaDominio();
        grant.setIdUtenza(utenza.getId());
        grant.setIdDominio(idDominio);
        grant.setIdUo(idUo);
        utenzaDominioRepository.save(grant);
    }

    // --- Get detail ---

    @Test
    void getExistingReturnsDetailWithEtag() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative/UO-A").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andExpect(jsonPath("$.idUnitaOperativa", is("UO-A")))
                .andExpect(jsonPath("$.ragioneSociale", is("Ufficio Tributi")))
                .andExpect(jsonPath("$.indirizzo", is("Via Roma")))
                .andExpect(jsonPath("$.email", is("uo-a@alfa.it")));
    }

    @Test
    void getEcReturns404() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative/EC").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isNotFound());
    }

    @Test
    void getUnknownReturns404() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative/UO-Z").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isNotFound());
    }

    // --- Create ---

    @Test
    void createWithEmailNonValidaReturns400() throws Exception {
        String body = """
                {"idUnitaOperativa":"UO-MAIL","ragioneSociale":"Ufficio","abilitato":true,"email":"non-una-mail"}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("email")));
    }

    @Test
    void createWithPecNonValidaReturns400() throws Exception {
        String body = """
                {"idUnitaOperativa":"UO-PEC","ragioneSociale":"Ufficio","abilitato":true,"pec":"pec@"}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("pec")));
    }

    @Test
    void createReturns201AndPersists() throws Exception {
        String body = """
                {"idUnitaOperativa":"UO-NEW","ragioneSociale":"Ufficio Nuovo","abilitato":true,
                 "indirizzo":"Corso Italia","cap":"00100","email":"new@alfa.it"}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/unitaOperative/UO-NEW")))
                .andExpect(header().exists("ETag"))
                .andExpect(jsonPath("$.idUnitaOperativa", is("UO-NEW")))
                .andExpect(jsonPath("$.indirizzo", is("Corso Italia")));

        UnitaOperativa created = uoRepository
                .findByDominio_IdAndCodUo(dominio.getId(), "UO-NEW").orElseThrow();
        org.assertj.core.api.Assertions.assertThat(created.getUoCodiceIdentificativo()).isEqualTo("UO-NEW");
        org.assertj.core.api.Assertions.assertThat(created.getUoCap()).isEqualTo("00100");
    }

    @Test
    void createDuplicateReturns409() throws Exception {
        String body = """
                {"idUnitaOperativa":"UO-A","ragioneSociale":"Dup","abilitato":true}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }

    @Test
    void createWithReservedEcCodeReturns422() throws Exception {
        String body = """
                {"idUnitaOperativa":"EC","ragioneSociale":"X","abilitato":true}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail", containsString("EC")));
    }

    @Test
    void createUnknownDominioReturns404() throws Exception {
        String body = """
                {"idUnitaOperativa":"UO-NEW","ragioneSociale":"X","abilitato":true}""";
        mvc.perform(post("/domini/99999999999/unitaOperative").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }

    @Test
    void createMissingRagioneSocialeReturns400() throws Exception {
        String body = """
                {"idUnitaOperativa":"UO-NEW","abilitato":true}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createInvalidIdUnitaOperativaReturns400() throws Exception {
        String body = """
                {"idUnitaOperativa":"non valido!","ragioneSociale":"X","abilitato":true}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createWritesAudit() throws Exception {
        long before = countAudit(UnitaOperativaService.AZIONE_AUDIT_CREATE);
        String body = """
                {"idUnitaOperativa":"UO-AUD","ragioneSociale":"Aud","abilitato":true}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        org.assertj.core.api.Assertions.assertThat(countAudit(UnitaOperativaService.AZIONE_AUDIT_CREATE))
                .isEqualTo(before + 1);
    }

    // --- Replace ---

    @Test
    void replaceUpdates() throws Exception {
        String etag = currentEtag("UO-A");
        String body = """
                {"ragioneSociale":"Ufficio Tributi Agg","abilitato":false,"localita":"Roma"}""";
        String newEtag = mvc.perform(put("/domini/" + ID_DOMINIO + "/unitaOperative/UO-A")
                        .with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ragioneSociale", is("Ufficio Tributi Agg")))
                .andExpect(jsonPath("$.abilitato", is(false)))
                .andExpect(jsonPath("$.localita", is("Roma")))
                .andReturn().getResponse().getHeader("ETag");
        org.assertj.core.api.Assertions.assertThat(newEtag).isNotEqualTo(etag);
    }

    @Test
    void replaceWithoutIfMatchReturns428() throws Exception {
        String body = """
                {"ragioneSociale":"X","abilitato":true}""";
        mvc.perform(put("/domini/" + ID_DOMINIO + "/unitaOperative/UO-A").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionRequired());
    }

    @Test
    void replaceWithWrongIfMatchReturns412() throws Exception {
        String body = """
                {"ragioneSociale":"X","abilitato":true}""";
        mvc.perform(put("/domini/" + ID_DOMINIO + "/unitaOperative/UO-A").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", "\"deadbeef\"")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionFailed());
    }

    @Test
    void replaceUnknownReturns404() throws Exception {
        String body = """
                {"ragioneSociale":"X","abilitato":true}""";
        mvc.perform(put("/domini/" + ID_DOMINIO + "/unitaOperative/UO-Z").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", "*")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }

    // --- Patch ---

    @Test
    void patchRagioneSociale() throws Exception {
        String etag = currentEtag("UO-A");
        String p = """
                [{"op":"replace","path":"/ragioneSociale","value":"Ufficio Patchato"}]""";
        mvc.perform(patch("/domini/" + ID_DOMINIO + "/unitaOperative/UO-A").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(p))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ragioneSociale", is("Ufficio Patchato")))
                .andExpect(jsonPath("$.indirizzo", is("Via Roma")));
    }

    @Test
    void patchChangingIdReturns400() throws Exception {
        String etag = currentEtag("UO-A");
        String p = """
                [{"op":"replace","path":"/idUnitaOperativa","value":"UO-X"}]""";
        mvc.perform(patch("/domini/" + ID_DOMINIO + "/unitaOperative/UO-A").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(p))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("idUnitaOperativa")));
    }

    @Test
    void patchRagioneSocialeTooLongReturns400() throws Exception {
        String etag = currentEtag("UO-A");
        String tooLong = "X".repeat(71);
        String p = "[{\"op\":\"replace\",\"path\":\"/ragioneSociale\",\"value\":\"" + tooLong + "\"}]";
        mvc.perform(patch("/domini/" + ID_DOMINIO + "/unitaOperative/UO-A").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(p))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"));
    }

    private String currentEtag(String codUo) throws Exception {
        return mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative/" + codUo)
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader("ETag");
    }

    private long countAudit(String azione) {
        return gpAuditRepository.findAll().stream()
                .filter(a -> azione.equals(a.getTipoOggetto()))
                .count();
    }

    // --- ACL enforcement (issue #81) ---

    private static final String PRINCIPAL_SENZA_DIRITTO = "operatoreSenzaDiritto";

    @Test
    void listSenzaDirittoAnagraficaCreditoreReturns403() throws Exception {
        creaOperatoreSenzaDiritto();

        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(PRINCIPAL_SENZA_DIRITTO, PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.detail", containsString("Anagrafica Creditore")));
    }

    @Test
    void createSenzaDirittoAnagraficaCreditoreReturns403() throws Exception {
        creaOperatoreSenzaDiritto();
        String body = """
                {"idUnitaOperativa":"UO-NEW","ragioneSociale":"UO Nuova","abilitato":true}""";

        mvc.perform(post("/domini/" + ID_DOMINIO + "/unitaOperative")
                        .with(httpBasic(PRINCIPAL_SENZA_DIRITTO, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.detail", containsString("Anagrafica Creditore")));
    }

    private void creaOperatoreSenzaDiritto() {
        Utenza utenza = new Utenza();
        utenza.setPrincipal(PRINCIPAL_SENZA_DIRITTO);
        utenza.setPrincipalOriginale(PRINCIPAL_SENZA_DIRITTO);
        utenza.setAbilitato(true);
        utenza.setAutorizzazioneDominiStar(true);
        utenza.setAutorizzazioneTipiVersStar(true);
        utenza.setRuoli("OPERATORE");
        utenza.setPassword(encoder.encode(PASSWORD));
        utenzaRepository.save(utenza);

        Operatore op = new Operatore();
        op.setNome("Operatore Senza Diritto");
        op.setIdUtenza(utenza.getId());
        operatoreRepository.save(op);
    }

    /**
     * Distingue R da W: senza questo test un requireLettura scambiato per
     * requireScrittura (o viceversa) passerebbe comunque, perche' il principal
     * condiviso PRINCIPAL ha sempre RW. Qui l'operatore ha SOLO R: la list deve
     * riuscire, la create no.
     */
    private static final String PRINCIPAL_SOLO_LETTURA = "operatoreSoloLettura";

    @Test
    void soloDirittoDiLetturaConsenteListENonCreate() throws Exception {
        creaOperatoreSoloLettura();

        mvc.perform(get("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(PRINCIPAL_SOLO_LETTURA, PASSWORD)))
                .andExpect(status().isOk());

        String body = """
                {"idUnitaOperativa":"UO-RO","ragioneSociale":"UO RO","abilitato":true}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/unitaOperative").with(httpBasic(PRINCIPAL_SOLO_LETTURA, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", containsString("Anagrafica Creditore")));
    }

    /** Il 403 deve precedere il 404: un id inesistente non deve trapelare a chi non ha diritti. */
    @Test
    void getInesistenteSenzaDirittoReturns403NonRivela404() throws Exception {
        creaOperatoreSenzaDiritto();

        mvc.perform(get("/domini/99999999999/unitaOperative").with(httpBasic(PRINCIPAL_SENZA_DIRITTO, PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", containsString("Anagrafica Creditore")));
    }

    private void creaOperatoreSoloLettura() {
        Utenza utenza = new Utenza();
        utenza.setPrincipal(PRINCIPAL_SOLO_LETTURA);
        utenza.setPrincipalOriginale(PRINCIPAL_SOLO_LETTURA);
        utenza.setAbilitato(true);
        utenza.setAutorizzazioneDominiStar(true);
        utenza.setAutorizzazioneTipiVersStar(true);
        utenza.setRuoli("OPERATORE");
        utenza.setPassword(encoder.encode(PASSWORD));
        utenzaRepository.save(utenza);

        Operatore op = new Operatore();
        op.setNome("Operatore Solo Lettura");
        op.setIdUtenza(utenza.getId());
        operatoreRepository.save(op);
        grantLettura(PRINCIPAL_SOLO_LETTURA);
    }
}
