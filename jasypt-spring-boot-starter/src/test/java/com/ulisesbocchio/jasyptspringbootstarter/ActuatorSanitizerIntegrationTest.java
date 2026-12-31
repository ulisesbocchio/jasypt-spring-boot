package com.ulisesbocchio.jasyptspringbootstarter;

import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMByteEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.endpoint.SanitizableData;
import org.springframework.boot.actuate.env.EnvironmentEndpoint;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.actuate.autoconfigure.env.EnvironmentEndpointAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class ActuatorSanitizerIntegrationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JasyptSpringBootAutoConfiguration.class,
                    EnvironmentEndpointAutoConfiguration.class));

    @Test
    void masksEncryptedPropertiesRegardlessOfPropertyNameInActuatorEnv() {
        String key = SimpleGCMByteEncryptor.generateBase64EncodedSecretKey();
        SimpleGCMConfig cfg = new SimpleGCMConfig();
        cfg.setSecretKey(key);
        String ciphertext = new SimpleGCMStringEncryptor(cfg).encrypt("super-secret-dsn-value");

        contextRunner
                .withPropertyValues(
                        "jasypt.encryptor.gcm-secret-key-string=" + key,
                        "management.endpoints.web.exposure.include=env",
                        "management.endpoint.env.show-values=ALWAYS",
                        "app.stripe.dsn=ENC(" + ciphertext + ")",
                        "app.public.label=hello-world"
                )
                .run(context -> {
                    // Runtime environment still decrypts normally
                    assertThat(context.getEnvironment().getProperty("app.stripe.dsn"))
                            .isEqualTo("super-secret-dsn-value");
                    assertThat(context.getEnvironment().getProperty("app.public.label"))
                            .isEqualTo("hello-world");

                    // Actuator /actuator/env masks ENC(...)-backed non-standard key name & jasypt master key,
                    // while leaving normal plaintext properties visible
                    EnvironmentEndpoint endpoint = context.getBean(EnvironmentEndpoint.class);
                    EnvironmentEndpoint.EnvironmentEntryDescriptor secretEntry = endpoint.environmentEntry("app.stripe.dsn");
                    assertThat(secretEntry.getProperty().getValue()).isEqualTo(SanitizableData.SANITIZED_VALUE);

                    EnvironmentEndpoint.EnvironmentEntryDescriptor keyEntry = endpoint.environmentEntry("jasypt.encryptor.gcm-secret-key-string");
                    assertThat(keyEntry.getProperty().getValue()).isEqualTo(SanitizableData.SANITIZED_VALUE);

                    EnvironmentEndpoint.EnvironmentEntryDescriptor publicEntry = endpoint.environmentEntry("app.public.label");
                    assertThat(publicEntry.getProperty().getValue()).isEqualTo("hello-world");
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
}
