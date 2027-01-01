package it.govpay.console.pendenza;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.govpay.console.audit.AuditService;
import it.govpay.console.model.DebitorePosizione;
import it.govpay.console.model.ListPosizioniDebitorie200Response;
import it.govpay.console.model.OpzionePagamentoPosizione;
import it.govpay.console.model.Pagination;
import it.govpay.console.model.PendenzaSummary;
import it.govpay.console.model.PosizioneDebitoria;
import it.govpay.console.model.PosizioneDebitoriaSummary;
import it.govpay.console.pagination.CursorCodec;
import it.govpay.console.repository.UnitaOperativaRepository;
import it.govpay.console.security.CurrentOperatorService;
import it.govpay.console.security.OperatoreCorrente;
import it.govpay.console.web.BadRequestException;
import it.govpay.pendenze.entity.OpzionePagamento;
import it.govpay.pendenze.entity.PdDebitore;
import it.govpay.pendenze.entity.Pendenza;
import it.govpay.pendenze.identificativo.IdentificatorePosizioneDebitoria;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Servizio degli endpoint {@code GET /posizioni-debitorie} e
 * {@code GET /posizioni-debitorie/{idA2A}/{idPosizioneDebitoria}}.
 *
 * <p>La posizione si vede se l'operatore vede il suo dominio e la sua unita' operativa e
 * almeno una delle sue pendenze: le pendenze di tipi non visibili sono omesse, i debitori
 * restano tutti. Ogni 200 scrive un audit, perche' espone l'anagrafica di tutti i debitori.
 */
@Service
public class PosizioneService {

    public static final String AZIONE_AUDIT_VISUALIZZA = "POSIZIONE_VISUALIZZA_DEBITORI";

    public static final String AZIONE_AUDIT_RICERCA = "POSIZIONI_RICERCA_PER_DEBITORE";

    private static final Logger log = LoggerFactory.getLogger(PosizioneService.class);

    private final PosizioneGrafo grafo;
    private final PendenzaMapper pendenzaMapper;
    private final PosizioneMapper mapper;
    private final CurrentOperatorService currentOperatorService;
    private final AuditService auditService;
    private final PendenzaAnagrafiche anagrafiche;
    private final UnitaOperativaRepository unitaOperativaRepository;

    @PersistenceContext
    private EntityManager entityManager;

    public PosizioneService(PosizioneGrafo grafo,
                            PendenzaMapper pendenzaMapper,
                            PosizioneMapper mapper,
                            CurrentOperatorService currentOperatorService,
                            AuditService auditService,
                            PendenzaAnagrafiche anagrafiche,
                            UnitaOperativaRepository unitaOperativaRepository) {
        this.grafo = grafo;
        this.pendenzaMapper = pendenzaMapper;
        this.mapper = mapper;
        this.currentOperatorService = currentOperatorService;
        this.auditService = auditService;
        this.anagrafiche = anagrafiche;
        this.unitaOperativaRepository = unitaOperativaRepository;
    }

    @Transactional(readOnly = true)
    public ListPosizioniDebitorie200Response list(PosizioneListQuery query, HttpServletRequest request) {
        OperatoreCorrente operatore = currentOperatorService.get();
        log.debug("listPosizioniDebitorie filtri[idA2A={}, identificativoDebitore={}, numeroAvviso={}], "
                        + "page={}, limit={}, sort={}, total={}, cursor={}, operatore={}",
                query.idA2A(), query.identificativoDebitore(), query.numeroAvviso(),
                query.page(), query.limit(), query.sort(), query.total(),
                query.cursor() != null, operatore.principal());

        Set<Long> dominiConUoEc = !operatore.tuttiIDomini() && !operatore.idUoVisibili().isEmpty()
                ? unitaOperativaRepository.findDominioIdsConUoEcTra(operatore.idUoVisibili())
                : Set.of();
        Specification<it.govpay.pendenze.entity.PosizioneDebitoria> spec = Specification.allOf(
                Stream.of(
                        PosizioneSpecifications.idA2AExact(query.idA2A()),
                        PosizioneSpecifications.identificativoDebitoreExact(query.identificativoDebitore()),
                        PosizioneSpecifications.numeroAvvisoExact(query.numeroAvviso()),
                        PosizioneSpecifications.visibiliPerOperatore(operatore, dominiConUoEc))
                .filter(Objects::nonNull)
                .toList());

        ListPosizioniDebitorie200Response response = new ListPosizioniDebitorie200Response();
        List<it.govpay.pendenze.entity.PosizioneDebitoria> rows = query.cursor() != null
                ? listCursorMode(spec, query, response)
                : listOffsetMode(spec, query, response);

        // Anagrafiche e debitori attivi della pagina in blocco, non una query per riga.
        PendenzaAnagrafiche.Pagina pagina = anagrafiche.risolviPosizioni(rows);
        Map<Long, List<PdDebitore>> debitori = debitoriAttivi(rows);
        List<PosizioneDebitoriaSummary> summaries = rows.stream()
                .map(p -> {
                    String idA2A = pagina.applicazioni().get(p.getIdApplicazione());
                    String iupd = IdentificatorePosizioneDebitoria.comporre(
                            idA2A, pagina.domini().get(p.getIdDominio()).getCodDominio(), p.getCodDocumento());
                    return mapper.toSummary(idA2A, iupd, p, pagina, debitori.getOrDefault(p.getId(), List.of()));
                })
                .toList();
        response.setResults(summaries);
        log.debug("listPosizioniDebitorie risultati={} nextCursor={} pagination={}",
                summaries.size(), response.getNextCursor() != null, response.getPagination() != null);

        if (query.identificativoDebitore() != null && !query.identificativoDebitore().isBlank()) {
            Map<String, Object> dettaglio = new HashMap<>();
            dettaglio.put("identificativoDebitore", query.identificativoDebitore());
            Map<String, Object> altriFiltri = new HashMap<>();
            if (query.idA2A() != null) altriFiltri.put("idA2A", query.idA2A());
            if (query.numeroAvviso() != null) altriFiltri.put("numeroAvviso", query.numeroAvviso());
            dettaglio.put("altriFiltri", altriFiltri);
            dettaglio.put("totaleRisultati", summaries.size());
            auditService.registra(AZIONE_AUDIT_RICERCA, 0L, dettaglio, operatore, request);
        }
        return response;
    }

