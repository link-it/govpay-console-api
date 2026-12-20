package it.govpay.console.avviso;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import it.govpay.console.entity.Dominio;
import it.govpay.console.entity.Stazione;
import it.govpay.console.model.Avviso;
import it.govpay.console.model.StatoAvviso;
import it.govpay.pendenze.entity.PdDebitore;
import it.govpay.pendenze.entity.PosizioneDebitoria;
import it.govpay.pendenze.entity.OpzionePagamento;
import it.govpay.pendenze.entity.Pendenza;
import it.govpay.pendenze.model.StatoPendenza;

class AvvisoMapperStatoTest {

    private final AvvisoMapper mapper = new AvvisoMapper(
            Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC));

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
            "2026-12-31, 2026-06-01, SCADUTO,   2026-06-01",
            "2026-12-31, 2026-06-15, NON_PAGATO, 2026-06-15",
            "2026-06-01, 2026-12-31, SCADUTO,   2026-06-01",
            "-, 2026-06-14, SCADUTO,   2026-06-14",
            "2026-06-15, -, NON_PAGATO, 2026-06-15",
            "-, -, NON_PAGATO, -"
    })
    void scadutoSeLaScadenzaPiuVicinaEAnterioreAlGiornoCorrente(LocalDate pendenza, LocalDate opzione,
            StatoAvviso atteso, LocalDate giornoAtteso) {
        PosizioneDebitoria posizione = new PosizioneDebitoria();
        posizione.setDescrizione("Posizione");
        PdDebitore pdDebitore = new PdDebitore();
        posizione.addPdDebitore(pdDebitore);
        OpzionePagamento o = new OpzionePagamento();
        o.setDataScadenza(opzione);
        pdDebitore.addOpzionePagamento(o);
        Pendenza p = new Pendenza();
        p.setIuv("123456789012345");
        p.setNumeroAvviso("001123456789012345");
        p.setImporto(10.0);
        p.setStato(StatoPendenza.NON_ESEGUITO);
        p.setDataScadenza(pendenza == null ? null : OffsetDateTime.of(pendenza.atTime(12, 0), ZoneOffset.UTC));
        o.addPendenza(p);

        Stazione stazione = new Stazione();
        stazione.setApplicationCode(1);
        Dominio dominio = new Dominio();
        dominio.setCodDominio("12345678901");
        dominio.setAuxDigit(0);
        dominio.setStazione(stazione);

        Avviso avviso = mapper.toAvviso(p, dominio);

        assertThat(avviso.getStato()).isEqualTo(atteso);
        // dataScadenza e' la scadenza effettiva: la piu' vicina tra pendenza e opzione
        if (giornoAtteso == null) {
            assertThat(avviso.getDataScadenza()).isNull();
        } else {
            assertThat(avviso.getDataScadenza().atZoneSameInstant(java.time.ZoneId.of("Europe/Rome")).toLocalDate())
                    .isEqualTo(giornoAtteso);
        }
    }
}
