package it.govpay.console.pendenza;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import it.govpay.console.entity.Applicazione;
import it.govpay.console.entity.Dominio;
import it.govpay.console.entity.IbanAccredito;
import it.govpay.console.entity.TipoVersamentoDominio;
import it.govpay.console.entity.Tributo;
import it.govpay.console.entity.UnitaOperativa;
import it.govpay.console.model.Dettaglio;
import it.govpay.console.model.JsonPatchOperation;
import it.govpay.console.model.DettaglioContabileCivilistico;
import it.govpay.console.model.DettaglioContabileCorrispettivoDL118;
import it.govpay.console.model.DettaglioContabileImportoNotifica;
import it.govpay.console.model.DettaglioContabileIncassoTipico;
import it.govpay.console.model.NuovaOpzionePagamento;
import it.govpay.console.model.NuovaOpzionePagamentoDebitore;
import it.govpay.console.model.NuovaOpzionePagamentoPianoRateale;
import it.govpay.console.model.NuovaOpzionePagamentoSoluzioneUnica;
import it.govpay.console.model.NuovaOpzionePagamentoSoluzioneUnicaEntro;
import it.govpay.console.model.NuovaOpzionePagamentoSoluzioneUnicaOltre;
import it.govpay.console.model.NuovaOpzionePagamentoSoluzioneUnicaRidotto;
import it.govpay.console.model.NuovaOpzionePagamentoSoluzioneUnicaScontato;
import it.govpay.console.model.NuovaPendenza;
import it.govpay.console.model.NuovaPosizioneDebitoria;
import it.govpay.console.model.NuovaVocePendenzaBollo;
import it.govpay.console.model.NuovaVocePendenzaEntrata;
import it.govpay.console.model.NuovaVocePendenzaPosizione;
import it.govpay.console.model.NuovaVocePendenzaRiferimentoEntrata;
import it.govpay.console.model.NuovoDebitorePosizione;
import it.govpay.console.model.NuovoSoggetto;
import it.govpay.console.repository.ConsoleApplicazioneRepository;
import it.govpay.console.repository.ConsoleDominioRepository;
import it.govpay.console.repository.IbanAccreditoRepository;
import it.govpay.console.repository.TipoTributoRepository;
import it.govpay.console.repository.TipoVersamentoDominioRepository;
import it.govpay.console.repository.TributoRepository;
import it.govpay.console.repository.UnitaOperativaRepository;
import it.govpay.console.security.OperatoreCorrente;
import it.govpay.console.security.PendenzaVisibilita;
import it.govpay.console.web.BadRequestException;
import it.govpay.console.web.NotFoundException;
import it.govpay.pendenze.comando.AggiornamentoPosizioneDebitoria;
import it.govpay.pendenze.comando.DatiAggiornamentoDebitore;
import it.govpay.pendenze.comando.DatiOpzionePagamento;
import it.govpay.pendenze.comando.DatiOpzionePagamentoDebitore;
import it.govpay.pendenze.comando.DatiPdDebitore;
import it.govpay.pendenze.comando.DatiPendenza;
import it.govpay.pendenze.comando.DatiPosizioneDebitoria;
import it.govpay.pendenze.comando.ModificaCampo;
import it.govpay.pendenze.entity.Debitore;
import it.govpay.pendenze.entity.OpzionePagamento;
import it.govpay.pendenze.entity.PdDebitore;
import it.govpay.pendenze.entity.Pendenza;
import it.govpay.pendenze.entity.PosizioneDebitoria;
import it.govpay.pendenze.entity.VocePendenza;
import it.govpay.pendenze.model.DettaglioContabile;
import it.govpay.pendenze.model.StatoOpzionePagamento;
import it.govpay.pendenze.model.StatoVocePendenza;
import it.govpay.pendenze.model.TipoSoggetto;
import it.govpay.pendenze.model.TipologiaOpzionePagamento;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

/**
 * Converte i corpi delle richieste di scrittura delle posizioni debitorie (schemi ripresi da
 * pendenze-api v3) nei comandi di govpay-common-pendenze. Adattato da
 * {@code PosizioneDebitoriaMapper} di govpay-pendenze-api: stesse risoluzioni delle anagrafiche
 * (i codici diventano chiavi, con i controlli su {@code abilitato}), ma l'autorizzazione e'
 * quella dell'operatore: dominio, unita' operativa e tipo di ogni pendenza devono essergli
 * visibili, altrimenti 403.
 *
 * <p>Anagrafica non trovata: 404, come da contratto; anagrafica disabilitata: 400.</p>
 */
