package com.ulisesbocchio.jasyptspringbootstarter;

import com.ulisesbocchio.jasyptspringboot.annotation.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMByteEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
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
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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
    @EnableConfigurationProperties({SampleAppProperties.class, JasyptEncryptorConfigurationProperties.class})
    static class SamplePropsConfig {
    }

    @ConfigurationProperties(prefix = "sample-app")
    static class SampleAppProperties {
        private String accessToken;
        private String publicLabel;
        private String directAlias;
        private String nestedAlias;
        private String assembledSecret;
        private List<String> tokens = new ArrayList<>();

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

        public String getDirectAlias() {
            return directAlias;
        }

        public void setDirectAlias(String directAlias) {
            this.directAlias = directAlias;
        }

        public String getNestedAlias() {
            return nestedAlias;
        }

        public void setNestedAlias(String nestedAlias) {
            this.nestedAlias = nestedAlias;
        }

        public String getAssembledSecret() {
            return assembledSecret;
        }

        public void setAssembledSecret(String assembledSecret) {
            this.assembledSecret = assembledSecret;
        }

        public List<String> getTokens() {
            return tokens;
        }

        public void setTokens(List<String> tokens) {
            this.tokens = tokens;
        }
    }

    @Test
    void masksEncryptedPropertiesPlaceholderAliasesNestedAliasesIndexedEnvAndJasyptConfig() {
        String key = SimpleGCMByteEncryptor.generateBase64EncodedSecretKey();
        SimpleGCMConfig cfg = new SimpleGCMConfig();
        cfg.setSecretKey(key);
        SimpleGCMStringEncryptor encryptor = new SimpleGCMStringEncryptor(cfg);
        String dsnCipher = encryptor.encrypt("super-secret-dsn-value");
        String tokenCipher = encryptor.encrypt("super-secret-access-token");
        String vaultCipher = encryptor.encrypt("super-secret-vault-token");
        String indexedCipher = encryptor.encrypt("super-secret-env-list-item");

        List<String> props = new ArrayList<>(List.of(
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
                "profile=prod",
                "vault.prod.token=ENC(" + vaultCipher + ")",
                "sample-app.access-token=ENC(" + tokenCipher + ")",
                "sample-app.direct-alias=${vault.prod.token}",
                "sample-app.nested-alias=${vault.${profile}.token}",
                "app.open=ENC(",
                "app.body=" + dsnCipher,
                "app.close=)",
                "sample-app.assembled-secret=${app.open}${app.body}${app.close}",
                "sample-app.public-label=hello-world",
                "app.public.label=hello-world"
        ));
        // 16-hop and 17-hop chains ending in ENC(...) — both must be masked (fail closed at depth limit)
        for (int i = 0; i < 17; i++) {
            props.add("deep.chain.p" + i + "=${deep.chain.p" + (i + 1) + "}");
        }
        props.add("deep.chain.p17=ENC(" + dsnCipher + ")");

        contextRunner
                .withUserConfiguration(SamplePropsConfig.class)
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().replace(
                        org.springframework.core.env.StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                        new SystemEnvironmentPropertySource(
                                org.springframework.core.env.StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                                Map.of("SAMPLEAPP_TOKENS_0", "ENC(" + indexedCipher + ")"))))
                .withPropertyValues(props.toArray(String[]::new))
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
                    assertThat(bound.getDirectAlias()).isEqualTo("super-secret-vault-token");
                    assertThat(bound.getNestedAlias()).isEqualTo("super-secret-vault-token");
                    assertThat(bound.getAssembledSecret()).isEqualTo("super-secret-dsn-value");
                    assertThat(bound.getTokens()).containsExactly("super-secret-env-list-item");
                    assertThat(bound.getPublicLabel()).isEqualTo("hello-world");

                    // Actuator /actuator/env masks direct ENC(...), aliases, nested aliases, deep chains, and all jasypt.encryptor.* settings
                    EnvironmentEndpoint endpoint = context.getBean(EnvironmentEndpoint.class);
                    assertThat(endpoint.environmentEntry("app.stripe.dsn").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("app.stripe.alias").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("app.stripe.chained").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("sample-app.direct-alias").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("sample-app.nested-alias").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("sample-app.assembled-secret").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("deep.chain.p1").getProperty().getValue())
                            .isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(endpoint.environmentEntry("deep.chain.p0").getProperty().getValue())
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

                    // Actuator /actuator/configprops masks relaxed names, nested aliases, and indexed env list items in properties & inputs
                    ConfigurationPropertiesReportEndpoint configPropsEndpoint =
                            context.getBean(ConfigurationPropertiesReportEndpoint.class);
                    var descriptor = configPropsEndpoint.configurationPropertiesWithPrefix("sample-app");
                    var sampleBean = descriptor.getContexts().values().iterator().next()
                            .getBeans().values().iterator().next();
                    Map<String, Object> propsMap = sampleBean.getProperties();
                    assertThat(propsMap.get("accessToken")).isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(propsMap.get("directAlias")).isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(propsMap.get("nestedAlias")).isEqualTo(SanitizableData.SANITIZED_VALUE);
                    assertThat(propsMap.get("assembledSecret")).isEqualTo(SanitizableData.SANITIZED_VALUE);
                    @SuppressWarnings("unchecked")
                    List<Object> sanitizedTokens = (List<Object>) propsMap.get("tokens");
                    assertThat(sanitizedTokens).containsExactly(SanitizableData.SANITIZED_VALUE);
                    assertThat(propsMap.get("publicLabel")).isEqualTo("hello-world");

                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> tokenInputs = (List<Map<String, Object>>) sampleBean.getInputs().get("tokens");
                    assertThat(tokenInputs).isNotEmpty();
                    assertThat(tokenInputs.get(0).get("value")).isEqualTo(SanitizableData.SANITIZED_VALUE);

                    // Actuator /actuator/configprops also masks JasyptEncryptorConfigurationProperties bean
                    var jasyptDescriptor = configPropsEndpoint.configurationPropertiesWithPrefix("jasypt.encryptor");
                    var jasyptBeans = jasyptDescriptor.getContexts().values().stream()
                            .flatMap(ctxDesc -> ctxDesc.getBeans().values().stream())
                            .toList();
                    assertThat(jasyptBeans).isNotEmpty();
                    jasyptBeans.forEach(beanDesc -> {
                        assertThat(beanDesc.getProperties()).isNotEmpty();
                        beanDesc.getProperties().forEach((propName, propValue) -> {
                            if (propValue instanceof String || propValue instanceof Number || propValue instanceof Boolean) {
                                assertThat(propValue)
                                        .as("jasypt.encryptor.%s should be sanitized", propName)
                                        .isEqualTo(SanitizableData.SANITIZED_VALUE);
                            }
                        });
                    });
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
    void encryptablePropertySourceAnnotationRespectsCacheModeNoneDeclaredInsideAnnotatedFile(@TempDir Path tempDir) throws Exception {
        Path propsFile = tempDir.resolve("annotated.properties");
        Files.writeString(propsFile,
                "jasypt.encryptor.cache-mode=NONE\nannotated.secret=ENC(cipher)\n",
                StandardCharsets.UTF_8);

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JasyptSpringBootAutoConfiguration.class))
                .withUserConfiguration(AnnotatedSourceConfig.class)
                .withPropertyValues("test.annotated.props.file=" + propsFile.toAbsolutePath())
                .run(context -> {
                    AtomicInteger counter = context.getBean(AtomicInteger.class);
                    assertThat(context.getEnvironment().getProperty("annotated.secret")).isEqualTo("annotated-1");
                    assertThat(context.getEnvironment().getProperty("annotated.secret")).isEqualTo("annotated-2");
                    assertThat(counter.get()).isEqualTo(2);
                });
    }
}
