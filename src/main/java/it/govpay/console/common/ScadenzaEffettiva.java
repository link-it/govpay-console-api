package it.govpay.console.common;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import it.govpay.common.utils.DateTimePatterns;
import it.govpay.pendenze.entity.Pendenza;
import it.govpay.pendenze.scadenza.Scadenze;

/**
 * Scadenza effettiva di una pendenza come data e ora, per i campi {@code dataScadenza} delle
 * risposte che non mostrano l'opzione di pagamento.
 *
 * <p>E' la prima tra la scadenza della pendenza e quella della sua opzione
 * ({@link Scadenze#risolviDataScadenzaEffettiva}). Se prevale la pendenza (o i due giorni
 * coincidono) si riporta il suo istante; se prevale l'opzione si riportano le 23:59:59 del suo
 * giorno nel fuso Europe/Rome, perche' la pendenza e' pagabile per tutto il giorno di scadenza.</p>
 */
public final class ScadenzaEffettiva {

    private static final ZoneId FUSO = ZoneId.of(DateTimePatterns.DEFAULT_TIME_ZONE);

    private ScadenzaEffettiva() {
    }

    /** {@code null} se ne' la pendenza ne' la sua opzione hanno una scadenza. */
    public static OffsetDateTime istante(Pendenza pendenza) {
        LocalDate effettiva = Scadenze.risolviDataScadenzaEffettiva(pendenza).orElse(null);
        if (effettiva == null) {
            return null;
        }
        OffsetDateTime scadenzaPendenza = pendenza.getDataScadenza();
        if (scadenzaPendenza != null
                && scadenzaPendenza.atZoneSameInstant(FUSO).toLocalDate().equals(effettiva)) {
            return scadenzaPendenza;
        }
        return effettiva.atTime(23, 59, 59).atZone(FUSO).toOffsetDateTime();
    }
}
