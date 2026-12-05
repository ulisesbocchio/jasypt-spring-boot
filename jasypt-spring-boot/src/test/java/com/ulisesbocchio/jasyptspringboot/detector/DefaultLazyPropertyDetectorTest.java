package com.ulisesbocchio.jasyptspringboot.detector;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultLazyPropertyDetectorTest {

    private final ConfigurableEnvironment environment = new StandardEnvironment();
    private final DefaultLazyPropertyDetector detector = new DefaultLazyPropertyDetector(environment);

    @Test
    void usesTheDefaultPrefixAndSuffixWhenNoneIsConfigured() {
        assertThat(detector.isEncrypted("ENC(value)")).isTrue();
        assertThat(detector.unwrapEncryptedValue("ENC(value)")).isEqualTo("value");
        assertThat(detector.isEncrypted("ENC://value")).isFalse();
    }

    /**
     * The encryptable environments use the detector before Spring Boot has added the application's config files
     * to the environment, see issue #380.
     */
    @Test
    void usesThePrefixAndSuffixOfAPropertySourceAddedAfterTheFirstUse() {
        assertThat(detector.isEncrypted("ENC(value)")).isTrue();

        environment.getPropertySources().addLast(new MapPropertySource("application", Map.of(
                "jasypt.encryptor.property.prefix", "ENC://",
                "jasypt.encryptor.property.suffix", "")));

        assertThat(detector.isEncrypted("ENC://value")).isTrue();
        assertThat(detector.unwrapEncryptedValue("ENC://value")).isEqualTo("value");
        assertThat(detector.isEncrypted("ENC(value)")).isFalse();
    }

    @Test
    void goesBackToTheDefaultsWhenThePropertySourceIsRemoved() {
        environment.getPropertySources().addLast(new MapPropertySource("application", Map.of(
                "jasypt.encryptor.property.prefix", "ENC@[",
                "jasypt.encryptor.property.suffix", "]")));
        assertThat(detector.isEncrypted("ENC@[value]")).isTrue();

        environment.getPropertySources().remove("application");

        assertThat(detector.isEncrypted("ENC@[value]")).isFalse();
        assertThat(detector.isEncrypted("ENC(value)")).isTrue();
    }
}
