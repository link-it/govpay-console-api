package it.govpay.console.pendenza;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.govpay.console.entity.UnitaOperativa;
import it.govpay.console.model.StatoPendenza;
import it.govpay.console.model.TipoContabilita;
import it.govpay.console.model.UnitaOperativaRef;
import it.govpay.console.model.VocePendenzaBolloTelematico;
import it.govpay.console.model.VocePendenzaEntrataAnagrafica;
import it.govpay.console.model.VocePendenzaIncassoDiretto;
import it.govpay.pendenze.entity.PosizioneDebitoria;
import it.govpay.pendenze.entity.VocePendenza;

// I test vivono tutti nelle classi @Nested, che raggruppano i comportamenti del mapper:
// la classe esterna non ne dichiara di propri, ma la copertura c'e' — S2187 qui e' un
// falso positivo.
@SuppressWarnings("java:S2187")
class PendenzaMapperTest {

    private static final Instant NOW = Instant.parse("2026-06-15T10:00:00Z");
    private static final OffsetDateTime ADESSO = OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC);
    private static final LocalDate GIORNO = LocalDate.of(2026, 6, 15);

    private final PendenzaMapper mapper = new PendenzaMapper(Clock.fixed(NOW, ZoneOffset.UTC));

    @Nested
    @DisplayName("mapStato del modello v3")
    class StatoModelloV3 {

        private PosizioneDebitoria posizione(LocalDate dataPubblicazione) {
            PosizioneDebitoria posizione = new PosizioneDebitoria();
            posizione.setDataPubblicazione(dataPubblicazione);
            return posizione;
        }

        @ParameterizedTest
        @CsvSource({
                "ESEGUITO, ESEGUITO",
                "PARZIALMENTE_ESEGUITO, PARZIALMENTE_ESEGUITO",
                "ANNULLATO, ANNULLATO",
                "ESEGUITO_ALTRO_CANALE, ESEGUITO_ALTRO_CANALE",
                "ANOMALO, ANOMALO",
                "ESEGUITO_SENZA_RPT, ESEGUITO_SENZA_RPT",
                "INCASSATO, INCASSATO"
        })
        @DisplayName("Gli stati non derivati restano invariati, anche con scadenza passata o pubblicazione futura")
        void statiNonDerivati(it.govpay.pendenze.model.StatoPendenza stato, StatoPendenza atteso) {
            assertEquals(atteso, mapper.mapStato(stato, GIORNO.minusDays(1), posizione(LocalDate.of(2026, 7, 1))));
        }

        @Test
        @DisplayName("NON_ESEGUITO con scadenza futura e posizione pubblicata -> NON_ESEGUITO")
        void nonEseguito() {
            assertEquals(StatoPendenza.NON_ESEGUITO, mapper.mapStato(
                    it.govpay.pendenze.model.StatoPendenza.NON_ESEGUITO, GIORNO.plusDays(1), posizione(null)));
        }

        @Test
        @DisplayName("NON_ESEGUITO con scadenza passata -> SCADUTO")
        void scaduto() {
            assertEquals(StatoPendenza.SCADUTO, mapper.mapStato(
                    it.govpay.pendenze.model.StatoPendenza.NON_ESEGUITO, GIORNO.minusDays(1), posizione(null)));
        }

        @Test
        @DisplayName("NON_ESEGUITO con pubblicazione futura -> NON_PUBBLICATA, anche se la scadenza e' passata")
        void nonPubblicataPrevaleSuScaduto() {
            assertEquals(StatoPendenza.NON_PUBBLICATA, mapper.mapStato(
                    it.govpay.pendenze.model.StatoPendenza.NON_ESEGUITO, GIORNO.minusDays(1),
                    posizione(LocalDate.of(2026, 6, 16))));
        }

        @Test
        @DisplayName("La pubblicazione nel giorno corrente vale come pubblicata")
        void pubblicataNelGiornoCorrente() {
            assertEquals(StatoPendenza.NON_ESEGUITO, mapper.mapStato(
                    it.govpay.pendenze.model.StatoPendenza.NON_ESEGUITO, GIORNO.plusDays(1),
                    posizione(LocalDate.of(2026, 6, 15))));
        }

        @Test
        @DisplayName("Stato null -> null")
        void statoNull() {
            assertNull(mapper.mapStato((it.govpay.pendenze.model.StatoPendenza) null, null, null));
        }
    }

    @Nested
    @DisplayName("stato scaduto sulla scadenza effettiva")
    class StatoScadutoEffettivo {

        private it.govpay.pendenze.entity.Pendenza pendenza(OffsetDateTime scadenzaPendenza, LocalDate scadenzaOpzione) {
            PosizioneDebitoria posizione = new PosizioneDebitoria();
            posizione.setDescrizione("Posizione");
            posizione.setCodDocumento("DOC-1");
            it.govpay.pendenze.entity.Debitore debitore = new it.govpay.pendenze.entity.Debitore();
            debitore.setTipo(it.govpay.pendenze.model.TipoSoggetto.F);
            debitore.setIdentificativo("RSSMRA80A01H501U");
            debitore.setAnagrafica("Mario Rossi");
            it.govpay.pendenze.entity.PdDebitore pdDebitore = new it.govpay.pendenze.entity.PdDebitore();
            pdDebitore.setDebitore(debitore);
            posizione.addPdDebitore(pdDebitore);
            it.govpay.pendenze.entity.OpzionePagamento opzione = new it.govpay.pendenze.entity.OpzionePagamento();
            opzione.setTipologia(it.govpay.pendenze.model.TipologiaOpzionePagamento.SOLUZIONE_UNICA);
            opzione.setDataScadenza(scadenzaOpzione);
            pdDebitore.addOpzionePagamento(opzione);
            it.govpay.pendenze.entity.Pendenza p = new it.govpay.pendenze.entity.Pendenza();
            p.setIdPendenza("P1");
            p.setImporto(10.0);
            p.setStato(it.govpay.pendenze.model.StatoPendenza.NON_ESEGUITO);
            p.setDataScadenza(scadenzaPendenza);
            opzione.addPendenza(p);
            return p;
        }

        private StatoPendenza stato(it.govpay.pendenze.entity.Pendenza p) {
            it.govpay.console.entity.Dominio dominio = new it.govpay.console.entity.Dominio();
            dominio.setCodDominio("12345678901");
            return mapper.toSummary(p, "A2A", new PendenzaAnagrafiche.Contesto(dominio, null, null)).getStato();
        }

        @ParameterizedTest
        @CsvSource(nullValues = "-", value = {
                "2026-12-31, 2026-06-01, SCADUTO",
                "2026-12-31, 2026-06-15, NON_ESEGUITO",
                "2026-06-01, 2026-12-31, SCADUTO",
                "-, 2026-06-14, SCADUTO",
                "2026-06-15, -, NON_ESEGUITO",
                "-, -, NON_ESEGUITO"
        })
        @DisplayName("SCADUTO se la scadenza piu' vicina tra pendenza e opzione e' anteriore al giorno corrente")
        void scadenzaPiuVicina(LocalDate pendenza, LocalDate opzione, StatoPendenza atteso) {
            OffsetDateTime scadenzaPendenza = pendenza == null ? null
                    : OffsetDateTime.of(pendenza.atTime(12, 0), ZoneOffset.UTC);

            assertEquals(atteso, stato(pendenza(scadenzaPendenza, opzione)));
        }
    }

    @Nested
    @DisplayName("dataScadenza: scadenza effettiva di pendenza e opzione")
    class DataScadenzaEffettiva {

        private it.govpay.pendenze.entity.Pendenza pendenza(OffsetDateTime scadenzaPendenza, LocalDate scadenzaOpzione) {
            PosizioneDebitoria posizione = new PosizioneDebitoria();
            posizione.setDescrizione("Posizione");
            posizione.setCodDocumento("DOC-1");
            it.govpay.pendenze.entity.Debitore debitore = new it.govpay.pendenze.entity.Debitore();
            debitore.setTipo(it.govpay.pendenze.model.TipoSoggetto.F);
            debitore.setIdentificativo("RSSMRA80A01H501U");
            debitore.setAnagrafica("Mario Rossi");
            it.govpay.pendenze.entity.PdDebitore pdDebitore = new it.govpay.pendenze.entity.PdDebitore();
            pdDebitore.setDebitore(debitore);
            posizione.addPdDebitore(pdDebitore);
            it.govpay.pendenze.entity.OpzionePagamento opzione = new it.govpay.pendenze.entity.OpzionePagamento();
            opzione.setTipologia(it.govpay.pendenze.model.TipologiaOpzionePagamento.SOLUZIONE_UNICA);
            opzione.setDataScadenza(scadenzaOpzione);
            pdDebitore.addOpzionePagamento(opzione);
            it.govpay.pendenze.entity.Pendenza p = new it.govpay.pendenze.entity.Pendenza();
            p.setIdPendenza("P1");
            p.setImporto(10.0);
            p.setStato(it.govpay.pendenze.model.StatoPendenza.NON_ESEGUITO);
            p.setDataScadenza(scadenzaPendenza);
            opzione.addPendenza(p);
            return p;
        }

        /** Pendenza 12:00 UTC del giorno indicato, oppure opzione piu' vicina: 23:59:59 di Roma. */
        @ParameterizedTest
        @CsvSource(nullValues = "-", value = {
                "2026-12-31, -,          2026-12-31T12:00:00Z",
                "2026-12-31, 2026-12-31, 2026-12-31T12:00:00Z",
                "2026-12-31, 2027-01-15, 2026-12-31T12:00:00Z",
                "2026-12-31, 2026-06-01, 2026-06-01T21:59:59Z",
                "-,          2026-12-31, 2026-12-31T22:59:59Z",
                "-,          -,          -"
        })
        @DisplayName("Dettaglio ed elenco riportano la scadenza piu' vicina; dell'opzione, le 23:59:59 di Roma")
        void dataScadenzaSegueLaScadenzaEffettiva(LocalDate scadenzaPendenza, LocalDate scadenzaOpzione,
                OffsetDateTime atteso) {
            it.govpay.pendenze.entity.Pendenza p = pendenza(scadenzaPendenza == null ? null
                    : OffsetDateTime.of(scadenzaPendenza.atTime(12, 0), ZoneOffset.UTC), scadenzaOpzione);
            it.govpay.console.entity.Dominio dominio = new it.govpay.console.entity.Dominio();
            dominio.setCodDominio("12345678901");

            OffsetDateTime inElenco = mapper.toSummary(p, "A2A",
                    new PendenzaAnagrafiche.Contesto(dominio, null, null)).getDataScadenza();

            if (atteso == null) {
                assertNull(inElenco);
            } else {
                assertEquals(atteso.toInstant(), inElenco.toInstant());
            }
        }
    }

    @Nested
    @DisplayName("unita' operativa")
    class UnitaOperativaEc {

        private UnitaOperativa uo(String codUo, String denominazione) {
            UnitaOperativa uo = new UnitaOperativa();
            uo.setCodUo(codUo);
            uo.setUoDenominazione(denominazione);
            return uo;
        }

        @Test
        @DisplayName("L'unita' operativa EC (ente creditore) non si espone")
        void ecNonEsposta() {
            assertNull(PendenzaMapper.mapUnitaOperativa(uo("EC", "Ente creditore")));
        }

        @Test
        @DisplayName("Assente -> null")
        void assente() {
            assertNull(PendenzaMapper.mapUnitaOperativa(null));
        }

        @Test
        @DisplayName("Una unita' operativa specifica si espone con codice e denominazione")
        void specifica() {
            UnitaOperativaRef ref = PendenzaMapper.mapUnitaOperativa(uo("UO1", "Ufficio tributi"));
            assertNotNull(ref);
            assertEquals("UO1", ref.getIdUnitaOperativa());
            assertEquals("Ufficio tributi", ref.getRagioneSociale());
        }
    }

    @Nested
    @DisplayName("dettaglio della voce")
    class DettaglioVoce {

        private final PendenzaAnagrafiche.Voci anagrafiche = new PendenzaAnagrafiche.Voci(
                Map.of(), Map.of(7L, "TARI"), Map.of(11L, "IT60X0542811101000000123456",
                        12L, "IT60X0542811101000000654321"));

        @Test
        @DisplayName("Riferimento a entrata: codice dell'entrata in anagrafica")
        void entrataAnagrafica() {
            VocePendenza voce = new VocePendenza();
            voce.setIdTributo(7L);

            VocePendenzaEntrataAnagrafica dettaglio = assertInstanceOf(VocePendenzaEntrataAnagrafica.class,
                    PendenzaMapper.mapDettaglioVoce(voce, anagrafiche));
            assertEquals("TARI", dettaglio.getCodEntrata());
        }

        @Test
        @DisplayName("Incasso diretto: IBAN di accredito e di appoggio, tipo e codice contabilita'")
        void incassoDiretto() {
            VocePendenza voce = new VocePendenza();
            voce.setIdIbanAccredito(11L);
            voce.setIdIbanAppoggio(12L);
            voce.setTipoContabilita(it.govpay.common.entity.TipoContabilita.SIOPE);
            voce.setCodiceContabilita("3321");

            VocePendenzaIncassoDiretto dettaglio = assertInstanceOf(VocePendenzaIncassoDiretto.class,
                    PendenzaMapper.mapDettaglioVoce(voce, anagrafiche));
            assertEquals("IT60X0542811101000000123456", dettaglio.getIbanAccredito());
            assertEquals("IT60X0542811101000000654321", dettaglio.getIbanAppoggio());
            assertEquals(TipoContabilita.SIOPE, dettaglio.getTipoContabilita());
            assertEquals("3321", dettaglio.getCodiceContabilita());
        }

        @Test
        @DisplayName("Bollo telematico: hash e provincia di residenza")
        void bollo() {
            VocePendenza voce = new VocePendenza();
            voce.setTipoBollo("01");
            voce.setHashDocumento("aGFzaA==");
            voce.setProvinciaResidenza("RM");

            VocePendenzaBolloTelematico dettaglio = assertInstanceOf(VocePendenzaBolloTelematico.class,
                    PendenzaMapper.mapDettaglioVoce(voce, anagrafiche));
            assertEquals("aGFzaA==", dettaglio.getHashDocumento());
            assertEquals("RM", dettaglio.getProvinciaResidenza());
        }

        @Test
        @DisplayName("Nessuna forma riconoscibile -> null")
        void nessunaForma() {
            assertNull(PendenzaMapper.mapDettaglioVoce(new VocePendenza(), anagrafiche));
        }
    }
}