@Component
class PosizioneComandiMapper {

    static final String COD_UNITA_OPERATIVA_EC = "EC";

    private final ConsoleApplicazioneRepository applicazioneRepository;
    private final ConsoleDominioRepository dominioRepository;
    private final UnitaOperativaRepository unitaOperativaRepository;
    private final TipoVersamentoDominioRepository tipoVersamentoDominioRepository;
    private final TipoTributoRepository tipoTributoRepository;
    private final TributoRepository tributoRepository;
    private final IbanAccreditoRepository ibanAccreditoRepository;
    private final Clock clock;
    private final Validator validator;

    PosizioneComandiMapper(ConsoleApplicazioneRepository applicazioneRepository,
                           ConsoleDominioRepository dominioRepository,
                           UnitaOperativaRepository unitaOperativaRepository,
                           TipoVersamentoDominioRepository tipoVersamentoDominioRepository,
                           TipoTributoRepository tipoTributoRepository,
                           TributoRepository tributoRepository,
                           IbanAccreditoRepository ibanAccreditoRepository,
                           Clock clock,
                           Validator validator) {
        this.applicazioneRepository = applicazioneRepository;
        this.dominioRepository = dominioRepository;
        this.unitaOperativaRepository = unitaOperativaRepository;
        this.tipoVersamentoDominioRepository = tipoVersamentoDominioRepository;
        this.tipoTributoRepository = tipoTributoRepository;
        this.tributoRepository = tributoRepository;
        this.ibanAccreditoRepository = ibanAccreditoRepository;
        this.clock = clock;
        this.validator = validator;
    }

    /** Contesto di una conversione: applicazione, dominio e unita' operativa della posizione, operatore. */
    private record Contesto(Applicazione applicazione, Dominio dominio, Long idUnitaOperativa,
                            OperatoreCorrente operatore, Supplier<Set<Long>> dominiConUoEc) {
    }

    DatiPosizioneDebitoria toComando(String idA2A, NuovaPosizioneDebitoria dto, OperatoreCorrente operatore) {
        Applicazione applicazione = applicazioneRepository.findByCodApplicazione(idA2A)
                .orElseThrow(() -> new NotFoundException("Applicazione non trovata: " + idA2A));
        Dominio dominio = risolviDominioAbilitato(dto.getIdDominio());
        Long idUnitaOperativa = risolviUnitaOperativa(dominio, dto.getIdUnitaOperativa());
        Contesto contesto = new Contesto(applicazione, dominio, idUnitaOperativa, operatore, memoizzato(
                () -> unitaOperativaRepository.findDominioIdsConUoEcTra(operatore.idUoVisibili())));

        PosizioneDebitoria posizione = new PosizioneDebitoria();
        posizione.setIdApplicazione(applicazione.getId());
        posizione.setCodDocumento(dto.getCodDocumento());
        posizione.setIdDominio(dominio.getId());
        posizione.setIdUnitaOperativa(idUnitaOperativa);
        posizione.setDescrizione(dto.getDescrizione());
        posizione.setDataPubblicazione(dto.getDataPubblicazione());
        for (NuovoDebitorePosizione debitore : dto.getDebitori()) {
            posizione.addPdDebitore(toPdDebitore(debitore, contesto));
        }
        return DatiPosizioneDebitoria.da(posizione);
    }

    /** Nuove opzioni di una posizione esistente, una per debitore: la copertura dei debitori la verifica la libreria. */
    List<DatiOpzionePagamentoDebitore> toOpzioniPerDebitore(String idA2A, PosizioneDebitoria posizione,
                                                            List<NuovaOpzionePagamentoDebitore> dto,
                                                            OperatoreCorrente operatore) {
        Contesto contesto = contesto(idA2A, posizione, operatore);
        return dto.stream()
                .map(d -> new DatiOpzionePagamentoDebitore(d.getIdentificativoDebitore(),
                        DatiOpzionePagamento.da(toOpzionePagamento(d.getOpzionePagamento(), contesto))))
                .toList();
    }

    /** Nuova pendenza di un'opzione esistente, nel dominio e nell'unita' operativa della posizione. */
    DatiPendenza toPendenza(String idA2A, PosizioneDebitoria posizione, NuovaPendenza dto, OperatoreCorrente operatore) {
        return DatiPendenza.da(toPendenza(dto, contesto(idA2A, posizione, operatore)));
    }

