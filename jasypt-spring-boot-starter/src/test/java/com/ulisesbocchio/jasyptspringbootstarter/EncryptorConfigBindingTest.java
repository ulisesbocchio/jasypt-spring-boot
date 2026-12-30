package com.ulisesbocchio.jasyptspringbootstarter;

import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.environment.StandardEncryptableEnvironment;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.junit.jupiter.api.extension.ExtendWith;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.jupiter.SystemStub;
import uk.org.webcompere.systemstubs.jupiter.SystemStubsExtension;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression tests for issues #484 (default encryptor does not see
 * {@code jasypt.encryptor.*} from application.yml) and #485 (custom encryptor
 * bean binding from the live environment recurses through wrapped sources).
 */
@ExtendWith(SystemStubsExtension.class)
class EncryptorConfigBindingTest {

    @SystemStub
    private EnvironmentVariables environmentVariables;

    private static final String PASSWORD = "synthetic-password";
    // Non-default on purpose: if algorithm binding is lost, decryption fails.
    private static final String ALGORITHM = "PBEWithMD5AndDES";

    private ConfigurableApplicationContext context;

    @AfterEach
    void closeContext() {
        if (context != null) {
            context.close();
            context = null;
        }
    }

    private static String encryptedHello() {
        JasyptEncryptorConfigurationProperties props = new JasyptEncryptorConfigurationProperties();
        props.setPassword(PASSWORD);
        props.setAlgorithm(ALGORITHM);
        return "ENC(" + new StringEncryptorBuilder(props, "jasypt.encryptor").build().encrypt("hello") + ")";
    }

    private Path writeYml(Path dir, boolean includePassword) throws IOException {
        String yml = (includePassword
                ? "jasypt:\n  encryptor:\n    password: " + PASSWORD + "\n    algorithm: " + ALGORITHM + "\n"
                : "")
                + "some:\n  prop: " + encryptedHello() + "\n";
        Files.writeString(dir.resolve("application.yml"), yml);
        return dir;
    }

    private SpringApplicationBuilder builder(Class<?> config, Path configDir) {
        return new SpringApplicationBuilder(config)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .properties(Map.of("spring.config.location", "file:" + configDir + "/"));
    }

    // #484 as reported: password/algorithm only in application.yml, ENC value in the same file.
    @Test
    void defaultEncryptorReadsSettingsFromApplicationYml(@TempDir Path dir) throws IOException {
        context = builder(Config.class, writeYml(dir, true)).run();
        assertThat(context.getEnvironment().getProperty("some.prop")).isEqualTo("hello");
    }

    // #484 variant: custom encryptable environment installed before config data loads.
    @Test
    void defaultEncryptorReadsSettingsFromApplicationYmlWithCustomEnvironment(@TempDir Path dir) throws IOException {
        context = builder(Config.class, writeYml(dir, true))
                .environment(StandardEncryptableEnvironment.builder().build())
                .run();
        assertThat(context.getEnvironment().getProperty("some.prop")).isEqualTo("hello");
    }

    // #484 variant: the source carrying the encryptor password is added after the
    // EnvCopy snapshot bean was created, but before the first decryption.
    @Test
    void defaultEncryptorSeesPasswordSourceAddedAfterSnapshot(@TempDir Path dir) throws IOException {
        context = builder(LatePasswordConfig.class, writeYml(dir, false)).run();
        assertThat(context.getEnvironment().getProperty("some.prop")).isEqualTo("hello");
    }

