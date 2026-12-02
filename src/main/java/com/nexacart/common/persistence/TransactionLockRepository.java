package com.nexacart.common.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** PostgreSQL transaction locks on the same DataSource/connection bound by JpaTransactionManager. */
@Repository
public class TransactionLockRepository {

    private final JdbcTemplate jdbcTemplate;

    public TransactionLockRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void acquire(String key) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("An active transaction is required for an advisory transaction lock");
        }
        // Never use pg_advisory_lock: session locks can leak through pooled connections.
        jdbcTemplate.query("select pg_advisory_xact_lock(hashtextextended(?, 0))",
                statement -> statement.setString(1, key), resultSet -> null);
    }
}
