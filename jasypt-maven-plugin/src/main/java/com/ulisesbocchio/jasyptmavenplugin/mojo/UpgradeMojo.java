package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.springframework.beans.BeanUtils;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;

/**
 * Re-encrypts a file that was encrypted with the defaults of an older major version, using the current configuration.
 * The old major version defaults to the last one whose defaults differ from the current ones.
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
@Mojo(name = "upgrade", defaultPhase = LifecyclePhase.PROCESS_RESOURCES)
public class UpgradeMojo extends AbstractReencryptMojo {
    @Parameter(property = "jasypt.plugin.old.major-version", defaultValue = "5")
    private int oldMajorVersion = 5;

    /** {@inheritDoc} */
    @Override
    protected void configure(JasyptEncryptorConfigurationProperties properties) {
        if (oldMajorVersion == 2) {
            upgradeFrom2(properties);
        } else if (oldMajorVersion == 3 || oldMajorVersion == 4 || oldMajorVersion == 5) {
            upgradeFrom4(properties);
        } else {
            throw new RuntimeException("Unrecognised major version " + oldMajorVersion);
        }
    }

    /**
     * Versions 3, 4 and 5 share their defaults. They differ from the current ones in the number of key obtention
     * iterations and in the format of AES-GCM values encrypted with a password, so everything else is taken from the
     * current configuration.
     */
    private void upgradeFrom4(JasyptEncryptorConfigurationProperties properties) {
        BeanUtils.copyProperties(JasyptEncryptorConfigurationProperties.bindConfigProps((ConfigurableEnvironment) getEnvironment()), properties);
        properties.applyDefaultsBeforeVersion6();
    }

    private void upgradeFrom2(JasyptEncryptorConfigurationProperties properties) {
        Environment environment = getEnvironment();

        setIfNotNull(properties::setPassword, environment.getProperty("jasypt.encryptor.password"));
        setIfNotNull(properties::setPrivateKeyFormat, environment.getProperty("jasypt.encryptor.private-key-format", AsymmetricCryptography.KeyFormat.class));
        setIfNotNull(properties::setPrivateKeyString, environment.getProperty("jasypt.encryptor.private-key-string"));
        setIfNotNull(properties::setPrivateKeyLocation, environment.getProperty("jasypt.encryptor.private-key-location"));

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
