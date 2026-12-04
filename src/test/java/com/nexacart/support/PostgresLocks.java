package com.nexacart.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

public final class PostgresLocks {

    private PostgresLocks() {
    }

    public static void awaitTwoOrderLockWaiters(JdbcTemplate jdbcTemplate) {
        awaitTwoLockWaiters(jdbcTemplate, "% from orders %for%update%", "the order lock");
    }

    public static void awaitTwoReviewInsertWaiters(JdbcTemplate jdbcTemplate) {
        awaitTwoLockWaiters(jdbcTemplate, "%insert into reviews %", "the review insert");
    }

    private static void awaitTwoLockWaiters(JdbcTemplate jdbcTemplate, String queryPattern, String operation) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            jdbcTemplate.execute("select pg_stat_clear_snapshot()");
            Integer blocked = jdbcTemplate.queryForObject("""
                    select count(*) from pg_stat_activity
                    where datname = current_database()
                      and wait_event_type = 'Lock'
                      and query ilike ?
                    """, Integer.class, queryPattern);
            if (Integer.valueOf(2).equals(blocked)) {
                return;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(20));
        }
        throw new AssertionError("Both requests must reach " + operation + " before the lock is released");
    }
}
