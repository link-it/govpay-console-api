package it.govpay.console.avviso;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Lettura parziale di {@code Versamento.proprieta} (colonna JSON, stesso formato del legacy
 * {@code it.govpay.core.beans.tracciati.ProprietaPendenza}): modella solo i campi usati per
 * l'avviso PDF, {@code ignoreUnknown} perche' il blob reale ne contiene molti altri
 * (descrizioneImporto, lineaTestoRicevuta1/2, ecc.) non ancora rilevanti qui.
 *
 * <p>{@code dataScandenzaAvviso} (sic, come nel core) e' letta come valore generico: il core la
 * salva come testo {@code yyyy-MM-dd'T'HH:mm}, ma un valore in altro formato non deve far
 * scartare tutte le proprieta'. La interpreta {@code AvvisoPdfPayloadMapper}.</p>
 *
 * <p>{@code linguaSecondariaInformativaImportoAvviso} e' letto dal chiamante solo se
 * {@code informativaImportoAvviso} e' valorizzato — stesso vincolo imposto lato
 * govpay-stampe-api, non replicato qui perche' questa classe e' solo lettura del JSON.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ProprietaPendenza {

    private String informativaImportoAvviso;
    private String linguaSecondariaCausale;
    private String linguaSecondariaInformativaImportoAvviso;
    private Boolean nascondiDataScadenzaAvviso;
    private Object dataScandenzaAvviso;

    public Boolean getNascondiDataScadenzaAvviso() {
        return nascondiDataScadenzaAvviso;
    }

    public void setNascondiDataScadenzaAvviso(Boolean nascondiDataScadenzaAvviso) {
        this.nascondiDataScadenzaAvviso = nascondiDataScadenzaAvviso;
    }

    public Object getDataScandenzaAvviso() {
        return dataScandenzaAvviso;
    }

    public void setDataScandenzaAvviso(Object dataScandenzaAvviso) {
        this.dataScandenzaAvviso = dataScandenzaAvviso;
    }

    public String getInformativaImportoAvviso() {
        return informativaImportoAvviso;
    }

    public void setInformativaImportoAvviso(String informativaImportoAvviso) {
        this.informativaImportoAvviso = informativaImportoAvviso;
    }

    public String getLinguaSecondariaCausale() {
        return linguaSecondariaCausale;
    }

    public void setLinguaSecondariaCausale(String linguaSecondariaCausale) {
        this.linguaSecondariaCausale = linguaSecondariaCausale;
    }

    public String getLinguaSecondariaInformativaImportoAvviso() {
        return linguaSecondariaInformativaImportoAvviso;
    }

    public void setLinguaSecondariaInformativaImportoAvviso(String linguaSecondariaInformativaImportoAvviso) {
        this.linguaSecondariaInformativaImportoAvviso = linguaSecondariaInformativaImportoAvviso;
    }
}