    /** Nuovo debitore di una posizione esistente, con le sue opzioni. */
    DatiPdDebitore toDatiPdDebitore(String idA2A, PosizioneDebitoria posizione, NuovoDebitorePosizione dto,
                                    OperatoreCorrente operatore) {
        return DatiPdDebitore.da(toPdDebitore(dto, contesto(idA2A, posizione, operatore)));
    }

    private Contesto contesto(String idA2A, PosizioneDebitoria posizione, OperatoreCorrente operatore) {
        Applicazione applicazione = applicazioneRepository.findByCodApplicazione(idA2A).orElseThrow();
        Dominio dominio = dominioRepository.findById(posizione.getIdDominio()).orElseThrow();
        if (Boolean.FALSE.equals(dominio.getAbilitato())) {
            throw new BadRequestException("Il dominio '" + dominio.getCodDominio() + "' non e' abilitato.");
        }
        return new Contesto(applicazione, dominio, posizione.getIdUnitaOperativa(), operatore, memoizzato(
                () -> unitaOperativaRepository.findDominioIdsConUoEcTra(operatore.idUoVisibili())));
    }

    // ── JSON Patch ──────────────────────────────────────────────────────────────

    /** PATCH della posizione: solo {@code /descrizione} (obbligatoria) e {@code /dataPubblicazione}. */
    AggiornamentoPosizioneDebitoria toAggiornamentoPosizione(List<JsonPatchOperation> operazioni) {
        ModificaCampo<String> descrizione = ModificaCampo.invariato();
        ModificaCampo<LocalDate> dataPubblicazione = ModificaCampo.invariato();
        for (JsonPatchOperation operazione : operazioni) {
            verificaOperazione(operazione);
            switch (operazione.getPath()) {
                case "/descrizione" -> {
                    if (operazione.getOp() == JsonPatchOperation.OpEnum.REMOVE) {
                        throw new BadRequestException("'descrizione' e' obbligatoria: non si puo' rimuovere.");
                    }
                    descrizione = ModificaCampo.imposta(valoreTesto(operazione, "descrizione"));
                }
                case "/dataPubblicazione" -> dataPubblicazione = ModificaCampo.imposta(
                        operazione.getOp() == JsonPatchOperation.OpEnum.REMOVE ? null : valoreData(operazione));
                default -> throw pathNonSupportato(operazione, "/descrizione e /dataPubblicazione");
            }
        }
        return new AggiornamentoPosizioneDebitoria(descrizione, dataPubblicazione);
    }

    /**
     * Modifica di un'opzione: una transizione di stato ({@code stato} valorizzato) oppure la notifica
     * SEND, mai insieme.
     */
    record ModificaOpzione(StatoOpzionePagamento stato, ModificaCampo<Boolean> sendAbilitato,
                           ModificaCampo<String> sendNav) {
    }

    /**
     * PATCH di un'opzione: {@code /stato} ({@code ANNULLATA} o {@code DISPONIBILE}, una sola operazione)
     * oppure {@code /sendAbilitato} e {@code /sendNav}. Solo la sintassi: le regole sono della libreria.
     */
    ModificaOpzione toModificaOpzione(List<JsonPatchOperation> operazioni) {
        operazioni.forEach(PosizioneComandiMapper::verificaOperazione);
        boolean conStato = operazioni.stream().anyMatch(o -> "/stato".equals(o.getPath()));
        boolean conSend = operazioni.stream()
                .anyMatch(o -> "/sendAbilitato".equals(o.getPath()) || "/sendNav".equals(o.getPath()));
        if (conStato && conSend) {
            throw new BadRequestException("Lo stato e la notifica SEND non si modificano nella stessa richiesta.");
        }
        return conStato ? toModificaStato(operazioni) : toModificaSend(operazioni);
    }

    private static ModificaOpzione toModificaStato(List<JsonPatchOperation> operazioni) {
        if (operazioni.size() != 1) {
            throw new BadRequestException("La modifica dello stato ammette una sola operazione.");
        }
        String stato = valoreObbligatorio(operazioni.get(0), "stato");
        if (!"ANNULLATA".equals(stato) && !"DISPONIBILE".equals(stato)) {
            throw new BadRequestException("'stato' ammette solo 'ANNULLATA' o 'DISPONIBILE': "
                    + "l'attivazione avviene con un pagamento.");
        }
        return new ModificaOpzione(StatoOpzionePagamento.valueOf(stato), ModificaCampo.invariato(),
                ModificaCampo.invariato());
    }

