package it.govpay.console.avviso;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import it.govpay.pendenze.entity.PosizioneDebitoria;

class PubblicazionePosizioneTest {

    /** 00:30 del 6 dicembre in Italia, ancora il 5 dicembre in UTC. */
    private final PubblicazionePosizione controllo = new PubblicazionePosizione(
            Clock.fixed(Instant.parse("2026-12-05T23:30:00Z"), ZoneOffset.UTC));

    private static PosizioneDebitoria conData(LocalDate data) {
        PosizioneDebitoria posizione = new PosizioneDebitoria();
        posizione.setDataPubblicazione(data);
        return posizione;
    }

    @Test
    void ilGiornoCorrenteEQuelloItalianoAncheConClockUtc() {
        assertThatCode(() -> controllo.verifica(conData(LocalDate.of(2026, 12, 6)), "rif"))
                .doesNotThrowAnyException();
    }

    @Test
    void ilGiornoSuccessivoAQuelloItalianoEntraNonPubblicato() {
        assertThatThrownBy(() -> controllo.verifica(conData(LocalDate.of(2026, 12, 7)), "rif"))
                .isInstanceOf(AvvisoNonDisponibileException.class)
                .hasMessageContaining("[rif]")
                .hasMessageEndingWith("prevista il 07/12/2026");
    }

    @Test
    void dataAssenteOPassataConsentita() {
        assertThatCode(() -> controllo.verifica(conData(null), "rif")).doesNotThrowAnyException();
        assertThatCode(() -> controllo.verifica(conData(LocalDate.of(2026, 12, 5)), "rif"))
                .doesNotThrowAnyException();
    }
}
