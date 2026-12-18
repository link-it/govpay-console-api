package it.govpay.console.web;

import org.springframework.boot.web.servlet.ServletContextInitializer;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import jakarta.servlet.ServletContext;
import jakarta.servlet.SessionCookieConfig;

/**
 * Applica nome, path e dominio del cookie di sessione
 * ({@code server.servlet.session.cookie.name}, {@code .path}, {@code .domain})
 * anche nel deploy war su Tomcat esterno (issue #183).
 *
 * <p>Con il jar Spring Boot li applica gia' al Tomcat embedded; nel war le
 * proprieta' {@code server.*} sono ignorate e il cookie si chiamerebbe sempre
 * {@code JSESSIONID}. Il {@code sessionCookieName} del {@code context.xml} di
 * Tomcat, se presente, prevale su questi valori: con il war si usano le
 * proprieta'.
 */
@Component
public class SessionCookieConfigInitializer implements ServletContextInitializer {

    private final Environment environment;

    public SessionCookieConfigInitializer(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void onStartup(ServletContext servletContext) {
        SessionCookieConfig config = servletContext.getSessionCookieConfig();
        String nome = environment.getProperty("server.servlet.session.cookie.name");
        if (StringUtils.hasText(nome)) {
            config.setName(nome);
        }
        String path = environment.getProperty("server.servlet.session.cookie.path");
        if (StringUtils.hasText(path)) {
            config.setPath(path);
        }
        String dominio = environment.getProperty("server.servlet.session.cookie.domain");
        if (StringUtils.hasText(dominio)) {
            config.setDomain(dominio);
        }
    }
}
