package com.ulisesbocchio.jasyptspringbootstarter;

import com.ulisesbocchio.jasyptspringboot.environment.StandardEncryptableEnvironment;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #380: {@code jasypt.encryptor.property.prefix} and {@code suffix} set in {@code application.properties},
 * an application started with a {@link StandardEncryptableEnvironment}, and properties read from an
 * {@link ApplicationEnvironmentPreparedEvent} listener. The environment is read before Spring Boot loads
 * {@code application.properties}, and the prefix and suffix that were in effect at that point stayed in effect.
 * <p>
 * The encryptor is a stand-in, so the test does not depend on how values are encrypted.
 */
public class EncryptableEnvironmentCustomPrefixSuffixTest {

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

    @Test
    public void prefixAndSuffixFromApplicationPropertiesAreUsedWithTheDefaultProfile() {
        List<String> seenByListener = new ArrayList<>();
        try (ConfigurableApplicationContext context = run(seenByListener)) {
            ConfigurableEnvironment environment = context.getEnvironment();

            assertThat(environment.getActiveProfiles()).isEmpty();
            assertThat(seenByListener).containsExactly("from-application", null);
            assertThat(environment.getProperty("secret.property")).isEqualTo("from-application");
            assertThat(environment.getProperty("plain.property")).isEqualTo("ENC(not-encrypted)");
            assertThat(environment.getProperty("jasypt.encryptor.property.prefix")).isEqualTo("ENC://");
            assertThat(Binder.get(environment).bind("secret.property", String.class).get()).isEqualTo("from-application");
        }
    }

    @Test
    public void prefixAndSuffixFromApplicationPropertiesAreUsedWithAnActiveProfile() {
        List<String> seenByListener = new ArrayList<>();
        try (ConfigurableApplicationContext context = run(seenByListener,
                "--spring.profiles.active=dev", "--secret.argument=ENC://encrypted:from-argument")) {
            ConfigurableEnvironment environment = context.getEnvironment();

            assertThat(environment.getActiveProfiles()).containsExactly("dev");
            assertThat(seenByListener).containsExactly("from-application", "from-profile");
            assertThat(environment.getProperty("secret.property")).isEqualTo("from-application");
            assertThat(environment.getProperty("secret.profile")).isEqualTo("from-profile");
            assertThat(environment.getProperty("secret.argument")).isEqualTo("from-argument");
            assertThat(environment.getProperty("plain.property")).isEqualTo("ENC(not-encrypted)");
            assertThat(Binder.get(environment).bind("secret.profile", String.class).get()).isEqualTo("from-profile");
        }
    }

    /**
     * Spring Boot reads every environment variable when it first looks one up by a relaxed name. With an empty
     * suffix the value of the variable that sets the prefix reads as an encrypted value, and has to be left alone.
     */
    @Test
    public void prefixAndSuffixFromEnvironmentVariablesAreUsedForEnvironmentVariables() throws Exception {
        new EnvironmentVariables(
                "JASYPT_ENCRYPTOR_PROPERTY_PREFIX", "ENC://",
                "JASYPT_ENCRYPTOR_PROPERTY_SUFFIX", "",
                "SECRET_ENVIRONMENT", "ENC://encrypted:from-environment").execute(() -> {
            try (ConfigurableApplicationContext context = run(new ArrayList<>())) {
                ConfigurableEnvironment environment = context.getEnvironment();

                assertThat(environment.getProperty("SECRET_ENVIRONMENT")).isEqualTo("from-environment");
                assertThat(environment.getProperty("secret.environment")).isEqualTo("from-environment");
                assertThat(Binder.get(environment).bind("secret.environment", String.class).get()).isEqualTo("from-environment");
                assertThat(environment.getProperty("secret.property")).isEqualTo("from-application");
                assertThat(environment.getProperty("jasypt.encryptor.property.prefix")).isEqualTo("ENC://");
            }
        });
    }

    private static ConfigurableApplicationContext run(List<String> seenByListener, String... args) {
        List<String> allArgs = new ArrayList<>(List.of(args));
        allArgs.add("--spring.config.location=classpath:/custom-prefix-suffix/");
        return new SpringApplicationBuilder(TestConfig.class)
                .environment(StandardEncryptableEnvironment.builder().encryptor(ENCRYPTOR).build())
                .listeners((ApplicationListener<ApplicationEnvironmentPreparedEvent>) event -> {
                    seenByListener.add(event.getEnvironment().getProperty("secret.property"));
                    seenByListener.add(event.getEnvironment().getProperty("secret.profile"));
                })
                .web(WebApplicationType.NONE)
                .run(allArgs.toArray(new String[0]));
    }

    @Configuration
    static class TestConfig {
    }
}
