package it.govpay.console.avviso;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

import it.govpay.console.web.NotAcceptableMediaTypeException;

class RichiestaPdfTest {

    private static MockHttpServletRequest accept(String valore) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (valore != null) {
            request.addHeader("Accept", valore);
        }
        return request;
    }

    @ParameterizedTest
    @ValueSource(strings = { "application/pdf", "application/*", "*/*", "application/pdf;q=0.5",
            "text/html, application/pdf;q=0.8",
            "application/json, */*;q=0.1", "", " " })
    void acceptCheAmmetteIlPdf(String valore) {
        assertThatCode(() -> RichiestaPdf.verificaAccept(accept(valore))).doesNotThrowAnyException();
    }

    @Test
    void acceptAssenteAmmetteIlPdf() {
        assertThatCode(() -> RichiestaPdf.verificaAccept(accept(null))).doesNotThrowAnyException();
        assertThatCode(() -> RichiestaPdf.verificaAccept(null)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = { "application/json", "text/plain", "application/pdf;q=0",
            "application/pdf;q=0, */*;q=1", "application/pdf;q=0, application/*", "image/*" })
    void acceptCheEscludeIlPdf(String valore) {
        assertThatThrownBy(() -> RichiestaPdf.verificaAccept(accept(valore)))
                .isInstanceOf(NotAcceptableMediaTypeException.class);
    }
}
