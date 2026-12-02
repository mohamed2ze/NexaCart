package com.nexacart.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

public final class PostgresLocks {

    private PostgresLocks() {
    }

    public static void awaitTwoOrderLockWaiters(JdbcTemplate jdbcTemplate) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            jdbcTemplate.execute("select pg_stat_clear_snapshot()");
            Integer blocked = jdbcTemplate.queryForObject("""
                    select count(*) from pg_stat_activity
                    where datname = current_database()
                      and wait_event_type = 'Lock'
                      and query ilike '% from orders %for%update%'
                    """, Integer.class);
            if (Integer.valueOf(2).equals(blocked)) {
                return;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(20));
        }
        throw new AssertionError("Both requests must reach the order lock before it is released");
    }
}
