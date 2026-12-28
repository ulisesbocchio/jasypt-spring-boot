package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanNotOfRequiredTypeException;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.core.env.StandardEnvironment;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CryptoSpiBridgeTest {

    @Test
    void defaultLazyEncryptorAcceptsLibraryOwnedCryptoStringEncryptorBean() {
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor customSpi =
                new com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor() {
                    @Override
                    public String encrypt(String message) {
                        return "spi:" + message;
                    }

                    @Override
                    public String decrypt(String encryptedMessage) {
                        if (!encryptedMessage.startsWith("spi:")) {
                            throw new EncryptionException("bad spi prefix");
                        }
                        return encryptedMessage.substring(4);
                    }
                };
        beanFactory.registerSingleton("jasyptStringEncryptor", customSpi);

        DefaultLazyEncryptor lazy = new DefaultLazyEncryptor(
                new StandardEnvironment(), "jasyptStringEncryptor", false, beanFactory);

        assertThat(lazy.encrypt("hello")).isEqualTo("spi:hello");
        assertThat(lazy.decrypt("spi:hello")).isEqualTo("hello");
        assertThatThrownBy(() -> lazy.decrypt("invalid"))
                .isInstanceOf(EncryptionOperationNotPossibleException.class)
                .hasMessageContaining("bad spi prefix")
                .hasCauseInstanceOf(EncryptionException.class);
    }

    @Test
    void defaultLazyEncryptorFailsFastWhenBeanNameHasIncompatibleType() {
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        beanFactory.registerSingleton("jasyptStringEncryptor", "not-an-encryptor");

        DefaultLazyEncryptor lazy = new DefaultLazyEncryptor(
                new StandardEnvironment(), "jasyptStringEncryptor", false, beanFactory);

        assertThatThrownBy(() -> lazy.decrypt("anything"))
                .isInstanceOf(BeanNotOfRequiredTypeException.class);
    }

    @Test
    void adaptersTranslateExceptionsBidirectionally() {
        org.jasypt.encryption.StringEncryptor legacyFailing = new org.jasypt.encryption.StringEncryptor() {
            @Override
            public String encrypt(String message) {
                throw new EncryptionOperationNotPossibleException("legacy-enc-fail");
            }

            @Override
            public String decrypt(String encryptedMessage) {
                throw new EncryptionOperationNotPossibleException("legacy-dec-fail");
            }
        };

        com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor adapted = EncryptorAdapters.fromJasypt(legacyFailing);
        assertThatThrownBy(() -> adapted.encrypt("x"))
                .isInstanceOf(EncryptionException.class)
                .hasMessageContaining("legacy-enc-fail");
        assertThatThrownBy(() -> adapted.decrypt("x"))
                .isInstanceOf(EncryptionException.class)
                .hasMessageContaining("legacy-dec-fail");
    }

    @Test
    void builderSupportsCustomNativeAndLegacyGeneratorsAndValidatesPoolSize() {
        CustomCryptoSaltGenerator.INVOCATIONS.set(0);
        CustomLegacyIvGenerator.INVOCATIONS.set(0);

        JasyptEncryptorConfigurationProperties props = new JasyptEncryptorConfigurationProperties();
        props.setPassword("spi-builder-pass");
        props.setKeyObtentionIterations("1000");
        props.setSaltGeneratorClassname(CustomCryptoSaltGenerator.class.getName());
        props.setIvGeneratorClassname(CustomLegacyIvGenerator.class.getName());

        org.jasypt.encryption.StringEncryptor encryptor = new StringEncryptorBuilder(props, "jasypt.encryptor").build();
        String ct = encryptor.encrypt("builder-spi-secret");
        assertThat(CustomCryptoSaltGenerator.INVOCATIONS.get()).isGreaterThanOrEqualTo(1);
        assertThat(CustomLegacyIvGenerator.INVOCATIONS.get()).isGreaterThanOrEqualTo(1);
        assertThat(encryptor.decrypt(ct)).isEqualTo("builder-spi-secret");
        assertThat(CustomCryptoSaltGenerator.INVOCATIONS.get()).isGreaterThanOrEqualTo(2);
        assertThat(CustomLegacyIvGenerator.INVOCATIONS.get()).isGreaterThanOrEqualTo(2);

        JasyptEncryptorConfigurationProperties badPool = new JasyptEncryptorConfigurationProperties();
        badPool.setPassword("spi-builder-pass");
        badPool.setPoolSize("0");
        assertThatThrownBy(() -> new StringEncryptorBuilder(badPool, "jasypt.encryptor").build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("pool-size");
    }

    public static final class CustomCryptoSaltGenerator implements SaltGenerator {
        static final java.util.concurrent.atomic.AtomicInteger INVOCATIONS = new java.util.concurrent.atomic.AtomicInteger();

        @Override
        public byte[] generateSalt(int lengthBytes) {
            INVOCATIONS.incrementAndGet();
            return "1234567890abcdef".substring(0, lengthBytes).getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public boolean includePlainSaltInEncryptionResults() {
            return false;
        }
    }

    public static final class CustomLegacyIvGenerator implements org.jasypt.iv.IvGenerator {
        static final java.util.concurrent.atomic.AtomicInteger INVOCATIONS = new java.util.concurrent.atomic.AtomicInteger();

        @Override
        public byte[] generateIv(int lengthBytes) {
            INVOCATIONS.incrementAndGet();
            return "fedcba0987654321".substring(0, lengthBytes).getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public boolean includePlainIvInEncryptionResults() {
            return false;
        }
    }
}
