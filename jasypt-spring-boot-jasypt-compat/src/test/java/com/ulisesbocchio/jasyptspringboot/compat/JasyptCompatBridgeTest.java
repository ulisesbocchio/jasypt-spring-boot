package com.ulisesbocchio.jasyptspringboot.compat;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.jasypt.encryption.pbe.PooledPBEStringEncryptor;
import org.jasypt.encryption.pbe.config.SimpleStringPBEConfig;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JasyptCompatBridgeTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    com.ulisesbocchio.jasyptspringbootstarter.JasyptSpringBootAutoConfiguration.class,
                    JasyptCompatAutoConfiguration.class));

    @Test
    void adaptersRoundTripAndTranslateExceptionsBothDirections() {
        org.jasypt.encryption.StringEncryptor legacyFailing = new org.jasypt.encryption.StringEncryptor() {
            @Override
            public String encrypt(String message) {
                return "LEG:" + message;
            }

            @Override
            public String decrypt(String encryptedMessage) {
                if ("BAD".equals(encryptedMessage)) {
                    throw new EncryptionOperationNotPossibleException("legacy failure");
                }
                return encryptedMessage.replaceFirst("^LEG:", "");
            }
        };

        StringEncryptor adapted = JasyptCompatAdapters.fromJasypt(legacyFailing);
        assertThat(adapted.encrypt("hello")).isEqualTo("LEG:hello");
        assertThat(adapted.decrypt("LEG:hello")).isEqualTo("hello");
        assertThatThrownBy(() -> adapted.decrypt("BAD"))
                .isInstanceOf(EncryptionException.class)
                .hasCauseInstanceOf(EncryptionOperationNotPossibleException.class);

        org.jasypt.encryption.StringEncryptor backToLegacy = JasyptCompatAdapters.toJasypt(new StringEncryptor() {
            @Override
            public String encrypt(String message) {
                return "NAT:" + message;
            }

            @Override
            public String decrypt(String encryptedMessage) {
                if ("BAD".equals(encryptedMessage)) {
                    throw new EncryptionException("native failure");
                }
                return encryptedMessage.replaceFirst("^NAT:", "");
            }
        });
        assertThat(backToLegacy.encrypt("world")).isEqualTo("NAT:world");
        assertThat(backToLegacy.decrypt("NAT:world")).isEqualTo("world");
        assertThatThrownBy(() -> backToLegacy.decrypt("BAD"))
                .isInstanceOf(EncryptionOperationNotPossibleException.class)
                .hasCauseInstanceOf(EncryptionException.class);
    }

    @Test
    void autoConfigurationBridgesLegacyJasyptStringEncryptorBean() {
        PooledPBEStringEncryptor oracle = createLegacyEncryptor("compat-secret-password");
        String ciphertext = oracle.encrypt("bridged-value");

        contextRunner
                .withUserConfiguration(LegacyBeanConfig.class)
                .withPropertyValues("demo.secret=ENC(" + ciphertext + ")")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getEnvironment().getProperty("demo.secret"))
                            .isEqualTo("bridged-value");
                });
    }

    @Test
    void withoutCompatAutoConfigurationLegacyBeanFailsFastWithIncompatibleEncryptorBeanException() {
        PooledPBEStringEncryptor oracle = createLegacyEncryptor("compat-secret-password");
        String ciphertext = oracle.encrypt("bridged-value");

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        com.ulisesbocchio.jasyptspringbootstarter.JasyptSpringBootAutoConfiguration.class))
                .withUserConfiguration(LegacyBeanConfig.class)
                .withPropertyValues("demo.secret=ENC(" + ciphertext + ")")
                .run(context -> assertThatThrownBy(() -> context.getEnvironment().getProperty("demo.secret"))
                        .isInstanceOf(com.ulisesbocchio.jasyptspringboot.exception.IncompatibleEncryptorBeanException.class)
                        .hasMessageContaining("org.jasypt.encryption.StringEncryptor")
                        .hasMessageContaining("jasypt-spring-boot-jasypt-compat"));
    }

    private static PooledPBEStringEncryptor createLegacyEncryptor(String password) {
        PooledPBEStringEncryptor encryptor = new PooledPBEStringEncryptor();
        SimpleStringPBEConfig config = new SimpleStringPBEConfig();
        config.setPassword(password);
        config.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
        config.setKeyObtentionIterations("1000");
        config.setPoolSize("1");
        config.setSaltGeneratorClassName("org.jasypt.salt.RandomSaltGenerator");
        config.setIvGeneratorClassName("org.jasypt.iv.RandomIvGenerator");
        config.setStringOutputType("base64");
        encryptor.setConfig(config);
        return encryptor;
    }

    @Test
    void autoConfigurationBridgesLegacyJasyptStringEncryptorBeanDeclaredAsObject() {
        PooledPBEStringEncryptor oracle = createLegacyEncryptor("compat-secret-password");
        String ciphertext = oracle.encrypt("bridged-object-value");

        contextRunner
                .withUserConfiguration(AmbiguousLegacyBeanConfig.class)
                .withPropertyValues("demo.secret=ENC(" + ciphertext + ")")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getEnvironment().getProperty("demo.secret"))
                            .isEqualTo("bridged-object-value");
                });
    }

    @Test
    void withoutCompatAutoConfigurationLegacyBeanDeclaredAsObjectFailsFastWithIncompatibleEncryptorBeanException() {
        PooledPBEStringEncryptor oracle = createLegacyEncryptor("compat-secret-password");
        String ciphertext = oracle.encrypt("bridged-object-value");

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        com.ulisesbocchio.jasyptspringbootstarter.JasyptSpringBootAutoConfiguration.class))
                .withUserConfiguration(AmbiguousLegacyBeanConfig.class)
                .withPropertyValues("demo.secret=ENC(" + ciphertext + ")")
                .run(context -> assertThatThrownBy(() -> context.getEnvironment().getProperty("demo.secret"))
                        .isInstanceOf(com.ulisesbocchio.jasyptspringboot.exception.IncompatibleEncryptorBeanException.class)
                        .hasMessageContaining("org.jasypt.encryption.StringEncryptor")
                        .hasMessageContaining("jasypt-spring-boot-jasypt-compat"));
    }

    @Configuration(proxyBeanMethods = false)
    static class LegacyBeanConfig {
        @Bean("jasyptStringEncryptor")
        org.jasypt.encryption.StringEncryptor legacyEncryptor() {
            return createLegacyEncryptor("compat-secret-password");
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class AmbiguousLegacyBeanConfig {
        @Bean("jasyptStringEncryptor")
        @org.springframework.context.annotation.Lazy
        Object legacyEncryptorAsObject() {
            return createLegacyEncryptor("compat-secret-password");
        }
    }
}
