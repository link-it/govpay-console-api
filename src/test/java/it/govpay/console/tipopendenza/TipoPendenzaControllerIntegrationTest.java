package it.govpay.console.tipopendenza;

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
class TipoPendenzaControllerIntegrationTest {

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
    private TipoVersamentoRepository tipoVersamentoRepository;
    @Autowired
    private ConsoleDominioRepository dominioRepository;
    @Autowired
    private TipoVersamentoDominioRepository tipoVersamentoDominioRepository;
    @Autowired
    private UtenzaTipoVersamentoRepository utenzaTipoVersamentoRepository;
    @Autowired
    private GpAuditRepository gpAuditRepository;
    @Autowired
    private AclRepository aclRepository;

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

        newTipo("IMU", "Imposta municipale", true);
        newTipo("TARI", "Tassa rifiuti", false);
        newTipo("TOSAP", "Occupazione suolo", true);
    }

    private void newTipo(String cod, String descr, boolean abilitato) {
        TipoVersamento t = new TipoVersamento();
        t.setCodTipoVersamento(cod);
        t.setDescrizione(descr);
        t.setPagaTerzi(false);
        t.setAbilitato(abilitato);
        tipoVersamentoRepository.save(t);
    }

    // --- List ---

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(get("/tipiPendenza"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void listDefaultIsSliceWithoutTotals() throws Exception {
        mvc.perform(get("/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(3)))
                .andExpect(jsonPath("$.pagination.hasNextPage", is(false)))
                .andExpect(jsonPath("$.pagination.totalResults").doesNotExist());
    }

    @Test
    void listTotalTrueIncludesCount() throws Exception {
        mvc.perform(get("/tipiPendenza").param("total", "true").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.totalResults", is(3)))
                .andExpect(jsonPath("$.pagination.totalPages", is(1)));
    }

    @Test
    void filterByDescrizionePartial() throws Exception {
        mvc.perform(get("/tipiPendenza").param("descrizione", "rifiuti").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idTipoPendenza", is("TARI")));
    }

    @Test
    void filterByAbilitato() throws Exception {
        mvc.perform(get("/tipiPendenza").param("abilitato", "false").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idTipoPendenza", is("TARI")));
    }

    /**
     * Regressione: un operatore senza {@code autorizzazioneTipiVersStar} deve
     * vedere in lista solo i tipi pendenza per cui ha un grant esplicito
     * ({@code UtenzaTipoVersamento}), anche senza filtro esplicito.
     */
    @Test
    void listRestrictsToVisibleTipiPerOperatoreRistretto() throws Exception {
        String principaleRistretto = creaOperatoreTipiVersRistretto();
        TipoVersamento imu = tipoVersamentoRepository.findByCodTipoVersamento("IMU").orElseThrow();
        grantTipoVersamento(principaleRistretto, imu.getId());

        mvc.perform(get("/tipiPendenza").with(httpBasic(principaleRistretto, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idTipoPendenza", is("IMU")));
    }

    @Test
    void getUngrantatoTipoPendenzaPerOperatoreRistrettoReturns404() throws Exception {
        String principaleRistretto = creaOperatoreTipiVersRistretto();
        TipoVersamento imu = tipoVersamentoRepository.findByCodTipoVersamento("IMU").orElseThrow();
        grantTipoVersamento(principaleRistretto, imu.getId());

        mvc.perform(get("/tipiPendenza/TARI").with(httpBasic(principaleRistretto, PASSWORD)))
                .andExpect(status().isNotFound());
    }

    /**
     * Regressione: il complemento di {@code nonAssociati} deve essere
     * calcolato solo sui tipi pendenza visibili all'operatore, non sull'intero
     * catalogo — altrimenti un operatore ristretto vedrebbe come "non
     * associati" anche tipi pendenza che non puo' nemmeno leggere.
     */
    @Test
    void nonAssociatiRispettaLaVisibilitaTipiPerOperatoreRistretto() throws Exception {
        Dominio dominio = new Dominio();
        dominio.setCodDominio("12345678901");
        dominio.setRagioneSociale("Comune Alfa");
        dominio.setAuxDigit(0);
        dominio.setAbilitato(true);
        dominio.setIntermediato(false);
        dominio.setScaricaFr(false);
        dominioRepository.save(dominio);

        String principaleRistretto = creaOperatoreTipiVersRistretto();
        TipoVersamento imu = tipoVersamentoRepository.findByCodTipoVersamento("IMU").orElseThrow();
        grantTipoVersamento(principaleRistretto, imu.getId());

        // TARI e TOSAP esistono nel catalogo ma non sono visibili all'operatore:
        // non devono comparire nel complemento nonostante non siano associati al dominio.
        mvc.perform(get("/tipiPendenza").param("nonAssociati", "12345678901")
                        .with(httpBasic(principaleRistretto, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idTipoPendenza", is("IMU")));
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
        grantLettura(principale);
        return principale;
    }

    private void grantTipoVersamento(String principale, Long idTipoVersamento) {
        Utenza utenza = utenzaRepository.findByPrincipal(principale).orElseThrow();
        UtenzaTipoVersamento grant = new UtenzaTipoVersamento();
        grant.setIdUtenza(utenza.getId());
        grant.setIdTipoVersamento(idTipoVersamento);
        utenzaTipoVersamentoRepository.save(grant);
    }

    @Test
    void filterByFormPresente() throws Exception {
        TipoVersamento conFormale = new TipoVersamento();
        conFormale.setCodTipoVersamento("CONFORM");
        conFormale.setDescrizione("Con form");
        conFormale.setPagaTerzi(false);
        conFormale.setAbilitato(true);
        conFormale.setBoFormTipo("angular");
        conFormale.setBoFormDefinizione("{}");
        tipoVersamentoRepository.save(conFormale);

        mvc.perform(get("/tipiPendenza").param("form", "true").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idTipoPendenza", is("CONFORM")));
    }

    @Test
    void filterByTrasformazionePresente() throws Exception {
        TipoVersamento conTrasf = new TipoVersamento();
        conTrasf.setCodTipoVersamento("CONTRASF");
        conTrasf.setDescrizione("Con trasformazione");
        conTrasf.setPagaTerzi(false);
        conTrasf.setAbilitato(true);
        conTrasf.setTracCsvTipo("freemarker");
        conTrasf.setTracCsvHeaderRisposta("a,b");
        conTrasf.setTracCsvTemplateRichiesta("{}");
        conTrasf.setTracCsvTemplateRisposta("{}");
        tipoVersamentoRepository.save(conTrasf);

        mvc.perform(get("/tipiPendenza").param("trasformazione", "true").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].idTipoPendenza", is("CONTRASF")));
    }

    @Test
    void nonAssociatiReturnsComplementOfDominioAssociations() throws Exception {
        Dominio dominio = new Dominio();
        dominio.setCodDominio("12345678901");
        dominio.setRagioneSociale("Comune Alfa");
        dominio.setAuxDigit(0);
        dominio.setAbilitato(true);
        dominio.setIntermediato(false);
        dominio.setScaricaFr(false);
        dominioRepository.save(dominio);

        TipoVersamento imu = tipoVersamentoRepository.findByCodTipoVersamento("IMU").orElseThrow();
        TipoVersamentoDominio associazione = new TipoVersamentoDominio();
        associazione.setDominio(dominio);
        associazione.setTipoVersamento(imu);
        associazione.setAbilitato(true);
        tipoVersamentoDominioRepository.save(associazione);

        mvc.perform(get("/tipiPendenza").param("nonAssociati", "12345678901").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(2)))
                .andExpect(jsonPath("$.results[*].idTipoPendenza", contains("TARI", "TOSAP")));
    }

    @Test
    void nonAssociatiOfDominioWithoutAssociationsReturnsWholeCatalog() throws Exception {
        Dominio dominio = new Dominio();
        dominio.setCodDominio("12345678902");
        dominio.setRagioneSociale("Comune Beta");
        dominio.setAuxDigit(0);
        dominio.setAbilitato(true);
        dominio.setIntermediato(false);
        dominio.setScaricaFr(false);
        dominioRepository.save(dominio);

        mvc.perform(get("/tipiPendenza").param("nonAssociati", "12345678902").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(3)));
    }

    @Test
    void nonAssociatiMalformedReturns400() throws Exception {
        mvc.perform(get("/tipiPendenza").param("nonAssociati", "ABC").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void nonAssociatiWithDominioNotVisibleReturns400() throws Exception {
        Dominio dominio = new Dominio();
        dominio.setCodDominio("12345678903");
        dominio.setRagioneSociale("Comune Gamma");
        dominio.setAuxDigit(0);
        dominio.setAbilitato(true);
        dominio.setIntermediato(false);
        dominio.setScaricaFr(false);
        dominioRepository.save(dominio);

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

        mvc.perform(get("/tipiPendenza").param("nonAssociati", "12345678903")
                        .with(httpBasic(principaleRistretto, PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.detail", containsString("12345678903")));
    }

    @Test
    void defaultSortByIdAsc() throws Exception {
        mvc.perform(get("/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[*].idTipoPendenza", contains("IMU", "TARI", "TOSAP")));
    }

    @Test
    void unknownSortFieldReturns400() throws Exception {
        mvc.perform(get("/tipiPendenza").param("sort", "-bogus").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.detail", containsString("bogus")));
    }

    // --- Get detail ---

    @Test
    void getExistingReturnsDetailWithEtag() throws Exception {
        mvc.perform(get("/tipiPendenza/IMU").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andExpect(jsonPath("$.idTipoPendenza", is("IMU")))
                .andExpect(jsonPath("$.descrizione", is("Imposta municipale")))
                .andExpect(jsonPath("$.abilitato", is(true)))
                .andExpect(jsonPath("$.portaleBackoffice.abilitato", is(false)))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaAvviso.abilitato", is(false)));
    }

    @Test
    void getUnknownReturns404() throws Exception {
        mvc.perform(get("/tipiPendenza/NOPE").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType("application/problem+json"));
    }

    // --- Create (con config annidata completa) ---

    @Test
    void createWithFullNestedConfigRoundTrips() throws Exception {
        String body = """
                {
                  "idTipoPendenza":"COSAP",
                  "descrizione":"Canone occupazione",
                  "codificaIUV":"01",
                  "pagaTerzi":true,
                  "abilitato":true,
                  "portaleBackoffice":{
                    "abilitato":true,
                    "form":{"tipo":"angular","definizione":{"campi":["a","b"]}},
                    "validazione":{"type":"object"},
                    "trasformazione":{"tipo":"freemarker","definizione":{"tpl":"x"}},
                    "inoltro":"IDA2A01"
                  },
                  "avvisaturaMail":{
                    "promemoriaAvviso":{"abilitato":true,"tipo":"freemarker","oggetto":{"t":"o"},"messaggio":{"t":"m"},"allegaPdf":true},
                    "promemoriaScadenza":{"abilitato":true,"preavviso":5}
                  },
                  "visualizzazione":{"layout":"compact"},
                  "tracciatoCsv":{"tipo":"freemarker","intestazione":"a,b,c","richiesta":{"r":1},"risposta":{"s":2}}
                }""";
        mvc.perform(post("/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/tipiPendenza/COSAP")))
                .andExpect(header().exists("ETag"))
                .andExpect(jsonPath("$.codificaIUV", is("01")))
                .andExpect(jsonPath("$.pagaTerzi", is(true)))
                .andExpect(jsonPath("$.portaleBackoffice.abilitato", is(true)))
                .andExpect(jsonPath("$.portaleBackoffice.form.tipo", is("angular")))
                .andExpect(jsonPath("$.portaleBackoffice.form.definizione.campi[0]", is("a")))
                .andExpect(jsonPath("$.portaleBackoffice.trasformazione.tipo", is("freemarker")))
                .andExpect(jsonPath("$.portaleBackoffice.inoltro", is("IDA2A01")))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaAvviso.allegaPdf", is(true)))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaScadenza.preavviso", is(5)))
                .andExpect(jsonPath("$.visualizzazione.layout", is("compact")))
                .andExpect(jsonPath("$.tracciatoCsv.intestazione", is("a,b,c")))
                .andExpect(jsonPath("$.tracciatoCsv.richiesta.r", is(1)));
    }

    /**
     * Round-trip completo dei tre blocchi promemoria di `avvisaturaAppIo` e
     * `avvisaturaMail`, con valori distinti campo per campo. I ~30 campi entity
     * corrispondenti sono scritti da un unico metodo per canale: senza questo test
     * uno scambio fra il blocco avviso e quello ricevuta, o fra mail e App IO,
     * non farebbe fallire nulla.
     */
    @Test
    void createPersistsEveryPromemoriaFieldOfBothChannels() throws Exception {
        String body = """
                {
                  "idTipoPendenza":"AVVIS","descrizione":"Avvisature","codificaIUV":"07",
                  "avvisaturaMail":{
                    "promemoriaAvviso":{"abilitato":true,"tipo":"freemarker","oggetto":{"k":"mail-avv-ogg"},"messaggio":{"k":"mail-avv-msg"},"allegaPdf":true},
                    "promemoriaRicevuta":{"abilitato":true,"tipo":"freemarker","oggetto":{"k":"mail-ric-ogg"},"messaggio":{"k":"mail-ric-msg"},"allegaPdf":false,"soloEseguiti":true},
                    "promemoriaScadenza":{"abilitato":true,"tipo":"freemarker","oggetto":{"k":"mail-scad-ogg"},"messaggio":{"k":"mail-scad-msg"},"preavviso":7}
                  },
                  "avvisaturaAppIO":{
                    "promemoriaAvviso":{"abilitato":true,"tipo":"freemarker","oggetto":{"k":"io-avv-ogg"},"messaggio":{"k":"io-avv-msg"}},
                    "promemoriaRicevuta":{"abilitato":false,"tipo":"freemarker","oggetto":{"k":"io-ric-ogg"},"messaggio":{"k":"io-ric-msg"},"soloEseguiti":false},
                    "promemoriaScadenza":{"abilitato":true,"tipo":"freemarker","oggetto":{"k":"io-scad-ogg"},"messaggio":{"k":"io-scad-msg"},"preavviso":3}
                  }
                }""";
        mvc.perform(post("/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());

        mvc.perform(get("/tipiPendenza/AVVIS").with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaAvviso.abilitato", is(true)))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaAvviso.oggetto.k", is("mail-avv-ogg")))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaAvviso.messaggio.k", is("mail-avv-msg")))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaAvviso.allegaPdf", is(true)))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaRicevuta.oggetto.k", is("mail-ric-ogg")))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaRicevuta.messaggio.k", is("mail-ric-msg")))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaRicevuta.allegaPdf", is(false)))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaRicevuta.soloEseguiti", is(true)))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaScadenza.oggetto.k", is("mail-scad-ogg")))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaScadenza.messaggio.k", is("mail-scad-msg")))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaScadenza.preavviso", is(7)))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaAvviso.abilitato", is(true)))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaAvviso.oggetto.k", is("io-avv-ogg")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaAvviso.messaggio.k", is("io-avv-msg")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaRicevuta.abilitato", is(false)))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaRicevuta.oggetto.k", is("io-ric-ogg")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaRicevuta.messaggio.k", is("io-ric-msg")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaRicevuta.soloEseguiti", is(false)))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaScadenza.abilitato", is(true)))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaScadenza.oggetto.k", is("io-scad-ogg")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaScadenza.messaggio.k", is("io-scad-msg")))
                .andExpect(jsonPath("$.avvisaturaAppIO.promemoriaScadenza.preavviso", is(3)));
    }

    @Test
    void createMinimalReturns201() throws Exception {
        String body = """
                {"idTipoPendenza":"MIN","descrizione":"Minimale"}""";
        mvc.perform(post("/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.pagaTerzi", is(false)))
                .andExpect(jsonPath("$.abilitato", is(true)))
                .andExpect(jsonPath("$.tracciatoCsv").doesNotExist());
    }

    @Test
    void createDuplicateReturns409() throws Exception {
        String body = """
                {"idTipoPendenza":"IMU","descrizione":"Dup"}""";
        mvc.perform(post("/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void createWithMissingDescrizioneReturns400() throws Exception {
        String body = """
                {"idTipoPendenza":"NODESC"}""";
        mvc.perform(post("/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void createWithIdTipoPendenzaFuoriPatternReturns400() throws Exception {
        String body = """
                {"idTipoPendenza":"<scrIpt>alert(1);</scRipt>","descrizione":"Xss"}""";
        mvc.perform(post("/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("idTipoPendenza")));
    }

    @Test
    void createWithInoltroFuoriPatternReturns400() throws Exception {
        String body = """
                {"idTipoPendenza":"INOLTRO","descrizione":"X","portaleBackoffice":{"abilitato":true,"inoltro":"APP 1"}}""";
        mvc.perform(post("/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("portaleBackoffice.inoltro")));
    }

    @Test
    void getWithIdTipoPendenzaFuoriPatternReturns400() throws Exception {
        mvc.perform(get("/tipiPendenza/{id}", "A".repeat(36)).with(httpBasic(PRINCIPAL, PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void createWithCodificaIuvDiQuattroCifreReturns201() throws Exception {
        String body = """
                {"idTipoPendenza":"IUV4","descrizione":"X","codificaIUV":"1234"}""";
        mvc.perform(post("/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.codificaIUV", is("1234")));
    }

    @Test
    void createWithCodificaIuvDiCinqueCifreReturns400() throws Exception {
        String body = """
                {"idTipoPendenza":"IUV5","descrizione":"X","codificaIUV":"12345"}""";
        mvc.perform(post("/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("codificaIUV")));
    }

    @Test
    void createInvalidCodificaIuvReturns400() throws Exception {
        String body = """
                {"idTipoPendenza":"BADIUV","descrizione":"X","codificaIUV":"ABCD"}""";
        mvc.perform(post("/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createWritesAudit() throws Exception {
        long before = countAudit("TIPO_PENDENZA_CREATE");
        String body = """
                {"idTipoPendenza":"AUD","descrizione":"Aud"}""";
        mvc.perform(post("/tipiPendenza").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        org.assertj.core.api.Assertions.assertThat(countAudit("TIPO_PENDENZA_CREATE")).isEqualTo(before + 1);
    }

    // --- Replace ---

    @Test
    void replaceWithCorrectIfMatchSucceeds() throws Exception {
        String etag = currentEtag("IMU");
        String body = """
                {"descrizione":"Imposta agg","abilitato":false,"portalePagamento":{"abilitato":true}}""";
        String newEtag = mvc.perform(put("/tipiPendenza/IMU").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.descrizione", is("Imposta agg")))
                .andExpect(jsonPath("$.abilitato", is(false)))
                .andExpect(jsonPath("$.portalePagamento.abilitato", is(true)))
                .andReturn().getResponse().getHeader("ETag");
        org.assertj.core.api.Assertions.assertThat(newEtag).isNotEqualTo(etag);
    }

    @Test
    void replaceWithoutIfMatchReturns428() throws Exception {
        String body = """
                {"descrizione":"X"}""";
        mvc.perform(put("/tipiPendenza/IMU").with(httpBasic(PRINCIPAL, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionRequired());
    }

    @Test
    void replaceWithWrongIfMatchReturns412() throws Exception {
        String body = """
                {"descrizione":"X"}""";
        mvc.perform(put("/tipiPendenza/IMU").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", "\"deadbeef\"")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionFailed());
    }

    @Test
    void replaceUnknownReturns404() throws Exception {
        String body = """
                {"descrizione":"X"}""";
        mvc.perform(put("/tipiPendenza/NOPE").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", "*")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }

    // --- Patch ---

    @Test
    void patchReplaceDescrizioneSucceeds() throws Exception {
        String etag = currentEtag("IMU");
        String p = """
                [{"op":"replace","path":"/descrizione","value":"Imposta patchata"}]""";
        mvc.perform(patch("/tipiPendenza/IMU").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(p))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.descrizione", is("Imposta patchata")));
    }

    @Test
    void patchReplaceWholeNestedObject() throws Exception {
        String etag = currentEtag("IMU");
        String p = """
                [{"op":"replace","path":"/avvisaturaMail","value":{"promemoriaAvviso":{"abilitato":true,"allegaPdf":true}}}]""";
        mvc.perform(patch("/tipiPendenza/IMU").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(p))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaAvviso.abilitato", is(true)))
                .andExpect(jsonPath("$.avvisaturaMail.promemoriaAvviso.allegaPdf", is(true)));
    }

    @Test
    void patchNestedPointerReturns400() throws Exception {
        String etag = currentEtag("IMU");
        String p = """
                [{"op":"replace","path":"/avvisaturaMail/promemoriaAvviso/abilitato","value":true}]""";
        mvc.perform(patch("/tipiPendenza/IMU").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(p))
                .andExpect(status().isBadRequest());
    }

    @Test
    void patchInvalidCodificaIuvReturns400() throws Exception {
        String etag = currentEtag("IMU");
        String p = """
                [{"op":"replace","path":"/codificaIUV","value":"ABCD"}]""";
        mvc.perform(patch("/tipiPendenza/IMU").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(p))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void patchChangingIdReturns400() throws Exception {
        String etag = currentEtag("IMU");
        String p = """
                [{"op":"replace","path":"/idTipoPendenza","value":"XXX"}]""";
        mvc.perform(patch("/tipiPendenza/IMU").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(p))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("idTipoPendenza")));
    }

    @Test
    void patchRemovingDescrizioneReturns400() throws Exception {
        String etag = currentEtag("IMU");
        String p = """
                [{"op":"remove","path":"/descrizione"}]""";
        mvc.perform(patch("/tipiPendenza/IMU").with(httpBasic(PRINCIPAL, PASSWORD))
                        .header("If-Match", etag)
                        .contentType(JSON_PATCH).content(p))
                .andExpect(status().isBadRequest());
    }

    private String currentEtag(String cod) throws Exception {
        return mvc.perform(get("/tipiPendenza/" + cod).with(httpBasic(PRINCIPAL, PASSWORD)))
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

        mvc.perform(get("/tipiPendenza").with(httpBasic(principal, PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    void createSenzaDirittoScritturaReturns403() throws Exception {
        String principal = "senza-diritto-scrittura";
        newUtenzaSenzaDiritto(principal);
        String body = """
                {"idTipoPendenza":"MIN","descrizione":"Minimale"}""";

        mvc.perform(post("/tipiPendenza").with(httpBasic(principal, PASSWORD))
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

        mvc.perform(get("/tipiPendenza").with(httpBasic(principal, PASSWORD)))
                .andExpect(status().isOk());

        String body = """
                {"idTipoPendenza":"MIN","descrizione":"Minimale"}""";
        mvc.perform(post("/tipiPendenza").with(httpBasic(principal, PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    /** Il 403 deve precedere il 404: un id inesistente non deve trapelare a chi non ha diritti. */
    @Test
    void getInesistenteSenzaDirittoReturns403NonRivela404() throws Exception {
        String principal = "senza-diritto-404";
        newUtenzaSenzaDiritto(principal);

        mvc.perform(get("/tipiPendenza/NOPE-INESISTENTE").with(httpBasic(principal, PASSWORD)))
                .andExpect(status().isForbidden());
    }
}
