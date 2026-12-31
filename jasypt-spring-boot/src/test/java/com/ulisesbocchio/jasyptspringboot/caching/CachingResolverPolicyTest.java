package com.ulisesbocchio.jasyptspringboot.caching;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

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
}
