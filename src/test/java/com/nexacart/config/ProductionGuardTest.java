package com.nexacart.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionGuardTest {

    @Test
    void productionRejectsEitherUnsafeSettingRegardlessOfOtherProfiles() {
        for (String production : new String[]{"prod", "production"}) {
            MockEnvironment environment = new MockEnvironment();
            environment.setActiveProfiles(production, "dev");
            var properties = new NexaCartProperties();
            var guard = new ProductionGuard(environment, properties);
            assertThatCode(guard::afterPropertiesSet).doesNotThrowAnyException();
            properties.getSeed().setEnabled(true);
            assertThatThrownBy(guard::afterPropertiesSet).hasMessageContaining("nexacart.seed.enabled");
            properties.getSeed().setEnabled(false);
            properties.getPayments().setSimulatorEnabled(true);
            assertThatThrownBy(guard::afterPropertiesSet).hasMessageContaining("simulator-enabled");
        }
    }

    @Test
    void developmentAllowsSeedAndSimulator() {
        var environment = new MockEnvironment();
        environment.setActiveProfiles("dev");
        var properties = new NexaCartProperties();
        properties.getSeed().setEnabled(true);
        properties.getPayments().setSimulatorEnabled(true);
        assertThatCode(new ProductionGuard(environment, properties)::afterPropertiesSet).doesNotThrowAnyException();
    }
}
