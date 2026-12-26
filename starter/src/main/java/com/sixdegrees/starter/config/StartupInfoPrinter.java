package com.sixdegrees.starter.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.boot.web.server.WebServer;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class StartupInfoPrinter implements ApplicationListener<ApplicationReadyEvent> {

    private static final Logger log = LoggerFactory.getLogger(StartupInfoPrinter.class);

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        Environment environment = event.getApplicationContext().getEnvironment();
        int port = resolvePort(event, environment);
        String contextPath = normalizePath(
                environment.getProperty("server.servlet.context-path", "")
        );
        log.info("Service URL  : http://localhost:{}{}", port, contextPath);
    }

    private int resolvePort(ApplicationReadyEvent event, Environment environment) {
        if (event.getApplicationContext() instanceof WebServerApplicationContext) {
            WebServer webServer =
                    ((WebServerApplicationContext) event.getApplicationContext()).getWebServer();
            if (webServer != null) {
                return webServer.getPort();
            }
        }

        Integer localPort = environment.getProperty("local.server.port", Integer.class);
        if (localPort != null) {
            return localPort;
        }
        return environment.getProperty("server.port", Integer.class, 8080);
    }

    private String normalizePath(String path) {
        if (path == null) {
            return "";
        }
        String value = path.trim();
        if (value.isEmpty() || "/".equals(value)) {
            return "";
        }
        if (!value.startsWith("/")) {
            value = "/" + value;
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }
}
