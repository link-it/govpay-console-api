package it.govpay.console.avviso;

import java.util.Comparator;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import it.govpay.console.web.NotAcceptableMediaTypeException;
import jakarta.servlet.http.HttpServletRequest;

/** Controlli comuni alle richieste di stampa degli avvisi. */
final class RichiestaPdf {

    private RichiestaPdf() {
    }

    /**
     * Verifica che l'{@code Accept} non escluda {@code application/pdf}, l'unico content-type
     * prodotto dalle stampe; rispetta la qualita' (q) dell'{@code Accept} (RFC 7231 §5.3.2).
     * {@link MediaType#isCompatibleWith} confronta solo tipo e sottotipo e ignora {@code q}:
     * un {@code Accept} come {@code "application/pdf;q=0, [wildcard generico];q=1"} esclude
     * esplicitamente il PDF, e il wildcard, meno specifico, non deve ripristinarlo. Nessun
     * {@code Accept}, o vuoto: va bene.
     *
     * @throws NotAcceptableMediaTypeException se l'{@code Accept} esclude {@code application/pdf}
     */
    static void verificaAccept(HttpServletRequest request) {
        String accept = request != null ? request.getHeader(HttpHeaders.ACCEPT) : null;
        if (accept == null || accept.isBlank()) {
            return;
        }
        List<MediaType> richiesti = MediaType.parseMediaTypes(accept);
        if (qualitaPiuSpecifica(MediaType.APPLICATION_PDF, richiesti) <= 0) {
            throw new NotAcceptableMediaTypeException(
                    "Accept '" + accept + "' non supportato: questo endpoint produce solo application/pdf.");
        }
    }

    /**
     * Qualita' della corrispondenza piu' specifica in {@code richiesti} per {@code tipo}: tra le
     * voci compatibili (tipo esatto, sottotipo wildcard o wildcard generico) vince la piu'
     * specifica, anche se ha {@code q=0}. {@code 0.0} se {@code tipo} non e' richiesto affatto.
     */
    private static double qualitaPiuSpecifica(MediaType tipo, List<MediaType> richiesti) {
        return richiesti.stream()
                .filter(mt -> mt.isCompatibleWith(tipo))
                .max(Comparator.comparingInt(RichiestaPdf::specificita))
                .map(MediaType::getQualityValue)
                .orElse(0.0);
    }

    /** Tipo esatto (2) prevale su sottotipo wildcard (1), che prevale su {@code *}{@code /*} (0). */
    private static int specificita(MediaType mt) {
        if (!mt.isWildcardType() && !mt.isWildcardSubtype()) {
            return 2;
        }
        return mt.isWildcardType() ? 0 : 1;
    }
}
