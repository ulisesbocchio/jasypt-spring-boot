package com.ulisesbocchio.jasyptmavenplugin.encrypt;

import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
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
     * @param majorVersion previous major version ({@code 3}, {@code 4}, {@code 5}, or {@code 6})
     * @param environment current Spring environment supplying keys/passwords
     * @param target properties object to populate
     */
    public static void configure(int majorVersion, ConfigurableEnvironment environment,
            JasyptEncryptorConfigurationProperties target) {
        if (majorVersion == 2) {
            throw new IllegalArgumentException(
                    "old-major-version=2 was removed in 7.0. Use 'reencrypt' with explicit old settings instead "
                            + "(for 2.x passwords: --old-algorithm PBEWithMD5AndDES --old-key-obtention-iterations 1000 "
                            + "--old-iv-generator-classname com.ulisesbocchio.jasyptspringboot.crypto.NoIvGenerator; "
                            + "for 2.x asymmetric keys: --old-asymmetric-algorithm RSA --old-asymmetric-hybrid false "
                            + "--old-asymmetric-strict-hybrid false --old-asymmetric-min-key-bits 0).");
        } else if (majorVersion == 3 || majorVersion == 4 || majorVersion == 5) {
            configureFromBefore6(environment, target);
        } else if (majorVersion == 6) {
            configureFrom6(environment, target);
        } else {
            throw new IllegalArgumentException(
                    "Unrecognised major version " + majorVersion + " (supported: 3, 4, 5, 6)");
        }
    }

    /**
     * Creates and populates a new {@link JasyptEncryptorConfigurationProperties} for {@code majorVersion}.
     *
     * @param majorVersion previous major version ({@code 3}, {@code 4}, {@code 5}, or {@code 6})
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
        properties.applyDefaultsBeforeVersion7();
    }

    private static void configureFromBefore6(ConfigurableEnvironment environment,
            JasyptEncryptorConfigurationProperties properties) {
        BeanUtils.copyProperties(JasyptEncryptorConfigurationProperties.bindConfigProps(environment), properties);
        properties.applyDefaultsBeforeVersion6();
    }
}
