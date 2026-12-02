package com.nexacart.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/** Validates resolved settings, regardless of profile ordering or environment overrides. */
@Component
public class ProductionGuard implements InitializingBean {

    private final Environment environment;
    private final NexaCartProperties properties;

    public ProductionGuard(Environment environment, NexaCartProperties properties) {
        this.environment = environment;
        this.properties = properties;
    }

    @Override
    public void afterPropertiesSet() {
        if (environment.acceptsProfiles(Profiles.of("prod | production"))) {
            if (properties.getSeed().isEnabled()) {
                throw new IllegalStateException("Production forbids nexacart.seed.enabled=true");
            }
            if (properties.getPayments().isSimulatorEnabled()) {
                throw new IllegalStateException("Production forbids nexacart.payments.simulator-enabled=true");
            }
        }
    }
}
