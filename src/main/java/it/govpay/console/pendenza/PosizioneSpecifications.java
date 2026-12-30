package it.govpay.console.pendenza;

import java.util.Set;

import org.springframework.data.jpa.domain.Specification;

import it.govpay.console.common.PendenzaPredicates;
import it.govpay.console.entity.Applicazione;
import it.govpay.console.security.OperatoreCorrente;
import it.govpay.console.security.PendenzaVisibilita;
import it.govpay.pendenze.entity.PdDebitore;
import it.govpay.pendenze.entity.Pendenza;
import it.govpay.pendenze.entity.PosizioneDebitoria;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;

/**
 * Filtri di {@code GET /posizioni-debitorie}. I filtri sui debitori e sulle pendenze sono
 * sottoquery {@code exists}: una posizione con piu' righe corrispondenti compare una volta sola.
 */
public final class PosizioneSpecifications {

    private static final String FIELD_ID = "id";
    private static final String FIELD_POSIZIONE = "posizioneDebitoria";
    private static final String FIELD_DATA_RIMOZIONE = "dataRimozione";

    private PosizioneSpecifications() {
    }

    public static Specification<PosizioneDebitoria> idA2AExact(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return (root, q, cb) -> {
            Subquery<Long> sub = q.subquery(Long.class);
            Root<Applicazione> applicazione = sub.from(Applicazione.class);
            sub.select(applicazione.get(FIELD_ID)).where(cb.equal(applicazione.get("codApplicazione"), value));
            return root.<Long>get("idApplicazione").in(sub);
        };
    }

    /** Uno qualsiasi dei debitori attivi della posizione, co-obbligati in solido compresi. */
    public static Specification<PosizioneDebitoria> identificativoDebitoreExact(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return (root, q, cb) -> {
            Subquery<Long> sub = q.subquery(Long.class);
            Root<PdDebitore> d = sub.from(PdDebitore.class);
            sub.select(d.get(FIELD_ID)).where(
                    cb.equal(d.get(FIELD_POSIZIONE), root),
                    cb.isNull(d.get(FIELD_DATA_RIMOZIONE)),
                    PendenzaPredicates.identificativoDebitoreExact(cb, d.get("debitore"), value));
            return cb.exists(sub);
        };
    }

    /** Una qualsiasi pendenza della posizione, escluse quelle dei debitori rimossi. */
    public static Specification<PosizioneDebitoria> numeroAvvisoExact(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return (root, q, cb) -> {
            Subquery<Long> sub = q.subquery(Long.class);
            Root<Pendenza> p = sub.from(Pendenza.class);
            Join<?, PdDebitore> d = p.join("opzionePagamento").join("pdDebitore");
            sub.select(p.get(FIELD_ID)).where(
                    cb.equal(d.get(FIELD_POSIZIONE), root),
                    cb.isNull(d.get(FIELD_DATA_RIMOZIONE)),
                    cb.equal(p.get("numeroAvviso"), value));
            return cb.exists(sub);
        };
    }

    /**
     * La regola del dettaglio ({@code PosizioneGrafo#visibilita}): dominio e unita' operativa
     * della posizione, e almeno una pendenza, di qualunque debitore, di un tipo visibile.
     */
    public static Specification<PosizioneDebitoria> visibiliPerOperatore(OperatoreCorrente operatore,
                                                                         Set<Long> dominiConUoEcVisibile) {
        return (root, q, cb) -> {
            Subquery<Long> sub = q.subquery(Long.class);
            Root<Pendenza> p = sub.from(Pendenza.class);
            Join<?, PdDebitore> d = p.join("opzionePagamento").join("pdDebitore");
            sub.select(p.get(FIELD_ID)).where(
                    cb.equal(d.get(FIELD_POSIZIONE), root),
                    PendenzaVisibilita.predicate(cb, root.<Long>get("idDominio"),
                            root.<Long>get("idUnitaOperativa"), p.<Long>get("idTipoVersamento"),
                            dominiConUoEcVisibile, operatore));
            return cb.exists(sub);
        };
    }
}