    private static ModificaOpzione toModificaSend(List<JsonPatchOperation> operazioni) {
        ModificaCampo<Boolean> sendAbilitato = ModificaCampo.invariato();
        ModificaCampo<String> sendNav = ModificaCampo.invariato();
        for (JsonPatchOperation operazione : operazioni) {
            switch (operazione.getPath()) {
                case "/sendAbilitato" -> sendAbilitato = ModificaCampo.imposta(valoreSendAbilitato(operazione));
                case "/sendNav" -> sendNav = ModificaCampo.imposta(
                        operazione.getOp() == JsonPatchOperation.OpEnum.REMOVE ? null : valoreTesto(operazione, "sendNav"));
                default -> throw pathNonSupportato(operazione, "/stato, /sendAbilitato e /sendNav");
            }
        }
        return new ModificaOpzione(null, sendAbilitato, sendNav);
    }

    private static Boolean valoreSendAbilitato(JsonPatchOperation operazione) {
        if (operazione.getOp() == JsonPatchOperation.OpEnum.REMOVE) {
            throw new BadRequestException("'sendAbilitato' non si puo' rimuovere: usare 'replace' con false.");
        }
        if (!(valore(operazione, "sendAbilitato") instanceof Boolean abilitato)) {
            throw new BadRequestException("'sendAbilitato' richiede un valore booleano.");
        }
        return abilitato;
    }

    /**
     * PATCH di un debitore: i campi di {@code /soggetto}. {@code tipo} e {@code identificativo} non si
     * rimuovono, gli altri si azzerano con {@code remove}. Valgono i vincoli di {@code NuovoSoggetto}.
     */
    DatiAggiornamentoDebitore toAggiornamentoDebitore(List<JsonPatchOperation> operazioni) {
        Map<String, ModificaCampo<String>> campi = new HashMap<>();
        ModificaCampo<TipoSoggetto> tipo = ModificaCampo.invariato();
        for (JsonPatchOperation operazione : operazioni) {
            verificaOperazione(operazione);
            String campo = operazione.getPath().startsWith("/soggetto/")
                    ? operazione.getPath().substring("/soggetto/".length()) : "";
            switch (campo) {
                case "tipo" -> tipo = ModificaCampo.imposta(tipoSoggetto(valoreObbligatorio(operazione, campo)));
                case "identificativo" -> campi.put(campo,
                        ModificaCampo.imposta(validaSoggetto(campo, valoreObbligatorio(operazione, campo))));
                case "anagrafica", "indirizzo", "civico", "cap", "localita", "provincia", "nazione", "email",
                     "cellulare" -> campi.put(campo, ModificaCampo.imposta(
                        operazione.getOp() == JsonPatchOperation.OpEnum.REMOVE
                                ? null : validaSoggetto(campo, valoreTesto(operazione, campo))));
                default -> throw pathNonSupportato(operazione, "i campi di /soggetto");
            }
        }
        return new DatiAggiornamentoDebitore(tipo,
                campi.getOrDefault("identificativo", ModificaCampo.invariato()),
                campi.getOrDefault("anagrafica", ModificaCampo.invariato()),
                campi.getOrDefault("indirizzo", ModificaCampo.invariato()),
                campi.getOrDefault("civico", ModificaCampo.invariato()),
                campi.getOrDefault("cap", ModificaCampo.invariato()),
                campi.getOrDefault("localita", ModificaCampo.invariato()),
                campi.getOrDefault("provincia", ModificaCampo.invariato()),
                campi.getOrDefault("nazione", ModificaCampo.invariato()),
                campi.getOrDefault("email", ModificaCampo.invariato()),
                campi.getOrDefault("cellulare", ModificaCampo.invariato()));
    }

    private static TipoSoggetto tipoSoggetto(String valore) {
        if (!"F".equals(valore) && !"G".equals(valore)) {
            throw new BadRequestException("'tipo' ammette solo 'F' o 'G'.");
        }
        return TipoSoggetto.valueOf(valore);
    }

    private static String valoreObbligatorio(JsonPatchOperation operazione, String campo) {
        if (operazione.getOp() == JsonPatchOperation.OpEnum.REMOVE) {
            throw new BadRequestException("'" + campo + "' e' obbligatorio: non si puo' rimuovere.");
        }
        return valoreTesto(operazione, campo);
    }

