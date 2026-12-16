package it.govpay.console.stazione;

import it.govpay.console.web.UnprocessableEntityException;

/**
 * Validazione e parsing del formato {@code idStazione = {idIntermediario}_{applicationCode}}.
 * La forma (11 cifre, {@code _}, 2 cifre) e' gia' garantita dal pattern
 * dell'OpenAPI, come {@code PATTERN_ID_STAZIONE} del core: qui si controlla che
 * l'{@code idStazione} inizi con {@code idIntermediario + "_"} e che
 * l'{@code applicationCode} sia tra 1 e 99 (01-99). Le violazioni producono 422.
 */
public final class StazioneIdFormat {

    private StazioneIdFormat() {
    }

    public static int applicationCode(String idStazione, String idIntermediario) {
        String prefix = idIntermediario + "_";
        if (!idStazione.startsWith(prefix)) {
            throw new UnprocessableEntityException(
                    "'idStazione' non coerente: previsto formato '" + idIntermediario + "_{applicationCode}'.");
        }
        String suffix = idStazione.substring(prefix.length());
        int applicationCode;
        try {
            applicationCode = Integer.parseInt(suffix);
        } catch (NumberFormatException e) {
            throw new UnprocessableEntityException(
                    "'applicationCode' non numerico in 'idStazione': '" + suffix + "'.");
        }
        if (applicationCode < 1 || applicationCode > 99) {
            throw new UnprocessableEntityException(
                    "'applicationCode' deve essere compreso tra 1 e 99 (trovato " + applicationCode + ").");
        }
        return applicationCode;
    }
}
