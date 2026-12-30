package it.govpay.console.pendenza;

public record PosizioneListQuery(
        int page,
        int limit,
        String sort,
        Boolean total,
        String cursor,
        String idA2A,
        String identificativoDebitore,
        String numeroAvviso) {
}
