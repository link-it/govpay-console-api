package it.govpay.console.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

import org.hibernate.annotations.ColumnDefault;

@Entity
@Table(name = "domini")
@SequenceGenerator(name = "seq_domini", sequenceName = "seq_domini", allocationSize = 1)
public class Dominio {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "seq_domini")
    @Column(name = "id")
    private Long id;

    @Column(name = "cod_dominio", nullable = false, length = 35)
    private String codDominio;

    @Column(name = "ragione_sociale", nullable = false, length = 70)
    private String ragioneSociale;

    @Column(name = "aux_digit", nullable = false)
    private Integer auxDigit;

    @Column(name = "gln", length = 35)
    private String gln;

    @Column(name = "abilitato")
    private Boolean abilitato;

    @Column(name = "intermediato")
    private Boolean intermediato;

    @Column(name = "scarica_fr")
    private Boolean scaricaFr;

    /**
     * Colonna NOT NULL DEFAULT false della patch 3.11.0: un dominio nuovo parte da false.
     * {@code @ColumnDefault} riporta il default anche nello schema generato dei test.
     */
    @Column(name = "pagamento_sito", nullable = false)
    @ColumnDefault("false")
    private Boolean pagamentoSito = Boolean.FALSE;

    @Column(name = "segregation_code")
    private Integer segregationCode;

    @Column(name = "iuv_prefix", length = 255)
    private String iuvPrefix;

    @Column(name = "cbill", length = 255)
    private String cbill;

    @Column(name = "aut_stampa_poste", length = 255)
    private String autStampaPoste;

    @Column(name = "tassonomia_pago_pa", length = 35)
    private String tassonomiaPagoPa;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_stazione")
    private Stazione stazione;

    /**
     * Logo dell'ente creditore, persistito come byte UTF-8 del testo Base64
     * dell'immagine (PNG/JPEG) e non come byte grezzi: la codifica on-disk e'
     * gestita in {@code DominioLogoCodec}. Il content-type non e' persistito:
     * viene ricavato dai magic bytes dell'immagine decodificata a ogni lettura.
     * Esposto via endpoint binario {@code /domini/{id}/logo}; per il PDF della
     * ricevuta (campo binario {@code creditor_logo} del payload
     * {@code govpay-stampe}) viene inviato il solo Base64 dell'immagine.
     */
    @Column(name = "logo", columnDefinition = "BYTEA")
    private byte[] logo;

    /**
     * Riferimenti {@code cod_connettore} ai connettori di notifica pagamenti del
     * dominio, uno per canale. La configurazione vera e' nelle proprieta' EAV
     * {@code connettori} sotto lo stesso {@code cod_connettore}. Il canale
     * Maggioli JPPA non ha una colonna qui: il suo riferimento vive in
     * {@code jppa_config} (vedi {@code JppaConfig}).
     */
    @Column(name = "cod_connettore_my_pivot", length = 255)
    private String codConnettoreMyPivot;

    @Column(name = "cod_connettore_secim", length = 255)
    private String codConnettoreSecim;

    @Column(name = "cod_connettore_gov_pay", length = 255)
    private String codConnettoreGovPay;

    @Column(name = "cod_connettore_hyper_sic_apk", length = 255)
    private String codConnettoreHyperSicApk;

    /**
     * Riferimento al connettore verso il servizio SEND.
     * Colonna gia' presente sui DB aggiornati alla versione di govpay-core con
     * quell'integrazione.
     */
    @Column(name = "cod_connettore_send", length = 255)
    private String codConnettoreSend;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getCodDominio() {
        return codDominio;
    }

    public void setCodDominio(String codDominio) {
        this.codDominio = codDominio;
    }

    public String getRagioneSociale() {
        return ragioneSociale;
    }

    public void setRagioneSociale(String ragioneSociale) {
        this.ragioneSociale = ragioneSociale;
    }

    public Integer getAuxDigit() {
        return auxDigit;
    }

    public void setAuxDigit(Integer auxDigit) {
        this.auxDigit = auxDigit;
    }

    public String getGln() {
        return gln;
    }

    public void setGln(String gln) {
        this.gln = gln;
    }

    public Boolean getAbilitato() {
        return abilitato;
    }

    public void setAbilitato(Boolean abilitato) {
        this.abilitato = abilitato;
    }

    public Boolean getIntermediato() {
        return intermediato;
    }

    public void setIntermediato(Boolean intermediato) {
        this.intermediato = intermediato;
    }

    public Boolean getScaricaFr() {
        return scaricaFr;
    }

    public void setScaricaFr(Boolean scaricaFr) {
        this.scaricaFr = scaricaFr;
    }

    public Boolean getPagamentoSito() {
        return pagamentoSito;
    }

    public void setPagamentoSito(Boolean pagamentoSito) {
        this.pagamentoSito = pagamentoSito;
    }

    public Integer getSegregationCode() {
        return segregationCode;
    }

    public void setSegregationCode(Integer segregationCode) {
        this.segregationCode = segregationCode;
    }

    public String getIuvPrefix() {
        return iuvPrefix;
    }

    public void setIuvPrefix(String iuvPrefix) {
        this.iuvPrefix = iuvPrefix;
    }

    public String getCbill() {
        return cbill;
    }

    public void setCbill(String cbill) {
        this.cbill = cbill;
    }

    public String getAutStampaPoste() {
        return autStampaPoste;
    }

    public void setAutStampaPoste(String autStampaPoste) {
        this.autStampaPoste = autStampaPoste;
    }

    public String getTassonomiaPagoPa() {
        return tassonomiaPagoPa;
    }

    public void setTassonomiaPagoPa(String tassonomiaPagoPa) {
        this.tassonomiaPagoPa = tassonomiaPagoPa;
    }

    public Stazione getStazione() {
        return stazione;
    }

    public void setStazione(Stazione stazione) {
        this.stazione = stazione;
    }

    public byte[] getLogo() {
        return logo;
    }

    public void setLogo(byte[] logo) {
        this.logo = logo;
    }

    public String getCodConnettoreMyPivot() {
        return codConnettoreMyPivot;
    }

    public void setCodConnettoreMyPivot(String codConnettoreMyPivot) {
        this.codConnettoreMyPivot = codConnettoreMyPivot;
    }

    public String getCodConnettoreSecim() {
        return codConnettoreSecim;
    }

    public void setCodConnettoreSecim(String codConnettoreSecim) {
        this.codConnettoreSecim = codConnettoreSecim;
    }

    public String getCodConnettoreGovPay() {
        return codConnettoreGovPay;
    }

    public void setCodConnettoreGovPay(String codConnettoreGovPay) {
        this.codConnettoreGovPay = codConnettoreGovPay;
    }

    public String getCodConnettoreHyperSicApk() {
        return codConnettoreHyperSicApk;
    }

    public void setCodConnettoreHyperSicApk(String codConnettoreHyperSicApk) {
        this.codConnettoreHyperSicApk = codConnettoreHyperSicApk;
    }

    public String getCodConnettoreSend() {
        return codConnettoreSend;
    }

    public void setCodConnettoreSend(String codConnettoreSend) {
        this.codConnettoreSend = codConnettoreSend;
    }
}
