package com.ulisesbocchio.jasyptspringboot.caching;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class CachingResolverPolicyTest {

    @Test
    void ttlModeExpiresEntriesDeterministicallyWithoutSleep() {
        MapPropertySource source = new MapPropertySource("test", Map.of("secret.prop", "ENC(abc)"));
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        AtomicInteger invocations = new AtomicInteger();

        CachingResolver resolver = new CachingResolver(
                v -> "decrypted-" + invocations.incrementAndGet(),
                (s, n) -> true,
                source,
                CachePolicy.ttl(Duration.ofSeconds(30)),
                clock::get);

        assertThat(resolver.resolveProperty("secret.prop")).isEqualTo("decrypted-1");
        clock.addAndGet(Duration.ofSeconds(29).toNanos());
        assertThat(resolver.resolveProperty("secret.prop")).isEqualTo("decrypted-1");
        assertThat(invocations.get()).isEqualTo(1);

        // Advance past 30s TTL -> re-decrypts
        clock.addAndGet(Duration.ofSeconds(2).toNanos());
        assertThat(resolver.resolveProperty("secret.prop")).isEqualTo("decrypted-2");
        assertThat(invocations.get()).isEqualTo(2);
    }

    @Test
    void ttlModeProactivelyEvictsExpiredEntriesWithoutFurtherLookups() throws Exception {
        MapPropertySource source = new MapPropertySource("test", Map.of("secret.prop", "ENC(abc)"));
        CachingResolver resolver = new CachingResolver(
                v -> "sensitive-plaintext",
                (s, n) -> true,
                source,
                CachePolicy.ttl(Duration.ofMillis(40)));

        assertThat(resolver.resolveProperty("secret.prop")).isEqualTo("sensitive-plaintext");

        long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (resolver.cacheSize() > 0 && System.nanoTime() < deadline) {
            Thread.sleep(15);
        }
        assertThat(resolver.cacheSize()).isZero();
    }

    @Test
    void concurrentSwitchFromMemoryToNoneNeverLeavesPlaintextInCache() throws Exception {
        MapPropertySource source = new MapPropertySource("test", Map.of("secret.prop", "ENC(abc)"));
        AtomicReference<CachePolicy> policyRef = new AtomicReference<>(CachePolicy.memory());
        CountDownLatch inFlightStarted = new CountDownLatch(1);
        CountDownLatch releaseInFlight = new CountDownLatch(1);
        AtomicInteger callCount = new AtomicInteger();

        CachingResolver resolver = new CachingResolver(
                v -> {
                    int n = callCount.incrementAndGet();
                    if (n == 1) {
                        inFlightStarted.countDown();
                        try {
                            if (!releaseInFlight.await(5, TimeUnit.SECONDS)) {
                                throw new AssertionError("Timed out waiting for policy switch release");
                            }
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError("Interrupted waiting for policy switch release", e);
                        }
                    }
                    return "plaintext-" + n;
                },
                (s, n) -> true,
                source,
                CachePolicy.dynamic(policyRef::get));

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Object> firstLookup = pool.submit(() -> resolver.resolveProperty("secret.prop"));
            assertThat(inFlightStarted.await(5, TimeUnit.SECONDS)).isTrue();

            // Switch policy to NONE while first lookup is in flight and run a second lookup under NONE
            policyRef.set(CachePolicy.none());
            assertThat(resolver.resolveProperty("secret.prop")).isEqualTo("plaintext-2");

            // Allow first lookup (which started under MEMORY) to finish -> must NOT populate cache!
            releaseInFlight.countDown();
            assertThat(firstLookup.get(5, TimeUnit.SECONDS)).isEqualTo("plaintext-1");
            assertThat(resolver.cacheSize()).isZero();
        } finally {
            pool.shutdownNow();
        }
    }
}
