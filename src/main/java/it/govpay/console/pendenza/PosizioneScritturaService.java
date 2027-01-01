package it.govpay.console.pendenza;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.govpay.console.audit.AuditService;
import it.govpay.console.model.AclServizio;
import it.govpay.console.model.DebitorePosizione;
import it.govpay.console.model.JsonPatchOperation;
import it.govpay.console.model.NuovaOpzionePagamentoDebitore;
import it.govpay.console.model.NuovaPendenza;
import it.govpay.console.model.NuovaPosizioneDebitoria;
import it.govpay.console.model.NuovoDebitorePosizione;
import it.govpay.console.model.OpzionePagamentoPosizione;
import it.govpay.console.model.PosizioneDebitoria;
import it.govpay.console.repository.ConsoleDominioRepository;
import it.govpay.console.security.AclAuthorizer;
import it.govpay.console.security.CurrentOperatorService;
import it.govpay.console.security.OperatoreCorrente;
import it.govpay.console.web.NotFoundException;
import it.govpay.pendenze.entity.OpzionePagamento;
import it.govpay.pendenze.entity.PdDebitore;
import it.govpay.pendenze.identificativo.IdentificatorePosizioneDebitoria;
import it.govpay.pendenze.model.StatoOpzionePagamento;
import it.govpay.pendenze.service.PosizioneDebitoriaService;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Scritture sulle posizioni debitorie del modello v3, delegate a {@link PosizioneDebitoriaService}
 * di govpay-common-pendenze. Ogni scrittura richiede il servizio {@code PENDENZE} in scrittura e
 * scrive un audit; la risposta e' il dettaglio della posizione, come da {@code GET}.
 *
 * <p>Le scritture su una posizione esistente la bloccano prima di leggerla
 * ({@link PosizioneDebitoriaService#bloccaPosizione}): niente {@code If-Match}. La visibilita' e'
 * quella del dettaglio: posizione con almeno una pendenza visibile, altrimenti 404.</p>
 */
@Service
public class PosizioneScritturaService {

    public static final String AZIONE_AUDIT_CREATE = "POSIZIONE_CREATE";
    public static final String AZIONE_AUDIT_MODIFICA = "POSIZIONE_MODIFICA";
    public static final String AZIONE_AUDIT_OPZIONE_CREATE = "POSIZIONE_OPZIONE_CREATE";
    public static final String AZIONE_AUDIT_OPZIONE_MODIFICA = "POSIZIONE_OPZIONE_MODIFICA";
    public static final String AZIONE_AUDIT_PENDENZA_CREATE = "POSIZIONE_PENDENZA_CREATE";
    public static final String AZIONE_AUDIT_DEBITORE_CREATE = "POSIZIONE_DEBITORE_CREATE";
    public static final String AZIONE_AUDIT_DEBITORE_MODIFICA = "POSIZIONE_DEBITORE_MODIFICA";
    public static final String AZIONE_AUDIT_DEBITORE_ELIMINA = "POSIZIONE_DEBITORE_ELIMINA";

    private static final String AUDIT_PENDENZE = "pendenze";
    private static final String AUDIT_CAMPI = "campi";
    private static final String AUDIT_IDENTIFICATIVO_DEBITORE = "identificativoDebitore";

    private static final Logger log = LoggerFactory.getLogger(PosizioneScritturaService.class);

    /** Posizione creata: identificativo pubblico e dettaglio da restituire. */
    public record Creata(String idPosizioneDebitoria, PosizioneDebitoria dettaglio) {
    }

    private final PosizioneDebitoriaService posizioneDebitoriaService;
    private final PosizioneComandiMapper comandiMapper;
    private final PosizioneGrafo grafo;
    private final PosizioneService posizioneService;
    private final PendenzaService pendenzaService;
    private final ConsoleDominioRepository dominioRepository;
    private final AclAuthorizer aclAuthorizer;
    private final CurrentOperatorService currentOperatorService;
    private final AuditService auditService;

    public PosizioneScritturaService(PosizioneDebitoriaService posizioneDebitoriaService,
                                     PosizioneComandiMapper comandiMapper,
                                     PosizioneGrafo grafo,
                                     PosizioneService posizioneService,
                                     PendenzaService pendenzaService,
                                     ConsoleDominioRepository dominioRepository,
                                     AclAuthorizer aclAuthorizer,
                                     CurrentOperatorService currentOperatorService,
                                     AuditService auditService) {
        this.posizioneDebitoriaService = posizioneDebitoriaService;
        this.comandiMapper = comandiMapper;
        this.grafo = grafo;
        this.posizioneService = posizioneService;
        this.pendenzaService = pendenzaService;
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
        audit.put(AUDIT_PENDENZE, caricato.pendenze().stream()
                .map(it.govpay.pendenze.entity.Pendenza::getIdPendenza).toList());
        auditService.registra(AZIONE_AUDIT_CREATE, creata.getId(), audit, operatore, request);
        return new Creata(idPosizioneDebitoria, dettaglio);
    }

    /** PATCH di descrizione e data di pubblicazione: l'operatore deve vedere tutte le pendenze della posizione. */
    @Transactional
    public PosizioneDebitoria aggiorna(String idA2A, String idPosizioneDebitoria, List<JsonPatchOperation> operazioni,
                                       HttpServletRequest request) {
        aclAuthorizer.requireScrittura(AclServizio.PENDENZE);
        OperatoreCorrente operatore = currentOperatorService.get();
        log.debug("updatePosizioneDebitoria idA2A={} idPosizioneDebitoria={} operatore={}",
                idA2A, idPosizioneDebitoria, operatore.principal());

        var comando = comandiMapper.toAggiornamentoPosizione(operazioni);
        PosizioneGrafo.Caricato caricato = caricaBloccata(idA2A, idPosizioneDebitoria);
        if (grafo.visibilita(caricato, operatore).containsValue(false)) {
            throw grafo.nonTrovata(idA2A, idPosizioneDebitoria);
        }
        posizioneDebitoriaService.aggiorna(idA2A, idPosizioneDebitoria, comando);
        PosizioneDebitoria dettaglio = ricarica(idA2A, idPosizioneDebitoria, operatore);

        Map<String, Object> audit = audit(idA2A, idPosizioneDebitoria);
        audit.put(AUDIT_CAMPI, operazioni.stream().map(JsonPatchOperation::getPath).distinct().toList());
        auditService.registra(AZIONE_AUDIT_MODIFICA, caricato.posizione().getId(), audit, operatore, request);
        return dettaglio;
    }

    /** Una nuova opzione per ciascun debitore attivo; i tipi delle nuove pendenze devono essere visibili (403). */
    @Transactional
    public List<OpzionePagamentoPosizione> aggiungiOpzioni(String idA2A, String idPosizioneDebitoria,
                                                          List<NuovaOpzionePagamentoDebitore> body,
                                                          HttpServletRequest request) {
        aclAuthorizer.requireScrittura(AclServizio.PENDENZE);
        OperatoreCorrente operatore = currentOperatorService.get();
        log.debug("addOpzionePagamento idA2A={} idPosizioneDebitoria={} operatore={}",
                idA2A, idPosizioneDebitoria, operatore.principal());

        PosizioneGrafo.Caricato caricato = caricaVisibile(idA2A, idPosizioneDebitoria, operatore);
        List<OpzionePagamento> create = posizioneDebitoriaService.aggiungiOpzionePagamento(idA2A, idPosizioneDebitoria,
                comandiMapper.toOpzioniPerDebitore(idA2A, caricato.posizione(), body, operatore));
        Set<UUID> idCreate = create.stream().map(OpzionePagamento::getIdOpzionePagamento).collect(Collectors.toSet());
        List<OpzionePagamentoPosizione> risposta = opzioni(ricarica(idA2A, idPosizioneDebitoria, operatore))
                .filter(o -> idCreate.contains(o.getIdOpzionePagamento()))
                .toList();

        Map<String, Object> audit = audit(idA2A, idPosizioneDebitoria);
        audit.put("opzioniPagamento", idCreate.stream().map(UUID::toString).toList());
        audit.put(AUDIT_PENDENZE, create.stream().flatMap(o -> o.getPendenze().stream())
                .map(it.govpay.pendenze.entity.Pendenza::getIdPendenza).toList());
        auditService.registra(AZIONE_AUDIT_OPZIONE_CREATE, caricato.posizione().getId(), audit, operatore, request);
        return risposta;
    }

    /** Annulla o ripristina un'opzione, oppure ne aggiorna la notifica SEND: tutte le sue pendenze devono essere visibili. */
    @Transactional
    public OpzionePagamentoPosizione aggiornaOpzione(String idA2A, String idPosizioneDebitoria, UUID idOpzionePagamento,
                                                     List<JsonPatchOperation> operazioni, HttpServletRequest request) {
        aclAuthorizer.requireScrittura(AclServizio.PENDENZE);
        OperatoreCorrente operatore = currentOperatorService.get();
        log.debug("updateOpzionePagamento idA2A={} idPosizioneDebitoria={} idOpzionePagamento={} operatore={}",
                idA2A, idPosizioneDebitoria, idOpzionePagamento, operatore.principal());

        PosizioneComandiMapper.ModificaOpzione modifica = comandiMapper.toModificaOpzione(operazioni);
        PosizioneGrafo.Caricato caricato = caricaBloccata(idA2A, idPosizioneDebitoria);
        Map<Long, Boolean> visibili = grafo.visibilita(caricato, operatore);
        OpzionePagamento opzione = caricato.opzioni().stream()
                .filter(o -> o.getIdOpzionePagamento().equals(idOpzionePagamento))
                .filter(o -> o.getPendenze().stream().allMatch(p -> visibili.get(p.getId())))
                .findFirst()
                .orElseThrow(() -> opzioneNonTrovata(idPosizioneDebitoria, idOpzionePagamento));

        if (modifica.stato() == null) {
            posizioneDebitoriaService.aggiornaNotificaSend(idA2A, idPosizioneDebitoria, idOpzionePagamento,
                    modifica.sendAbilitato(), modifica.sendNav());
        } else if (modifica.stato() == StatoOpzionePagamento.ANNULLATA) {
            posizioneDebitoriaService.annulla(idA2A, idPosizioneDebitoria, idOpzionePagamento);
        } else {
            posizioneDebitoriaService.ripristina(idA2A, idPosizioneDebitoria, idOpzionePagamento);
        }
        OpzionePagamentoPosizione risposta = opzioni(ricarica(idA2A, idPosizioneDebitoria, operatore))
                .filter(o -> o.getIdOpzionePagamento().equals(idOpzionePagamento))
                .findFirst()
                .orElseThrow();

        Map<String, Object> audit = audit(idA2A, idPosizioneDebitoria);
        audit.put("idOpzionePagamento", idOpzionePagamento.toString());
        audit.put(AUDIT_CAMPI, operazioni.stream().map(JsonPatchOperation::getPath).distinct().toList());
        audit.put(AUDIT_PENDENZE, opzione.getPendenze().stream()
                .map(it.govpay.pendenze.entity.Pendenza::getIdPendenza).toList());
        auditService.registra(AZIONE_AUDIT_OPZIONE_MODIFICA, caricato.posizione().getId(), audit, operatore, request);
        return risposta;
    }

    /** Aggiunge una pendenza (rata) a un'opzione; il tipo della pendenza deve essere visibile (403). */
    @Transactional
    public it.govpay.console.model.Pendenza aggiungiPendenza(String idA2A, String idPosizioneDebitoria,
                                                             UUID idOpzionePagamento, NuovaPendenza body,
                                                             HttpServletRequest request) {
        aclAuthorizer.requireScrittura(AclServizio.PENDENZE);
        OperatoreCorrente operatore = currentOperatorService.get();
        log.debug("addPendenza idA2A={} idPosizioneDebitoria={} idOpzionePagamento={} idPendenza={} operatore={}",
                idA2A, idPosizioneDebitoria, idOpzionePagamento, body.getIdPendenza(), operatore.principal());

        PosizioneGrafo.Caricato caricato = caricaVisibile(idA2A, idPosizioneDebitoria, operatore);
        it.govpay.pendenze.entity.Pendenza creata = posizioneDebitoriaService.aggiungiPendenza(idA2A,
                idPosizioneDebitoria, idOpzionePagamento,
                comandiMapper.toPendenza(idA2A, caricato.posizione(), body, operatore));
        it.govpay.console.model.Pendenza risposta = pendenzaService.get(idA2A, creata.getIdPendenza(), Set.of());

        Map<String, Object> audit = audit(idA2A, idPosizioneDebitoria);
        audit.put("idOpzionePagamento", idOpzionePagamento.toString());
        audit.put("idPendenza", creata.getIdPendenza());
        auditService.registra(AZIONE_AUDIT_PENDENZA_CREATE, caricato.posizione().getId(), audit, operatore, request);
        return risposta;
    }

    /** Aggiunge un debitore con le sue opzioni; i tipi delle nuove pendenze devono essere visibili (403). */
    @Transactional
    public DebitorePosizione aggiungiDebitore(String idA2A, String idPosizioneDebitoria, NuovoDebitorePosizione body,
                                              HttpServletRequest request) {
        aclAuthorizer.requireScrittura(AclServizio.PENDENZE);
        OperatoreCorrente operatore = currentOperatorService.get();
        log.debug("addDebitore idA2A={} idPosizioneDebitoria={} operatore={}",
                idA2A, idPosizioneDebitoria, operatore.principal());

        PosizioneGrafo.Caricato caricato = caricaVisibile(idA2A, idPosizioneDebitoria, operatore);
        PdDebitore creato = posizioneDebitoriaService.aggiungiDebitore(idA2A, idPosizioneDebitoria,
                comandiMapper.toDatiPdDebitore(idA2A, caricato.posizione(), body, operatore));
        String identificativo = creato.getDebitore().getIdentificativo();
        DebitorePosizione risposta = debitoreAttivo(ricarica(idA2A, idPosizioneDebitoria, operatore), identificativo);

        Map<String, Object> audit = audit(idA2A, idPosizioneDebitoria);
        audit.put(AUDIT_IDENTIFICATIVO_DEBITORE, identificativo);
        audit.put(AUDIT_PENDENZE, creato.getOpzioniPagamento().stream().flatMap(o -> o.getPendenze().stream())
                .map(it.govpay.pendenze.entity.Pendenza::getIdPendenza).toList());
        auditService.registra(AZIONE_AUDIT_DEBITORE_CREATE, caricato.posizione().getId(), audit, operatore, request);
        return risposta;
    }

    /** PATCH dell'anagrafica di un debitore attivo: tutte le sue pendenze devono essere visibili. */
    @Transactional
    public DebitorePosizione aggiornaDebitore(String idA2A, String idPosizioneDebitoria, String identificativoDebitore,
                                              List<JsonPatchOperation> operazioni, HttpServletRequest request) {
        aclAuthorizer.requireScrittura(AclServizio.PENDENZE);
        OperatoreCorrente operatore = currentOperatorService.get();
        log.debug("updateDebitore idA2A={} idPosizioneDebitoria={} identificativoDebitore={} operatore={}",
                idA2A, idPosizioneDebitoria, identificativoDebitore, operatore.principal());

        var comando = comandiMapper.toAggiornamentoDebitore(operazioni);
        PosizioneGrafo.Caricato caricato = caricaBloccata(idA2A, idPosizioneDebitoria);
        verificaDebitoreVisibile(caricato, idPosizioneDebitoria, identificativoDebitore, operatore);
        PdDebitore aggiornato = posizioneDebitoriaService.aggiornaDebitore(idA2A, idPosizioneDebitoria,
                identificativoDebitore, comando);
        String identificativo = aggiornato.getDebitore().getIdentificativo();
        DebitorePosizione risposta = debitoreAttivo(ricarica(idA2A, idPosizioneDebitoria, operatore), identificativo);

        Map<String, Object> audit = audit(idA2A, idPosizioneDebitoria);
        audit.put(AUDIT_IDENTIFICATIVO_DEBITORE, identificativoDebitore);
        audit.put(AUDIT_CAMPI, operazioni.stream().map(JsonPatchOperation::getPath).distinct().toList());
        auditService.registra(AZIONE_AUDIT_DEBITORE_MODIFICA, caricato.posizione().getId(), audit, operatore, request);
        return risposta;
    }

    /** Rimozione logica di un debitore attivo: tutte le sue pendenze devono essere visibili. */
    @Transactional
    public void rimuoviDebitore(String idA2A, String idPosizioneDebitoria, String identificativoDebitore,
                                HttpServletRequest request) {
        aclAuthorizer.requireScrittura(AclServizio.PENDENZE);
        OperatoreCorrente operatore = currentOperatorService.get();
        log.debug("deleteDebitore idA2A={} idPosizioneDebitoria={} identificativoDebitore={} operatore={}",
                idA2A, idPosizioneDebitoria, identificativoDebitore, operatore.principal());

        PosizioneGrafo.Caricato caricato = caricaBloccata(idA2A, idPosizioneDebitoria);
        PdDebitore pdDebitore = verificaDebitoreVisibile(caricato, idPosizioneDebitoria, identificativoDebitore,
                operatore);
        List<String> pendenze = caricato.opzioni().stream()
                .filter(o -> o.getPdDebitore().getId().equals(pdDebitore.getId()))
                .flatMap(o -> o.getPendenze().stream())
                .map(it.govpay.pendenze.entity.Pendenza::getIdPendenza)
                .toList();
        posizioneDebitoriaService.rimuoviDebitore(idA2A, idPosizioneDebitoria, identificativoDebitore);

        Map<String, Object> audit = audit(idA2A, idPosizioneDebitoria);
        audit.put(AUDIT_IDENTIFICATIVO_DEBITORE, identificativoDebitore);
        audit.put(AUDIT_PENDENZE, pendenze);
        auditService.registra(AZIONE_AUDIT_DEBITORE_ELIMINA, caricato.posizione().getId(), audit, operatore, request);
    }

    /** Debitore attivo con tutte le pendenze visibili; altrimenti 404, come se non esistesse. */
    private PdDebitore verificaDebitoreVisibile(PosizioneGrafo.Caricato caricato, String idPosizioneDebitoria,
                                                String identificativoDebitore, OperatoreCorrente operatore) {
        Map<Long, Boolean> visibili = grafo.visibilita(caricato, operatore);
        return caricato.pdDebitori().stream()
                .filter(d -> !d.isRimosso() && d.getDebitore().getIdentificativo().equals(identificativoDebitore))
                .filter(d -> caricato.opzioni().stream()
                        .filter(o -> o.getPdDebitore().getId().equals(d.getId()))
                        .flatMap(o -> o.getPendenze().stream())
                        .allMatch(p -> visibili.get(p.getId())))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Debitore non trovato: idPosizioneDebitoria="
                        + idPosizioneDebitoria + ", identificativoDebitore=" + identificativoDebitore));
    }

    private static DebitorePosizione debitoreAttivo(PosizioneDebitoria dettaglio, String identificativo) {
        return dettaglio.getDebitori().stream()
                .filter(d -> !Boolean.TRUE.equals(d.getRimosso())
                        && identificativo.equals(d.getSoggetto().getIdentificativo()))
                .findFirst()
                .orElseThrow();
    }

    /** Blocca la posizione e poi la legge: il blocco va preso prima di caricarne le entita'. */
    private PosizioneGrafo.Caricato caricaBloccata(String idA2A, String idPosizioneDebitoria) {
        if (!posizioneDebitoriaService.bloccaPosizione(idA2A, idPosizioneDebitoria)) {
            throw grafo.nonTrovata(idA2A, idPosizioneDebitoria);
        }
        return grafo.carica(idA2A, idPosizioneDebitoria);
    }

    private PosizioneGrafo.Caricato caricaVisibile(String idA2A, String idPosizioneDebitoria,
                                                   OperatoreCorrente operatore) {
        PosizioneGrafo.Caricato caricato = caricaBloccata(idA2A, idPosizioneDebitoria);
        if (!grafo.visibilita(caricato, operatore).containsValue(true)) {
            throw grafo.nonTrovata(idA2A, idPosizioneDebitoria);
        }
        return caricato;
    }

    private PosizioneDebitoria ricarica(String idA2A, String idPosizioneDebitoria, OperatoreCorrente operatore) {
        return posizioneService.dettaglio(idA2A, idPosizioneDebitoria, grafo.carica(idA2A, idPosizioneDebitoria),
                operatore);
    }

    private static Stream<OpzionePagamentoPosizione> opzioni(PosizioneDebitoria dettaglio) {
        return dettaglio.getDebitori().stream().flatMap(d -> d.getOpzioniPagamento().stream());
    }

    private static NotFoundException opzioneNonTrovata(String idPosizioneDebitoria, UUID idOpzionePagamento) {
        return new NotFoundException("Opzione di pagamento non trovata: idPosizioneDebitoria=" + idPosizioneDebitoria
                + ", idOpzionePagamento=" + idOpzionePagamento);
    }

    private static Map<String, Object> audit(String idA2A, String idPosizioneDebitoria) {
        Map<String, Object> audit = new HashMap<>();
        audit.put("idA2A", idA2A);
        audit.put("idPosizioneDebitoria", idPosizioneDebitoria);
        return audit;
    }
}