    private String validaSoggetto(String campo, String valore) {
        Set<ConstraintViolation<NuovoSoggetto>> violazioni = validator.validateValue(NuovoSoggetto.class, campo, valore);
        if (!violazioni.isEmpty()) {
            throw new BadRequestException("'" + campo + "' non valido: " + violazioni.iterator().next().getMessage());
        }
        return valore;
    }

    private static void verificaOperazione(JsonPatchOperation operazione) {
        if (operazione == null) {
            throw new BadRequestException("Ogni operazione di patch deve essere un oggetto {op, path, value}.");
        }
        JsonPatchOperation.OpEnum op = operazione.getOp();
        if (op != JsonPatchOperation.OpEnum.ADD && op != JsonPatchOperation.OpEnum.REPLACE
                && op != JsonPatchOperation.OpEnum.REMOVE) {
            throw new BadRequestException("Operazione '" + op.getValue() + "' non supportata: solo add, replace e remove.");
        }
    }

    private static BadRequestException pathNonSupportato(JsonPatchOperation operazione, String ammessi) {
        return new BadRequestException("Path '" + operazione.getPath() + "' non supportato: solo " + ammessi + ".");
    }

    private static Object valore(JsonPatchOperation operazione, String campo) {
        if (operazione.getValue() == null || !operazione.getValue().isPresent()) {
            throw new BadRequestException("L'operazione '" + operazione.getOp().getValue() + "' su '" + campo
                    + "' richiede 'value'.");
        }
        return operazione.getValue().get();
    }

    private static String valoreTesto(JsonPatchOperation operazione, String campo) {
        if (!(valore(operazione, campo) instanceof String testo) || testo.isBlank()) {
            throw new BadRequestException("'" + campo + "' richiede un valore testuale non vuoto.");
        }
        return testo;
    }

    private static LocalDate valoreData(JsonPatchOperation operazione) {
        try {
            return LocalDate.parse(valoreTesto(operazione, "dataPubblicazione"));
        } catch (DateTimeParseException e) {
            throw new BadRequestException("'dataPubblicazione' non e' una data valida (formato AAAA-MM-GG).");
        }
    }

    // ── Anagrafiche ─────────────────────────────────────────────────────────────

    private Dominio risolviDominioAbilitato(String idDominio) {
        Dominio dominio = dominioRepository.findByCodDominio(idDominio)
                .orElseThrow(() -> new NotFoundException("Dominio non trovato: " + idDominio));
        if (Boolean.FALSE.equals(dominio.getAbilitato())) {
            throw new BadRequestException("Il dominio '" + idDominio + "' non e' abilitato.");
        }
        return dominio;
    }

    /** Senza {@code idUnitaOperativa} la posizione va sull'unita' operativa {@code EC} del dominio, come in pendenze-api. */
    private Long risolviUnitaOperativa(Dominio dominio, String idUnitaOperativa) {
        String codUo = idUnitaOperativa == null ? COD_UNITA_OPERATIVA_EC : idUnitaOperativa;
        UnitaOperativa uo = unitaOperativaRepository.findByDominio_IdAndCodUo(dominio.getId(), codUo)
                .orElseThrow(() -> new NotFoundException("Unita' operativa '" + codUo
                        + "' non trovata per il dominio '" + dominio.getCodDominio() + "'."));
        if (Boolean.FALSE.equals(uo.getAbilitato())) {
            throw new BadRequestException("L'unita' operativa '" + codUo + "' del dominio '"
                    + dominio.getCodDominio() + "' non e' abilitata.");
        }
        return uo.getId();
    }

    private TipoVersamentoDominio risolviTipoPendenza(String idTipoPendenza, Dominio dominio) {
        TipoVersamentoDominio tvd = tipoVersamentoDominioRepository
                .findByDominio_IdAndTipoVersamento_CodTipoVersamento(dominio.getId(), idTipoPendenza)
                .orElseThrow(() -> new NotFoundException("Tipo pendenza '" + idTipoPendenza
                        + "' non trovato per il dominio '" + dominio.getCodDominio() + "'."));
        if (Boolean.FALSE.equals(tvd.getTipoVersamento().getAbilitato()) || Boolean.FALSE.equals(tvd.getAbilitato())) {
            throw new BadRequestException("Il tipo pendenza '" + idTipoPendenza + "' non e' abilitato per il dominio '"
                    + dominio.getCodDominio() + "'.");
        }
        return tvd;
    }

