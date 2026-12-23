package it.govpay.console.tipopendenzadominio;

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
import it.govpay.console.entity.TipoVersamento;
import it.govpay.console.entity.TipoVersamentoDominio;
import it.govpay.console.entity.Utenza;
import it.govpay.console.entity.UtenzaTipoVersamento;
import it.govpay.console.repository.AclRepository;
import it.govpay.console.repository.ConsoleDominioRepository;
import it.govpay.console.repository.GpAuditRepository;
import it.govpay.console.repository.OperatoreRepository;
import it.govpay.console.repository.TipoVersamentoDominioRepository;
import it.govpay.console.repository.TipoVersamentoRepository;
import it.govpay.console.repository.UtenzaRepository;
import it.govpay.console.repository.UtenzaTipoVersamentoRepository;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class TipoPendenzaDominioControllerIntegrationTest {

    private static final String PRINCIPAL = "operatore1";
    private static final String PASSWORD = "secret";
    private static final String ID_DOMINIO = "12345678901";
    private static final String ID_DOMINIO_2 = "12345678902";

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
    private TipoVersamentoRepository tipoVersamentoRepository;
    @Autowired
    private TipoVersamentoDominioRepository tvdRepository;
    @Autowired
    private UtenzaTipoVersamentoRepository utenzaTipoVersamentoRepository;
    @Autowired
    private GpAuditRepository gpAuditRepository;
    @Autowired
    private AclRepository aclRepository;

    private Dominio dominio;
    private TipoVersamento tari;
    private TipoVersamento imu;
    private TipoVersamento tasi;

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

        dominio = saveDominio(ID_DOMINIO, "Comune Alfa");
        saveDominio(ID_DOMINIO_2, "Comune Beta");

        tari = saveTipoVersamento("TARI", "Tassa Rifiuti");
        imu = saveTipoVersamento("IMU", "Imposta Municipale");
        tasi = saveTipoVersamento("TASI", "Tributo Servizi");
        saveTipoVersamento("COSAP", "Canone Suolo");

        newTvd(dominio, tari, true);
        newTvd(dominio, imu, false);
        newTvd(dominio, tasi, true);
    }

    private Dominio saveDominio(String cod, String ragione) {
        Dominio d = new Dominio();
        d.setCodDominio(cod);
        d.setRagioneSociale(ragione);
        d.setAuxDigit(0);
        d.setAbilitato(true);
        d.setIntermediato(true);
        d.setScaricaFr(true);
        return dominioRepository.save(d);
    }

    private TipoVersamento saveTipoVersamento(String cod, String descrizione) {
        TipoVersamento t = new TipoVersamento();
        t.setCodTipoVersamento(cod);
        t.setDescrizione(descrizione);
        return tipoVersamentoRepository.save(t);
    }

    private void newTvd(Dominio d, TipoVersamento tv, boolean abilitato) {
        TipoVersamentoDominio tvd = new TipoVersamentoDominio();
        tvd.setDominio(d);
        tvd.setTipoVersamento(tv);
        tvd.setAbilitato(abilitato);
        tvdRepository.save(tvd);
    }

    // --- List ---

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void listReturnsTipiOfDominio() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(3)))
                .andExpect(jsonPath("$.results[*].idTipoPendenza", contains("IMU", "TARI", "TASI")))
                .andExpect(jsonPath("$.results[?(@.idTipoPendenza=='TARI')].descrizione", contains("Tassa Rifiuti")));
    }

    @Test
    void listFilterByDescrizione() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").param("descrizione", "rifiuti")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idTipoPendenza", is("TARI")));
    }

    @Test
    void listFilterByAbilitato() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").param("abilitato", "false")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idTipoPendenza", is("IMU")));
    }

    @Test
    void listTotalTrueIncludesCount() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").param("total", "true")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.totalResults", is(3)));
    }

    @Test
    void unknownSortFieldReturns400() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").param("sort", "-bogus")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("bogus")));
    }

    @Test
    void listFilterByFormPresente() throws Exception {
        TipoVersamentoDominio tvdTari = tvdRepository
                .findByDominio_IdAndTipoVersamento_CodTipoVersamento(dominio.getId(), "TARI").orElseThrow();
        tvdTari.setBoFormTipo("angular");
        tvdTari.setBoFormDefinizione("{}");
        tvdRepository.save(tvdTari);

        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").param("form", "true")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idTipoPendenza", is("TARI")));
    }

    @Test
    void listFilterByTrasformazionePresente() throws Exception {
        TipoVersamentoDominio tvdImu = tvdRepository
                .findByDominio_IdAndTipoVersamento_CodTipoVersamento(dominio.getId(), "IMU").orElseThrow();
        tvdImu.setTracCsvTipo("freemarker");
        tvdImu.setTracCsvHeaderRisposta("a,b");
        tvdImu.setTracCsvTemplateRichiesta("{}");
        tvdImu.setTracCsvTemplateRisposta("{}");
        tvdRepository.save(tvdImu);

        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").param("trasformazione", "true")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idTipoPendenza", is("IMU")));
    }

    /**
     * Regressione: senza override di dominio, {@code form=true} deve comunque
     * includere un'associazione il cui tipo pendenza globale ha la form —
     * V1 eredita dal globale quando il dominio non ridefinisce nulla.
     */
    @Test
    void listFilterByFormTrueIncludesAssociationInheritingFromGlobal() throws Exception {
        imu.setBoFormTipo("angular");
        imu.setBoFormDefinizione("{}");
        tipoVersamentoRepository.save(imu);

        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").param("form", "true")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idTipoPendenza", is("IMU")));
    }

    /**
     * Speculare al test precedente: {@code form=false} non e' "override
     * assente", e' "nessuna form a nessun livello" — un'associazione che
     * eredita la form dal globale non deve comparire.
     */
    @Test
    void listFilterByFormFalseExcludesAssociationInheritingFromGlobal() throws Exception {
        imu.setBoFormTipo("angular");
        imu.setBoFormDefinizione("{}");
        tipoVersamentoRepository.save(imu);

        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").param("form", "false")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(2)))
                .andExpect(jsonPath("$.results[*].idTipoPendenza", contains("TARI", "TASI")));
    }

    @Test
    void listFilterByTrasformazioneTrueIncludesAssociationInheritingFromGlobal() throws Exception {
        imu.setTracCsvTipo("freemarker");
        imu.setTracCsvHeaderRisposta("a,b");
        imu.setTracCsvTemplateRichiesta("{}");
        imu.setTracCsvTemplateRisposta("{}");
        tipoVersamentoRepository.save(imu);

        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").param("trasformazione", "true")
                        .with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idTipoPendenza", is("IMU")));
    }

    @Test
    void listUnknownDominioReturns404() throws Exception {
        mvc.perform(get("/domini/99999999999/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isNotFound());
    }

    /**
     * Regressione: un operatore senza {@code autorizzazioneDominiStar} e senza
     * grant su questo dominio non deve poterne leggere i tipi pendenza, anche
     * conoscendone l'idDominio esatto.
     */
    @Test
    void listUngrantedDominioForNonStarOperatorReturns404() throws Exception {
        String principaleRistretto = "operatoreRistretto";
        Utenza ristretta = new Utenza();
        ristretta.setPrincipal(principaleRistretto);
        ristretta.setPrincipalOriginale(principaleRistretto);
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
        grantLettura(principaleRistretto);

        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(principaleRistretto, PASSWORD)))
                .andExpect(status().isNotFound());
    }

    /**
     * Regressione: un operatore autorizzato sul dominio ma con ACL ristretta
     * sui tipi versamento deve vedere solo le associazioni per cui ha un
     * grant esplicito su {@code UtenzaTipoVersamento} — hardening deliberato,
     * V1 applica questo filtro solo con {@code associati=true} esplicito
     * (vedi memoria di progetto), qui e' sempre in AND.
     */
    @Test
    void listRestrictsToVisibleTipiVersamentoPerOperatoreRistretto() throws Exception {
        String principaleRistretto = creaOperatoreTipiVersRistretto();
        grantTipoVersamento(principaleRistretto, imu.getId());

        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(principaleRistretto, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idTipoPendenza", is("IMU")));
    }

    @Test
    void getUngrantedTipoVersamentoPerOperatoreRistrettoReturns404() throws Exception {
        String principaleRistretto = creaOperatoreTipiVersRistretto();
        grantTipoVersamento(principaleRistretto, imu.getId());

        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza/TARI").with(httpBasic(principaleRistretto, PASSWORD)))
                .andExpect(status().isNotFound());
    }

    /**
     * Regressione: creare un'associazione verso un tipo pendenza globale che
     * esiste ma non e' visibile all'operatore deve fallire come se non
     * esistesse, non con un 422/201.
     */
    @Test
    void createUngrantedTipoVersamentoPerOperatoreRistrettoReturns404() throws Exception {
        String principaleRistretto = creaOperatoreTipiVersRistretto();
        grantTipoVersamento(principaleRistretto, imu.getId());

        String body = """
                {"idTipoPendenza":"COSAP","abilitato":true}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(principaleRistretto, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }

    private String creaOperatoreTipiVersRistretto() {
        String principale = "operatoreTipiVersRistretto";
        Utenza ristretta = new Utenza();
        ristretta.setPrincipal(principale);
        ristretta.setPrincipalOriginale(principale);
        ristretta.setAbilitato(true);
        ristretta.setAutorizzazioneDominiStar(true);
        ristretta.setAutorizzazioneTipiVersStar(false);
        ristretta.setRuoli("OPERATORE");
        ristretta.setPassword(encoder.encode(PASSWORD));
        utenzaRepository.save(ristretta);

        Operatore op = new Operatore();
        op.setNome("Operatore Tipi Vers Ristretto");
        op.setIdUtenza(ristretta.getId());
        operatoreRepository.save(op);
        grantScrittura(principale);
        return principale;
    }

    private void grantTipoVersamento(String principale, Long idTipoVersamento) {
        Utenza utenza = utenzaRepository.findByPrincipal(principale).orElseThrow();
        UtenzaTipoVersamento grant = new UtenzaTipoVersamento();
        grant.setIdUtenza(utenza.getId());
        grant.setIdTipoVersamento(idTipoVersamento);
        utenzaTipoVersamentoRepository.save(grant);
    }

    // --- Get detail ---

    @Test
    void getExistingReturnsDetailWithEtagAndRef() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza/TARI").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andExpect(jsonPath("$.idTipoPendenza", is("TARI")))
                .andExpect(jsonPath("$.abilitato", is(true)))
                .andExpect(jsonPath("$.tipoPendenza.idTipoPendenza", is("TARI")))
                .andExpect(jsonPath("$.tipoPendenza.descrizione", is("Tassa Rifiuti")));
    }

    @Test
    void getUnknownReturns404() throws Exception {
        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza/COSAP").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isNotFound());
    }

    // --- Create ---

    @Test
    void createReturns201WithNestedConfigAndRef() throws Exception {
        String body = """
                {"idTipoPendenza":"COSAP","abilitato":true,"pagaTerzi":false,"codificaIUV":"3",
                 "portaleBackoffice":{"abilitato":true,"inoltro":"APP-1"},
                 "avvisaturaAppIO":{"apiKey":"io-key-123",
                   "promemoriaAvviso":{"abilitato":true}}}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/tipiPendenza/COSAP")))
                .andExpect(header().exists("ETag"))
                .andExpect(jsonPath("$.idTipoPendenza", is("COSAP")))
                .andExpect(jsonPath("$.codificaIUV", is("3")))
                .andExpect(jsonPath("$.portaleBackoffice.abilitato", is(true)))
                .andExpect(jsonPath("$.portaleBackoffice.inoltro", is("APP-1")))
                .andExpect(jsonPath("$.avvisaturaAppIO.apiKey", is("io-key-123")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaAvviso.abilitato", is(true)))
                .andExpect(jsonPath("$.tipoPendenza.descrizione", is("Canone Suolo")));

        TipoVersamentoDominio created = tvdRepository
                .findByDominio_IdAndTipoVersamento_CodTipoVersamento(dominio.getId(), "COSAP").orElseThrow();
        org.assertj.core.api.Assertions.assertThat(created.getAppIoApiKey()).isEqualTo("io-key-123");
        org.assertj.core.api.Assertions.assertThat(created.getBoCodApplicazione()).isEqualTo("APP-1");
    }

    /**
     * Come il test omonimo su `/tipiPendenza`, ma sulla variante dominio, che ha in
     * piu' l'`apiKey`. I due mapper scrivono gli stessi campi entity con metodi
     * distinti: senza copertura su entrambi, un refactor condiviso potrebbe
     * regredire su uno solo dei due.
     */
    @Test
    void createPersistsEveryAppIoPromemoriaField() throws Exception {
        String body = """
                {"idTipoPendenza":"COSAP","abilitato":true,"codificaIUV":"3",
                 "avvisaturaAppIO":{"apiKey":"io-key-999",
                   "promemoriaAvviso":{"abilitato":true,"tipo":"freemarker","oggetto":{"k":"d-avv-ogg"},"messaggio":{"k":"d-avv-msg"}},
                   "promemoriaRicevuta":{"abilitato":false,"tipo":"freemarker","oggetto":{"k":"d-ric-ogg"},"messaggio":{"k":"d-ric-msg"},"soloEseguiti":true},
                   "promemoriaScadenza":{"abilitato":true,"tipo":"freemarker","oggetto":{"k":"d-scad-ogg"},"messaggio":{"k":"d-scad-msg"},"preavviso":9}}}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());

        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza/COSAP").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avvisaturaAppIO.apiKey", is("io-key-999")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaAvviso.abilitato", is(true)))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaAvviso.oggetto.k", is("d-avv-ogg")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaAvviso.messaggio.k", is("d-avv-msg")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaRicevuta.abilitato", is(false)))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaRicevuta.oggetto.k", is("d-ric-ogg")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaRicevuta.messaggio.k", is("d-ric-msg")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaRicevuta.soloEseguiti", is(true)))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaScadenza.abilitato", is(true)))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaScadenza.oggetto.k", is("d-scad-ogg")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaScadenza.messaggio.k", is("d-scad-msg")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaScadenza.preavviso", is(9)));
    }

    @Test
    void createWithIdTipoPendenzaFuoriPatternReturns400() throws Exception {
        String body = """
                {"idTipoPendenza":"<scrIpt>alert(1);</scRipt>","abilitato":true}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("idTipoPendenza")));
    }

    @Test
    void createWithApiKeyOltre35CaratteriReturns400() throws Exception {
        String body = """
                {"idTipoPendenza":"COSAP","abilitato":true,"avvisaturaAppIO":{"apiKey":"%s"}}"""
                .formatted("k".repeat(36));
        mvc.perform(post("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("avvisaturaAppIO.apiKey")));
    }

    @Test
    void createWithUnknownGlobalReturns422() throws Exception {
        String body = """
                {"idTipoPendenza":"NOPE","abilitato":true}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail", containsString("NOPE")));
    }

    @Test
    void createDuplicateReturns409() throws Exception {
        String body = """
                {"idTipoPendenza":"TARI","abilitato":true}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }

    @Test
    void createUnknownDominioReturns404() throws Exception {
        String body = """
                {"idTipoPendenza":"TARI","abilitato":true}""";
        mvc.perform(post("/domini/99999999999/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }

    @Test
    void createSameOnDifferentDominioSucceeds() throws Exception {
        String body = """
                {"idTipoPendenza":"TARI","abilitato":true}""";
        mvc.perform(post("/domini/" + ID_DOMINIO_2 + "/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }

    @Test
    void createWritesAudit() throws Exception {
        long before = countAudit(TipoPendenzaDominioService.AZIONE_AUDIT_CREATE);
        String body = """
                {"idTipoPendenza":"COSAP","abilitato":true}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        org.assertj.core.api.Assertions.assertThat(countAudit(TipoPendenzaDominioService.AZIONE_AUDIT_CREATE))
                .isEqualTo(before + 1);
    }

    // --- Replace ---

    @Test
    void replaceUpdates() throws Exception {
        String etag = currentEtag("TARI");
        String body = """
                {"abilitato":false,"codificaIUV":"9","portalePagamento":{"abilitato":true}}""";
        String newEtag = mvc.perform(put("/domini/" + ID_DOMINIO + "/tipiPendenza/TARI")
                        .with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.abilitato", is(false)))
                .andExpect(jsonPath("$.codificaIUV", is("9")))
                .andExpect(jsonPath("$.portalePagamento.abilitato", is(true)))
                .andReturn().getResponse().getHeader("ETag");
        org.assertj.core.api.Assertions.assertThat(newEtag).isNotEqualTo(etag);
    }

    @Test
    void replaceWithoutIfMatchReturns428() throws Exception {
        String body = """
                {"abilitato":true}""";
        mvc.perform(put("/domini/" + ID_DOMINIO + "/tipiPendenza/TARI").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionRequired());
    }

    @Test
    void replaceWithWrongIfMatchReturns412() throws Exception {
        String body = """
                {"abilitato":true}""";
        mvc.perform(put("/domini/" + ID_DOMINIO + "/tipiPendenza/TARI").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", "\"deadbeef\"")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionFailed());
    }

    @Test
    void replaceUnknownReturns404() throws Exception {
        String body = """
                {"abilitato":true}""";
        mvc.perform(put("/domini/" + ID_DOMINIO + "/tipiPendenza/COSAP").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", "*")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }

    // --- Patch ---

    @Test
    void patchAbilitato() throws Exception {
        String etag = currentEtag("TARI");
        String p = """
                [{"op":"replace","path":"/abilitato","value":false}]""";
        mvc.perform(patch("/domini/" + ID_DOMINIO + "/tipiPendenza/TARI").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(p))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.abilitato", is(false)))
                .andExpect(jsonPath("$.tipoPendenza.idTipoPendenza", is("TARI")));
    }

    @Test
    void patchChangingIdReturns400() throws Exception {
        String etag = currentEtag("TARI");
        String p = """
                [{"op":"replace","path":"/idTipoPendenza","value":"IMU"}]""";
        mvc.perform(patch("/domini/" + ID_DOMINIO + "/tipiPendenza/TARI").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(p))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("idTipoPendenza")));
    }

    @Test
    void patchChangingTipoPendenzaReturns400() throws Exception {
        String etag = currentEtag("TARI");
        String p = """
                [{"op":"replace","path":"/tipoPendenza/descrizione","value":"Altro"}]""";
        mvc.perform(patch("/domini/" + ID_DOMINIO + "/tipiPendenza/TARI").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(p))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("tipoPendenza")));
    }

    private String currentEtag(String idTipoPendenza) throws Exception {
        return mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza/" + idTipoPendenza)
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
        acl.setServizio("Anagrafica Creditore");
        acl.setDiritti(diritti);
        aclRepository.save(acl);
    }

    // --- ACL enforcement (issue #81) ---

    private void newUtenzaSenzaDiritto(String principal) {
        Utenza u = new Utenza();
        u.setPrincipal(principal);
        u.setPrincipalOriginale(principal);
        u.setAbilitato(true);
        u.setAutorizzazioneDominiStar(true);
        u.setAutorizzazioneTipiVersStar(true);
        u.setRuoli("OPERATORE");
        u.setPassword(encoder.encode(PASSWORD));
        utenzaRepository.save(u);

        Operatore op = new Operatore();
        op.setNome("Senza Diritto");
        op.setIdUtenza(u.getId());
        operatoreRepository.save(op);
    }

    @Test
    void listSenzaDirittoLetturaReturns403() throws Exception {
        String principal = "senza-diritto-lettura";
        newUtenzaSenzaDiritto(principal);

        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(principal, PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void createSenzaDirittoScritturaReturns403() throws Exception {
        String principal = "senza-diritto-scrittura";
        newUtenzaSenzaDiritto(principal);
        String body = """
                {"idTipoPendenza":"COSAP","abilitato":true}""";

        mvc.perform(post("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(principal, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType("application/problem+json"));
    }

    private void newUtenzaConSoloLettura(String principal) {
        newUtenzaSenzaDiritto(principal);
        grant(principal, "R");
    }

    /**
     * Distingue R da W: senza questo test un requireLettura scambiato per
     * requireScrittura (o viceversa) passerebbe comunque, perche' il principal
     * condiviso ha sempre RW. Qui l'operatore ha SOLO R: la list deve riuscire,
     * la scrittura no.
     */
    @Test
    void soloDirittoDiLetturaConsenteGetENonScrittura() throws Exception {
        String principal = "solo-lettura";
        newUtenzaConSoloLettura(principal);

        mvc.perform(get("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(principal, PASSWORD)))
                .andExpect(status().isOk());

        String body = """
                {"idTipoPendenza":"COSAP","abilitato":true}""";
        mvc.perform(post("/domini/" + ID_DOMINIO + "/tipiPendenza").with(httpBasic(principal, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    /** Il 403 deve precedere il 404: un id inesistente non deve trapelare a chi non ha diritti. */
    @Test
    void getInesistenteSenzaDirittoReturns403NonRivela404() throws Exception {
        String principal = "senza-diritto-404";
        newUtenzaSenzaDiritto(principal);

        mvc.perform(get("/domini/99999999999/tipiPendenza").with(httpBasic(principal, PASSWORD)))
                .andExpect(status().isForbidden());
    }
}
