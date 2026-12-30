package it.govpay.console.pendenza;

import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.govpay.console.audit.AuditService;
import it.govpay.console.model.AclServizio;
import it.govpay.console.model.NuovaPosizioneDebitoria;
import it.govpay.console.model.PosizioneDebitoria;
import it.govpay.console.repository.ConsoleDominioRepository;
import it.govpay.console.security.AclAuthorizer;
import it.govpay.console.security.CurrentOperatorService;
import it.govpay.console.security.OperatoreCorrente;
import it.govpay.pendenze.identificativo.IdentificatorePosizioneDebitoria;
import it.govpay.pendenze.service.PosizioneDebitoriaService;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Scritture sulle posizioni debitorie del modello v3, delegate a {@link PosizioneDebitoriaService}
 * di govpay-common-pendenze. Ogni scrittura richiede il servizio {@code PENDENZE} in scrittura e
 * scrive un audit; la risposta e' il dettaglio della posizione, come da {@code GET}.
 */
@Service
public class PosizioneScritturaService {

    public static final String AZIONE_AUDIT_CREATE = "POSIZIONE_CREATE";

    private static final Logger log = LoggerFactory.getLogger(PosizioneScritturaService.class);

    /** Posizione creata: identificativo pubblico e dettaglio da restituire. */
    public record Creata(String idPosizioneDebitoria, PosizioneDebitoria dettaglio) {
    }

    private final PosizioneDebitoriaService posizioneDebitoriaService;
    private final PosizioneComandiMapper comandiMapper;
    private final PosizioneGrafo grafo;
    private final PosizioneService posizioneService;
    private final ConsoleDominioRepository dominioRepository;
    private final AclAuthorizer aclAuthorizer;
    private final CurrentOperatorService currentOperatorService;
    private final AuditService auditService;

    public PosizioneScritturaService(PosizioneDebitoriaService posizioneDebitoriaService,
                                     PosizioneComandiMapper comandiMapper,
                                     PosizioneGrafo grafo,
                                     PosizioneService posizioneService,
                                     ConsoleDominioRepository dominioRepository,
                                     AclAuthorizer aclAuthorizer,
                                     CurrentOperatorService currentOperatorService,
                                     AuditService auditService) {
        this.posizioneDebitoriaService = posizioneDebitoriaService;
        this.comandiMapper = comandiMapper;
        this.grafo = grafo;
        this.posizioneService = posizioneService;
        this.dominioRepository = dominioRepository;
        this.aclAuthorizer = aclAuthorizer;
        this.currentOperatorService = currentOperatorService;
        this.auditService = auditService;
    }

    @Transactional
    public Creata crea(String idA2A, NuovaPosizioneDebitoria body, HttpServletRequest request) {
        aclAuthorizer.requireScrittura(AclServizio.PENDENZE);
        OperatoreCorrente operatore = currentOperatorService.get();
        log.debug("addPosizioneDebitoria idA2A={} idDominio={} codDocumento={} operatore={}",
                idA2A, body.getIdDominio(), body.getCodDocumento(), operatore.principal());

        it.govpay.pendenze.entity.PosizioneDebitoria creata =
                posizioneDebitoriaService.crea(comandiMapper.toComando(idA2A, body, operatore));
        String codDominio = dominioRepository.findById(creata.getIdDominio()).orElseThrow().getCodDominio();
        String idPosizioneDebitoria = IdentificatorePosizioneDebitoria.comporre(
                idA2A, codDominio, creata.getCodDocumento());

        PosizioneGrafo.Caricato caricato = grafo.carica(idA2A, idPosizioneDebitoria);
        PosizioneDebitoria dettaglio = posizioneService.dettaglio(idA2A, idPosizioneDebitoria, caricato, operatore);

        Map<String, Object> audit = new HashMap<>();
        audit.put("idA2A", idA2A);
        audit.put("idPosizioneDebitoria", idPosizioneDebitoria);
        audit.put("identificativiDebitori", caricato.pdDebitori().stream()
                .map(d -> d.getDebitore().getIdentificativo()).toList());
        audit.put("pendenze", caricato.pendenze().stream()
                .map(it.govpay.pendenze.entity.Pendenza::getIdPendenza).toList());
        auditService.registra(AZIONE_AUDIT_CREATE, creata.getId(), audit, operatore, request);
        return new Creata(idPosizioneDebitoria, dettaglio);
    }
}
