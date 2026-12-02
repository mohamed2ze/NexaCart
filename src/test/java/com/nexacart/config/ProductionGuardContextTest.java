package com.nexacart.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

class ProductionGuardContextTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(GuardConfiguration.class);

    @Test
    void resolvedProductionDefaultsStartAndSeederIsExcludedEvenWithDevActive() {
        for (String profiles : new String[]{"prod", "production", "prod,dev", "dev,production"}) {
            runner.withPropertyValues("spring.profiles.active=" + profiles,
                    "nexacart.seed.enabled=false", "nexacart.payments.simulator-enabled=false")
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThat(context).hasSingleBean(ProductionGuard.class);
                        assertThat(context).doesNotHaveBean(DevDataSeeder.class);
                    });
        }
        runner.withPropertyValues("spring.profiles.active=prod").run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void startupRejectsProductionSeedAndSimulatorOverrides() {
        runner.withPropertyValues("spring.profiles.active=prod,dev", "nexacart.seed.enabled=true")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().hasRootCauseMessage("Production forbids nexacart.seed.enabled=true"));
        runner.withPropertyValues("spring.profiles.active=production",
                "nexacart.payments.simulator-enabled=true")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasRootCauseMessage("Production forbids nexacart.payments.simulator-enabled=true"));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(NexaCartProperties.class)
    @Import({ProductionGuard.class, DevDataSeeder.class})
    static class GuardConfiguration {
    }
}
