package com.ulisesbocchio.jasyptspringbootstarter;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector;
import com.ulisesbocchio.jasyptspringboot.InterceptionMode;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.environment.StandardEncryptableEnvironment;
import com.ulisesbocchio.jasyptspringboot.exception.DecryptionException;
import org.jasypt.encryption.StringEncryptor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmbeddedEncryptedFragmentsTest {

    private static final String GCM_PASSWORD = "synthetic-gcm-test-password";

    private static StringEncryptor gcmEncryptor(String password) {
        SimpleGCMConfig config = new SimpleGCMConfig();
        config.setSecretKeyPassword(password);
        config.setSecretKeyIterations(1000);
        return new SimpleGCMStringEncryptor(config);
    }

    @Test
    void decryptsMultilineEmbeddedFragmentsWhenOptedIn() {
        StringEncryptor encryptor = gcmEncryptor(GCM_PASSWORD);
        String encryptedUser = encryptor.encrypt("synthetic-redis-user");
        String encryptedPassword = encryptor.encrypt("synthetic-redis-pass");
        String encryptedWhole = encryptor.encrypt("synthetic-whole-value");

        String rawConfig = "singleServerConfig:\n"
                + "  address: redis://localhost:6379\n"
                + "  username: ENC(" + encryptedUser + ")\n"
                + "  password: ENC(" + encryptedPassword + ")\n";

        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(StarterConfig.class)
                .web(WebApplicationType.NONE)
                .properties(
                        "spring.config.name=nonexistent-embedded-test",
                        "jasypt.encryptor.gcm-secret-key-password=" + GCM_PASSWORD,
                        "jasypt.encryptor.key-obtention-iterations=1000",
                        "jasypt.encryptor.property.decrypt-embedded=true",
                        "jasypt.encryptor.reset-logging-system=false",
                        "test.whole=ENC(" + encryptedWhole + ")",
                        "spring.redis.redisson.config=" + rawConfig
                )
                .run()) {
            RedissonLikeProperties props = context.getBean(RedissonLikeProperties.class);
            assertThat(context.getEnvironment().getProperty("test.whole")).isEqualTo("synthetic-whole-value");
            assertThat(props.getConfig()).isEqualTo(
                    "singleServerConfig:\n"
                            + "  address: redis://localhost:6379\n"
                            + "  username: synthetic-redis-user\n"
                            + "  password: synthetic-redis-pass\n"
            );
        }
    }

    @Test
    void leavesEmbeddedFragmentsUntouchedByDefault() {
        StringEncryptor encryptor = gcmEncryptor(GCM_PASSWORD);
        String encryptedPassword = encryptor.encrypt("synthetic-redis-pass");
        String rawConfig = "singleServerConfig:\n  password: ENC(" + encryptedPassword + ")\n";

        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(StarterConfig.class)
                .web(WebApplicationType.NONE)
                .properties(
                        "spring.config.name=nonexistent-embedded-test",
                        "jasypt.encryptor.gcm-secret-key-password=" + GCM_PASSWORD,
                        "jasypt.encryptor.key-obtention-iterations=1000",
                        "jasypt.encryptor.reset-logging-system=false",
                        "spring.redis.redisson.config=" + rawConfig
                )
                .run()) {
            assertThat(context.getBean(RedissonLikeProperties.class).getConfig()).isEqualTo(rawConfig);
        }
    }

    @Test
    void supportsCustomDelimitersAndFilterExclusionsWithEmbeddedMode() {
        StringEncryptor encryptor = gcmEncryptor(GCM_PASSWORD);
        String encryptedPassword = encryptor.encrypt("synthetic-redis-pass");

        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(StarterConfig.class)
                .web(WebApplicationType.NONE)
                .properties(
                        "spring.config.name=nonexistent-embedded-test",
                        "jasypt.encryptor.gcm-secret-key-password=" + GCM_PASSWORD,
                        "jasypt.encryptor.key-obtention-iterations=1000",
                        "jasypt.encryptor.property.prefix=ENC@[",
                        "jasypt.encryptor.property.suffix=]",
                        "jasypt.encryptor.property.decrypt-embedded=true",
                        "jasypt.encryptor.property.filter.exclude-names=(?i)^jasypt[._]encryptor[._].*,^literal\\..*",
                        "jasypt.encryptor.reset-logging-system=false",
                        "literal.note=Use ENC@[placeholder] literally",
                        "spring.redis.redisson.config=password: ENC@[" + encryptedPassword + "]"
                )
                .run()) {
            ConfigurableEnvironment env = context.getEnvironment();
            assertThat(env.getProperty("jasypt.encryptor.property.prefix")).isEqualTo("ENC@[");
            assertThat(env.getProperty("literal.note")).isEqualTo("Use ENC@[placeholder] literally");
            assertThat(context.getBean(RedissonLikeProperties.class).getConfig()).isEqualTo("password: synthetic-redis-pass");
        }
    }

    @Test
    void standardEncryptableEnvironmentInvalidatesCacheWhenDecryptEmbeddedChangesAndPreservesCacheOtherwise() {
        StringEncryptor baseEncryptor = gcmEncryptor(GCM_PASSWORD);
        AtomicInteger decryptCalls = new AtomicInteger();
        StringEncryptor countingEncryptor = new StringEncryptor() {
            @Override
            public String encrypt(String message) {
                return baseEncryptor.encrypt(message);
            }

            @Override
            public String decrypt(String encryptedMessage) {
                decryptCalls.incrementAndGet();
                return baseEncryptor.decrypt(encryptedMessage);
            }
        };
        String encryptedPassword = baseEncryptor.encrypt("synthetic-redis-pass");
        String rawConfig = "singleServerConfig:\n  password: ENC(" + encryptedPassword + ")\n";

        StandardEncryptableEnvironment environment = StandardEncryptableEnvironment.builder()
                .encryptor(countingEncryptor)
                .build();
        environment.getPropertySources().addFirst(new MapPropertySource("app", Map.of(
                "spring.redis.redisson.config", rawConfig
        )));

        // Read before enabling decrypt-embedded: cached as raw ciphertext
        assertThat(environment.getProperty("spring.redis.redisson.config")).isEqualTo(rawConfig);
        assertThat(decryptCalls.get()).isZero();

        // Enable decrypt-embedded via a separate source: cache is invalidated and value decrypts
        environment.getPropertySources().addFirst(new MapPropertySource("flag", Map.of(
                "jasypt.encryptor.property.decrypt-embedded", "true"
        )));
        assertThat(environment.getProperty("spring.redis.redisson.config"))
                .isEqualTo("singleServerConfig:\n  password: synthetic-redis-pass\n");
        assertThat(decryptCalls.get()).isEqualTo(1);

        // Adding an unrelated source preserves the cached decrypted value (no extra decryption)
        environment.getPropertySources().addLast(new MapPropertySource("unrelated", Map.of("other.key", "value")));
        assertThat(environment.getProperty("spring.redis.redisson.config"))
                .isEqualTo("singleServerConfig:\n  password: synthetic-redis-pass\n");
        assertThat(decryptCalls.get()).isEqualTo(1);

        // Removing the flag source invalidates the cache and returns raw ciphertext again
        environment.getPropertySources().remove("flag");
        assertThat(environment.getProperty("spring.redis.redisson.config")).isEqualTo(rawConfig);
        assertThat(decryptCalls.get()).isEqualTo(1);
    }

    @Test
    void standardEncryptableEnvironmentProxyModeInvalidatesCacheWhenDecryptEmbeddedChanges() {
        StringEncryptor baseEncryptor = gcmEncryptor(GCM_PASSWORD);
        AtomicInteger decryptCalls = new AtomicInteger();
        StringEncryptor countingEncryptor = new StringEncryptor() {
            @Override
            public String encrypt(String message) {
                return baseEncryptor.encrypt(message);
            }

            @Override
            public String decrypt(String encryptedMessage) {
                decryptCalls.incrementAndGet();
                return baseEncryptor.decrypt(encryptedMessage);
            }
        };
        String encryptedPassword = baseEncryptor.encrypt("synthetic-redis-pass");
        String rawConfig = "singleServerConfig:\n  password: ENC(" + encryptedPassword + ")\n";

        StandardEncryptableEnvironment environment = StandardEncryptableEnvironment.builder()
                .propertySourcesInterceptionMode(InterceptionMode.PROXY)
                .encryptor(countingEncryptor)
                .build();
        environment.getPropertySources().addFirst(new MapPropertySource("app", Map.of(
                "spring.redis.redisson.config", rawConfig
        )));

        assertThat(environment.getProperty("spring.redis.redisson.config")).isEqualTo(rawConfig);
        assertThat(decryptCalls.get()).isZero();

        environment.getPropertySources().addFirst(new MapPropertySource("flag", Map.of(
                "jasypt.encryptor.property.decrypt-embedded", "true"
        )));
        assertThat(environment.getProperty("spring.redis.redisson.config"))
                .isEqualTo("singleServerConfig:\n  password: synthetic-redis-pass\n");
        assertThat(decryptCalls.get()).isEqualTo(1);

        environment.getPropertySources().addLast(new MapPropertySource("unrelated", Map.of("other.key", "value")));
        assertThat(environment.getProperty("spring.redis.redisson.config"))
                .isEqualTo("singleServerConfig:\n  password: synthetic-redis-pass\n");
        assertThat(decryptCalls.get()).isEqualTo(1);

        environment.getPropertySources().replace("flag", new MapPropertySource("flag", Map.of(
                "jasypt.encryptor.property.decrypt-embedded", "false"
        )));
        assertThat(environment.getProperty("spring.redis.redisson.config")).isEqualTo(rawConfig);
        assertThat(decryptCalls.get()).isEqualTo(1);

        // Removing a wrapped source, changing policy, and reattaching the retained wrapper invalidates its stale cache
        org.springframework.core.env.PropertySource<?> retained = environment.getPropertySources().remove("app");
        environment.getPropertySources().replace("flag", new MapPropertySource("flag", Map.of(
                "jasypt.encryptor.property.decrypt-embedded", "true"
        )));
        environment.getPropertySources().addFirst(retained);
        assertThat(environment.getProperty("spring.redis.redisson.config"))
                .isEqualTo("singleServerConfig:\n  password: synthetic-redis-pass\n");
        assertThat(decryptCalls.get()).isEqualTo(2);
    }

    @Test
    void starterRefreshesDecryptEmbeddedSettingFromLiveEnvironmentOnRefreshEvent() {
        StringEncryptor encryptor = gcmEncryptor(GCM_PASSWORD);
        String encryptedPassword = encryptor.encrypt("synthetic-redis-pass");
        String rawConfig = "singleServerConfig:\n  password: ENC(" + encryptedPassword + ")\n";

        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(StarterConfig.class)
                .web(WebApplicationType.NONE)
                .properties(
                        "spring.config.name=nonexistent-embedded-test",
                        "jasypt.encryptor.gcm-secret-key-password=" + GCM_PASSWORD,
                        "jasypt.encryptor.key-obtention-iterations=1000",
                        "jasypt.encryptor.reset-logging-system=false",
                        "spring.redis.redisson.config=" + rawConfig
                )
                .run()) {
            ConfigurableEnvironment env = context.getEnvironment();
            assertThat(env.getProperty("spring.redis.redisson.config")).isEqualTo(rawConfig);

            env.getPropertySources().addFirst(new MapPropertySource("dynamic-flag", Map.of(
                    "jasypt.encryptor.property.decrypt-embedded", "true"
            )));
            context.publishEvent(new EnvironmentChangeEvent(context, Set.of("jasypt.encryptor.property.decrypt-embedded")));

            assertThat(env.getProperty("spring.redis.redisson.config"))
                    .isEqualTo("singleServerConfig:\n  password: synthetic-redis-pass\n");

            env.getPropertySources().remove("dynamic-flag");
            context.publishEvent(new EnvironmentChangeEvent(context, Set.of("jasypt.encryptor.property.decrypt-embedded")));

            assertThat(env.getProperty("spring.redis.redisson.config")).isEqualTo(rawConfig);
        }
    }

    @Test
    void doesNotRescanDecryptedPlaceholderPlaintextContainingEncMarkerInStarterContext() {
        StringEncryptor encryptor = gcmEncryptor(GCM_PASSWORD);
        String encryptedLiteral = encryptor.encrypt("p$1\\2ENC(literal)");
        String encryptedSecond = encryptor.encrypt("synthetic-second-secret");

        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(StarterConfig.class)
                .web(WebApplicationType.NONE)
                .properties(
                        "spring.config.name=nonexistent-embedded-test",
                        "jasypt.encryptor.gcm-secret-key-password=" + GCM_PASSWORD,
                        "jasypt.encryptor.key-obtention-iterations=1000",
                        "jasypt.encryptor.property.decrypt-embedded=true",
                        "jasypt.encryptor.reset-logging-system=false",
                        "stored.secret=ENC(" + encryptedLiteral + ")",
                        "ref.only=password: ${stored.secret}",
                        "ref.mixed=user: ${stored.secret}\npass: ENC(" + encryptedSecond + ")"
                )
                .run()) {
            ConfigurableEnvironment env = context.getEnvironment();
            assertThat(env.getProperty("stored.secret")).isEqualTo("p$1\\2ENC(literal)");
            assertThat(env.getProperty("ref.only")).isEqualTo("password: p$1\\2ENC(literal)");
            assertThat(env.getProperty("ref.mixed")).isEqualTo("user: p$1\\2ENC(literal)\npass: synthetic-second-secret");
        }
    }

    @Test
    void failsDeterministicallyWithWrongPasswordInEmbeddedMode() {
        StringEncryptor encryptor = gcmEncryptor(GCM_PASSWORD);
        String encryptedPassword = encryptor.encrypt("synthetic-redis-pass");

        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(StarterConfig.class)
                .web(WebApplicationType.NONE)
                .properties(
                        "spring.config.name=nonexistent-embedded-test",
                        "jasypt.encryptor.gcm-secret-key-password=wrong-synthetic-password",
                        "jasypt.encryptor.key-obtention-iterations=1000",
                        "jasypt.encryptor.property.decrypt-embedded=true",
                        "jasypt.encryptor.reset-logging-system=false",
                        "test.embedded=password: ENC(" + encryptedPassword + ")"
                )
                .run()) {
            assertThatThrownBy(() -> context.getEnvironment().getProperty("test.embedded"))
                    .isInstanceOf(DecryptionException.class);
        }
    }

    @Test
    void customDetectorBeanFailsExplicitlyWhenDecryptEmbeddedIsEnabled() {
        assertThatThrownBy(() -> {
            try (ConfigurableApplicationContext context = new SpringApplicationBuilder(CustomDetectorConfig.class)
                    .web(WebApplicationType.NONE)
                    .properties(
                            "spring.config.name=nonexistent-embedded-test",
                            "jasypt.encryptor.gcm-secret-key-password=" + GCM_PASSWORD,
                            "jasypt.encryptor.key-obtention-iterations=1000",
                            "jasypt.encryptor.property.decrypt-embedded=true",
                            "jasypt.encryptor.reset-logging-system=false",
                            "test.value=CUSTOM:abc"
                    )
                    .run()) {
                context.getEnvironment().getProperty("test.value");
            }
        }).hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("DefaultPropertyDetector");
    }

    @Configuration
    @EnableAutoConfiguration
    @EnableConfigurationProperties(RedissonLikeProperties.class)
    static class StarterConfig {
    }

    @Configuration
    @EnableAutoConfiguration
    static class CustomDetectorConfig {
        @Bean("encryptablePropertyDetector")
        EncryptablePropertyDetector customDetector() {
            return new EncryptablePropertyDetector() {
                @Override
                public boolean isEncrypted(String property) {
                    return property != null && property.startsWith("CUSTOM:");
                }

                @Override
                public String unwrapEncryptedValue(String property) {
                    return property.substring("CUSTOM:".length());
                }
            };
        }
    }

    @ConfigurationProperties(prefix = "spring.redis.redisson")
    static class RedissonLikeProperties {
        private String config;

        public String getConfig() {
            return config;
        }

        public void setConfig(String config) {
            this.config = config;
        }
    }
}
