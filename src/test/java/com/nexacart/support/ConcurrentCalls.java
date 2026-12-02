package com.nexacart.support;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Calls proxied services on separate threads/transactions; never use a transactional test. */
public final class ConcurrentCalls {

    private ConcurrentCalls() {
    }

    public static <T> List<Outcome<T>> run(Callable<T> first, Callable<T> second) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> invoke(first, ready, start));
            var b = executor.submit(() -> invoke(second, ready, start));
            try {
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                start.countDown();
                return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
            } finally {
                start.countDown();
                executor.shutdownNow();
            }
        }
    }

    private static <T> Outcome<T> invoke(Callable<T> call, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent test did not start");
        }
        try {
            return new Outcome<>(call.call(), null);
        } catch (Exception ex) {
            return new Outcome<>(null, ex);
        }
    }

    public record Outcome<T>(T value, Exception error) {
    }
}
