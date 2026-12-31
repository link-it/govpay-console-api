package it.govpay.console.pendenza;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import it.govpay.console.api.PosizioniDebitorieApi;
import it.govpay.console.avviso.PosizioneAvvisoService;
import it.govpay.console.model.DebitorePosizione;
import it.govpay.console.model.JsonPatchOperation;
import it.govpay.console.model.ListPosizioniDebitorie200Response;
import it.govpay.console.model.NuovaOpzionePagamentoDebitore;
import it.govpay.console.model.NuovaPendenza;
import it.govpay.console.model.NuovaPosizioneDebitoria;
import it.govpay.console.model.NuovoDebitorePosizione;
import it.govpay.console.model.OpzionePagamentoPosizione;
import it.govpay.console.model.Pendenza;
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

    private static final Set<String> SCRITTURA_QUERY_PARAMS = Set.of();

    private static final Set<String> AVVISO_QUERY_PARAMS = Set.of("idDebitore");

    private final PosizioneService service;
    private final PosizioneScritturaService scritturaService;
    private final PosizioneAvvisoService avvisoService;
    private final HttpServletRequest currentRequest;
    private final HttpServletResponse currentResponse;

    public PosizioneController(PosizioneService service, PosizioneScritturaService scritturaService,
                               PosizioneAvvisoService avvisoService,
                               HttpServletRequest currentRequest, HttpServletResponse currentResponse) {
        this.service = service;
        this.scritturaService = scritturaService;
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
    public ResponseEntity<PosizioneDebitoria> addPosizioneDebitoria(String idA2A,
                                                                    NuovaPosizioneDebitoria nuovaPosizioneDebitoria) {
        ListQueryValidator.rejectUnsupported(currentRequest, SCRITTURA_QUERY_PARAMS);
        PosizioneScritturaService.Creata creata = scritturaService.crea(idA2A, nuovaPosizioneDebitoria, currentRequest);
        URI location = ServletUriComponentsBuilder.fromCurrentRequestUri()
                .path("/{idPosizioneDebitoria}")
                .buildAndExpand(creata.idPosizioneDebitoria())
                .toUri();
        return ResponseEntity.created(location).body(creata.dettaglio());
    }

    @Override
    public ResponseEntity<PosizioneDebitoria> getPosizioneDebitoria(String idA2A, String idPosizioneDebitoria) {
        ListQueryValidator.rejectUnsupported(currentRequest, GET_POSIZIONE_QUERY_PARAMS);
        return ResponseEntity.ok(service.get(idA2A, idPosizioneDebitoria, currentRequest));
    }

    @Override
    public ResponseEntity<PosizioneDebitoria> updatePosizioneDebitoria(String idA2A, String idPosizioneDebitoria,
                                                                       List<JsonPatchOperation> jsonPatchOperation) {
        ListQueryValidator.rejectUnsupported(currentRequest, SCRITTURA_QUERY_PARAMS);
        return ResponseEntity.ok(scritturaService.aggiorna(idA2A, idPosizioneDebitoria, jsonPatchOperation,
                currentRequest));
    }

    @Override
    public ResponseEntity<List<OpzionePagamentoPosizione>> addOpzionePagamento(String idA2A,
            String idPosizioneDebitoria, List<NuovaOpzionePagamentoDebitore> nuovaOpzionePagamentoDebitore) {
        ListQueryValidator.rejectUnsupported(currentRequest, SCRITTURA_QUERY_PARAMS);
        return ResponseEntity.status(HttpStatus.CREATED).body(scritturaService.aggiungiOpzioni(idA2A,
                idPosizioneDebitoria, nuovaOpzionePagamentoDebitore, currentRequest));
    }

    @Override
    public ResponseEntity<OpzionePagamentoPosizione> updateOpzionePagamento(String idA2A, String idPosizioneDebitoria,
            UUID idOpzionePagamento, List<JsonPatchOperation> jsonPatchOperation) {
        ListQueryValidator.rejectUnsupported(currentRequest, SCRITTURA_QUERY_PARAMS);
        return ResponseEntity.ok(scritturaService.aggiornaOpzione(idA2A, idPosizioneDebitoria, idOpzionePagamento,
                jsonPatchOperation, currentRequest));
    }

    @Override
    public ResponseEntity<Pendenza> addPendenza(String idA2A, String idPosizioneDebitoria, UUID idOpzionePagamento,
                                                NuovaPendenza nuovaPendenza) {
        ListQueryValidator.rejectUnsupported(currentRequest, SCRITTURA_QUERY_PARAMS);
        Pendenza creata = scritturaService.aggiungiPendenza(idA2A, idPosizioneDebitoria, idOpzionePagamento,
                nuovaPendenza, currentRequest);
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/pendenze/{idA2A}/{idPendenza}")
                .buildAndExpand(idA2A, creata.getIdPendenza())
                .toUri();
        return ResponseEntity.created(location).body(creata);
    }

    @Override
    public ResponseEntity<DebitorePosizione> addDebitore(String idA2A, String idPosizioneDebitoria,
                                                         NuovoDebitorePosizione nuovoDebitorePosizione) {
        ListQueryValidator.rejectUnsupported(currentRequest, SCRITTURA_QUERY_PARAMS);
        return ResponseEntity.status(HttpStatus.CREATED).body(scritturaService.aggiungiDebitore(idA2A,
                idPosizioneDebitoria, nuovoDebitorePosizione, currentRequest));
    }

    @Override
    public ResponseEntity<DebitorePosizione> updateDebitore(String idA2A, String idPosizioneDebitoria,
            String identificativoDebitore, List<JsonPatchOperation> jsonPatchOperation) {
        ListQueryValidator.rejectUnsupported(currentRequest, SCRITTURA_QUERY_PARAMS);
        return ResponseEntity.ok(scritturaService.aggiornaDebitore(idA2A, idPosizioneDebitoria, identificativoDebitore,
                jsonPatchOperation, currentRequest));
    }

    @Override
    public ResponseEntity<Void> deleteDebitore(String idA2A, String idPosizioneDebitoria,
                                               String identificativoDebitore) {
        ListQueryValidator.rejectUnsupported(currentRequest, SCRITTURA_QUERY_PARAMS);
        scritturaService.rimuoviDebitore(idA2A, idPosizioneDebitoria, identificativoDebitore, currentRequest);
        return ResponseEntity.noContent().build();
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
