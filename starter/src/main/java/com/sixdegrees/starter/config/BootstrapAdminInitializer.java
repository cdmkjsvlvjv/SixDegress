package com.sixdegrees.starter.config;

import com.sixdegrees.sdk.service.AppUserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class BootstrapAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminInitializer.class);

    private final AdminProperties properties;
    private final AppUserService appUserService;

    public BootstrapAdminInitializer(AdminProperties properties, AppUserService appUserService) {
        this.properties = properties;
        this.appUserService = appUserService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.isEnabled()) {
            log.info("Bootstrap admin account is disabled");
            return;
        }
        if (isBlank(properties.getUsername()) || isBlank(properties.getPassword())) {
            log.warn("Bootstrap admin account skipped: username or password is blank");
            return;
        }

        appUserService.createAdminIfAbsent(properties.getUsername(), properties.getPassword());
        log.info("Bootstrap admin account '{}' is ready", properties.getUsername().trim());
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
