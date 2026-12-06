package it.govpay.console.avviso;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.govpay.common.metrics.ExternalCallMetricsRecorder;
import it.govpay.console.entity.Dominio;
import it.govpay.console.entity.IbanAccredito;
import it.govpay.console.model.Avviso;
import it.govpay.console.model.PersonalizzazioneAvviso;
import it.govpay.console.pendenza.PendenzaLettura;
import it.govpay.console.security.CurrentOperatorService;
import it.govpay.console.security.OperatoreCorrente;
import it.govpay.console.web.NotFoundException;
import it.govpay.pendenze.entity.Pendenza;
import it.govpay.stampe.client.model.PaymentNotice;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Service
public class AvvisoService {

    private static final Logger log = LoggerFactory.getLogger(AvvisoService.class);

    private final PendenzaLettura lettura;
    private final IbanPostaleResolver ibanPostaleResolver;
    private final AvvisoMapper avvisoMapper;
    private final AvvisoPdfPayloadMapper pdfPayloadMapper;
    private final StampeClient stampeClient;
    private final CurrentOperatorService currentOperatorService;
    private final ExternalCallMetricsRecorder externalCallMetricsRecorder;
    private final PubblicazionePosizione pubblicazionePosizione;

    public AvvisoService(PendenzaLettura lettura,
                         IbanPostaleResolver ibanPostaleResolver,
                         AvvisoMapper avvisoMapper,
                         AvvisoPdfPayloadMapper pdfPayloadMapper,
                         StampeClient stampeClient,
                         CurrentOperatorService currentOperatorService,
                         ExternalCallMetricsRecorder externalCallMetricsRecorder,
                         PubblicazionePosizione pubblicazionePosizione) {
        this.lettura = lettura;
        this.ibanPostaleResolver = ibanPostaleResolver;
        this.avvisoMapper = avvisoMapper;
        this.pdfPayloadMapper = pdfPayloadMapper;
        this.currentOperatorService = currentOperatorService;
        this.stampeClient = stampeClient;
        this.externalCallMetricsRecorder = externalCallMetricsRecorder;
        this.pubblicazionePosizione = pubblicazionePosizione;
    }

    /** I dati dell'avviso della pendenza. */
    @Transactional(readOnly = true)
    public Avviso get(String idA2A, String idPendenza) {
        PendenzaLettura.Letta letta = leggiAvvisata(idA2A, idPendenza);
        return avvisoMapper.toAvviso(letta.pendenza(), letta.contesto().dominio());
    }

    /**
     * Il PDF dell'avviso della pendenza, scritto in streaming direttamente sulla risposta.
     *
     * @param personalizzazione lingua secondaria e testi richiesti, {@code null} se assente
     */
    @Transactional(readOnly = true)
    public void stampa(String idA2A, String idPendenza, PersonalizzazioneAvviso personalizzazione,
                       HttpServletRequest request, HttpServletResponse response) {
        RichiestaPdf.verificaAccept(request);
        PendenzaLettura.Letta letta = leggiAvvisata(idA2A, idPendenza);
        Pendenza pendenza = letta.pendenza();
        pubblicazionePosizione.verifica(pendenza, idA2A);
        Dominio dominio = letta.contesto().dominio();
        AvvisoPdfPayloadMapper.verificaCausaleTradotta(personalizzazione);

        if (AvvisoPdfPayloadMapper.isPendenzaMbt(pendenza)) {
            throw new AvvisoMbtException(
                    "Avviso PDF non disponibile per pendenze con Marca da Bollo Telematica.");
        }
        if (AvvisoPdfPayloadMapper.isAnagraficaDebitoreAssente(pendenza)) {
            throw new AvvisoAnagraficaAssenteException(
                    "Avviso PDF non disponibile: anagrafica del debitore assente.");
        }
        IbanAccredito postale = ibanPostaleResolver.risolvi(pendenza);
        PaymentNotice payload = pdfPayloadMapper.toPaymentNotice(pendenza, dominio, postale, personalizzazione);
        String filename = buildFilename(dominio, pendenza);
        log.debug("stampaAvvisoPendenza PDF streaming idPendenza={}", idPendenza);
        response.setContentType(MediaType.APPLICATION_PDF_VALUE);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + filename + "\"");
        try {
            OutputStream output = response.getOutputStream();
            externalCallMetricsRecorder.record("stampe", "payment_notice",
                    () -> stampeClient.streamPaymentNotice(payload, output));
            response.flushBuffer();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** La pendenza visibile all'operatore e dotata di numero avviso. */
    private PendenzaLettura.Letta leggiAvvisata(String idA2A, String idPendenza) {
        OperatoreCorrente operatore = currentOperatorService.get();
        log.debug("avviso idA2A={} idPendenza={} operatore={}", idA2A, idPendenza, operatore.principal());

        PendenzaLettura.Letta letta = lettura.leggiVisibile(idA2A, idPendenza, operatore);
        String numeroAvviso = letta.pendenza().getNumeroAvviso();
        if (numeroAvviso == null || numeroAvviso.isBlank()) {
            throw new NotFoundException(
                    "Pendenza priva di numeroAvviso: avviso non disponibile.");
        }
        return letta;
    }

    /** Il numero avviso e' unico: distingue anche le rate di una stessa opzione. */
    private static String buildFilename(Dominio dominio, Pendenza p) {
        String dom = dominio != null ? dominio.getCodDominio() : "AVV";
        return dom + "_" + p.getNumeroAvviso() + ".pdf";
    }
}
