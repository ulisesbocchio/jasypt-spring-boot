package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.encryptor.KeyDerivationDefaults;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography;
import lombok.extern.slf4j.Slf4j;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.encryption.pbe.PooledPBEStringEncryptor;
import org.jasypt.encryption.pbe.config.SimpleStringPBEConfig;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;

import java.util.function.Supplier;

/**
 * <p>StringEncryptorBuilder class.</p>
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
@Slf4j
public class StringEncryptorBuilder {
    private final JasyptEncryptorConfigurationProperties configProps;

    private final String propertyPrefix;

    /**
     * <p>Constructor for StringEncryptorBuilder.</p>
     *
     * @param configProps a {@link com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties} object
     * @param propertyPrefix a {@link java.lang.String} object
     */
    public StringEncryptorBuilder(JasyptEncryptorConfigurationProperties configProps, String propertyPrefix) {
        this.configProps = configProps;
        this.propertyPrefix = propertyPrefix;
    }

    /**
     * <p>build.</p>
     *
     * @return a {@link org.jasypt.encryption.StringEncryptor} object
     */
    public StringEncryptor build() {
        if (isPBEConfig()) {
            return createPBEDefault();
        } else if (isAsymmetricConfig()) {
            return createAsymmetricDefault();
        } else if (isGCMConfig()) {
            return createGCMDefault();
        } else {
            throw new IllegalStateException("either '" + propertyPrefix + ".password', one of ['" + propertyPrefix + ".private-key-string', '" + propertyPrefix + ".private-key-location'] for asymmetric encryption, or one of ['" + propertyPrefix + ".gcm-secret-key-string', '" + propertyPrefix + ".gcm-secret-key-location', '" + propertyPrefix + ".gcm-secret-key-password'] for AES/GCM encryption must be provided for Password-based or Asymmetric encryption");
        }
    }

    private boolean isGCMConfig() {
        return configProps.getGcmSecretKeyString() != null || configProps.getGcmSecretKeyLocation() !=null || configProps.getGcmSecretKeyPassword() != null;
    }

    private boolean isPBEConfig() {
        return configProps.getPassword() != null;
    }

    private boolean isAsymmetricConfig() {
        return configProps.getPrivateKeyString() != null || configProps.getPrivateKeyLocation() != null || configProps.getPublicKeyString() != null || configProps.getPublicKeyLocation() != null;
    }

    private StringEncryptor createGCMDefault() {
        SimpleGCMConfig config = new SimpleGCMConfig();
//        config.setAlgorithm(get(configProps::getAlgorithm, propertyPrefix + ".algorithm", "AES/GCM/NoPadding"));
        config.setSecretKey(get(configProps::getGcmSecretKeyString, propertyPrefix + ".gcm-secret-key-string", null));
        config.setSecretKeyLocation(get(configProps::getGcmSecretKeyLocation, propertyPrefix + ".gcm-secret-key-location", null));
        config.setSecretKeyPassword(get(configProps::getGcmSecretKeyPassword, propertyPrefix + ".gcm-secret-key-password", null));
        config.setSecretKeySalt(get(configProps::getGcmSecretKeySalt, propertyPrefix + ".gcm-secret-key-salt", null));
        config.setSecretKeyAlgorithm(get(configProps::getGcmSecretKeyAlgorithm, propertyPrefix + ".gcm-secret-key-algorithm", "PBKDF2WithHmacSHA256"));
        config.setProviderName(get(configProps::getProviderName, propertyPrefix + ".provider-name", null));
        config.setProviderClassName(get(configProps::getProviderClassName, propertyPrefix + ".provider-class-name", null));
        Integer iterations = configProps.getKeyObtentionIterationsInt();
        if (config.getSecretKeyPassword() != null) {
            if (configProps.getGcmMaxDecryptionIterations() != null && !configProps.getGcmMaxDecryptionIterations().trim().isEmpty()) {
                config.setMaxDecryptionIterations(Integer.parseInt(configProps.getGcmMaxDecryptionIterations().trim()));
            }
            if (configProps.getGcmDerivedKeyCacheSize() != null) {
                config.setDerivedKeyCacheSize(configProps.getGcmDerivedKeyCacheSize());
            }
            config.setSecretKeyIterations(getIterations(iterations, config.getSecretKeyAlgorithm()));
            if (Boolean.TRUE.equals(configProps.getGcmLegacyDecryption())) {
                config.setLegacyDecryption(true);
                config.setLegacySecretKeyIterations(iterations != null ? iterations : KeyDerivationDefaults.LEGACY_ITERATIONS);
                log.warn("{}.gcm-legacy-decryption is enabled: values encrypted before version 6.0 are decrypted with {} and {} iterations. Re-encrypt them and remove this setting",
                        propertyPrefix,
                        config.getSecretKeySalt() != null ? "the salt in " + propertyPrefix + ".gcm-secret-key-salt" : "an all-zero salt",
                        config.getLegacySecretKeyIterations());
            }
        }
        config.setIvGeneratorClassName(get(configProps::getIvGeneratorClassname, propertyPrefix + ".iv-generator-classname", "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator"));
        return new SimpleGCMStringEncryptor(config);
    }

    private StringEncryptor createAsymmetricDefault() {
        SimpleAsymmetricConfig config = new SimpleAsymmetricConfig();
        config.setPrivateKey(get(configProps::getPrivateKeyString, propertyPrefix + ".private-key-string", null));
        config.setPrivateKeyLocation(get(configProps::getPrivateKeyLocation, propertyPrefix + ".private-key-location", null));
        config.setPrivateKeyFormat(get(configProps::getPrivateKeyFormat, propertyPrefix + ".private-key-format", AsymmetricCryptography.KeyFormat.DER));
        config.setPublicKey(get(configProps::getPublicKeyString, propertyPrefix + ".public-key-string", null));
        config.setPublicKeyLocation(get(configProps::getPublicKeyLocation, propertyPrefix + ".public-key-location", null));
        config.setPublicKeyFormat(get(configProps::getPublicKeyFormat, propertyPrefix + ".public-key-format", AsymmetricCryptography.KeyFormat.DER));
        config.setAlgorithm(get(configProps::getAsymmetricAlgorithm, propertyPrefix + ".asymmetric-algorithm", "RSA"));
        config.setHybrid(get(configProps::isAsymmetricHybrid, propertyPrefix + ".asymmetric-hybrid", false));
        config.setStrictHybrid(get(configProps::isAsymmetricStrictHybrid, propertyPrefix + ".asymmetric-strict-hybrid", false));
        config.setHybridAuthenticatedEnvelope(get(configProps::isAsymmetricHybridAuthenticated, propertyPrefix + ".asymmetric-hybrid-authenticated", false));
        config.setMinKeyBits(get(configProps::getAsymmetricMinKeyBits, propertyPrefix + ".asymmetric-min-key-bits", 0));
        config.setProviderName(get(configProps::getProviderName, propertyPrefix + ".provider-name", null));
        config.setProviderClassName(get(configProps::getProviderClassName, propertyPrefix + ".provider-class-name", null));
        return new SimpleAsymmetricStringEncryptor(config);
    }

    private StringEncryptor createPBEDefault() {
        PooledPBEStringEncryptor encryptor = new PooledPBEStringEncryptor();
        SimpleStringPBEConfig config = new SimpleStringPBEConfig();
        config.setPassword(getRequired(configProps::getPassword, propertyPrefix + ".password"));
        config.setAlgorithm(get(configProps::getAlgorithm, propertyPrefix + ".algorithm", "PBEWITHHMACSHA512ANDAES_256"));
        int iterations = getIterations(configProps.getKeyObtentionIterationsInt(), config.getAlgorithm());
        config.setKeyObtentionIterations(iterations);
        config.setPoolSize(get(configProps::getPoolSize, propertyPrefix + ".pool-size", "1"));
        config.setProviderName(get(configProps::getProviderName, propertyPrefix + ".provider-name", null));
        config.setProviderClassName(get(configProps::getProviderClassName, propertyPrefix + ".provider-class-name", null));
        config.setSaltGeneratorClassName(get(configProps::getSaltGeneratorClassname, propertyPrefix + ".salt-generator-classname", "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator"));
        config.setIvGeneratorClassName(get(configProps::getIvGeneratorClassname, propertyPrefix + ".iv-generator-classname", "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator"));
        config.setStringOutputType(get(configProps::getStringOutputType, propertyPrefix + ".string-output-type", "base64"));
        encryptor.setConfig(config);
        return iterations == KeyDerivationDefaults.LEGACY_ITERATIONS ? encryptor : new IterationsHintEncryptor(encryptor, iterations, propertyPrefix);
    }

    private int getIterations(Integer configured, String algorithm) {
        String key = propertyPrefix + ".key-obtention-iterations";
        int recommended = KeyDerivationDefaults.iterationsFor(algorithm);
        if (configured == null) {
            log.info("Encryptor config not found for property {}, using default value: {}", key, recommended);
            return recommended;
        }
        if (configured < recommended) {
            log.warn("{}={} is below the {} iterations recommended for {}", key, configured, recommended, algorithm);
        }
        return configured;
    }

    /**
     * Since 5.0 the default number of iterations is no longer the 1000 of earlier versions, and a password-based
     * value says nothing about the iterations it was encrypted with. This turns the bare failure of decrypting such a
     * value with the wrong count into one that names the likely cause.
     */
    private static class IterationsHintEncryptor implements StringEncryptor {
        private final StringEncryptor delegate;
        private final int iterations;
        private final String propertyPrefix;

        private IterationsHintEncryptor(StringEncryptor delegate, int iterations, String propertyPrefix) {
            this.delegate = delegate;
            this.iterations = iterations;
            this.propertyPrefix = propertyPrefix;
        }

        @Override
        public String encrypt(String message) {
            return delegate.encrypt(message);
        }

        @Override
        public String decrypt(String encryptedMessage) {
            try {
                return delegate.decrypt(encryptedMessage);
            } catch (EncryptionOperationNotPossibleException e) {
                EncryptionOperationNotPossibleException hint = new EncryptionOperationNotPossibleException(
                        "Decryption failed with " + iterations + " key obtention iterations. Either the password is wrong, or the value was encrypted with another number of iterations. "
                                + "Versions before 6.0 used " + KeyDerivationDefaults.LEGACY_ITERATIONS + " by default: set " + propertyPrefix + ".key-obtention-iterations="
                                + KeyDerivationDefaults.LEGACY_ITERATIONS + " to keep reading such a value, or re-encrypt it.");
                hint.initCause(e);
                throw hint;
            }
        }
    }

    private <T> T getRequired(Supplier<T> supplier, String key) {
        T value = supplier.get();
        if (value == null) {
            throw new IllegalStateException(String.format("Required Encryption configuration property missing: %s", key));
        }
        return value;
    }

    private <T> T get(Supplier<T> supplier, String key, T defaultValue) {
        T value = supplier.get();
        if (value == defaultValue) {
            log.info("Encryptor config not found for property {}, using default value: {}", key, value);
        }
        return value;
    }
}
