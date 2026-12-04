package com.voiceguard.service;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Fixed worker and queue bounds; saturation rejects rather than silently dropping work. */
public final class BoundedAuditExecutor implements AutoCloseable {
    private final ThreadPoolExecutor pool;

    public BoundedAuditExecutor(int workers, int queueCapacity) {
        pool = new ThreadPoolExecutor(workers, workers, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(queueCapacity), new ThreadPoolExecutor.AbortPolicy());
    }

    public <T> CompletableFuture<T> submit(Supplier<T> task) {
        return CompletableFuture.supplyAsync(task, pool);
    }

    @Override public void close() {
        // Finish admitted tasks; reject new submissions during shutdown.
        pool.shutdown();
    }
}
