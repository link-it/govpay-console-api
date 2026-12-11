package it.govpay.console.avviso;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import tools.jackson.databind.ObjectMapper;

import it.govpay.common.utils.DateTimePatterns;

import it.govpay.console.dominio.DominioLogoCodec;
import it.govpay.console.entity.Dominio;
import it.govpay.console.entity.IbanAccredito;
import it.govpay.console.entity.SingoloVersamento;
import it.govpay.console.entity.Versamento;
import it.govpay.console.model.LinguaSecondaria;
import it.govpay.console.web.BadRequestException;
import it.govpay.stampe.client.model.Amount;
import it.govpay.stampe.client.model.Creditor;
import it.govpay.stampe.client.model.Debtor;
import it.govpay.stampe.client.model.Iban;
import it.govpay.stampe.client.model.Languages;
import it.govpay.stampe.client.model.NoticeMetadataSecondLanguage;
import it.govpay.stampe.client.model.PaymentNotice;

/**
 * Mapping Versamento → {@link PaymentNotice} per la generazione PDF via
 * microservizio {@code govpay-stampe}.
 *
 * <p>Genera il PDF dell'avviso della singola pendenza anche quando la pendenza appartiene
 * a un documento multi-rata. I campi {@code numero_rata}, {@code tipo_soglia},
 * {@code giorni_soglia} non sono colonne fisiche su {@code versamenti}
 * — vivono solo nei DTO di input e non emergono mai in lettura da DB.
 *
 * <p><b>Limitazioni</b>:
 * <ul>
 *   <li><b>Default lingua da {@code proprieta} JSON</b>: (per ora)
 *       applichiamo solo l'override esplicito utente.</li>
 *   <li><b>Altri campi di {@code proprieta}</b> (descrizioneImporto, lineaTestoRicevuta1/2):
 *       non letti — solo {@code informativaImportoAvviso}, {@code linguaSecondariaCausale},
 *       {@code linguaSecondariaInformativaImportoAvviso} e, per la data dell'avviso,
 *       {@code nascondiDataScadenzaAvviso} e {@code dataScandenzaAvviso}
 *       (vedi {@link #proprietaDi} e {@link #dataScadenzaAvviso}).</li>
 * </ul>
 *
 * <p><b>Non in scope</b>: endpoint
 * {@code GET /documenti/{...}/avviso} per il PDF aggregato dell'intero
 * documento multi-rata.
 */
@Component
public class AvvisoPdfPayloadMapper {

    private static final Logger log = LoggerFactory.getLogger(AvvisoPdfPayloadMapper.class);

    /** Fuso delle date sul database. */
    private static final ZoneId FUSO_DATE = ZoneId.of(DateTimePatterns.DEFAULT_TIME_ZONE);

    /** Limiti del contratto {@code govpay-stampe.yaml} sullo schema {@code Iban}. */
    private static final int MAX_OWNER_BUSINESS_NAME = 50;
    private static final int MAX_POSTAL_AUTH_MESSAGE = 70;

    /** Limite del contratto {@code govpay-stampe.yaml} su {@code Creditor.business_name}. */
    private static final int MAX_BUSINESS_NAME = 50;

    /** Limite del contratto {@code govpay-stampe.yaml} su {@code Debtor.full_name}. */
    private static final int MAX_FULL_NAME = 70;

    /**
     * Limite del contratto {@code govpay-stampe.yaml} su {@code Debtor.address_line_1}/
     * {@code address_line_2}.
     */
    private static final int MAX_ADDRESS_LINE = 70;

    private final ObjectMapper objectMapper;

    /**
     * L'avviso si puo' pagare anche dal sito dell'ente (issue #169): la stampa riporta
     * "oppure sul sito di &lt;ente&gt;, ...". In 3.10 non c'e' la colonna
     * {@code domini.pagamento_sito}, il valore e' unico per l'installazione come in portal-api.
     */
    private final boolean payOnWebsite;

    /**
     * Giorni dalla creazione della pendenza da usare come data dell'avviso quando la pendenza non
     * ha altre date (punto 5 di {@link #dataScadenzaAvviso}). Corrisponde alla proprieta' del core
     * {@code it.govpay.modello3.sanp24.giorniValiditaDaAssegnarePendenzaSenzaDataValidita}:
     * {@code null}, il default, se non configurata o non valida.
     */
    private final Integer giorniValiditaPendenza;

