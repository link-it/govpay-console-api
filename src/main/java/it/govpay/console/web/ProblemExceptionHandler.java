package it.govpay.console.web;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.util.UrlPathHelper;

import it.govpay.console.audit.AuditService;
import it.govpay.console.avviso.AvvisoAnagraficaAssenteException;
import it.govpay.console.avviso.AvvisoMbtException;
import it.govpay.console.avviso.AvvisoNonDisponibileException;
import it.govpay.console.avviso.StampeNotConfiguredException;
import it.govpay.console.avviso.StampeUnavailableException;
import it.govpay.console.eventi.GdeNonConfiguratoException;
import it.govpay.console.eventi.GdeNonRaggiungibileException;
import it.govpay.console.operazioni.OperazioneTriggerNonConfiguratoException;
import it.govpay.console.operazioni.OperazioneTriggerNonRaggiungibileException;
import it.govpay.console.ricevuta.upload.PaForNodeTimeoutException;
import it.govpay.console.ricevuta.upload.PaForNodeUnavailableException;
import it.govpay.console.security.CurrentOperatorService;
import it.govpay.console.security.OperatoreCorrente;
import it.govpay.console.sla.PrometheusNonRaggiungibileException;
import it.govpay.console.model.Problem;
import it.govpay.console.model.ProblemErrorsInner;
import it.govpay.pendenze.exception.ModificaConcorrenteException;
import it.govpay.pendenze.exception.NumeroAvvisoNonValidoException;
import it.govpay.pendenze.exception.RisorsaGiaEsistenteException;
import it.govpay.pendenze.exception.RisorsaNonTrovataException;
import it.govpay.pendenze.exception.TransizioneStatoNonAmmessaException;
import it.govpay.pendenze.exception.ValidazioneNonSuperataException;
import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;

