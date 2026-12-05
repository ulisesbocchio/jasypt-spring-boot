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