    @Transactional(readOnly = true)
    public PosizioneDebitoria get(String idA2A, String idPosizioneDebitoria, HttpServletRequest request) {
        OperatoreCorrente operatore = currentOperatorService.get();
        log.debug("getPosizioneDebitoria idA2A={} idPosizioneDebitoria={} operatore={}",
                idA2A, idPosizioneDebitoria, operatore.principal());

        PosizioneGrafo.Caricato caricato = grafo.carica(idA2A, idPosizioneDebitoria);
        PosizioneDebitoria risposta = dettaglio(idA2A, idPosizioneDebitoria, caricato, operatore);

        Map<String, Object> dettaglio = new HashMap<>();
        dettaglio.put("idA2A", idA2A);
        dettaglio.put("idPosizioneDebitoria", idPosizioneDebitoria);
        dettaglio.put("identificativiDebitori", caricato.pdDebitori().stream()
                .map(d -> d.getDebitore().getIdentificativo()).toList());
        auditService.registra(AZIONE_AUDIT_VISUALIZZA, caricato.posizione().getId(), dettaglio, operatore, request);
        return risposta;
    }

    /**
     * Dettaglio della posizione letta, con le sole pendenze visibili all'operatore, senza audit.
     *
     * @throws it.govpay.console.web.NotFoundException se nessuna pendenza e' visibile
     */
    PosizioneDebitoria dettaglio(String idA2A, String idPosizioneDebitoria, PosizioneGrafo.Caricato caricato,
                                 OperatoreCorrente operatore) {
        it.govpay.pendenze.entity.PosizioneDebitoria posizione = caricato.posizione();
        PendenzaAnagrafiche.Pagina pagina = caricato.pagina();

        Map<Long, Boolean> visibili = grafo.visibilita(caricato, operatore);
        if (!visibili.containsValue(true)) {
            throw grafo.nonTrovata(idA2A, idPosizioneDebitoria);
        }

        Map<Long, List<OpzionePagamentoPosizione>> opzioniPerDebitore = new LinkedHashMap<>();
        for (OpzionePagamento o : caricato.opzioni()) {
            List<PendenzaSummary> pendenze = o.getPendenze().stream()
                    .filter(p -> visibili.get(p.getId()))
                    .sorted(Comparator.comparingInt(Pendenza::getNumeroRata))
                    .map(p -> pendenzaMapper.toSummary(p, idA2A, pagina.contesto(p)))
                    .toList();
            if (!pendenze.isEmpty()) {
                opzioniPerDebitore.computeIfAbsent(o.getPdDebitore().getId(), k -> new ArrayList<>())
                        .add(mapper.toOpzione(o, pendenze));
            }
        }
        List<DebitorePosizione> debitori = caricato.pdDebitori().stream()
                .map(d -> mapper.toDebitore(d, opzioniPerDebitore.getOrDefault(d.getId(), List.of())))
                .toList();

        return mapper.toPosizione(idA2A, idPosizioneDebitoria, posizione, pagina, debitori);
    }

