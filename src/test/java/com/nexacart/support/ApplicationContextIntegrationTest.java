package com.nexacart.support;

import org.junit.jupiter.api.Test;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

class ApplicationContextIntegrationTest extends IntegrationTestBase {

    @Autowired
    private Flyway flyway;

    @Test
    void contextStartsAndFlywaySchemaIsValidated() {
        Integer appliedMigrations = jdbcTemplate.queryForObject(
                "select count(*) from flyway_schema_history where success = true",
                Integer.class
        );
        assertThat(appliedMigrations).isGreaterThanOrEqualTo(1);
        assertThat(flyway.info().current()).isNotNull();
        assertThat(flyway.info().current().getState().isApplied()).isTrue();
        assertThat(flyway.info().current().getVersion()).isGreaterThanOrEqualTo(MigrationVersion.fromVersion("2"));
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
        assertThat(jdbcTemplate.queryForList("""
                select table_name from information_schema.tables where table_schema = 'public'
                """, String.class)).contains("users", "carts", "addresses", "inventory", "inventory_transactions",
                        "orders", "order_items", "products", "payments", "reviews", "flyway_schema_history");
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from information_schema.tables where table_schema = 'public'",
                Integer.class
        )).isGreaterThanOrEqualTo(13);
    }
}
