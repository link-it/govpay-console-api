package it.govpay.console.avviso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import it.govpay.console.entity.Dominio;
import it.govpay.console.entity.IbanAccredito;
import it.govpay.console.entity.SingoloVersamento;
import it.govpay.console.entity.Stazione;
import it.govpay.console.entity.Tributo;
import it.govpay.console.entity.Versamento;
import it.govpay.console.model.LinguaSecondaria;
import it.govpay.console.web.BadRequestException;
import it.govpay.stampe.client.model.Languages;
import it.govpay.stampe.client.model.PaymentNotice;
import tools.jackson.databind.json.JsonMapper;

class AvvisoPdfPayloadMapperTest {

    private final AvvisoPdfPayloadMapper mapper = new AvvisoPdfPayloadMapper(JsonMapper.shared(), false, null);

    private static Versamento versamento() {
        Stazione stazione = new Stazione();
        stazione.setApplicationCode(1);
        Dominio dominio = new Dominio();
        dominio.setCodDominio("12345678901");
        dominio.setAuxDigit(0);
        dominio.setStazione(stazione);
        Versamento v = new Versamento();
        v.setDominio(dominio);
        v.setIuvVersamento("123456789012345");
        v.setNumeroAvviso("001123456789012345");
        v.setImportoTotale(100.0);
        v.setDebitoreIdentificativo("RSSMRA80A01H501U");
        v.setDebitoreAnagrafica("Mario Rossi");
        return v;
    }

    private static IbanAccredito iban(String codIban, boolean postale) {
        IbanAccredito i = new IbanAccredito();
        i.setCodIban(codIban);
        i.setPostale(postale);
        return i;
    }

    /** Aggiunge a {@code v} il primo (e unico) singolo versamento, e lo restituisce. */
    private static SingoloVersamento primoSingoloVersamento(Versamento v) {
        SingoloVersamento sv = new SingoloVersamento();
        sv.setVersamento(v);
        v.getSingoliVersamenti().add(sv);
        return sv;
    }

    @Test
    void fullQrcodeBuiltFromNumeroAvviso() {
        PaymentNotice notice = mapper.toPaymentNotice(versamento(), null);

        assertThat(notice.getFull().getQrcode())
                .isEqualTo("PAGOPA|002|001123456789012345|12345678901|10000");
    }

    @Test
    void fullQrcodeDerivedWhenNumeroAvvisoMissing() {
        Versamento v = versamento();
        v.setNumeroAvviso(null);

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        // auxDigit 0: "0" + applicationCode a 2 cifre + IUV
        assertThat(notice.getFull().getQrcode())
                .isEqualTo("PAGOPA|002|001123456789012345|12345678901|10000");
    }

    @Test
    void throwsAvvisoNonDisponibileWhenIuvMissing() {
        Versamento v = versamento();
        v.setIuvVersamento(null);
        v.setNumeroAvviso(null);

        assertThatThrownBy(() -> mapper.toPaymentNotice(v, null))
                .isInstanceOf(AvvisoNonDisponibileException.class)
                .hasMessageContaining("codice QR");
    }

