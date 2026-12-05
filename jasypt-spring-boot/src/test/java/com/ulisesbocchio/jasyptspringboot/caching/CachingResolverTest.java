package com.ulisesbocchio.jasyptspringboot.caching;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.exception.DecryptionException;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CachingResolverTest {

    private static final EncryptablePropertyFilter INCLUDE_ALL = (source, name) -> true;

    private final Map<String, Object> properties = new HashMap<>();
    private final MapPropertySource source = new MapPropertySource("test", properties);

    @Test
    void resolvesOnceAndServesTheCachedValue() {
        properties.put("key", "raw");
        AtomicInteger calls = new AtomicInteger();
        CachingResolver cachingResolver = new CachingResolver(value -> "resolved-" + calls.incrementAndGet(), INCLUDE_ALL, source);

        assertThat(cachingResolver.resolveProperty("key")).isEqualTo("resolved-1");
        assertThat(cachingResolver.resolveProperty("key")).isEqualTo("resolved-1");
        assertThat(calls).hasValue(1);
    }

    @Test
    void resolvesAgainWhenTheOriginalValueChanges() {
        properties.put("key", "raw");
        CachingResolver cachingResolver = new CachingResolver(value -> "resolved-" + value, INCLUDE_ALL, source);

        assertThat(cachingResolver.resolveProperty("key")).isEqualTo("resolved-raw");
        properties.put("key", "changed");

        assertThat(cachingResolver.resolveProperty("key")).isEqualTo("resolved-changed");
    }

    @Test
    void resolvesAgainAfterRefresh() {
        properties.put("key", "raw");
        AtomicInteger calls = new AtomicInteger();
        CachingResolver cachingResolver = new CachingResolver(value -> "resolved-" + calls.incrementAndGet(), INCLUDE_ALL, source);

        cachingResolver.resolveProperty("key");
        cachingResolver.refresh();

        assertThat(cachingResolver.resolveProperty("key")).isEqualTo("resolved-2");
    }

    @Test
    void doesNotResolveExcludedOrNonStringValues() {
        properties.put("excluded", "raw");
        properties.put("number", 42);
        List<String> seen = new ArrayList<>();
        EncryptablePropertyResolver resolver = value -> {
            seen.add(value);
            return "resolved";
        };
        CachingResolver cachingResolver = new CachingResolver(resolver, (propertySource, name) -> !"excluded".equals(name), source);

        assertThat(cachingResolver.resolveProperty("excluded")).isEqualTo("raw");
        assertThat(cachingResolver.resolveProperty("number")).isEqualTo(42);
        assertThat(cachingResolver.resolveProperty("missing")).isNull();
        assertThat(seen).isEmpty();
    }

    @Test
    void valueReadWhileAnotherPropertyIsBeingResolvedIsNotCached() {
        properties.put("key", "raw");
        AtomicReference<CachingResolver> cachingResolver = new AtomicReference<>();
        AtomicInteger depth = new AtomicInteger();
        List<Object> nestedResults = new ArrayList<>();
        // Stands in for a resolver whose placeholder lookup makes Spring Boot read the same source again,
        // and which hands back the unresolved value to that nested read.
        EncryptablePropertyResolver resolver = value -> {
            if (depth.getAndIncrement() > 0) {
                depth.decrementAndGet();
                return value;
            }
            try {
                nestedResults.add(cachingResolver.get().resolveProperty("key"));
                return "resolved";
            } finally {
                depth.decrementAndGet();
            }
        };
        cachingResolver.set(new CachingResolver(resolver, INCLUDE_ALL, source));

        assertThat(cachingResolver.get().resolveProperty("key")).isEqualTo("resolved");
        assertThat(nestedResults).containsExactly("raw");
        assertThat(cachingResolver.get().resolveProperty("key")).isEqualTo("resolved");
        assertThat(nestedResults).hasSize(1);
    }

    // #397: Spring Cloud reads every property of every source on a refresh, also the ones that the environment
    // never returns because a source of higher precedence has the same property

    @Test
    void overriddenValueThatCannotBeDecryptedIsLeftAsItIs() {
        properties.put("key", "ENC(for another password)");
        Resolver resolver = new Resolver();
        resolver.overridden = true;
        CachingResolver cachingResolver = new CachingResolver(resolver, INCLUDE_ALL, source);

        assertThat(cachingResolver.resolveProperty("key")).isEqualTo("ENC(for another password)");
        assertThat(cachingResolver.resolveProperty("key")).isEqualTo("ENC(for another password)");
        assertThat(resolver.attempts).as("failed decryptions are not repeated").hasValue(1);
        assertThat(resolver.askedAbout).containsOnly(source);
    }

    @Test
    void valueThatCannotBeDecryptedStillFailsWhenNothingOverridesIt() {
        properties.put("key", "ENC(for another password)");
        Resolver resolver = new Resolver();
        CachingResolver cachingResolver = new CachingResolver(resolver, INCLUDE_ALL, source);

        assertThatThrownBy(() -> cachingResolver.resolveProperty("key")).isInstanceOf(DecryptionException.class);
        assertThatThrownBy(() -> cachingResolver.resolveProperty("key")).isInstanceOf(DecryptionException.class);
    }

    @Test
    void valueThatCannotBeDecryptedFailsAgainOnceItIsNoLongerOverridden() {
        properties.put("key", "ENC(for another password)");
        Resolver resolver = new Resolver();
        resolver.overridden = true;
        CachingResolver cachingResolver = new CachingResolver(resolver, INCLUDE_ALL, source);
        cachingResolver.resolveProperty("key");

        resolver.overridden = false;

        assertThatThrownBy(() -> cachingResolver.resolveProperty("key")).isInstanceOf(DecryptionException.class);
    }

    @Test
    void overriddenValueIsDecryptedWhenItCanBe() {
        properties.put("key", "ENC(good)");
        Resolver resolver = new Resolver();
        resolver.overridden = true;
        CachingResolver cachingResolver = new CachingResolver(resolver, INCLUDE_ALL, source);

        assertThat(cachingResolver.resolveProperty("key")).isEqualTo("decrypted");
        assertThat(cachingResolver.resolveProperty("key")).isEqualTo("decrypted");
        assertThat(resolver.attempts).hasValue(1);
        assertThat(resolver.askedAbout).isEmpty();
    }

    @Test
    void failuresOtherThanDecryptionAreNotSwallowed() {
        properties.put("key", "raw");
        EncryptablePropertyResolver resolver = new EncryptablePropertyResolver() {
            @Override
            public String resolvePropertyValue(String value) {
                throw new IllegalStateException("not about decryption");
            }

            @Override
            public boolean isOverridden(PropertySource<?> propertySource, String name) {
                return true;
            }
        };
        CachingResolver cachingResolver = new CachingResolver(resolver, INCLUDE_ALL, source);

        assertThatThrownBy(() -> cachingResolver.resolveProperty("key")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void cachesAgainAfterTheResolverThrows() {
        properties.put("key", "raw");
        AtomicInteger calls = new AtomicInteger();
        EncryptablePropertyResolver resolver = value -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("first attempt fails");
            }
            return "resolved-" + calls.get();
        };
        CachingResolver cachingResolver = new CachingResolver(resolver, INCLUDE_ALL, source);

        assertThatThrownBy(() -> cachingResolver.resolveProperty("key")).isInstanceOf(IllegalStateException.class);
        assertThat(cachingResolver.resolveProperty("key")).isEqualTo("resolved-2");
        assertThat(cachingResolver.resolveProperty("key")).isEqualTo("resolved-2");
        assertThat(calls).hasValue(2);
    }

    /**
     * Decrypts "ENC(good)" and fails on every other value, the way the default resolver fails on a value that was
     * encrypted with another password.
     */
    private static class Resolver implements EncryptablePropertyResolver {
        private final AtomicInteger attempts = new AtomicInteger();
        private final List<PropertySource<?>> askedAbout = new ArrayList<>();
        private boolean overridden;

        @Override
        public String resolvePropertyValue(String value) {
            attempts.incrementAndGet();
            if ("ENC(good)".equals(value)) {
                return "decrypted";
            }
            throw new DecryptionException("Unable to decrypt property", new EncryptionOperationNotPossibleException());
        }

        @Override
        public boolean isOverridden(PropertySource<?> propertySource, String name) {
            askedAbout.add(propertySource);
            return overridden;
        }
    }
}
