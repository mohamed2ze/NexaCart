package com.nexacart.support;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class MonetaryMigrationIntegrationTest extends IntegrationTestBase {

    @Test
    void upgradesAnExistingV1DatabaseWithoutChangingItsAmounts() {
        String schema = "v1_upgrade";
        var configuration = Flyway.configure()
                .dataSource(POSTGRESQL.getJdbcUrl(), POSTGRESQL.getUsername(), POSTGRESQL.getPassword())
                .schemas(schema).defaultSchema(schema).cleanDisabled(true);
        configuration.target("1").load().migrate();
        jdbcTemplate.update("""
                insert into v1_upgrade.users
                (id, email, password_hash, first_name, last_name, role, created_at, updated_at)
                values ('00000000-0000-0000-0000-000000000001', 'upgrade@example.com', 'not-a-real-hash',
                'Upgrade', 'Test', 'CUSTOMER', now(), now())
                """);
        jdbcTemplate.update("""
                insert into v1_upgrade.orders
                (id, user_id, status, subtotal, shipping_cost, discount_amount, total_amount, currency,
                 idempotency_key, recipient_name, shipping_line1, shipping_city, shipping_country,
                 created_at, updated_at)
                values ('00000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001',
                'PENDING', 12.34, 0.00, 0.00, 12.34, 'USD', 'upgrade', 'Recipient', 'Street', 'City', 'Country',
                now(), now())
                """);
        configuration.target("latest").load().migrate();
        assertThat(jdbcTemplate.queryForObject("select total_amount from v1_upgrade.orders", BigDecimal.class))
                .isEqualByComparingTo("12.34");
        assertThat(jdbcTemplate.queryForObject("""
                select numeric_precision from information_schema.columns
                where table_schema = 'v1_upgrade' and table_name = 'orders' and column_name = 'total_amount'
                """, Integer.class)).isEqualTo(18);
        assertThat(configuration.load().info().pending()).isEmpty();
    }
}
