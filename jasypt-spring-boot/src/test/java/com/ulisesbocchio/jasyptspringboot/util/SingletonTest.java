package com.ulisesbocchio.jasyptspringboot.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

class SingletonTest {

    private static final long TIMEOUT_SECONDS = 10;

    private final ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "singleton-test");
        // Threads left deadlocked by a failing run must not keep the JVM alive.
        thread.setDaemon(true);
        return thread;
    });

    @AfterEach
    void stopThreads() {
        executor.shutdownNow();
    }

    @Test
    void runsTheSupplierOnceAndKeepsReturningItsResult() {
        AtomicInteger calls = new AtomicInteger();
        Singleton<Object> singleton = new Singleton<>(() -> {
            calls.incrementAndGet();
            return new Object();
        });

        Object first = singleton.get();

        assertSame(first, singleton.get());
        assertSame(first, singleton.get());
        assertEquals(1, calls.get());
    }

    @Test
    void keepsANullResultWithoutRunningTheSupplierAgain() {
        AtomicInteger calls = new AtomicInteger();
        Singleton<Object> singleton = new Singleton<>(() -> {
            calls.incrementAndGet();
            return null;
        });

        assertNull(singleton.get());
        assertNull(singleton.get());
        assertEquals(1, calls.get());
    }

    @Test
    void runsTheSupplierAgainAfterItFailed() {
        AtomicInteger calls = new AtomicInteger();
        Singleton<String> singleton = new Singleton<>(() -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("not ready");
            }
            return "value";
        });

        assertThrows(IllegalStateException.class, singleton::get);
        assertEquals("value", singleton.get());
        assertEquals("value", singleton.get());
        assertEquals(2, calls.get());
    }

    @Test
    void givesEveryThreadTheSameInstanceWhenTheyRaceOnTheFirstCall() throws Exception {
        int threads = 8;
        for (int round = 0; round < 200; round++) {
            Singleton<Object> singleton = new Singleton<>(Object::new);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Object>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    await(start);
                    return singleton.get();
                }));
            }
            start.countDown();

            Object expected = finish(results.get(0));
            for (Future<Object> result : results) {
                assertSame(expected, finish(result));
            }
            assertSame(expected, singleton.get());
        }
    }

    /**
     * The lock order of issue #404, with a plain lock standing in for Spring's singleton lock: one thread owns the
     * lock and then asks for the instance, while another thread is inside the supplier and needs that same lock.
     */
    @Test
    void doesNotDeadlockWhenTheSupplierNeedsALockOwnedByAnotherCaller() throws Exception {
        ReentrantLock lock = new ReentrantLock();
        CountDownLatch lockOwned = new CountDownLatch(1);
        CountDownLatch supplierEntered = new CountDownLatch(1);
        Singleton<Object> singleton = new Singleton<>(() -> {
            supplierEntered.countDown();
            lock.lock();
            try {
                return new Object();
            } finally {
                lock.unlock();
            }
        });

        Future<Object> lockOwner = executor.submit(() -> {
            lock.lock();
            try {
                lockOwned.countDown();
                await(supplierEntered);
                return singleton.get();
            } finally {
                lock.unlock();
            }
        });
        Future<Object> other = executor.submit(() -> {
            await(lockOwned);
            return singleton.get();
        });

        Object fromLockOwner = finish(lockOwner);
        assertSame(fromLockOwner, finish(other));
        assertSame(fromLockOwner, singleton.get());
    }

    private static void await(CountDownLatch latch) throws InterruptedException {
        if (!latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            throw new IllegalStateException("The other thread did not get to the expected point");
        }
    }

    private static <T> T finish(Future<T> future) throws Exception {
        try {
            return future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            return fail("A thread calling Singleton.get() is still blocked after " + TIMEOUT_SECONDS + " seconds");
        }
    }
}