    private Long risolviIdTributo(String codEntrata, Long idDominio) {
        if (tipoTributoRepository.findByCodTributo(codEntrata).isEmpty()) {
            throw new NotFoundException("Entrata non trovata: " + codEntrata);
        }
        Tributo tributo = tributoRepository.findByDominio_IdAndTipoTributo_CodTributo(idDominio, codEntrata)
                .orElseThrow(() -> new NotFoundException("Entrata '" + codEntrata
                        + "' non configurata per il dominio della voce."));
        if (Boolean.FALSE.equals(tributo.getAbilitato())) {
            throw new BadRequestException("L'entrata '" + codEntrata + "' non e' abilitata per il dominio della voce.");
        }
        return tributo.getId();
    }

    private Long risolviIdIban(String codIban, Long idDominio) {
        if (codIban == null) {
            return null;
        }
        IbanAccredito iban = ibanAccreditoRepository.findByDominio_IdAndCodIban(idDominio, codIban)
                .orElseThrow(() -> new NotFoundException("IBAN '" + codIban + "' non censito per il dominio della voce."));
        if (Boolean.FALSE.equals(iban.getAbilitato())) {
            throw new BadRequestException("L'IBAN '" + codIban + "' non e' abilitato per il dominio della voce.");
        }
        return iban.getId();
    }

    private static String codificaIuvEffettiva(TipoVersamentoDominio tvd) {
        return tvd.getCodificaIuv() != null ? tvd.getCodificaIuv() : tvd.getTipoVersamento().getCodificaIuv();
    }

    // ── Richiesta -> entita' ─────────────────────────────────────────────────

    private PdDebitore toPdDebitore(NuovoDebitorePosizione dto, Contesto contesto) {
        PdDebitore pdDebitore = new PdDebitore();
        pdDebitore.setDebitore(toDebitore(dto.getSoggetto()));
        for (NuovaOpzionePagamento opzione : dto.getOpzioniPagamento()) {
            pdDebitore.addOpzionePagamento(toOpzionePagamento(opzione, contesto));
        }
        return pdDebitore;
    }

    private static Debitore toDebitore(NuovoSoggetto dto) {
        Debitore soggetto = new Debitore();
        soggetto.setTipo(TipoSoggetto.valueOf(dto.getTipo().name()));
        soggetto.setIdentificativo(dto.getIdentificativo());
        soggetto.setAnagrafica(dto.getAnagrafica());
        soggetto.setIndirizzo(dto.getIndirizzo());
        soggetto.setCivico(dto.getCivico());
        soggetto.setCap(dto.getCap());
        soggetto.setLocalita(dto.getLocalita());
        soggetto.setProvincia(dto.getProvincia());
        soggetto.setNazione(dto.getNazione());
        soggetto.setEmail(dto.getEmail());
        soggetto.setCellulare(dto.getCellulare());
        return soggetto;
    }

