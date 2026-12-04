package com.voiceguard.service;

import org.junit.jupiter.api.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class BoundedAuditExecutorTest {
    @Test void saturatedQueueRejectsWithoutDroppingAdmittedWork() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = new BoundedAuditExecutor(1, 1)) {
            var first = executor.submit(() -> {
                started.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("timeout");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
                return 1;
            });
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                var second = executor.submit(() -> 2);
                assertThrows(RejectedExecutionException.class, () -> executor.submit(() -> 3));
                release.countDown();
                assertEquals(1, first.get(5, TimeUnit.SECONDS));
                assertEquals(2, second.get(5, TimeUnit.SECONDS));
            } finally { release.countDown(); }
        }
    }
}