@RestControllerAdvice
public class ProblemExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ProblemExceptionHandler.class);

    private static final MediaType PROBLEM_JSON = MediaType.valueOf("application/problem+json");

    /**
     * {@code POST /ricevute}: unico endpoint per cui questo handler scrive
     * audit direttamente (vedi {@link #auditRicevutaCaricaSeApplicabile}).
     */
    private static final String PATH_RICEVUTE = "/ricevute";
    private static final String AZIONE_RICEVUTA_CARICA = "RICEVUTA_CARICA";

    private final AuditService auditService;
    private final CurrentOperatorService currentOperatorService;

    public ProblemExceptionHandler(AuditService auditService, CurrentOperatorService currentOperatorService) {
        this.auditService = auditService;
        this.currentOperatorService = currentOperatorService;
    }

    private static final String DETAIL_500 = "Errore interno del server.";

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Problem> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                HttpServletRequest request) {
        List<ProblemErrorsInner> errors = new ArrayList<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            errors.add(new ProblemErrorsInner().field(fe.getField()).message(fe.getDefaultMessage()));
        }
        return build(HttpStatus.BAD_REQUEST, "La richiesta contiene parametri non validi.", request, errors, ex);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Problem> handleConstraintViolation(ConstraintViolationException ex,
                                                             HttpServletRequest request) {
        List<ProblemErrorsInner> errors = new ArrayList<>();
        ex.getConstraintViolations().forEach(cv ->
                errors.add(new ProblemErrorsInner()
                        .field(cv.getPropertyPath().toString())
                        .message(cv.getMessage())));
        return build(HttpStatus.BAD_REQUEST, "La richiesta contiene parametri non validi.", request, errors, ex);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Problem> handleNotReadable(HttpMessageNotReadableException ex,
                                                     HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "Body della richiesta non leggibile.", request, null, ex);
    }

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<Problem> handleBadRequest(BadRequestException ex, HttpServletRequest request) {
        List<ProblemErrorsInner> errors = ex.getField() == null ? null
                : List.of(new ProblemErrorsInner().field(ex.getField()).message(ex.getMessage()));
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(), request, errors, ex);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Problem> handleTypeMismatch(MethodArgumentTypeMismatchException ex,
                                                      HttpServletRequest request) {
        String detail = "Valore non valido per il parametro '" + ex.getName() + "': "
                + (ex.getValue() != null ? ex.getValue() : "<null>");
        Class<?> requiredType = ex.getRequiredType();
        if (requiredType != null && requiredType.isEnum()) {
            detail += ". Valori ammessi: " + Arrays.stream(requiredType.getEnumConstants())
                    .map(Object::toString)
                    .collect(Collectors.joining(", "));
        }
        return build(HttpStatus.BAD_REQUEST, detail, request, null, ex);
    }

    @ExceptionHandler({ NoResourceFoundException.class, NoHandlerFoundException.class, NotFoundException.class })
    public ResponseEntity<Problem> handleNotFound(Exception ex, HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler({ OptimisticLockException.class, IfMatchMismatchException.class })
    public ResponseEntity<Problem> handlePreconditionFailed(Exception ex, HttpServletRequest request) {
        return build(HttpStatus.PRECONDITION_FAILED, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(PreconditionRequiredException.class)
    public ResponseEntity<Problem> handlePreconditionRequired(PreconditionRequiredException ex,
                                                              HttpServletRequest request) {
        return build(HttpStatus.PRECONDITION_REQUIRED, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Problem> handleMissingParameter(MissingServletRequestParameterException ex,
                                                          HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST,
                "Parametro obbligatorio mancante: '" + ex.getParameterName() + "'.", request, null, ex);
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<Problem> handleMissingHeader(MissingRequestHeaderException ex,
                                                       HttpServletRequest request) {
        return build(HttpStatus.PRECONDITION_REQUIRED,
                "Header obbligatorio mancante: " + ex.getHeaderName() + ".", request, null, ex);
    }

    @ExceptionHandler({ DataIntegrityViolationException.class, ConflictException.class })
    public ResponseEntity<Problem> handleConflict(Exception ex, HttpServletRequest request) {
        String detail = ex instanceof ConflictException
                ? ex.getMessage()
                : "Conflitto con lo stato corrente della risorsa.";
        return build(HttpStatus.CONFLICT, detail, request, null, ex);
    }

    /** Rifiuti di govpay-common-pendenze sulle scritture delle posizioni debitorie. */
    @ExceptionHandler({ ValidazioneNonSuperataException.class, NumeroAvvisoNonValidoException.class })
    public ResponseEntity<Problem> handleValidazionePendenze(RuntimeException ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler({ RisorsaGiaEsistenteException.class, TransizioneStatoNonAmmessaException.class,
            ModificaConcorrenteException.class })
    public ResponseEntity<Problem> handleConflittoPendenze(RuntimeException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(RisorsaNonTrovataException.class)
    public ResponseEntity<Problem> handleRisorsaNonTrovata(RisorsaNonTrovataException ex, HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Problem> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        return build(HttpStatus.FORBIDDEN, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Problem> handleAuthentication(AuthenticationException ex, HttpServletRequest request) {
        return build(HttpStatus.UNAUTHORIZED, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(NotAcceptableMediaTypeException.class)
    public ResponseEntity<Problem> handleNotAcceptableMediaType(NotAcceptableMediaTypeException ex,
                                                                HttpServletRequest request) {
        return build(HttpStatus.NOT_ACCEPTABLE, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<Problem> handleMediaTypeNotAcceptable(HttpMediaTypeNotAcceptableException ex,
                                                                HttpServletRequest request) {
        return build(HttpStatus.NOT_ACCEPTABLE,
                "Accept header non compatibile coi content-type supportati.",
                request, null, ex);
    }

    /** 405 con l'elenco dei metodi ammessi nell'header {@code Allow}. */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Problem> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex,
                                                            HttpServletRequest request) {
        ResponseEntity<Problem> problem = build(HttpStatus.METHOD_NOT_ALLOWED,
                "Metodo " + ex.getMethod() + " non supportato per questa risorsa.", request, null, ex);
        Set<HttpMethod> ammessi = ex.getSupportedHttpMethods();
        if (ammessi == null || ammessi.isEmpty()) {
            return problem;
        }
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .allow(ammessi.toArray(new HttpMethod[0]))
                .contentType(PROBLEM_JSON)
                .body(problem.getBody());
    }

    @ExceptionHandler({ AvvisoMbtException.class, AvvisoNonDisponibileException.class,
            AvvisoAnagraficaAssenteException.class,
            UnprocessableEntityException.class })
    public ResponseEntity<Problem> handleUnprocessable(Exception ex, HttpServletRequest request) {
        return build(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(NotImplementedException.class)
    public ResponseEntity<Problem> handleNotImplemented(NotImplementedException ex, HttpServletRequest request) {
        return build(HttpStatus.NOT_IMPLEMENTED, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(PayloadTooLargeException.class)
    public ResponseEntity<Problem> handlePayloadTooLarge(PayloadTooLargeException ex, HttpServletRequest request) {
        return build(HttpStatus.PAYLOAD_TOO_LARGE, ex.getMessage(), request, null, ex);
    }

    /**
     * Rifiutato da Spring durante il parsing del multipart, prima ancora di
     * raggiungere il controller (oltre {@code spring.servlet.multipart.max-file-size}):
     * senza questo handler cadrebbe sul generico 500.
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Problem> handleMaxUploadSizeExceeded(MaxUploadSizeExceededException ex,
                                                                HttpServletRequest request) {
        auditRicevutaCaricaSeApplicabile(request, "413");
        return build(HttpStatus.PAYLOAD_TOO_LARGE, "Il file caricato supera la dimensione massima consentita.",
                request, null, ex);
    }

    @ExceptionHandler(UnsupportedMediaTypeException.class)
    public ResponseEntity<Problem> handleUnsupportedMediaType(UnsupportedMediaTypeException ex,
                                                              HttpServletRequest request) {
        return build(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Problem> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex,
                                                               HttpServletRequest request) {
        auditRicevutaCaricaSeApplicabile(request, "415");
        String detail = "Content-Type non supportato"
                + (ex.getContentType() != null ? " (" + ex.getContentType() + ")" : "")
                + ": tipi ammessi " + ex.getSupportedMediaTypes() + ".";
        return build(HttpStatus.UNSUPPORTED_MEDIA_TYPE, detail, request, null, ex);
    }

    /**
     * Per {@code POST /ricevute}, {@link MaxUploadSizeExceededException} e
     * {@link HttpMediaTypeNotSupportedException} sono rifiutate da Spring
     * (rispettivamente in fase di parsing multipart e di content
     * negotiation sul {@code consumes} del controller) <b>prima</b> che
     * {@code RicevutaUploadService.upload(...)} venga mai invocato: il suo
     * blocco try/audit — che per ogni altro fallimento scrive
     * {@code RICEVUTA_CARICA} in {@code gp_audit} — non entra mai in gioco.
     * Verificato: non esiste un modo per allargare il {@code consumes}
     * generato dall'OpenAPI Generator (es. una voce che accetta qualsiasi
     * content-type nello spec) che faccia poi effettivamente raggiungere il
     * controller — la generazione la scarta comunque. Senza questo handler quei due
     * fallimenti (413/415 pre-controller) sfuggirebbero quindi
     * sistematicamente al requisito "audit anche sui fallimenti".
     *
     * <p>Nessun dato sulla RT e' disponibile a questo punto (il body non e'
     * mai stato letto/riconosciuto): il dettaglio scritto ha
     * idDominio/iuv/idRicevuta/nomeFile/formato tutti nulli, solo l'esito
     * HTTP e' noto.
     */
    private void auditRicevutaCaricaSeApplicabile(HttpServletRequest request, String esito) {
        // UrlPathHelper.getPathWithinApplication(), non getRequestURI(): quest'ultimo
        // include l'eventuale context path del deployment (es. server.servlet.context-path
        // in prod, non configurato oggi ma potrebbe esserlo), e un confronto diretto su
        // getRequestURI() smetterebbe silenziosamente di far scattare l'audit non appena
        // un context path venisse aggiunto. getServletPath() da solo NON basta: verificato
        // che in MockMvc (e potenzialmente a seconda della registrazione della
        // DispatcherServlet) il path puo' finire tutto in getPathInfo() con
        // getServletPath() vuoto — getPathWithinApplication() ricompone i due
        // correttamente in entrambi i casi, coerente col valore letterale "/ricevute"
        // del @RequestMapping generato (RicevuteApi.PATH_UPLOAD_RICEVUTA).
        String pathWithinApplication = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        if (!"POST".equals(request.getMethod()) || !PATH_RICEVUTE.equals(pathWithinApplication)) {
            return;
        }
        try {
            OperatoreCorrente operatore = currentOperatorService.get();
            Map<String, Object> dettaglio = new HashMap<>();
            dettaglio.put("idDominio", null);
            dettaglio.put("iuv", null);
            dettaglio.put("idRicevuta", null);
            dettaglio.put("nomeFile", null);
            dettaglio.put("dimensione", null);
            dettaglio.put("formato", null);
            dettaglio.put("esito", esito);
            auditService.registra(AZIONE_RICEVUTA_CARICA, 0L, dettaglio, operatore, request);
        } catch (RuntimeException e) {
            log.warn("Audit '{}' (esito={}) non registrato: {}", AZIONE_RICEVUTA_CARICA, esito, e.toString());
        }
    }

    @ExceptionHandler(StampeUnavailableException.class)
    public ResponseEntity<Problem> handleStampeUnavailable(StampeUnavailableException ex,
                                                          HttpServletRequest request) {
        return build(HttpStatus.BAD_GATEWAY, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(StampeNotConfiguredException.class)
    public ResponseEntity<Problem> handleStampeNotConfigured(StampeNotConfiguredException ex,
                                                             HttpServletRequest request) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(OperazioneTriggerNonRaggiungibileException.class)
    public ResponseEntity<Problem> handleOperazioneTriggerNonRaggiungibile(OperazioneTriggerNonRaggiungibileException ex,
                                                                           HttpServletRequest request) {
        return build(HttpStatus.BAD_GATEWAY, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(OperazioneTriggerNonConfiguratoException.class)
    public ResponseEntity<Problem> handleOperazioneTriggerNonConfigurato(OperazioneTriggerNonConfiguratoException ex,
                                                                         HttpServletRequest request) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(GdeNonRaggiungibileException.class)
    public ResponseEntity<Problem> handleGdeNonRaggiungibile(GdeNonRaggiungibileException ex,
                                                              HttpServletRequest request) {
        return build(HttpStatus.BAD_GATEWAY, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(GdeNonConfiguratoException.class)
    public ResponseEntity<Problem> handleGdeNonConfigurato(GdeNonConfiguratoException ex,
                                                            HttpServletRequest request) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(PrometheusNonRaggiungibileException.class)
    public ResponseEntity<Problem> handlePrometheusNonRaggiungibile(PrometheusNonRaggiungibileException ex,
                                                                     HttpServletRequest request) {
        return build(HttpStatus.BAD_GATEWAY, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(PaForNodeUnavailableException.class)
    public ResponseEntity<Problem> handlePaForNodeUnavailable(PaForNodeUnavailableException ex,
                                                                HttpServletRequest request) {
        return build(HttpStatus.BAD_GATEWAY, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(PaForNodeTimeoutException.class)
    public ResponseEntity<Problem> handlePaForNodeTimeout(PaForNodeTimeoutException ex,
                                                            HttpServletRequest request) {
        return build(HttpStatus.GATEWAY_TIMEOUT, ex.getMessage(), request, null, ex);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Problem> handleGeneric(Exception ex, HttpServletRequest request) {
        return build(HttpStatus.INTERNAL_SERVER_ERROR, DETAIL_500, request, null, ex);
    }

    private ResponseEntity<Problem> build(HttpStatus status,
                                          String detail,
                                          HttpServletRequest request,
                                          List<ProblemErrorsInner> errors,
                                          Exception ex) {
        Problem problem = new Problem(status.value())
                .title(status.getReasonPhrase())
                .detail(detail)
                .instance(URI.create(request.getRequestURI()));
        if (errors != null && !errors.isEmpty()) {
            problem.setErrors(errors);
        }
        logException(status, request, ex);
        return ResponseEntity.status(status).contentType(PROBLEM_JSON).body(problem);
    }

    private void logException(HttpStatus status, HttpServletRequest request, Exception ex) {
        String msg = "{} {} -> {} {}";
        if (status.is5xxServerError()) {
            log.error(msg, request.getMethod(), request.getRequestURI(), status.value(), status.getReasonPhrase(), ex);
        } else if (log.isWarnEnabled()) {
            log.warn(msg, request.getMethod(), request.getRequestURI(), status.value(), status.getReasonPhrase(),
                    ex.toString());
        }
    }
}