    private OpzionePagamento toOpzionePagamento(NuovaOpzionePagamento dto, Contesto contesto) {
        OpzionePagamento opzione = new OpzionePagamento();
        opzione.setTipologia(TipologiaOpzionePagamento.valueOf(dto.getTipologia().name()));

        java.util.List<NuovaPendenza> pendenze;
        Boolean sendAbilitato;
        String sendNav;
        switch (dto) {
            case NuovaOpzionePagamentoPianoRateale o -> {
                opzione.setDataInizioValidita(o.getDataInizioValidita());
                opzione.setDataScadenza(o.getDataScadenza());
                pendenze = o.getPendenze();
                sendAbilitato = o.getSendAbilitato();
                sendNav = o.getSendNav();
            }
            case NuovaOpzionePagamentoSoluzioneUnica o -> {
                opzione.setDataInizioValidita(o.getDataInizioValidita());
                opzione.setDataScadenza(o.getDataScadenza());
                pendenze = o.getPendenze();
                sendAbilitato = o.getSendAbilitato();
                sendNav = o.getSendNav();
            }
            case NuovaOpzionePagamentoSoluzioneUnicaEntro o -> {
                opzione.setGiorni(o.getGiorni());
                opzione.setDataInizioValidita(o.getDataInizioValidita());
                opzione.setDataScadenza(o.getDataScadenza());
                pendenze = o.getPendenze();
                sendAbilitato = o.getSendAbilitato();
                sendNav = o.getSendNav();
            }
            case NuovaOpzionePagamentoSoluzioneUnicaOltre o -> {
                opzione.setGiorni(o.getGiorni());
                opzione.setDataInizioValidita(o.getDataInizioValidita());
                opzione.setDataScadenza(o.getDataScadenza());
                pendenze = o.getPendenze();
                sendAbilitato = o.getSendAbilitato();
                sendNav = o.getSendNav();
            }
            case NuovaOpzionePagamentoSoluzioneUnicaRidotto o -> {
                opzione.setDataInizioValidita(o.getDataInizioValidita());
                opzione.setDataScadenza(o.getDataScadenza());
                pendenze = o.getPendenze();
                sendAbilitato = o.getSendAbilitato();
                sendNav = o.getSendNav();
            }
            case NuovaOpzionePagamentoSoluzioneUnicaScontato o -> {
                opzione.setDataInizioValidita(o.getDataInizioValidita());
                opzione.setDataScadenza(o.getDataScadenza());
                pendenze = o.getPendenze();
                sendAbilitato = o.getSendAbilitato();
                sendNav = o.getSendNav();
            }
            default -> throw new IllegalArgumentException("tipo di NuovaOpzionePagamento non gestito: " + dto.getClass());
        }

        for (NuovaPendenza pendenza : pendenze) {
            opzione.addPendenza(toPendenza(pendenza, contesto));
        }
        if (!Boolean.TRUE.equals(sendAbilitato) && sendNav != null) {
            throw new BadRequestException("'sendNav' e' ammesso solo con 'sendAbilitato' attivo.");
        }
        opzione.impostaNotificaSend(Boolean.TRUE.equals(sendAbilitato), sendNav);
        return opzione;
    }

    private Pendenza toPendenza(NuovaPendenza dto, Contesto contesto) {
        TipoVersamentoDominio tvd = risolviTipoPendenza(dto.getIdTipoPendenza(), contesto.dominio());
        if (!PendenzaVisibilita.isVisibile(contesto.dominio().getId(), contesto.idUnitaOperativa(),
                tvd.getTipoVersamento().getId(), contesto.dominiConUoEc(), contesto.operatore())) {
            throw new AccessDeniedException("L'operatore '" + contesto.operatore().principal()
                    + "' non e' autorizzato sul dominio '" + contesto.dominio().getCodDominio()
                    + "' per il tipo pendenza '" + dto.getIdTipoPendenza() + "'.");
        }

        Pendenza pendenza = new Pendenza();
        pendenza.setIdApplicazione(contesto.applicazione().getId());
        pendenza.setIdPendenza(dto.getIdPendenza());
        pendenza.setIdTipoPendenza(tvd.getId());
        pendenza.setIdTipoVersamento(tvd.getTipoVersamento().getId());
        // Serve al generatore IUV per i segnaposto %(p)/%(t) del prefisso IUV del dominio.
        pendenza.setCodificaIuvTipoPendenza(codificaIuvEffettiva(tvd));
        pendenza.setImporto(dto.getImporto().doubleValue());
        pendenza.setNumeroAvviso(dto.getNumeroAvviso());
        pendenza.setDataValidita(aInizioGiorno(dto.getDataValidita()));
        pendenza.setDataScadenza(aInizioGiorno(dto.getDataScadenza()));
        pendenza.setCausaleVersamento(dto.getCausale());
        for (NuovaVocePendenzaPosizione voce : dto.getVoci()) {
            pendenza.addVocePendenza(toVocePendenza(voce, contesto.dominio().getId()));
        }
        return pendenza;
    }

    /** Le date della pendenza sono timestamp: mezzanotte nel fuso dell'applicazione. */
    private OffsetDateTime aInizioGiorno(LocalDate data) {
        return data == null ? null : data.atStartOfDay(clock.getZone()).toOffsetDateTime();
    }