    private List<it.govpay.pendenze.entity.PosizioneDebitoria> listOffsetMode(
            Specification<it.govpay.pendenze.entity.PosizioneDebitoria> spec,
            PosizioneListQuery query, ListPosizioniDebitorie200Response response) {
        Sort sort;
        try {
            sort = PosizioneSortParser.parse(query.sort());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage());
        }
        int page = query.page();
        int limit = query.limit();
        Pagination pagination = new Pagination(page, limit, false);
        List<it.govpay.pendenze.entity.PosizioneDebitoria> rows;
        if (Boolean.TRUE.equals(query.total())) {
            long total = count(spec);
            rows = find(spec, sort, null, (page - 1) * limit, limit);
            pagination.setHasNextPage((long) page * limit < total);
            pagination.setTotalResults(total);
            pagination.setTotalPages((int) ((total + limit - 1) / limit));
        } else {
            List<it.govpay.pendenze.entity.PosizioneDebitoria> sliced = find(spec, sort, null, (page - 1) * limit, limit + 1);
            boolean hasNext = sliced.size() > limit;
            rows = hasNext ? sliced.subList(0, limit) : sliced;
            pagination.setHasNextPage(hasNext);
        }
        response.setPagination(pagination);
        return rows;
    }

    /** Modalita' cursor (keyset): ordine fisso {@code (dataCreazione DESC, id DESC)}, {@code limit+1} righe. */
    private List<it.govpay.pendenze.entity.PosizioneDebitoria> listCursorMode(
            Specification<it.govpay.pendenze.entity.PosizioneDebitoria> spec,
            PosizioneListQuery query, ListPosizioniDebitorie200Response response) {
        CursorCodec.Cursor cursor = query.cursor().isBlank() ? null : CursorCodec.decode(query.cursor());
        int limit = query.limit();
        List<it.govpay.pendenze.entity.PosizioneDebitoria> sliced = find(spec,
                Sort.by(Sort.Order.desc("dataCreazione"), Sort.Order.desc("id")), cursor, 0, limit + 1);
        boolean hasNext = sliced.size() > limit;
        List<it.govpay.pendenze.entity.PosizioneDebitoria> rows = hasNext ? sliced.subList(0, limit) : sliced;
        if (hasNext && !rows.isEmpty()) {
            it.govpay.pendenze.entity.PosizioneDebitoria last = rows.get(rows.size() - 1);
            response.setNextCursor(CursorCodec.encode(last.getDataCreazione(), last.getId()));
        }
        return rows;
    }

    private long count(Specification<it.govpay.pendenze.entity.PosizioneDebitoria> spec) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Long> q = cb.createQuery(Long.class);
        Root<it.govpay.pendenze.entity.PosizioneDebitoria> root = q.from(it.govpay.pendenze.entity.PosizioneDebitoria.class);
        q.select(cb.count(root)).where(spec.toPredicate(root, q, cb));
        return entityManager.createQuery(q).getSingleResult();
    }

    /** Righe ordinate per {@code sort}; se {@code sort} non ha l'id, l'id ASC per ultimo rende stabile la paginazione. */
    private List<it.govpay.pendenze.entity.PosizioneDebitoria> find(
            Specification<it.govpay.pendenze.entity.PosizioneDebitoria> spec, Sort sort,
            CursorCodec.Cursor cursor, int offset, int maxResults) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<it.govpay.pendenze.entity.PosizioneDebitoria> q =
                cb.createQuery(it.govpay.pendenze.entity.PosizioneDebitoria.class);
        Root<it.govpay.pendenze.entity.PosizioneDebitoria> root = q.from(it.govpay.pendenze.entity.PosizioneDebitoria.class);
        Path<OffsetDateTime> dataPath = root.get("dataCreazione");
        Path<Long> idPath = root.get("id");
        Predicate where = spec.toPredicate(root, q, cb);
        if (cursor != null) {
            where = cb.and(where, cb.or(
                    cb.lessThan(dataPath, cursor.timestamp()),
                    cb.and(cb.equal(dataPath, cursor.timestamp()), cb.lessThan(idPath, cursor.id()))));
        }
        q.where(where);
        List<Order> orders = new ArrayList<>();
        for (Sort.Order o : sort) {
            Path<Object> path = root.get(o.getProperty());
            orders.add(o.isAscending() ? cb.asc(path) : cb.desc(path));
        }
        if (sort.getOrderFor("id") == null) {
            orders.add(cb.asc(idPath));
        }
        q.orderBy(orders);
        return entityManager.createQuery(q).setFirstResult(offset).setMaxResults(maxResults).getResultList();
    }

    private Map<Long, List<PdDebitore>> debitoriAttivi(List<it.govpay.pendenze.entity.PosizioneDebitoria> posizioni) {
        if (posizioni.isEmpty()) {
            return Map.of();
        }
        return entityManager.createQuery(
                        "select d from PdDebitore d join fetch d.debitore "
                                + "where d.posizioneDebitoria.id in :ids and d.dataRimozione is null "
                                + "order by d.posizione", PdDebitore.class)
                .setParameter("ids", posizioni.stream().map(it.govpay.pendenze.entity.PosizioneDebitoria::getId).toList())
                .getResultList().stream()
                .collect(Collectors.groupingBy(d -> d.getPosizioneDebitoria().getId()));
    }
}