    public AvvisoPdfPayloadMapper(ObjectMapper objectMapper,
            @Value("${govpay.stampe.pay-on-website:false}") boolean payOnWebsite,
            @Value("${govpay.stampe.giorni-validita-pendenza:}") Integer giorniValiditaPendenza) {
        this.objectMapper = objectMapper;
        this.payOnWebsite = payOnWebsite;
        if (giorniValiditaPendenza != null && giorniValiditaPendenza < 1) {
            log.warn("govpay.stampe.giorni-validita-pendenza non valida [{}]: ignorata.", giorniValiditaPendenza);
            this.giorniValiditaPendenza = null;
        } else {
            this.giorniValiditaPendenza = giorniValiditaPendenza;
        }
    }

    public PaymentNotice toPaymentNotice(Versamento v, LinguaSecondaria linguaSecondaria) {
        IbanAccredito postale = ibanPostale(v);
        ProprietaPendenza proprieta = proprietaDi(v);

        PaymentNotice notice = new PaymentNotice();
        notice.setLanguage(Languages.IT);
        notice.setCreditor(mapCreditor(v.getDominio()));
        notice.setDebtor(mapDebtor(v));
        // 'title' e' l'oggetto del pagamento (oggetto_del_pagamento/XSD), non un'intestazione
        // fissa: stesso campo del legacy v1 (AvvisoPagamentoUtils.fromVersamento), che ci
        // scrive la causale vera.
        notice.setTitle(causaleDi(v));
        notice.setPostal(postale != null);
        notice.setFirstLogo(firstLogoOf(v.getDominio()));
        notice.setFull(mapFullAmount(v, postale, dataScadenzaAvviso(v, proprieta)));
        notice.setInformativaImporto(proprieta != null ? proprieta.getInformativaImportoAvviso() : null);
        Languages secondaria = toClientLanguage(linguaSecondaria);
        if (secondaria != null) {
            String causaleTradotta = proprieta != null ? proprieta.getLinguaSecondariaCausale() : null;
            if (causaleTradotta == null) {
                throw new BadRequestException(
                        "la pendenza non ha una causale tradotta configurata "
                                + "(proprieta.linguaSecondariaCausale): impossibile generare l'avviso bilingue.",
                        "linguaSecondaria");
            }
            notice.setSecondLanguage(buildSecondLanguage(secondaria, causaleTradotta,
                    proprieta.getLinguaSecondariaInformativaImportoAvviso()));
        }
        return notice;
    }

    private static String causaleDi(Versamento v) {
        return v.getCausaleVersamento();
    }

    /**
     * {@code null} se {@code proprieta} e' assente/vuoto o non interpretabile come JSON — un
     * blob malformato non deve far fallire la generazione dell'avviso per campi puramente
     * accessori ({@code informativaImportoAvviso}/{@code linguaSecondariaCausale}/
     * {@code linguaSecondariaInformativaImportoAvviso}): si logga e si procede come se non
     * fossero presenti.
     */
    private ProprietaPendenza proprietaDi(Versamento v) {
        String proprieta = v.getProprieta();
        if (!StringUtils.hasText(proprieta)) {
            return null;
        }
        try {
            return objectMapper.readValue(proprieta, ProprietaPendenza.class);
        } catch (RuntimeException e) {
            log.warn("Versamento [{}]: proprieta non interpretabile come JSON, ignorata.",
                    v.getCodVersamentoEnte(), e);
            return null;
        }
    }

    /**
     * Replica {@code AvvisoPagamentoV2Utils.java:441-446}: il bollettino postale
     * e' attivo se il primo singolo versamento ha un IBAN postale, di accredito
     * o (in subordine) di appoggio. Restituisce l'IBAN scelto e non un semplice
     * flag, perche' {@code govpay-stampe} lo esige: con {@code postal=true} e
     * {@code full.iban} assente rifiuta l'avviso con 422 ("Iban obbligatorio in
     * caso di avviso postale", {@code SemanticValidator}).
     */
    private static IbanAccredito ibanPostale(Versamento v) {
        if (v.getSingoliVersamenti() == null || v.getSingoliVersamenti().isEmpty()) {
            return null;
        }
        SingoloVersamento primo = v.getSingoliVersamenti().get(0);
        IbanAccredito accredito = ibanAccreditoDi(primo);
        if (isPostale(accredito)) {
            return accredito;
        }
        IbanAccredito appoggio = ibanAppoggioDi(primo);
        return isPostale(appoggio) ? appoggio : null;
    }

