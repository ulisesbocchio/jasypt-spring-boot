package com.ulisesbocchio.jasyptspringbootstarter;

import com.ulisesbocchio.jasyptspringboot.annotation.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMByteEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.actuate.autoconfigure.context.properties.ConfigurationPropertiesReportEndpointAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.env.EnvironmentEndpointAutoConfiguration;
import org.springframework.boot.actuate.context.properties.ConfigurationPropertiesReportEndpoint;
import org.springframework.boot.actuate.endpoint.SanitizableData;
import org.springframework.boot.actuate.env.EnvironmentEndpoint;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class ActuatorSanitizerIntegrationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JasyptSpringBootAutoConfiguration.class,
                    EnvironmentEndpointAutoConfiguration.class,
                    ConfigurationPropertiesReportEndpointAutoConfiguration.class));

    @Configuration
    @EnableConfigurationProperties(SampleAppProperties.class)
    static class SamplePropsConfig {
    }

    @ConfigurationProperties(prefix = "sample-app")
    static class SampleAppProperties {
        private String accessToken;
        private String publicLabel;

        public String getAccessToken() {
            return accessToken;
        }

        public void setAccessToken(String accessToken) {
            this.accessToken = accessToken;
        }

        public String getPublicLabel() {
            return publicLabel;
        }

        public void setPublicLabel(String publicLabel) {
            this.publicLabel = publicLabel;
        }
    }

    @Test
    void masksEncryptedPropertiesPlaceholderAliasesAndConfigPropsRelaxedNames() {
        String key = SimpleGCMByteEncryptor.generateBase64EncodedSecretKey();
        SimpleGCMConfig cfg = new SimpleGCMConfig();
        cfg.setSecretKey(key);
        String dsnCipher = new SimpleGCMStringEncryptor(cfg).encrypt("super-secret-dsn-value");
        String tokenCipher = new SimpleGCMStringEncryptor(cfg).encrypt("super-secret-access-token");

        contextRunner
                .withUserConfiguration(SamplePropsConfig.class)
                .withPropertyValues(
                        "jasypt.encryptor.gcm-secret-key-string=" + key,
                        "jasypt.encryptor.algorithm=AES-256-GCM",
                        "jasypt.encryptor.key-obtention-iterations=600000",
                        "jasypt.encryptor.gcm-min-key-bits=256",
                        "management.endpoints.web.exposure.include=env,configprops",
                        "management.endpoint.env.show-values=ALWAYS",
                        "management.endpoint.configprops.show-values=ALWAYS",
                        "app.stripe.dsn=ENC(" + dsnCipher + ")",
                        "app.stripe.alias=${app.stripe.dsn}",
                        "app.stripe.chained=${app.stripe.alias}",
                        "app.cycle.a=${app.cycle.b}",
                        "app.cycle.b=${app.cycle.a}",
                        "sample-app.access-token=ENC(" + tokenCipher + ")",
                        "sample-app.public-label=hello-world",
                        "app.public.label=hello-world"
                )
                .run(context -> {
                    // Runtime environment and @ConfigurationProperties still decrypt normally
                    assertThat(context.getEnvironment().getProperty("app.stripe.dsn"))
                            .isEqualTo("super-secret-dsn-value");
                    assertThat(context.getEnvironment().getProperty("app.stripe.alias"))
                            .isEqualTo("super-secret-dsn-value");
                    assertThat(context.getEnvironment().getProperty("app.stripe.chained"))
                            .isEqualTo("super-secret-dsn-value");
                    SampleAppProperties bound = context.getBean(SampleAppProperties.class);
                    assertThat(bound.getAccessToken()).isEqualTo("super-secret-access-token");
                    assertThat(bound.getPublicLabel()).isEqualTo("hello-world");

                    // Actuator /actuator/env masks direct ENC(...), placeholder aliases, and all jasypt.encryptor.* settings
                    EnvironmentEndpoint endpoint = context.getBean(EnvironmentEndpoint.class);
                    assertThat(endpoint.environmentEntry("app.stripe.dsn").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("app.stripe.alias").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("app.stripe.chained").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("jasypt.encryptor.gcm-secret-key-string").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("jasypt.encryptor.algorithm").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("jasypt.encryptor.key-obtention-iterations").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("jasypt.encryptor.gcm-min-key-bits").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("app.public.label").getProperty().getValue())
                            .isEqualTo("hello-world");

                    // Actuator /actuator/configprops masks kebab-case ENC(...) bound to camelCase accessToken
                    ConfigurationPropertiesReportEndpoint configPropsEndpoint =
                            context.getBean(ConfigurationPropertiesReportEndpoint.class);
                    var descriptor = configPropsEndpoint.configurationPropertiesWithPrefix("sample-app");
                    Map<String, Object> propsMap = descriptor.getContexts().values().iterator().next()
                            .getBeans().values().iterator().next().getProperties();
                    assertThat(propsMap.get("accessToken")).isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(propsMap.get("publicLabel")).isEqualTo("hello-world");

                    // Actuator /actuator/configprops also masks jasypt.encryptor.* encryption configuration
                    var jasyptDescriptor = configPropsEndpoint.configurationPropertiesWithPrefix("jasypt.encryptor");
                    jasyptDescriptor.getContexts().values().forEach(ctxDesc ->
                            ctxDesc.getBeans().values().forEach(beanDesc ->
                                    beanDesc.getProperties().forEach((propName, propValue) -> {
                                        if (propValue instanceof String || propValue instanceof Number || propValue instanceof Boolean) {
                                            assertThat(propValue)
                                                    .as("jasypt.encryptor.%s should be sanitized", propName)
                                                    .isEqualTo(SanitizableData.SANITIZED_VALUE);
                                        }
                                    })));
                });
    }

    @Test
    void respectsSanitizeActuatorOptOut() {
        String key = SimpleGCMByteEncryptor.generateBase64EncodedSecretKey();
        SimpleGCMConfig cfg = new SimpleGCMConfig();
        cfg.setSecretKey(key);
        String ciphertext = new SimpleGCMStringEncryptor(cfg).encrypt("visible-when-disabled");

        contextRunner
                .withPropertyValues(
                        "jasypt.encryptor.gcm-secret-key-string=" + key,
                        "jasypt.encryptor.sanitize-actuator=false",
                        "management.endpoints.web.exposure.include=env",
                        "management.endpoint.env.show-values=ALWAYS",
                        "app.custom.endpoint=ENC(" + ciphertext + ")"
                )
                .run(context -> {
                    assertThat(context.containsBean("jasyptEncryptablePropertySanitizingFunction")).isFalse();
                    EnvironmentEndpoint endpoint = context.getBean(EnvironmentEndpoint.class);
                    assertThat(endpoint.environmentEntry("app.custom.endpoint").getProperty().getValue())
                            .isEqualTo("visible-when-disabled");
                });
    }

    @Configuration
    @EncryptablePropertySource(name = "annotatedTestProps", value = "file:${test.annotated.props.file}")
    static class AnnotatedSourceConfig {
        @Bean
        AtomicInteger decryptCounter() {
            return new AtomicInteger();
        }

        @Bean("jasyptStringEncryptor")
        StringEncryptor countingEncryptor(AtomicInteger decryptCounter) {
            return new StringEncryptor() {
                @Override public String encrypt(String message) { return message; }
                @Override public String decrypt(String encryptedMessage) {
                    return "annotated-" + decryptCounter.incrementAndGet();
                }
            };
        }
    }

    @Test
    void encryptablePropertySourceAnnotationRespectsCacheModeNone(@TempDir Path tempDir) throws Exception {
        Path propsFile = tempDir.resolve("annotated.properties");
        Files.writeString(propsFile, "annotated.secret=ENC(cipher)\n", StandardCharsets.UTF_8);

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JasyptSpringBootAutoConfiguration.class))
                .withUserConfiguration(AnnotatedSourceConfig.class)
                .withPropertyValues(
                        "test.annotated.props.file=" + propsFile.toAbsolutePath(),
                        "jasypt.encryptor.cache-mode=NONE"
                )
                .run(context -> {
                    AtomicInteger counter = context.getBean(AtomicInteger.class);
                    assertThat(context.getEnvironment().getProperty("annotated.secret")).isEqualTo("annotated-1");
                    assertThat(context.getEnvironment().getProperty("annotated.secret")).isEqualTo("annotated-2");
                    assertThat(counter.get()).isEqualTo(2);
                });
    }
}
