package it.govpay.console.sla;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.zone.ZoneOffsetTransition;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import it.govpay.common.utils.DateTimePatterns;
import it.govpay.console.model.SlaKpi;
import it.govpay.console.model.SlaKpiCodice;
import it.govpay.console.model.SlaPeriodo;
import it.govpay.console.model.SlaPunto;
import it.govpay.console.model.SlaResponse;
import it.govpay.console.model.SlaSerieStoricaResponse;
import it.govpay.console.model.SlaStato;
import it.govpay.console.web.BadRequestException;

/**
 * Calcola i KPI di conformità SLA pagoPA interrogando esclusivamente il
 * Prometheus federato (mai il primario: nessun routing multi-sorgente),
 * sulla recording rule {@code job:pa_method_seconds:count}/
 * {@code count_under_2s} — un counter riaggregato per {@code job × metodo},
 * non un {@code rate()}: {@code increase()} su questi resta valido su
 * qualunque periodo storico arbitrario, incluso il mese corrente.
 * <p>
 * Giorni e intervalli seguono l'orologio {@value DateTimePatterns#DEFAULT_TIME_ZONE}:
 * al cambio dell'ora un giorno dura 23 o 25 ore.
 */
@Service
public class SlaService {

    private static final double SOGLIA_WARNING_PERCENTILE = 95.0;

    /**
     * Oltre questo numero di punti la serie storica viene rifiutata (400):
     * non e' configurabile, e' un tetto tecnico indipendente
     * dall'installazione (a differenza di {@link #granularitaMinutiMinima}).
     */
    private static final int MAX_PUNTI = 500;

    private static final ZoneId FUSO = ZoneId.of(DateTimePatterns.DEFAULT_TIME_ZONE);

    private final PrometheusQueryClient client;
    private final int granularitaMinutiMinima;

    public SlaService(PrometheusQueryClient client,
                      @Value("${govpay.metriche.sla.granularitaMinutiMinima}") int granularitaMinutiMinima) {
        this.client = client;
        this.granularitaMinutiMinima = granularitaMinutiMinima;
    }

    public SlaResponse calcola(LocalDate dataDa, LocalDate dataA) {
        validaPeriodo(dataDa, dataA);

        Instant from = dataDa.atStartOfDay(FUSO).toInstant();
        Instant to = dataA.plusDays(1).atStartOfDay(FUSO).toInstant();
        String range = Duration.between(from, to).getSeconds() + "s";

        List<SlaKpi> kpi = List.of(SlaMetodoDefinizione.values()).stream()
                .map(def -> calcolaKpi(def, range, to))
                .toList();

        return new SlaResponse()
                .periodo(new SlaPeriodo().da(dataDa).a(dataA))
                .kpi(kpi);
    }

    private SlaKpi calcolaKpi(SlaMetodoDefinizione def, String range, Instant at) {
        SlaKpi kpi = new SlaKpi()
                .codice(def.codice())
                .metodo(def.metodo())
                .sogliaSecondi(SlaMetodoDefinizione.SOGLIA_SECONDI)
                .sogliaPercentile(SlaMetodoDefinizione.SOGLIA_PERCENTILE);

        Optional<CoppiaValori> coppia = validaCoerenza(
                client.query(totaleQuery(def, range), at),
                client.query(entroSogliaQuery(def, range), at),
                "per " + def.metodo());
        if (coppia.isEmpty()) {
            // Nessun dato nel periodo: WARNING, non OK. A regime non e' normale
            // che un metodo strumentato non riceva traffico: e' un'anomalia da
            // segnalare (core non ancora strumentato, connettivita' Prometheus,
            // periodo richiesto precedente al deploy), non uno stato neutro.
            return kpi.totale(0L).sopraSoglia(0L).conformitaOsservata(null).stato(SlaStato.WARNING);
        }
        long totale = coppia.get().totale();
        long entroSoglia = coppia.get().entroSoglia();
        long sopraSoglia = totale - entroSoglia;
        kpi.totale(totale).sopraSoglia(sopraSoglia);

        if (totale == 0) {
            return kpi.conformitaOsservata(null).stato(SlaStato.WARNING);
        }
        double conformita = (entroSoglia * 100.0) / totale;
        return kpi.conformitaOsservata(conformita).stato(statoPer(conformita));
    }

