package com.ulisesbocchio.jasyptspringboot.caching;

import com.ulisesbocchio.jasyptspringboot.InterceptionMode;
import com.ulisesbocchio.jasyptspringboot.environment.StandardEncryptableEnvironment;
import com.ulisesbocchio.jasyptspringboot.util.Iterables;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CachingResolverDynamicFilterTest {

    @Test
    void reevaluatesPolicyAndEvictsExcludedValueWithoutChangingRawValue() {
        MapPropertySource source = new MapPropertySource("source", Map.of("secret", "ENC(value)"));
        AtomicBoolean included = new AtomicBoolean(true);
        AtomicInteger calls = new AtomicInteger();
        CachingResolver resolver = new CachingResolver(
                value -> "resolved-" + calls.incrementAndGet(),
                (propertySource, name) -> included.get(), source);

        assertThat(resolver.resolveProperty("secret")).isEqualTo("resolved-1");
        assertThat(resolver.resolveProperty("secret")).isEqualTo("resolved-1");
        included.set(false);
        assertThat(resolver.resolveProperty("secret")).isEqualTo("ENC(value)");
        included.set(true);
        assertThat(resolver.resolveProperty("secret")).isEqualTo("resolved-2");
        assertThat(resolver.resolveProperty("secret")).isEqualTo("resolved-2");
        resolver.refresh();
        assertThat(resolver.resolveProperty("secret")).isEqualTo("resolved-3");
        assertThat(calls).hasValue(3);
    }

    @ParameterizedTest
    @EnumSource(InterceptionMode.class)
    void rebindsDefaultFilterAfterSourceChangesEvenForCachedValue(InterceptionMode mode) {
        AtomicInteger calls = new AtomicInteger();
        StringEncryptor encryptor = new StringEncryptor() {
            @Override
            public String encrypt(String message) {
                return message;
            }

            @Override
            public String decrypt(String encryptedMessage) {
                calls.incrementAndGet();
                return "decoded";
            }
        };
        StandardEncryptableEnvironment environment = StandardEncryptableEnvironment.builder()
                .interceptionMode(mode)
                .encryptor(encryptor)
                .build();
        environment.getPropertySources().addFirst(new MapPropertySource("values", Map.of("secret", "ENC(value)")));

        assertThat(environment.getProperty("secret")).isEqualTo("decoded");
        assertThat(environment.getProperty("secret")).isEqualTo("decoded");
        environment.getPropertySources().addFirst(new MapPropertySource("policy",
                Map.of("jasypt.encryptor.property.filter.exclude-names", "^secret$")));
        assertThat(environment.getProperty("secret")).isEqualTo("ENC(value)");
        environment.getPropertySources().remove("policy");
        assertThat(environment.getProperty("secret")).isEqualTo("decoded");
        assertThat(calls).hasValue(2);
    }

    @Test
    void mapWrapperHonorsDynamicFilterAndGetOrDefaultContract() {
        Map<String, Object> raw = new HashMap<>();
        raw.put("secret", "ENC(value)");
        raw.put("explicitNull", null);
        MapPropertySource source = new MapPropertySource("source", raw);
        AtomicBoolean included = new AtomicBoolean(true);
        CachingResolver resolver = new CachingResolver(
                value -> "ENC(value)".equals(value) ? "decoded" : value,
                (propertySource, name) -> included.get(), source);
        EncryptableMapWrapper map = new EncryptableMapWrapper(resolver);

        assertThat(map.get("secret")).isEqualTo("decoded");
        assertThat(map.getOrDefault("secret", "fallback")).isEqualTo("decoded");
        assertThat(map.getOrDefault("missing", "fallback")).isEqualTo("fallback");
        assertThat(map.getOrDefault("explicitNull", "fallback")).isNull();

        included.set(false);
        assertThat(map.get("secret")).isEqualTo("ENC(value)");
        assertThat(map.getOrDefault("secret", "fallback")).isEqualTo("ENC(value)");
        assertThat(map.entrySet()).anySatisfy(entry -> {
            assertThat(entry.getKey()).isEqualTo("secret");
            assertThat(entry.getValue()).isEqualTo("ENC(value)");
        });
    }

    @Test
    void mapWrapperGetOrDefaultPreservesRelaxedSystemEnvironmentLookup() {
        SystemEnvironmentPropertySource sysEnv = new SystemEnvironmentPropertySource(
                "systemEnvironment", Map.of("MY_PWD", "ENC(value)"));
        CachingResolver resolver = new CachingResolver(
                value -> "ENC(value)".equals(value) ? "decoded" : value,
                (propertySource, name) -> true, sysEnv);
        EncryptableMapWrapper map = new EncryptableMapWrapper(resolver);

        assertThat(map.getOrDefault("my.pwd", "fallback")).isEqualTo("decoded");
        assertThat(map.getOrDefault("missing.key", "fallback")).isEqualTo("fallback");
    }

    @Test
    void reentrantFilterReadingPolicyPropertyDoesNotOverflowStack() {
        MapPropertySource source = new MapPropertySource("source", Map.of(
                "enabled", "true",
                "secret", "ENC(value)"
        ));
        AtomicReference<CachingResolver> ref = new AtomicReference<>();
        CachingResolver resolver = new CachingResolver(
                value -> "ENC(value)".equals(value) ? "decoded" : value,
                (propertySource, name) -> "true".equals(ref.get().resolveProperty("enabled")),
                source);
        ref.set(resolver);

        assertThat(resolver.resolveProperty("enabled")).isEqualTo("true");
        assertThat(resolver.resolveProperty("secret")).isEqualTo("decoded");
        assertThat(resolver.resolveProperty("secret")).isEqualTo("decoded");
    }

    @Test
    void filterCanReadEncryptedPolicyPropertyColdWarmedAndAfterRefresh() {
        MapPropertySource source = new MapPropertySource("source", Map.of(
                "enabled", "ENC(true)",
                "secret", "ENC(value)"
        ));
        AtomicReference<CachingResolver> ref = new AtomicReference<>();
        CachingResolver resolver = new CachingResolver(
                value -> "ENC(true)".equals(value) ? "true" : ("ENC(value)".equals(value) ? "decoded" : value),
                (propertySource, name) -> "enabled".equals(name) || "true".equals(ref.get().resolveProperty("enabled")),
                source);
        ref.set(resolver);

        // Cold read of secret resolves encrypted policy property first.
        assertThat(resolver.resolveProperty("secret")).isEqualTo("decoded");
        // Warmed read succeeds.
        assertThat(resolver.resolveProperty("secret")).isEqualTo("decoded");
        // Post-refresh read succeeds without depending on read order.
        resolver.refresh();
        assertThat(resolver.resolveProperty("secret")).isEqualTo("decoded");
    }

    @Test
    void iterablesFilterSkipsNonMatchingElementsAndSupportsDirectNext() {
        List<Integer> input = List.of(1, 2, 3, 4, 5, 6);
        List<String> collected = new ArrayList<>();
        for (String s : Iterables.decorate(input, Object::toString, n -> n % 2 == 0)) {
            collected.add(s);
        }
        assertThat(collected).containsExactly("2", "4", "6");

        Iterator<Integer> it = Iterables.filter(input, n -> n > 4).iterator();
        assertThat(it.next()).isEqualTo(5);
        assertThat(it.next()).isEqualTo(6);
        assertThatThrownBy(it::next).isInstanceOf(NoSuchElementException.class);
    }
}