    /**
     * Porto di {@code SingoloVersamento.getIbanAccredito(BDConfigWrapper)} (V1,
     * {@code it.govpay.bd.model.SingoloVersamento}): l'IBAN di accredito sta
     * <b>sul singolo versamento</b> quando la pendenza e' definita
     * ({@code singoli_versamenti.id_iban_accredito} valorizzata), e <b>sul tipo
     * entrata del dominio</b> ({@code tributi}, raggiunto via
     * {@code id_tributo}) quando la pendenza e' a riferimento e la FK sul
     * singolo versamento e' nulla. Senza questo fallback l'avviso postale di
     * ogni pendenza a riferimento parte privo di IBAN.
     */
    private static IbanAccredito ibanAccreditoDi(SingoloVersamento sv) {
        if (sv.getIbanAccredito() != null) {
            return sv.getIbanAccredito();
        }
        return sv.getTributo() != null ? sv.getTributo().getIbanAccredito() : null;
    }

    /** Stessa eredita' definita/riferimento di {@link #ibanAccreditoDi}, sull'IBAN di appoggio. */
    private static IbanAccredito ibanAppoggioDi(SingoloVersamento sv) {
        if (sv.getIbanAppoggio() != null) {
            return sv.getIbanAppoggio();
        }
        return sv.getTributo() != null ? sv.getTributo().getIbanAppoggio() : null;
    }

    private static boolean isPostale(IbanAccredito iban) {
        return iban != null && Boolean.TRUE.equals(iban.getPostale());
    }

    /**
     * Dati del conto corrente postale. Si inviano i valori grezzi: numero di CC,
     * datamatrix e i fallback (intestatario assente → ente creditore,
     * autorizzazione dell'IBAN che prevale su quella del dominio) sono derivati
     * da {@code govpay-stampe} ({@code BaseAvvisoMapper.impostaDatiPostaliNellaRata},
     * {@code getAutorizzazionePostale}), che replica V1. Duplicarli qui vorrebbe
     * dire farli divergere.
     */
    private static Iban mapIban(IbanAccredito postale) {
        Iban iban = new Iban();
        iban.setIbanCode(postale.getCodIban());
        iban.setOwnerBusinessName(tronca(postale.getIntestatario(), MAX_OWNER_BUSINESS_NAME));
        iban.setPostalAuthMessage(tronca(postale.getAutStampaPoste(), MAX_POSTAL_AUTH_MESSAGE));
        return iban;
    }

    /**
     * Le colonne di {@code iban_accredito}/{@code domini} sono {@code varchar(255)},
     * i campi corrispondenti del contratto stampe hanno un {@code maxLength} piu'
     * stretto e {@code govpay-stampe} lo valida ({@code @Size}). Sono due campi di
     * sola resa grafica: troncarli stampa un avviso con l'intestazione accorciata,
     * non troncarli farebbe fallire l'intero PDF con un 400.
     */
    private static String tronca(String value, int max) {
        return value != null ? troncaObbligatorio(value, max) : null;
    }