    @Test
    void firstLogoIsStoredBase64TextAsIs() throws java.io.IOException {
        // stampe incorpora il logo come testo base64 nell'XML Jasper: si
        // inoltra il contenuto colonna tal quale, senza decodificarlo
        byte[] stored = Base64.getEncoder().encode(png());
        Versamento v = versamento();
        v.getDominio().setLogo(stored);

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getFirstLogo()).isEqualTo(stored);
    }

    @Test
    void firstLogoEmptyWhenStoredLogoIsNotAnImage() {
        // issue #124: valore salvato dalle vecchie PUT dell'API Backoffice
        // (il link della GET): si invia contenuto vuoto, govpay-stampe usa il
        // logo di default
        Versamento v = versamento();
        v.getDominio().setLogo("/domini/12345678901/logo".getBytes(StandardCharsets.UTF_8));

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getFirstLogo()).isEmpty();
    }

    private static byte[] png() throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(4, 4,
                java.awt.image.BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    @Test
    void firstLogoEmptyWhenDominioHasNoLogo() {
        PaymentNotice notice = mapper.toPaymentNotice(versamento(), null);

        assertThat(notice.getFirstLogo()).isEmpty();
    }

    // --- bollettino postale: valorizzazione dell'IBAN (govpay-stampe lo esige con postal=true) ---

    @Test
    void pendenzaDefinitaPrendeLIbanPostaleDalSingoloVersamento() {
        Versamento v = versamento();
        primoSingoloVersamento(v).setIbanAccredito(iban("IT60X0542811101000000123456", true));

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getPostal()).isTrue();
        assertThat(notice.getFull().getIban()).isNotNull();
        assertThat(notice.getFull().getIban().getIbanCode()).isEqualTo("IT60X0542811101000000123456");
    }

    /**
     * Pendenza a riferimento: la FK sul singolo versamento e' nulla e l'IBAN va
     * ereditato dal tipo entrata del dominio ({@code tributi}), come fa V1 in
     * {@code SingoloVersamento.getIbanAccredito}.
     */
    @Test
    void pendenzaARiferimentoEreditaLIbanPostaleDalTipoEntrataDominio() {
        Versamento v = versamento();
        Tributo tributo = new Tributo();
        tributo.setIbanAccredito(iban("IT60X0542811101000000999999", true));
        primoSingoloVersamento(v).setTributo(tributo);

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getPostal()).isTrue();
        assertThat(notice.getFull().getIban().getIbanCode()).isEqualTo("IT60X0542811101000000999999");
    }

    @Test
    void ibanSulSingoloVersamentoPrevaleSuQuelloDelTipoEntrataDominio() {
        Versamento v = versamento();
        Tributo tributo = new Tributo();
        tributo.setIbanAccredito(iban("IT60X0542811101000000999999", true));
        SingoloVersamento sv = primoSingoloVersamento(v);
        sv.setIbanAccredito(iban("IT60X0542811101000000123456", true));
        sv.setTributo(tributo);

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getFull().getIban().getIbanCode()).isEqualTo("IT60X0542811101000000123456");
    }

    /** V1 (AvvisoPagamentoV2Utils:441-446): l'appoggio si guarda solo se l'accredito non e' postale. */
    @Test
    void ibanDiAppoggioUsatoQuandoLAccreditoNonEPostale() {
        Versamento v = versamento();
        SingoloVersamento sv = primoSingoloVersamento(v);
        sv.setIbanAccredito(iban("IT60X0542811101000000123456", false));
        sv.setIbanAppoggio(iban("IT60X0542811101000000777777", true));

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getPostal()).isTrue();
        assertThat(notice.getFull().getIban().getIbanCode()).isEqualTo("IT60X0542811101000000777777");
    }

    @Test
    void nessunIbanPostaleNessunBollettinoPostale() {
        Versamento v = versamento();
        primoSingoloVersamento(v).setIbanAccredito(iban("IT60X0542811101000000123456", false));

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getPostal()).isFalse();
        assertThat(notice.getFull().getIban()).isNull();
    }

    @Test
    void pendenzaSenzaSingoliVersamentiNonEPostale() {
        PaymentNotice notice = mapper.toPaymentNotice(versamento(), null);

        assertThat(notice.getPostal()).isFalse();
        assertThat(notice.getFull().getIban()).isNull();
    }

    /**
     * Intestatario e autorizzazione si inviano grezzi: i fallback (ente creditore,
     * autorizzazione del dominio) li applica govpay-stampe.
     */
    @Test
    void intestatarioEAutorizzazioneInoltratiGrezzi() {
        Versamento v = versamento();
        v.getDominio().setAutStampaPoste("Aut. Ente n. 1 del 01/01/2020");
        IbanAccredito postale = iban("IT60X0542811101000000123456", true);
        postale.setIntestatario("Comune di Test");
        postale.setAutStampaPoste("Aut. Iban n. 2 del 02/02/2020");
        primoSingoloVersamento(v).setIbanAccredito(postale);

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getFull().getIban().getOwnerBusinessName()).isEqualTo("Comune di Test");
        assertThat(notice.getFull().getIban().getPostalAuthMessage()).isEqualTo("Aut. Iban n. 2 del 02/02/2020");
        assertThat(notice.getCreditor().getPostalAuthMessage()).isEqualTo("Aut. Ente n. 1 del 01/01/2020");
    }

    @Test
    void cbillCodeLettoDalDominio() {
        Versamento v = versamento();
        v.getDominio().setCbill("ABCDE");

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getCreditor().getCbillCode()).isEqualTo("ABCDE");
    }

    @Test
    void cbillCodeAssenteSeDominioNonLoHaConfigurato() {
        PaymentNotice notice = mapper.toPaymentNotice(versamento(), null);

        assertThat(notice.getCreditor().getCbillCode()).isNull();
    }

    /**
     * Le colonne a DB sono varchar(255), il contratto stampe valida maxLength 50/70:
     * si tronca, perche' un campo di sola resa grafica non deve far fallire il PDF.
     */
    @Test
    void intestatarioEAutorizzazioneTroncatiAiLimitiDelContratto() {
        Versamento v = versamento();
        IbanAccredito postale = iban("IT60X0542811101000000123456", true);
        postale.setIntestatario("X".repeat(60));
        postale.setAutStampaPoste("Y".repeat(80));
        primoSingoloVersamento(v).setIbanAccredito(postale);

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getFull().getIban().getOwnerBusinessName()).hasSize(50);
        assertThat(notice.getFull().getIban().getPostalAuthMessage()).hasSize(70);
    }

    @Test
    void businessNameTroncatoA50Caratteri() {
        Versamento v = versamento();
        v.getDominio().setRagioneSociale("A".repeat(60));

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getCreditor().getBusinessName()).hasSize(50);
    }

    @Test
    void fullNameTroncatoA70Caratteri() {
        Versamento v = versamento();
        v.setDebitoreAnagrafica("B".repeat(80));

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getDebtor().getFullName()).hasSize(70);
    }

    /**
     * {@code debitoreIndirizzo varchar(70)} + {@code debitoreCivico varchar(16)} possono
     * insieme superare 70: il limite dello schema (pagoPA) si applica al campo risultante, non
     * alle singole colonne concatenate.
     */
    @Test
    void addressLine1TroncatoA70CaratteriDopoLaConcatenazione() {
        Versamento v = versamento();
        v.setDebitoreIndirizzo("C".repeat(70));
        v.setDebitoreCivico("1234567890123456");

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getDebtor().getAddressLine1()).hasSize(70);
    }

    @Test
    void addressLine2TroncatoA70CaratteriDopoLaConcatenazione() {
        Versamento v = versamento();
        v.setDebitoreCap("0000000000000000");
        v.setDebitoreLocalita("D".repeat(35));
        v.setDebitoreProvincia("E".repeat(35));

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getDebtor().getAddressLine2()).hasSize(70);
    }

    @Test
    void deMapsToClientDE() {
        assertThat(AvvisoPdfPayloadMapper.toClientLanguage(LinguaSecondaria.DE)).isEqualTo(Languages.DE);
    }

    @Test
    void enMapsToClientEN() {
        assertThat(AvvisoPdfPayloadMapper.toClientLanguage(LinguaSecondaria.EN)).isEqualTo(Languages.EN);
    }

    @Test
    void frMapsToClientFR() {
        assertThat(AvvisoPdfPayloadMapper.toClientLanguage(LinguaSecondaria.FR)).isEqualTo(Languages.FR);
    }

    @Test
    void slMapsToClientSL() {
        assertThat(AvvisoPdfPayloadMapper.toClientLanguage(LinguaSecondaria.SL)).isEqualTo(Languages.SL);
    }

    @Test
    void noneMapsToNull() {
        assertThat(AvvisoPdfPayloadMapper.toClientLanguage(LinguaSecondaria.NONE)).isNull();
    }

    @Test
    void nullMapsToNull() {
        assertThat(AvvisoPdfPayloadMapper.toClientLanguage(null)).isNull();
    }

    // --- title ('oggetto del pagamento'): la causale vera, non un'intestazione fissa ---

    // --- creditor.pay_on_website (issue #169) ---

    @Test
    void payOnWebsiteFalseDiDefault() {
        PaymentNotice notice = mapper.toPaymentNotice(versamento(), null);

        assertThat(notice.getCreditor().getPayOnWebsite()).isFalse();
    }

    @Test
    void payOnWebsiteTrueDaConfigurazione() {
        AvvisoPdfPayloadMapper conSito = new AvvisoPdfPayloadMapper(JsonMapper.shared(), true, null);

        PaymentNotice notice = conSito.toPaymentNotice(versamento(), null);

        assertThat(notice.getCreditor().getPayOnWebsite()).isTrue();
    }

    @Test
    void titleEhLaCausaleComeSalvata() {
        Versamento v = versamento();
        v.setCausaleVersamento("Pagamento TARI 2026");

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getTitle()).isEqualTo("Pagamento TARI 2026");
    }

    @Test
    void titleNonDecodificaUnaCausaleCheIniziaPer01() {
        // Dalla patch 3.10.0 del core (govpay#929) la causale e' in chiaro:
        // un testo che inizia per "01 " non va piu' interpretato come base64.
        Versamento v = versamento();
        v.setCausaleVersamento("01 UGFnYW1lbnRv");

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getTitle()).isEqualTo("01 UGFnYW1lbnRv");
    }

    @Test
    void titleAssenteSeCausaleVersamentoAssente() {
        PaymentNotice notice = mapper.toPaymentNotice(versamento(), null);

        assertThat(notice.getTitle()).isNull();
    }

    @Test
    void secondLanguageRifiutataSenzaCausaleTradottaInProprieta() {
        Versamento v = versamento();

        assertThatThrownBy(() -> mapper.toPaymentNotice(v, LinguaSecondaria.EN))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("causale tradotta");
    }

    @Test
    void secondLanguageTitleLettaDaProprieta() {
        Versamento v = versamento();
        v.setProprieta("{\"linguaSecondariaCausale\": \"TARI payment 2026\"}");

        PaymentNotice notice = mapper.toPaymentNotice(v, LinguaSecondaria.EN);

        assertThat(notice.getSecondLanguage().getTitle()).isEqualTo("TARI payment 2026");
    }

    @Test
    void secondLanguageInformativaImportoAssenteSenzaProprieta() {
        Versamento v = versamento();
        v.setProprieta("{\"linguaSecondariaCausale\": \"TARI payment 2026\"}");

        PaymentNotice notice = mapper.toPaymentNotice(v, LinguaSecondaria.EN);

        assertThat(notice.getSecondLanguage().getInformativaImporto()).isNull();
    }

    @Test
    void secondLanguageInformativaImportoLettaDaProprieta() {
        Versamento v = versamento();
        v.setProprieta("{\"linguaSecondariaCausale\": \"TARI payment 2026\", "
                + "\"linguaSecondariaInformativaImportoAvviso\": \"Custom text\"}");

        PaymentNotice notice = mapper.toPaymentNotice(v, LinguaSecondaria.EN);

        assertThat(notice.getSecondLanguage().getInformativaImporto()).isEqualTo("Custom text");
    }

    // --- informativaImporto: letta da Versamento.proprieta (JSON legacy) ---

    @Test
    void informativaImportoAssenteSenzaProprieta() {
        PaymentNotice notice = mapper.toPaymentNotice(versamento(), null);

        assertThat(notice.getInformativaImporto()).isNull();
    }

    @Test
    void informativaImportoLettaDaProprieta() {
        Versamento v = versamento();
        v.setProprieta("{\"informativaImportoAvviso\": \"Testo personalizzato\"}");

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getInformativaImporto()).isEqualTo("Testo personalizzato");
    }

    @Test
    void informativaImportoVuotaOmetteLaNota() {
        Versamento v = versamento();
        v.setProprieta("{\"informativaImportoAvviso\": \"\"}");

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getInformativaImporto()).isEmpty();
    }

    /** Campi legacy non modellati (descrizioneImporto, ecc.) non devono far fallire il parsing. */
    @Test
    void informativaImportoIgnoraAltriCampiDiProprieta() {
        Versamento v = versamento();
        v.setProprieta("{\"linguaSecondaria\": \"eng\", \"informativaImportoAvviso\": \"Nota custom\", "
                + "\"descrizioneImporto\": [{\"voce\": \"x\"}]}");

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getInformativaImporto()).isEqualTo("Nota custom");
    }

    @Test
    void informativaImportoAssenteConProprietaMalformata() {
        Versamento v = versamento();
        v.setProprieta("{non e' json valido");

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getInformativaImporto()).isNull();
    }

    // --- full.due_date: precedenza del core (issue #171, govpay#898) ---

    /** dataValidita 2027-01-15, dataScadenza 2027-02-28, create a mezzanotte di Roma (23:00 UTC del giorno prima). */
    private static Versamento conDate() {
        Versamento v = versamento();
        v.setDataValidita(OffsetDateTime.of(2027, 1, 14, 23, 0, 0, 0, ZoneOffset.UTC));
        v.setDataScadenza(OffsetDateTime.of(2027, 2, 27, 23, 0, 0, 0, ZoneOffset.UTC));
        return v;
    }

    @Test
    void dueDateSenzaProprietaEDataValidita() {
        PaymentNotice notice = mapper.toPaymentNotice(conDate(), null);

        assertThat(notice.getFull().getDueDate()).isEqualTo(LocalDate.of(2027, 1, 15));
    }

    @Test
    void dueDateSenzaDataValiditaEDataScadenza() {
        Versamento v = conDate();
        v.setDataValidita(null);

        assertThat(mapper.toPaymentNotice(v, null).getFull().getDueDate()).isEqualTo(LocalDate.of(2027, 2, 28));
    }

    @Test
    void dueDateDaDataScandenzaAvvisoNelFormatoDelCore() {
        Versamento v = conDate();
        v.setProprieta("{\"dataScandenzaAvviso\": \"2027-03-31T00:00\"}");

        assertThat(mapper.toPaymentNotice(v, null).getFull().getDueDate()).isEqualTo(LocalDate.of(2027, 3, 31));
    }

    @Test
    void dataScandenzaAvvisoNonValidaIgnorata() {
        Versamento v = conDate();
        v.setProprieta("{\"dataScandenzaAvviso\": \"31/03/2027\", \"informativaImportoAvviso\": \"Nota\"}");

        PaymentNotice notice = mapper.toPaymentNotice(v, null);

        assertThat(notice.getFull().getDueDate()).isEqualTo(LocalDate.of(2027, 1, 15));
        assertThat(notice.getInformativaImporto()).isEqualTo("Nota");
    }

    @Test
    void nascondiDataScadenzaAvvisoTogliLaData() {
        Versamento v = conDate();
        v.setProprieta("{\"nascondiDataScadenzaAvviso\": true, \"dataScandenzaAvviso\": \"2027-03-31T00:00\"}");

        assertThat(mapper.toPaymentNotice(v, null).getFull().getDueDate()).isNull();
    }

    @Test
    void nascondiDataScadenzaAvvisoAncheConBollettinoEBilingue() {
        Versamento v = conDate();
        v.setProprieta("{\"nascondiDataScadenzaAvviso\": true, \"linguaSecondariaCausale\": \"TARI payment 2026\"}");
        primoSingoloVersamento(v).setIbanAccredito(iban("IT60X0542811101000000123456", true));

        PaymentNotice notice = mapper.toPaymentNotice(v, LinguaSecondaria.EN);

        assertThat(notice.getPostal()).isTrue();
        assertThat(notice.getSecondLanguage()).isNotNull();
        assertThat(notice.getFull().getDueDate()).isNull();
    }

    @Test
    void senzaDateNessunaDataSenzaGiorniValidita() {
        Versamento v = versamento();
        v.setDataCreazione(OffsetDateTime.of(2027, 1, 10, 9, 0, 0, 0, ZoneOffset.UTC));

        assertThat(mapper.toPaymentNotice(v, null).getFull().getDueDate()).isNull();
    }

    @Test
    void senzaDateDataCreazionePiuGiorniValiditaConfigurati() {
        AvvisoPdfPayloadMapper conGiorni = new AvvisoPdfPayloadMapper(JsonMapper.shared(), false, 30);
        Versamento v = versamento();
        v.setDataCreazione(OffsetDateTime.of(2027, 1, 10, 9, 0, 0, 0, ZoneOffset.UTC));

        assertThat(conGiorni.toPaymentNotice(v, null).getFull().getDueDate()).isEqualTo(LocalDate.of(2027, 2, 9));
    }

    @Test
    void giorniValiditaNonValidiIgnorati() {
        AvvisoPdfPayloadMapper conZero = new AvvisoPdfPayloadMapper(JsonMapper.shared(), false, 0);
        Versamento v = versamento();
        v.setDataCreazione(OffsetDateTime.of(2027, 1, 10, 9, 0, 0, 0, ZoneOffset.UTC));

        assertThat(conZero.toPaymentNotice(v, null).getFull().getDueDate()).isNull();
    }
}
