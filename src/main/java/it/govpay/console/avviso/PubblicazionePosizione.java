package it.govpay.console.avviso;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import org.springframework.stereotype.Component;

import it.govpay.common.utils.DateTimePatterns;
import it.govpay.pendenze.entity.Pendenza;
import it.govpay.pendenze.entity.PosizioneDebitoria;

/**
 * Rifiuto della stampa degli avvisi di una posizione debitoria con {@code dataPubblicazione}
 * successiva alla data odierna.
 */
@Component
public class PubblicazionePosizione {

    private static final DateTimeFormatter FORMATO_DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static final ZoneId FUSO = ZoneId.of(DateTimePatterns.DEFAULT_TIME_ZONE);

    private final Clock clock;

    /** Il giorno corrente e' calcolato in {@value DateTimePatterns#DEFAULT_TIME_ZONE}, qualunque sia il fuso del clock. */
    public PubblicazionePosizione(Clock clock) {
        this.clock = clock.withZone(FUSO);
    }

    /**
     * @param riferimento riferimento della posizione riportato nel messaggio
     * @throws AvvisoNonDisponibileException se la posizione non e' ancora pubblicata
     */
    public void verifica(PosizioneDebitoria posizione, String riferimento) {
        if (!posizione.isPubblicata(LocalDate.now(clock))) {
            throw new AvvisoNonDisponibileException("La posizione debitoria [" + riferimento
                    + "] non è ancora pubblicata: la pubblicazione è prevista il "
                    + FORMATO_DATA.format(posizione.getDataPubblicazione()));
        }
    }

    /** Una pendenza senza opzione di pagamento non ha posizione e non e' soggetta al controllo. */
    public void verifica(Pendenza pendenza, String idA2A) {
        if (pendenza.getOpzionePagamento() == null) {
            return;
        }
        PosizioneDebitoria posizione = pendenza.getOpzionePagamento().getPosizioneDebitoria();
        verifica(posizione, "idA2A: " + idA2A + " | codDocumento: " + posizione.getCodDocumento());
    }
}