    // #485 as reported: custom bean binds jasypt.encryptor.* from the live environment
    // while a wrapped source holds ENC() values.
    @Test
    void customEncryptorBindingLiveEnvironment(@TempDir Path dir) throws IOException {
        context = builder(CustomEagerConfig.class, writeYml(dir, true))
                .initializers(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                        new MapPropertySource("configCenter", Map.of("center.secret", encryptedHello()))))
                .run();
        assertThat(context.getEnvironment().getProperty("center.secret")).isEqualTo("hello");
        assertThat(context.getEnvironment().getProperty("some.prop")).isEqualTo("hello");
    }

    // #485 lazy variant: the custom bean defers binding to first decrypt.
    @Test
    void customLazyEncryptorBindingLiveEnvironment(@TempDir Path dir) throws IOException {
        context = builder(CustomLazyConfig.class, writeYml(dir, true))
                .initializers(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                        new MapPropertySource("configCenter", Map.of("center.secret", encryptedHello()))))
                .run();
        assertThat(context.getEnvironment().getProperty("center.secret")).isEqualTo("hello");
    }


    // #485 variant: ENC() value in an environment variable.
    @Test
    void customLazyEncryptorWithEncryptedEnvironmentVariable(@TempDir Path dir) throws IOException {
        environmentVariables.set("CENTER_SECRET", encryptedHello());
        context = builder(CustomLazyConfig.class, writeYml(dir, true)).run();
        assertThat(context.getEnvironment().getProperty("CENTER_SECRET")).isEqualTo("hello");
    }

    // #485 variant: configuration center installs a composite source holding ENC() values.
    @Test
    void customLazyEncryptorWithCompositeConfigCenterSource(@TempDir Path dir) throws IOException {
        CompositePropertySource composite = new CompositePropertySource("configCenter");
        composite.addPropertySource(new MapPropertySource("centerDoc",
                Map.of("center.secret", encryptedHello())));
        context = builder(CustomLazyConfig.class, writeYml(dir, true))
                .initializers(ctx -> ctx.getEnvironment().getPropertySources().addFirst(composite))
                .run();
        assertThat(context.getEnvironment().getProperty("center.secret")).isEqualTo("hello");
    }

    // #485 variant: proxy interception mode.
    @Test
    void customLazyEncryptorWithProxyPropertySources(@TempDir Path dir) throws IOException {
        Path ymlDir = writeYml(dir, true);
        Files.writeString(ymlDir.resolve("application.yml"),
                Files.readString(ymlDir.resolve("application.yml"))
                        .replace("algorithm: " + ALGORITHM,
                                "algorithm: " + ALGORITHM + "\n    proxy-property-sources: true"));
        context = builder(CustomLazyConfig.class, ymlDir)
                .initializers(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                        new MapPropertySource("configCenter", Map.of("center.secret", encryptedHello()))))
                .run();
        assertThat(context.getEnvironment().getProperty("center.secret")).isEqualTo("hello");
    }

    // #484 variant: early wrapping during environment preparation.
    @Test
    void defaultEncryptorWithEarlyWrapping(@TempDir Path dir) throws IOException {
        Path ymlDir = writeYml(dir, true);
        Files.writeString(ymlDir.resolve("application.yml"),
                Files.readString(ymlDir.resolve("application.yml"))
                        .replace("algorithm: " + ALGORITHM,
                                "algorithm: " + ALGORITHM + "\n    early: true"));
        context = builder(Config.class, ymlDir).run();
        assertThat(context.getEnvironment().getProperty("some.prop")).isEqualTo("hello");
    }

    @Configuration
    @EnableAutoConfiguration
    static class Config {
    }

    @Configuration
    @EnableAutoConfiguration
    static class LatePasswordConfig {
        @Bean
        SmartInitializingSingleton latePasswordSource(ConfigurableEnvironment environment) {
            return () -> environment.getPropertySources().addFirst(new MapPropertySource(
                    "lateConfigCenter",
                    Map.of("jasypt.encryptor.password", PASSWORD,
                            "jasypt.encryptor.algorithm", ALGORITHM)));
        }
    }

    // #484 wiring: plain property reads during startup must not freeze the default
    // detector/filter before a late source publishes custom prefix/suffix settings.
    @Test
    void lateDetectorSettingsAfterStartupReads(@TempDir Path dir) throws IOException {
        String cipher = encryptedHello().substring("ENC(".length(), encryptedHello().length() - 1);
        Files.writeString(dir.resolve("application.yml"), "some:\n  prop: SECRET[" + cipher + "]\n");
        context = builder(LateDetectorConfig.class, dir).run();
        assertThat(context.getEnvironment().getProperty("some.prop")).isEqualTo("hello");
    }

    @Configuration
    @EnableAutoConfiguration
    static class LateDetectorConfig {
        @Bean
        SmartInitializingSingleton lateDetectorSource(ConfigurableEnvironment environment) {
            return () -> environment.getPropertySources().addFirst(new MapPropertySource(
                    "lateConfigCenter",
                    Map.of("jasypt.encryptor.password", PASSWORD,
                            "jasypt.encryptor.algorithm", ALGORITHM,
                            "jasypt.encryptor.property.prefix", "SECRET[",
                            "jasypt.encryptor.property.suffix", "]")));
        }
    }

    @Configuration
    @EnableAutoConfiguration
    static class CustomEagerConfig {
        @Bean("jasyptStringEncryptor")
        StringEncryptor jasyptStringEncryptor(ConfigurableEnvironment environment) {
            return new StringEncryptorBuilder(
                    JasyptEncryptorConfigurationProperties.bindConfigProps(environment), "jasypt.encryptor").build();
        }
    }

    @Configuration
    @EnableAutoConfiguration
    static class CustomLazyConfig {
        @Bean("jasyptStringEncryptor")
        StringEncryptor jasyptStringEncryptor(ConfigurableEnvironment environment) {
            AtomicReference<StringEncryptor> delegate = new AtomicReference<>();
            return new StringEncryptor() {
                private StringEncryptor delegate() {
                    StringEncryptor current = delegate.get();
                    if (current == null) {
                        current = new StringEncryptorBuilder(
                                JasyptEncryptorConfigurationProperties.bindConfigProps(environment),
                                "jasypt.encryptor").build();
                        delegate.set(current);
                    }
                    return current;
                }

                @Override
                public String encrypt(String message) {
                    return delegate().encrypt(message);
                }

                @Override
                public String decrypt(String encryptedMessage) {
                    return delegate().decrypt(encryptedMessage);
                }
            };
        }
    }
}
