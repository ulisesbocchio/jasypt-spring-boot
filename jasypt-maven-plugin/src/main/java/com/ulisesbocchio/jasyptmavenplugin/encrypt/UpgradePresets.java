package com.ulisesbocchio.jasyptmavenplugin.encrypt;

import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography;
import org.springframework.beans.BeanUtils;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Builds the old-encryptor {@link JasyptEncryptorConfigurationProperties} preset for {@code upgrade} operations
 * shared by the Maven plugin, standalone CLI, and Gradle plugin.
 */
public final class UpgradePresets {

    private UpgradePresets() {
    }

    /**
     * Populates {@code target} with the defaults of {@code majorVersion} combined with key material from
     * {@code environment}.
     *
     * @param majorVersion previous major version ({@code 2}, {@code 3}, {@code 4}, {@code 5}, or {@code 6})
     * @param environment current Spring environment supplying keys/passwords
     * @param target properties object to populate
     */
    public static void configure(int majorVersion, ConfigurableEnvironment environment,
            JasyptEncryptorConfigurationProperties target) {
        if (majorVersion == 2) {
            configureFrom2(environment, target);
        } else if (majorVersion == 3 || majorVersion == 4 || majorVersion == 5) {
            configureFromBefore6(environment, target);
        } else if (majorVersion == 6) {
            configureFrom6(environment, target);
        } else {
            throw new IllegalArgumentException(
                    "Unrecognised major version " + majorVersion + " (supported: 2, 3, 4, 5, 6)");
        }
    }

    /**
     * Creates and populates a new {@link JasyptEncryptorConfigurationProperties} for {@code majorVersion}.
     *
     * @param majorVersion previous major version ({@code 2}, {@code 3}, {@code 4}, {@code 5}, or {@code 6})
     * @param environment current Spring environment supplying keys/passwords
     * @return populated old-encryptor properties
     */
    public static JasyptEncryptorConfigurationProperties forMajorVersion(int majorVersion,
            ConfigurableEnvironment environment) {
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        configure(majorVersion, environment, properties);
        return properties;
    }

    private static void configureFrom6(ConfigurableEnvironment environment,
            JasyptEncryptorConfigurationProperties properties) {
        BeanUtils.copyProperties(JasyptEncryptorConfigurationProperties.bindConfigProps(environment), properties);
        // 6.x asymmetric defaults: raw RSA without strict/authenticated hybrid enforcement or min key size.
        properties.setAsymmetricAlgorithm("RSA");
        properties.setAsymmetricHybrid(false);
        properties.setAsymmetricStrictHybrid(false);
        properties.setAsymmetricHybridAuthenticated(false);
        properties.setAsymmetricMinKeyBits(0);
    }

    private static void configureFromBefore6(ConfigurableEnvironment environment,
            JasyptEncryptorConfigurationProperties properties) {
        BeanUtils.copyProperties(JasyptEncryptorConfigurationProperties.bindConfigProps(environment), properties);
        properties.applyDefaultsBeforeVersion6();
    }

    private static void configureFrom2(ConfigurableEnvironment environment,
            JasyptEncryptorConfigurationProperties properties) {
        String password = environment.getProperty("jasypt.encryptor.password");
        if (password != null) {
            properties.setPassword(password);
        }
        AsymmetricCryptography.KeyFormat keyFormat =
                environment.getProperty("jasypt.encryptor.private-key-format", AsymmetricCryptography.KeyFormat.class);
        if (keyFormat != null) {
            properties.setPrivateKeyFormat(keyFormat);
        }
        String privateKeyString = environment.getProperty("jasypt.encryptor.private-key-string");
        if (privateKeyString != null) {
            properties.setPrivateKeyString(privateKeyString);
        }
        String privateKeyLocation = environment.getProperty("jasypt.encryptor.private-key-location");
        if (privateKeyLocation != null) {
            properties.setPrivateKeyLocation(privateKeyLocation);
        }

        properties.setAlgorithm("PBEWithMD5AndDES");
        properties.setKeyObtentionIterations("1000");
        properties.setPoolSize("1");
        properties.setProviderName(null);
        properties.setProviderClassName(null);
        properties.setSaltGeneratorClassname("org.jasypt.salt.RandomSaltGenerator");
        properties.setIvGeneratorClassname("org.jasypt.iv.NoIvGenerator");
        properties.setStringOutputType("base64");
    }
}