    public SlaSerieStoricaResponse calcolaSerieStorica(SlaKpiCodice codice, LocalDate dataDa, LocalDate dataA,
                                                        int granularitaMinuti) {
        validaPeriodo(dataDa, dataA);
        if (granularitaMinuti < granularitaMinutiMinima) {
            throw new BadRequestException("'granularitaMinuti' (" + granularitaMinuti + ") e' inferiore al minimo "
                    + "configurato per questa installazione (" + granularitaMinutiMinima + "): il federato non ha "
                    + "una risoluzione piu' fine da offrire davvero.", "granularitaMinuti");
        }

        SlaMetodoDefinizione def = SlaMetodoDefinizione.porCodice(codice);
        LocalDateTime inizio = dataDa.atStartOfDay();
        LocalDateTime fine = dataA.plusDays(1).atStartOfDay();
        // Il contratto non richiede che granularitaMinuti divida esattamente il
        // periodo: un resto diventa un ultimo bucket piu' stretto degli altri, non
        // un rifiuto ne' una coda persa. Il primo controllo precede la costruzione
        // degli estremi, il secondo conta anche i bucket dell'ora ripetuta.
        long minuti = Duration.between(inizio.atZone(FUSO), fine.atZone(FUSO)).toMinutes();
        verificaNumeroPunti((minuti + granularitaMinuti - 1) / granularitaMinuti, granularitaMinuti);
        List<Instant> estremi = estremiBucket(inizio, fine, granularitaMinuti);
        verificaNumeroPunti(estremi.size() - 1L, granularitaMinuti);

        List<SlaPunto> serieStorica = serie(def, estremi, granularitaMinuti * 60L);

        return new SlaSerieStoricaResponse()
                .periodo(new SlaPeriodo().da(dataDa).a(dataA))
                .codice(codice)
                .metodo(def.metodo())
                .granularitaMinuti(granularitaMinuti)
                .sogliaSecondi(SlaMetodoDefinizione.SOGLIA_SECONDI)
                .sogliaPercentile(SlaMetodoDefinizione.SOGLIA_PERCENTILE)
                .serieStorica(serieStorica);
    }

    private static void verificaNumeroPunti(long numeroPunti, int granularitaMinuti) {
        if (numeroPunti > MAX_PUNTI) {
            throw new BadRequestException("Il periodo richiesto con 'granularitaMinuti'=" + granularitaMinuti
                    + " genera " + numeroPunti + " punti, oltre il massimo consentito di " + MAX_PUNTI + ".",
                    "granularitaMinuti");
        }
    }

    /**
     * Estremi dei bucket, in ordine: ogni {@code passoMinuti} minuti di orologio a
     * partire da {@code inizio}, piu' {@code fine}.
     */
    private static List<Instant> estremiBucket(LocalDateTime inizio, LocalDateTime fine, long passoMinuti) {
        SortedSet<Instant> estremi = new TreeSet<>();
        for (LocalDateTime ora = inizio; ora.isBefore(fine); ora = ora.plusMinutes(passoMinuti)) {
            estremi.addAll(istanti(ora, passoMinuti));
        }
        estremi.addAll(istanti(fine, passoMinuti));
        return List.copyOf(estremi);
    }

    /**
     * Istanti corrispondenti a un'ora di orologio: per un'ora saltata, l'istante del
     * cambio; per un'ora ripetuta, entrambe le occorrenze se il passo non supera la
     * durata ripetuta, altrimenti la prima.
     */
    private static List<Instant> istanti(LocalDateTime ora, long passoMinuti) {
        ZoneOffsetTransition cambio = FUSO.getRules().getTransition(ora);
        if (cambio == null) {
            return List.of(ora.atZone(FUSO).toInstant());
        }
        if (cambio.isGap()) {
            return List.of(cambio.getInstant());
        }
        List<ZoneOffset> offset = FUSO.getRules().getValidOffsets(ora);
        if (passoMinuti > cambio.getDuration().abs().toMinutes()) {
            return List.of(ora.toInstant(offset.get(0)));
        }
        return offset.stream().map(ora::toInstant).toList();
    }

    /**
     * Un punto per bucket. I bucket consecutivi di durata pari al passo sono letti
     * con una sola query_range, quelli di durata diversa con una instant query.
     */
    private List<SlaPunto> serie(SlaMetodoDefinizione def, List<Instant> estremi, long stepSeconds) {
        List<SlaPunto> punti = new ArrayList<>();
        int primo = 0;
        while (primo < estremi.size() - 1) {
            int dopo = primo;
            while (dopo < estremi.size() - 1 && durata(estremi, dopo) == stepSeconds) {
                dopo++;
            }
            if (dopo > primo) {
                punti.addAll(puntiRegolari(def, estremi.subList(primo, dopo + 1), stepSeconds));
                primo = dopo;
            } else {
                punti.add(puntoSingolo(def, estremi.get(primo), estremi.get(primo + 1)));
                primo++;
            }
        }
        return punti;
    }

    private static long durata(List<Instant> estremi, int bucket) {
        return Duration.between(estremi.get(bucket), estremi.get(bucket + 1)).getSeconds();
    }

    // Ogni punto e' valutato alla FINE del proprio bucket (increase() guarda
    // indietro di stepSeconds): l'etichetta esposta in SlaPunto.data resta
    // l'inizio del bucket.
    private List<SlaPunto> puntiRegolari(SlaMetodoDefinizione def, List<Instant> estremi, long stepSeconds) {
        Instant queryStart = estremi.get(1);
        Instant queryEnd = estremi.get(estremi.size() - 1);
        String range = stepSeconds + "s";

        Map<Instant, Double> totali = client.queryRange(totaleQuery(def, range), queryStart, queryEnd, stepSeconds);
        Map<Instant, Double> entroSoglia = client.queryRange(
                entroSogliaQuery(def, range), queryStart, queryEnd, stepSeconds);

        List<SlaPunto> punti = new ArrayList<>();
        for (int i = 0; i < estremi.size() - 1; i++) {
            Instant timestampValutazione = estremi.get(i + 1);
            punti.add(costruisciPunto(estremi.get(i), totali.get(timestampValutazione),
                    entroSoglia.get(timestampValutazione)));
        }
        return punti;
    }