    /**
     * Per i campi obbligatori del contratto ({@code creditor.businessName},
     * {@code debtor.fullName}): un valore assente diventa stringa vuota invece di
     * {@code null}. Gli opzionali passano da {@link #tronca}, che conserva il
     * {@code null}: per l'IBAN postale l'assenza attiva i fallback di {@code govpay-stampe}.
     */
    private static String troncaObbligatorio(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    /**
     * Mappa l'enum {@link LinguaSecondaria} sull'enum {@link Languages} del
     * client del microservizio. {@code null} o {@link LinguaSecondaria#NONE}
     * → {@code null} (avviso solo in italiano).
     *
     * Nota: (per ora) non parsifichiamo il JSON {@code proprieta}:
     * applichiamo solo l'override esplicito utente.
     */
    static Languages toClientLanguage(LinguaSecondaria input) {
        if (input == null || input == LinguaSecondaria.NONE) {
            return null;
        }
        return switch (input) {
            case DE -> Languages.DE;
            case EN -> Languages.EN;
            case FR -> Languages.FR;
            case SL -> Languages.SL;
            default -> null;
        };
    }

    /**
     * Costruisce {@link NoticeMetadataSecondLanguage} con {@code bilinguism=true}, la lingua
     * selezionata, la causale tradotta se configurata ({@code proprieta.linguaSecondariaCausale}
     * — stesso campo del legacy) e la nota-importo tradotta se configurata
     * ({@code proprieta.linguaSecondariaInformativaImportoAvviso}). Nessun fallback sul testo
     * italiano, per non mostrare testo non tradotto etichettato come lingua secondaria:
     * {@code informativaImporto} non configurata resta {@code null}, mentre {@code title} e'
     * richiesto dallo schema di govpay-stampe e senza causale tradotta l'avviso bilingue e'
     * rifiutato con un 400 in {@link #toPaymentNotice}, invece di lasciare che govpay-stampe
     * lo rifiuti a sua volta e far arrivare al chiamante un 502 generico.
     *
     * <p>{@code informativaImporto} qui viene sempre passato cosi' com'e': e' govpay-stampe-api
     * (non questo mapper) a leggerlo solo se {@code PaymentNotice.informativaImporto} e'
     * valorizzato, stesso vincolo del legacy.</p>
     */
    private static NoticeMetadataSecondLanguage buildSecondLanguage(Languages lang, String causaleTradotta,
            String informativaImportoTradotta) {
        NoticeMetadataSecondLanguage sl = new NoticeMetadataSecondLanguage();
        sl.setBilinguism(Boolean.TRUE);
        sl.setLanguage(lang);
        sl.setTitle(causaleTradotta);
        sl.setInformativaImporto(informativaImportoTradotta);
        return sl;
    }

    private Creditor mapCreditor(Dominio dominio) {
        Creditor c = new Creditor();
        c.setPayOnWebsite(payOnWebsite);
        if (dominio != null) {
            c.setFiscalCode(dominio.getCodDominio());
            c.setBusinessName(troncaObbligatorio(dominio.getRagioneSociale(), MAX_BUSINESS_NAME));
            c.setCbillCode(dominio.getCbill());
            // Autorizzazione poste dell'ente: govpay-stampe la usa come fallback
            // quando l'IBAN postale non ne porta una propria.
            c.setPostalAuthMessage(tronca(dominio.getAutStampaPoste(), MAX_POSTAL_AUTH_MESSAGE));
        }
        return c;
    }

    /**
     * {@code addressLine1}/{@code addressLine2} troncano DOPO la concatenazione: i limiti dello
     * schema (50/70 caratteri) sono quelli imposti da pagoPA sul singolo campo del bollettino,
     * non sulle singole colonne DB che li compongono (es. {@code debitore_indirizzo varchar(70)}
     * + {@code debitore_civico varchar(16)} possono insieme superare 70) — troncare le colonne
     * singolarmente prima di concatenarle non basterebbe a garantire il rispetto del limite.
     */
    private static Debtor mapDebtor(Versamento v) {
        Debtor d = new Debtor();
        d.setFiscalCode(v.getDebitoreIdentificativo());
        d.setFullName(troncaObbligatorio(v.getDebitoreAnagrafica(), MAX_FULL_NAME));
        if (StringUtils.hasText(v.getDebitoreIndirizzo())) {
            StringBuilder line1 = new StringBuilder(v.getDebitoreIndirizzo());
            if (StringUtils.hasText(v.getDebitoreCivico())) {
                line1.append(", ").append(v.getDebitoreCivico());
            }
            d.setAddressLine1(tronca(line1.toString(), MAX_ADDRESS_LINE));
        }
        StringBuilder line2 = new StringBuilder();
        if (StringUtils.hasText(v.getDebitoreCap())) {
            line2.append(v.getDebitoreCap()).append(' ');
        }
        if (StringUtils.hasText(v.getDebitoreLocalita())) {
            line2.append(v.getDebitoreLocalita());
        }
        if (StringUtils.hasText(v.getDebitoreProvincia())) {
            line2.append(" (").append(v.getDebitoreProvincia()).append(')');
        }
        if (!line2.isEmpty()) {
            d.setAddressLine2(tronca(line2.toString().trim(), MAX_ADDRESS_LINE));
        }
        return d;
    }

    private static Amount mapFullAmount(Versamento v, IbanAccredito postale, LocalDate dataAvviso) {
        Amount amount = new Amount();
        amount.setAmount(v.getImportoTotale());
        amount.setNoticeNumber(v.getNumeroAvviso());
        String qrcode = AvvisoMapper.buildQrcode(v);
        if (qrcode == null) {
            throw new AvvisoNonDisponibileException(
                    "L'avviso PDF non e' disponibile: la pendenza non dispone dei dati "
                            + "necessari a comporre il codice QR (IUV, dominio o importo assenti).");
        }
        amount.setQrcode(qrcode);
        if (postale != null) {
            amount.setIban(mapIban(postale));
        }
        // Senza data due_date resta assente: govpay-stampe stampa "Rata unica" senza "entro il".
        amount.setDueDate(dataAvviso);
        return amount;
    }

    /**
     * Logo dell'ente creditore: govpay-stampe lo incorpora come TESTO base64
     * nell'XML dato in pasto a Jasper, quindi va inviato il contenuto della
     * colonna cosi' com'e' (testo base64), non i byte raw dell'immagine — che
     * romperebbero il parsing XML lato stampe. Senza logo si invia contenuto
     * vuoto e il default lo applica govpay-stampe. Lo stesso vale per un logo
     * in archivio che non e' un'immagine in Base64 (issue #124).
     */
    private static byte[] firstLogoOf(Dominio dominio) {
        if (dominio != null && DominioLogoCodec.leggi(dominio.getLogo()).isPresent()) {
            return dominio.getLogo();
        }
        return new byte[0];
    }

    /**
     * Data "entro il" dell'avviso, con la precedenza del core ({@code AvvisoPagamentoUtils} e
     * {@code AvvisoPagamentoV2Utils.impostaDataScadenza}, link-it/govpay#898) e di portal-api:
     * <ol>
     *   <li>{@code proprieta.nascondiDataScadenzaAvviso} a {@code true}: nessuna data;</li>
     *   <li>{@code proprieta.dataScandenzaAvviso};</li>
     *   <li>{@code dataValidita};</li>
     *   <li>{@code dataScadenza};</li>
     *   <li>{@code dataCreazione} piu' {@code govpay.stampe.giorni-validita-pendenza}, se configurata;</li>
     *   <li>altrimenti nessuna data.</li>
     * </ol>
     * Le date del database sono nel fuso {@value DateTimePatterns#DEFAULT_TIME_ZONE}.
     */
    LocalDate dataScadenzaAvviso(Versamento v, ProprietaPendenza proprieta) {
        if (proprieta != null) {
            if (Boolean.TRUE.equals(proprieta.getNascondiDataScadenzaAvviso())) {
                return null;
            }
            LocalDate dataAvviso = leggiDataAvviso(proprieta.getDataScandenzaAvviso(), v);
            if (dataAvviso != null) {
                return dataAvviso;
            }
        }
        if (v.getDataValidita() != null) {
            return giorno(v.getDataValidita());
        }
        if (v.getDataScadenza() != null) {
            return giorno(v.getDataScadenza());
        }
        if (giorniValiditaPendenza != null && v.getDataCreazione() != null) {
            return giorno(v.getDataCreazione()).plusDays(giorniValiditaPendenza);
        }
        return null;
    }

    /** Il testo salvato dal core ({@code yyyy-MM-dd'T'HH:mm}, o la sola data) o un timestamp in millisecondi. */
    private static LocalDate leggiDataAvviso(Object valore, Versamento v) {
        if (valore == null) {
            return null;
        }
        if (valore instanceof Number millisecondi) {
            return Instant.ofEpochMilli(millisecondi.longValue()).atZone(FUSO_DATE).toLocalDate();
        }
        String testo = valore.toString().trim();
        if (testo.length() >= 10) {
            try {
                return LocalDate.parse(testo.substring(0, 10));
            } catch (DateTimeException e) {
                // gestito sotto
            }
        }
        log.warn("Versamento [{}]: proprieta.dataScandenzaAvviso non valida, ignorata: {}",
                v.getCodVersamentoEnte(), testo);
        return null;
    }

    private static LocalDate giorno(OffsetDateTime data) {
        return data.atZoneSameInstant(FUSO_DATE).toLocalDate();
    }
}