    private VocePendenza toVocePendenza(NuovaVocePendenzaPosizione dto, Long idDominioPosizione) {
        if (dto == null) {
            throw new BadRequestException("Un elemento di 'voci' non puo' essere null.");
        }
        VocePendenza voce = new VocePendenza();
        voce.setStato(StatoVocePendenza.NON_ESEGUITO);

        switch (dto) {
            case NuovaVocePendenzaRiferimentoEntrata v -> {
                Long idDominio = popolaCampiComuni(voce, v.getIdVocePendenza(), v.getImporto(), v.getDescrizione(),
                        v.getIdDominio(), idDominioPosizione);
                voce.setIdTributo(risolviIdTributo(v.getCodEntrata(), idDominio));
                for (Dettaglio dettaglio : v.getDettaglioContabile()) {
                    voce.getDettaglioContabile().add(toDettaglioContabile(dettaglio));
                }
            }
            case NuovaVocePendenzaEntrata v -> {
                Long idDominio = popolaCampiComuni(voce, v.getIdVocePendenza(), v.getImporto(), v.getDescrizione(),
                        v.getIdDominio(), idDominioPosizione);
                voce.setIdIbanAccredito(risolviIdIban(v.getIbanAccredito(), idDominio));
                voce.setIdIbanAppoggio(risolviIdIban(v.getIbanAppoggio(), idDominio));
                voce.setTassonomia(v.getTassonomia());
                for (Dettaglio dettaglio : v.getDettaglioContabile()) {
                    voce.getDettaglioContabile().add(toDettaglioContabile(dettaglio));
                }
            }
            case NuovaVocePendenzaBollo v -> {
                popolaCampiComuni(voce, v.getIdVocePendenza(), v.getImporto(), v.getDescrizione(), v.getIdDominio(),
                        idDominioPosizione);
                voce.setTipoBollo(v.getTipoBollo().getValue());
                voce.setHashDocumento(v.getHashDocumento());
                voce.setProvinciaResidenza(v.getProvinciaResidenza());
                voce.setTassonomia(v.getTassonomia());
            }
            default -> throw new IllegalArgumentException("tipo di NuovaVocePendenzaPosizione non gestito: " + dto.getClass());
        }
        return voce;
    }

    /**
     * {@code voce.idDominio} resta {@code null} senza un dominio esplicito: lo valorizza
     * {@code PosizioneDebitoriaService#crea}. Il valore di ritorno e' il dominio in cui cercare
     * entrata e IBAN della voce (multi-beneficiario).
     */
    private Long popolaCampiComuni(VocePendenza voce, String idVocePendenza, BigDecimal importo, String descrizione,
                                   String idDominioVoce, Long idDominioPosizione) {
        voce.setIdVocePendenza(idVocePendenza);
        voce.setImporto(importo.doubleValue());
        voce.setDescrizione(descrizione);
        if (idDominioVoce == null) {
            return idDominioPosizione;
        }
        Long idDominio = risolviDominioAbilitato(idDominioVoce).getId();
        voce.setIdDominio(idDominio);
        return idDominio;
    }

    private static DettaglioContabile toDettaglioContabile(Dettaglio dto) {
        if (dto instanceof DettaglioContabileCorrispettivoDL118 d) {
            return new DettaglioContabile.CorrispettivoDl118(d.getAnnoCompetenza(), d.getCodiceUfficio(),
                    d.getCapitolo(), d.getAccertamento(), d.getArticolo(), d.getPianoFinanziario5Livello(),
                    bigDecimal(d.getImporto()));
        }
        if (dto instanceof DettaglioContabileIncassoTipico d) {
            String emissioneFattura = d.getEmissioneFattura() != null ? d.getEmissioneFattura().getValue() : null;
            return new DettaglioContabile.IncassoTipico(d.getAnnoCompetenza(), d.getCodiceUfficio(),
                    d.getTipoIncasso(), emissioneFattura, d.getNrDocumento(), bigDecimal(d.getImporto()));
        }
        if (dto instanceof DettaglioContabileCivilistico d) {
            return new DettaglioContabile.Civilistico(d.getAnnoCompetenza(), d.getCodiceUfficio(), d.getConto(),
                    d.getCommessa(), d.getNrDocumento(), bigDecimal(d.getImporto()));
        }
        if (dto instanceof DettaglioContabileImportoNotifica d) {
            return new DettaglioContabile.SpeseNotifica(bigDecimal(d.getImporto()));
        }
        throw new IllegalArgumentException("tipo di Dettaglio non gestito: " + dto.getClass());
    }

    private static BigDecimal bigDecimal(Double valore) {
        return valore == null ? null : BigDecimal.valueOf(valore);
    }

    private static Supplier<Set<Long>> memoizzato(Supplier<Set<Long>> origine) {
        Set<Long>[] valore = new Set[1];
        return () -> {
            if (valore[0] == null) {
                valore[0] = origine.get();
            }
            return valore[0];
        };
    }
}
