package com.ulisesbocchio.jasyptspringboot.filter;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultLazyPropertyFilterTest {

    private final ConfigurableEnvironment environment = new StandardEnvironment();
    private final DefaultLazyPropertyFilter filter = new DefaultLazyPropertyFilter(environment);
    private final PropertySource<?> source = new MapPropertySource("source", Map.of());

    /**
     * With a custom prefix and an empty suffix, {@code jasypt.encryptor.property.prefix=ENC://} for one, the value
     * of the prefix property itself reads as an encrypted value, and anything that reads every property of the
     * environment would fail on it.
     */
    @Test
    void excludesTheConfigurationOfThisLibraryWhenNoFilterIsConfigured() {
        assertThat(filter.shouldInclude(source, "secret.property")).isTrue();
        assertThat(filter.shouldInclude(source, "jasypt.encryptor.property.prefix")).isFalse();
        assertThat(filter.shouldInclude(source, "jasypt.encryptor.password")).isFalse();
        assertThat(filter.shouldInclude(source, "JASYPT_ENCRYPTOR_PROPERTY_PREFIX")).isFalse();
        assertThat(filter.shouldInclude(source, "jasypt.encryptorial")).isTrue();
        assertThat(filter.shouldInclude(source, "JASYPT_ENCRYPTORIAL")).isTrue();
    }

    /**
     * The encryptable environments use the filter before Spring Boot has added the application's config files
     * to the environment, the same way they use the detector, see issue #380.
     */
    @Test
    void usesTheFilterConfigurationOfAPropertySourceAddedAfterTheFirstUse() {
        assertThat(filter.shouldInclude(source, "secret.property")).isTrue();

        environment.getPropertySources().addLast(new MapPropertySource("application", Map.of(
                "jasypt.encryptor.property.filter.exclude-names", "^secret\\.property$")));

        assertThat(filter.shouldInclude(source, "secret.property")).isFalse();
        assertThat(filter.shouldInclude(source, "other.property")).isTrue();
    }
}