    // Bucket di durata diversa dal passo: query dedicata, query_range richiede
    // uno step uniforme.
    private SlaPunto puntoSingolo(SlaMetodoDefinizione def, Instant inizio, Instant fine) {
        String range = Duration.between(inizio, fine).getSeconds() + "s";
        Optional<Double> totale = client.query(totaleQuery(def, range), fine);
        Optional<Double> entroSoglia = client.query(entroSogliaQuery(def, range), fine);
        return costruisciPunto(inizio, totale.orElse(null), entroSoglia.orElse(null));
    }

    private static SlaPunto costruisciPunto(Instant inizioBucket, Double totaleValore, Double entroSogliaValore) {
        SlaPunto punto = new SlaPunto().data(OffsetDateTime.ofInstant(inizioBucket, FUSO));
        Optional<CoppiaValori> coppia = validaCoerenza(Optional.ofNullable(totaleValore),
                Optional.ofNullable(entroSogliaValore), "per il bucket " + inizioBucket);
        if (coppia.isEmpty()) {
            return punto.totale(0L).conformitaOsservata(null);
        }
        long totale = coppia.get().totale();
        long entroSoglia = coppia.get().entroSoglia();
        return punto.totale(totale).conformitaOsservata(totale == 0 ? null : (entroSoglia * 100.0) / totale);
    }

    /**
     * Totale ed entroSoglia vengono da due query indipendenti (istantanee o di
     * range): un esito vuoto e' legittimo solo se ENTRAMBE non hanno un
     * valore (nessun campione in quella finestra). Se ne manca solo una, o se
     * entroSoglia supera il totale, le due risposte non sono coerenti fra
     * loro — non "nessun dato" ma una risposta Prometheus malformata, quindi
     * 502 e non uno zero silenzioso (che produrrebbe conformita' 0% o >100%
     * inventate). Condiviso fra {@link #calcolaKpi} e
     * {@link #costruisciPunto}: stesso rischio, stessa validazione.
     */
    private static Optional<CoppiaValori> validaCoerenza(Optional<Double> totaleValore,
                                                          Optional<Double> entroSogliaValore, String contesto) {
        if (totaleValore.isEmpty() && entroSogliaValore.isEmpty()) {
            return Optional.empty();
        }
        if (totaleValore.isEmpty() || entroSogliaValore.isEmpty()) {
            throw new PrometheusNonRaggiungibileException("Risposta Prometheus incoerente " + contesto
                    + ": solo una delle due serie (totale/entro soglia) ha un valore.", null);
        }
        long totale = Math.round(totaleValore.get());
        long entroSoglia = Math.round(entroSogliaValore.get());
        if (entroSoglia > totale) {
            throw new PrometheusNonRaggiungibileException("Risposta Prometheus incoerente " + contesto
                    + ": entro soglia (" + entroSoglia + ") supera il totale (" + totale + ").", null);
        }
        return Optional.of(new CoppiaValori(totale, entroSoglia));
    }

    private record CoppiaValori(long totale, long entroSoglia) {
    }

    private static void validaPeriodo(LocalDate dataDa, LocalDate dataA) {
        if (dataDa.isAfter(dataA)) {
            throw new BadRequestException("'dataDa' non puo' essere successiva a 'dataA'.");
        }
    }

    private static String totaleQuery(SlaMetodoDefinizione def, String range) {
        return "sum(increase(job:pa_method_seconds:count{metodo=\"" + def.metodo() + "\"}[" + range + "]))";
    }

    // Bucket cumulativo le="2.0": conta le invocazioni ENTRO soglia (Micrometer
    // histogram_bucket standard, preservata cosi' dalla recording rule sul
    // federato), non le violazioni. Il campo di risposta `sopraSoglia` di
    // SlaKpi e' l'opposto (violazioni): si ricava per differenza, non
    // interrogando questo bucket come se fosse gia' "sopraSoglia".
    private static String entroSogliaQuery(SlaMetodoDefinizione def, String range) {
        return "sum(increase(job:pa_method_seconds:count_under_2s{metodo=\"" + def.metodo() + "\"}[" + range + "]))";
    }

    private SlaStato statoPer(double conformitaOsservata) {
        if (conformitaOsservata >= SlaMetodoDefinizione.SOGLIA_PERCENTILE) {
            return SlaStato.OK;
        }
        if (conformitaOsservata >= SOGLIA_WARNING_PERCENTILE) {
            return SlaStato.WARNING;
        }
        return SlaStato.KO;
    }
}
