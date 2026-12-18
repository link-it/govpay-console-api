package it.govpay.console.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockServletContext;

class SessionCookieConfigInitializerTest {

    @Test
    void applicaNomePathEDominioConfigurati() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("server.servlet.session.cookie.name", "GOVPAY_CONSOLE_SESSIONID")
                .withProperty("server.servlet.session.cookie.path", "/govpay-console-api")
                .withProperty("server.servlet.session.cookie.domain", "ente.example.it");
        MockServletContext context = new MockServletContext();

        new SessionCookieConfigInitializer(env).onStartup(context);

        assertThat(context.getSessionCookieConfig().getName()).isEqualTo("GOVPAY_CONSOLE_SESSIONID");
        assertThat(context.getSessionCookieConfig().getPath()).isEqualTo("/govpay-console-api");
        assertThat(context.getSessionCookieConfig().getDomain()).isEqualTo("ente.example.it");
    }

    @Test
    void senzaProprietaLasciaIDefaultDelContainer() {
        MockServletContext context = new MockServletContext();

        new SessionCookieConfigInitializer(new MockEnvironment()).onStartup(context);

        assertThat(context.getSessionCookieConfig().getName()).isNull();
        assertThat(context.getSessionCookieConfig().getPath()).isNull();
        assertThat(context.getSessionCookieConfig().getDomain()).isNull();
    }
}
