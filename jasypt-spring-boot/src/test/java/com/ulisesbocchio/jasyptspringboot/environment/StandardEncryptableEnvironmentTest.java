package com.ulisesbocchio.jasyptspringboot.environment;

import com.ulisesbocchio.jasyptspringboot.InterceptionMode;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;

import java.time.Duration;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * The environment is read while it is still being populated: Spring Boot adds the application's config files to it
 * well after the first property has been looked up.
 */
class StandardEncryptableEnvironmentTest {

    private static final StringEncryptor ENCRYPTOR = new StringEncryptor() {
        @Override
        public String encrypt(String message) {
            return "encrypted:" + message;
        }

        @Override
        public String decrypt(String encryptedMessage) {
            assertThat(encryptedMessage).startsWith("encrypted:");
            return encryptedMessage.substring("encrypted:".length());
        }
    };

    static Stream<Arguments> interceptionModes() {
        return Stream.of(InterceptionMode.values())
                .flatMap(mode -> Stream.of(InterceptionMode.values()).map(sourcesMode -> Arguments.of(mode, sourcesMode)));
    }

    /**
     * Issue #380: with the prefix and suffix in a config file, nothing was decrypted once a property had been read
     * before that file was added.
     */
    @ParameterizedTest(name = "property sources: {0}, list of property sources: {1}")
    @MethodSource("interceptionModes")
    void customPrefixAndSuffixConfiguredInASourceAddedAfterTheFirstRead(InterceptionMode mode, InterceptionMode sourcesMode) {
        StandardEncryptableEnvironment environment = environment(mode, sourcesMode);
        MutablePropertySources sources = environment.getPropertySources();
        sources.addFirst(new MapPropertySource("commandLineArgs", Map.of(
                "spring.profiles.active", "dev",
                "secret.argument", "ENC://encrypted:from-argument")));
        assertThat(environment.getProperty("spring.profiles.active")).isEqualTo("dev");

        sources.addLast(new MapPropertySource("application-dev", Map.of(
                "secret.profile", "ENC://encrypted:from-profile")));
        sources.addLast(new MapPropertySource("application", Map.of(
                "jasypt.encryptor.property.prefix", "ENC://",
                "jasypt.encryptor.property.suffix", "",
                "secret.property", "ENC://encrypted:from-application",
                "plain.property", "ENC(not-encrypted)")));

        assertThat(environment.getProperty("secret.property")).isEqualTo("from-application");
        assertThat(environment.getProperty("secret.profile")).isEqualTo("from-profile");
        assertThat(environment.getProperty("secret.argument")).isEqualTo("from-argument");
        assertThat(environment.getProperty("plain.property")).isEqualTo("ENC(not-encrypted)");
        assertThat(Binder.get(environment).bind("secret", Secret.class).get())
                .isEqualTo(new Secret("from-application", "from-profile", "from-argument"));
    }

    @ParameterizedTest(name = "property sources: {0}, list of property sources: {1}")
    @MethodSource("interceptionModes")
    void filterConfiguredInASourceAddedAfterTheFirstRead(InterceptionMode mode, InterceptionMode sourcesMode) {
        StandardEncryptableEnvironment environment = environment(mode, sourcesMode);
        MutablePropertySources sources = environment.getPropertySources();
        sources.addFirst(new MapPropertySource("commandLineArgs", Map.of("spring.profiles.active", "dev")));
        assertThat(environment.getProperty("spring.profiles.active")).isEqualTo("dev");

        sources.addLast(new MapPropertySource("application", Map.of(
                "jasypt.encryptor.property.filter.exclude-names", "^excluded\\..*",
                "secret.property", "ENC(encrypted:from-application)",
                "excluded.property", "ENC(encrypted:left-alone)")));

        assertThat(environment.getProperty("secret.property")).isEqualTo("from-application");
        assertThat(environment.getProperty("excluded.property")).isEqualTo("ENC(encrypted:left-alone)");
    }

    /**
     * Spring Boot moves property sources around by removing and adding them again, and looks at the type of what
     * it gets back. On a proxied source {@code getDelegate()} returned the proxy itself, which never ended.
     */
    @ParameterizedTest(name = "property sources: {0}")
    @EnumSource(InterceptionMode.class)
    void removeGivesBackTheOriginalPropertySource(InterceptionMode mode) {
        StandardEncryptableEnvironment environment = environment(mode, InterceptionMode.WRAPPER);
        MutablePropertySources sources = environment.getPropertySources();
        MapPropertySource original = new MapPropertySource("applicationInfo", Map.of("secret.property", "ENC(encrypted:secret)"));
        sources.addLast(original);
        assertThat(environment.getProperty("secret.property")).isEqualTo("secret");

        PropertySource<?> removed = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> sources.remove("applicationInfo"));

        assertThat(removed).isSameAs(original);
        assertThat(environment.getProperty("secret.property")).isNull();
        sources.addLast(removed);
        assertThat(environment.getProperty("secret.property")).isEqualTo("secret");
    }

    private static StandardEncryptableEnvironment environment(InterceptionMode mode, InterceptionMode sourcesMode) {
        return StandardEncryptableEnvironment.builder()
                .interceptionMode(mode)
                .propertySourcesInterceptionMode(sourcesMode)
                .encryptor(ENCRYPTOR)
                .build();
    }

    record Secret(String property, String profile, String argument) {
    }
}
