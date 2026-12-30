package it.govpay.console.pendenza;

import java.util.Set;

import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import it.govpay.console.api.PosizioniDebitorieApi;
import it.govpay.console.avviso.PosizioneAvvisoService;
import it.govpay.console.model.ListPosizioniDebitorie200Response;
import it.govpay.console.model.PersonalizzazioneAvviso;
import it.govpay.console.model.PosizioneDebitoria;
import it.govpay.console.web.ListQueryValidator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@RestController
public class PosizioneController implements PosizioniDebitorieApi {

    private static final Set<String> LIST_POSIZIONI_QUERY_PARAMS = Set.of(
            "page", "limit", "sort", "total", "cursor",
            "idA2A", "identificativoDebitore", "numeroAvviso");

    private static final Set<String> GET_POSIZIONE_QUERY_PARAMS = Set.of();

    private static final Set<String> AVVISO_QUERY_PARAMS = Set.of("idDebitore");

    private final PosizioneService service;
    private final PosizioneAvvisoService avvisoService;
    private final HttpServletRequest currentRequest;
    private final HttpServletResponse currentResponse;

    public PosizioneController(PosizioneService service, PosizioneAvvisoService avvisoService,
                               HttpServletRequest currentRequest, HttpServletResponse currentResponse) {
        this.service = service;
        this.avvisoService = avvisoService;
        this.currentRequest = currentRequest;
        this.currentResponse = currentResponse;
    }

    @Override
    public ResponseEntity<ListPosizioniDebitorie200Response> listPosizioniDebitorie(Integer page,
                                                                                    Integer limit,
                                                                                    String sort,
                                                                                    Boolean total,
                                                                                    String cursor,
                                                                                    String idA2A,
                                                                                    String identificativoDebitore,
                                                                                    String numeroAvviso) {
        ListQueryValidator.rejectUnsupported(currentRequest, LIST_POSIZIONI_QUERY_PARAMS);
        boolean cursorMode = ListQueryValidator.isCursorMode(currentRequest);
        if (cursorMode) {
            ListQueryValidator.rejectCursorIncompatible(currentRequest, "dataCreazione DESC, id DESC");
        }
        PosizioneListQuery query = new PosizioneListQuery(
                page == null ? 1 : page,
                limit == null ? 25 : limit,
                sort,
                total,
                ListQueryValidator.cursorValue(cursorMode, cursor),
                idA2A,
                identificativoDebitore,
                numeroAvviso);
        return ResponseEntity.ok(service.list(query, currentRequest));
    }

    @Override
    public ResponseEntity<PosizioneDebitoria> getPosizioneDebitoria(String idA2A, String idPosizioneDebitoria) {
        ListQueryValidator.rejectUnsupported(currentRequest, GET_POSIZIONE_QUERY_PARAMS);
        return ResponseEntity.ok(service.get(idA2A, idPosizioneDebitoria, currentRequest));
    }

    /**
     * Il PDF e' scritto in streaming dal servizio direttamente sulla risposta (evitando i
     * {@code HttpMessageConverter}): il controller risponde solo con lo status.
     */
    @Override
    public ResponseEntity<Resource> stampaAvvisoPosizioneDebitoria(String idA2A, String idPosizioneDebitoria,
            String idDebitore, PersonalizzazioneAvviso personalizzazioneAvviso) {
        ListQueryValidator.rejectUnsupported(currentRequest, AVVISO_QUERY_PARAMS);
        avvisoService.stampa(idA2A, idPosizioneDebitoria, idDebitore, personalizzazioneAvviso,
                currentRequest, currentResponse);
        return ResponseEntity.ok().build();
    }
}
