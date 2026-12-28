package com.ulisesbocchio.jasyptmavenplugin.encrypt;

import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeanUtils;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Builds the old-encryptor {@link JasyptEncryptorConfigurationProperties} preset for {@code upgrade} operations
 * shared by the Maven plugin, standalone CLI, and Gradle plugin.
 */
public final class UpgradePresets {

    private static final Logger log = LoggerFactory.getLogger(UpgradePresets.class);
    private static final AtomicBoolean WARNED_V2_DEPRECATION = new AtomicBoolean(false);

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
            if (WARNED_V2_DEPRECATION.compareAndSet(false, true)) {
                if (target.getPassword() != null) {
                    log.warn("old-major-version=2 is deprecated since 6.2.0 and scheduled for removal in 7.0. "
                            + "Upgrade 2.x password-encrypted ciphertexts now, or use 'reencrypt' with explicit "
                            + "PBEWithMD5AndDES / NoIvGenerator / 1000-iteration settings in 7.0+.");
                } else {
                    log.warn("old-major-version=2 is deprecated since 6.2.0 and scheduled for removal in 7.0. "
                            + "Upgrade 2.x asymmetric ciphertexts now, or use 'reencrypt' with explicit "
                            + "old-private-key-* and old-asymmetric-algorithm=RSA settings in 7.0+.");
                }
            }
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
        // If upgrading to opt-in password AES-256-GCM, read existing 6.x values with the legacy PBE algorithm.
        if (StringEncryptorBuilder.isPasswordGcmAlgorithm(properties.getAlgorithm())) {
            properties.setAlgorithm(properties.getPasswordGcmLegacyAlgorithm());
            properties.setPasswordGcmDualRead(false);
        }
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
        if (StringEncryptorBuilder.isPasswordGcmAlgorithm(properties.getAlgorithm())) {
            properties.setAlgorithm(properties.getPasswordGcmLegacyAlgorithm());
            properties.setPasswordGcmDualRead(false);
        }
        properties.applyDefaultsBeforeVersion6();
    }

    private static void configureFrom2(ConfigurableEnvironment environment,
            JasyptEncryptorConfigurationProperties properties) {
        JasyptEncryptorConfigurationProperties bound = JasyptEncryptorConfigurationProperties.bindConfigProps(environment);
        if (bound.getPassword() != null) {
            properties.setPassword(bound.getPassword());
        } else {
            if (bound.getPrivateKeyFormat() != null) {
                properties.setPrivateKeyFormat(bound.getPrivateKeyFormat());
            }
            if (bound.getPrivateKeyString() != null) {
                properties.setPrivateKeyString(bound.getPrivateKeyString());
            }
            if (bound.getPrivateKeyLocation() != null) {
                properties.setPrivateKeyLocation(bound.getPrivateKeyLocation());
            }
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
