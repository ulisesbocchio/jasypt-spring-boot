package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.GeneratorRegistry;
import com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEConfig;
import com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.KeyDerivationDefaults;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMByteEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography;
import lombok.extern.slf4j.Slf4j;

import java.util.Base64;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Builds the default {@link StringEncryptor} from {@link JasyptEncryptorConfigurationProperties}.
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
@Slf4j
public class StringEncryptorBuilder {
    private static final byte[] GCM_PASSWORD_MAGIC = {'J', 'S', 'B', 2};
    private static final Set<String> LOGGED_ADVISORIES = ConcurrentHashMap.newKeySet();

    private final JasyptEncryptorConfigurationProperties configProps;

    private final String propertyPrefix;

    static void resetAdvisoriesForTesting() {
        LOGGED_ADVISORIES.clear();
    }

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
     * @return a {@link StringEncryptor} object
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
        return configProps.getGcmSecretKeyString() != null || configProps.getGcmSecretKeyLocation() != null || configProps.getGcmSecretKeyPassword() != null;
    }

    private boolean isPBEConfig() {
        return configProps.getPassword() != null;
    }

    private boolean isAsymmetricConfig() {
        return configProps.getPrivateKeyString() != null || configProps.getPrivateKeyLocation() != null || configProps.getPublicKeyString() != null || configProps.getPublicKeyLocation() != null;
    }

    private StringEncryptor createGCMDefault() {
        SimpleGCMConfig config = new SimpleGCMConfig();
        config.setSecretKey(get(configProps::getGcmSecretKeyString, propertyPrefix + ".gcm-secret-key-string", null));
        config.setSecretKeyLocation(get(configProps::getGcmSecretKeyLocation, propertyPrefix + ".gcm-secret-key-location", null));
        config.setSecretKeyPassword(get(configProps::getGcmSecretKeyPassword, propertyPrefix + ".gcm-secret-key-password", null));
        config.setSecretKeySalt(get(configProps::getGcmSecretKeySalt, propertyPrefix + ".gcm-secret-key-salt", null));
        config.setSecretKeyAlgorithm(get(configProps::getGcmSecretKeyAlgorithm, propertyPrefix + ".gcm-secret-key-algorithm", "PBKDF2WithHmacSHA256"));
        config.setProviderName(get(configProps::getProviderName, propertyPrefix + ".provider-name", null));
        config.setProviderClassName(get(configProps::getProviderClassName, propertyPrefix + ".provider-class-name", null));
        config.setMinKeyBits(get(configProps::getGcmMinKeyBits, propertyPrefix + ".gcm-min-key-bits", 0));
        config.setPerEncryptionSalt(get(configProps::isGcmPerEncryptionSalt, propertyPrefix + ".gcm-per-encryption-salt", false));
        if (configProps.isQuantumSafeOnly()) {
            if (config.getMinKeyBits() > 0 && config.getMinKeyBits() < SimpleGCMByteEncryptor.AES_KEY_SIZE) {
                throw new IllegalStateException(propertyPrefix + ".quantum-safe-only=true requires "
                        + propertyPrefix + ".gcm-min-key-bits >= 256 (AES-256 retains 128-bit post-quantum security)");
            }
            if (config.getMinKeyBits() == 0) {
                config.setMinKeyBits(SimpleGCMByteEncryptor.AES_KEY_SIZE);
            }
        }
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
                if (configProps.isQuantumSafeOnly()) {
                    throw new IllegalStateException(propertyPrefix + ".quantum-safe-only=true rejects "
                            + propertyPrefix + ".gcm-legacy-decryption=true (legacy pre-6.0 password GCM format lacks authenticated headers)");
                }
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
        if (configProps.isQuantumSafeOnly()) {
            throw new IllegalStateException(propertyPrefix + ".quantum-safe-only=true rejects classical RSA asymmetric encryption "
                    + "(vulnerable to quantum Shor and AI-accelerated cryptanalysis). "
                    + "Use raw 256-bit AES-GCM (" + propertyPrefix + ".gcm-secret-key-*) or password AES-256-GCM ("
                    + propertyPrefix + ".password with algorithm=AES-256-GCM).");
        }
        SimpleAsymmetricConfig config = new SimpleAsymmetricConfig();
        config.setPrivateKey(get(configProps::getPrivateKeyString, propertyPrefix + ".private-key-string", null));
        config.setPrivateKeyLocation(get(configProps::getPrivateKeyLocation, propertyPrefix + ".private-key-location", null));
        config.setPrivateKeyFormat(get(configProps::getPrivateKeyFormat, propertyPrefix + ".private-key-format", AsymmetricCryptography.KeyFormat.DER));
        config.setPublicKey(get(configProps::getPublicKeyString, propertyPrefix + ".public-key-string", null));
        config.setPublicKeyLocation(get(configProps::getPublicKeyLocation, propertyPrefix + ".public-key-location", null));
        config.setPublicKeyFormat(get(configProps::getPublicKeyFormat, propertyPrefix + ".public-key-format", AsymmetricCryptography.KeyFormat.DER));
        config.setAlgorithm(get(configProps::getAsymmetricAlgorithm, propertyPrefix + ".asymmetric-algorithm", "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"));
        config.setHybrid(get(configProps::isAsymmetricHybrid, propertyPrefix + ".asymmetric-hybrid", true));
        config.setStrictHybrid(get(configProps::isAsymmetricStrictHybrid, propertyPrefix + ".asymmetric-strict-hybrid", true));
        config.setHybridAuthenticatedEnvelope(get(configProps::isAsymmetricHybridAuthenticated, propertyPrefix + ".asymmetric-hybrid-authenticated", true));
        config.setRejectV1Hybrid(get(configProps::isAsymmetricRejectV1Hybrid, propertyPrefix + ".asymmetric-reject-v1-hybrid", false));
        config.setMinKeyBits(get(configProps::getAsymmetricMinKeyBits, propertyPrefix + ".asymmetric-min-key-bits", 2048));
        config.setProviderName(get(configProps::getProviderName, propertyPrefix + ".provider-name", null));
        config.setProviderClassName(get(configProps::getProviderClassName, propertyPrefix + ".provider-class-name", null));
        warnWeakAsymmetricConfigIfNeeded(config);
        return new SimpleAsymmetricStringEncryptor(config);
    }

    private StringEncryptor createPBEDefault() {
        String algorithm = get(configProps::getAlgorithm, propertyPrefix + ".algorithm", "AES-256-GCM");
        if (isPasswordGcmAlgorithm(algorithm)) {
            return createPasswordGcmDefault();
        }
        if (configProps.isQuantumSafeOnly()) {
            throw new IllegalStateException(propertyPrefix + ".quantum-safe-only=true rejects legacy unauthenticated PBE algorithm '"
                    + algorithm + "'. Use " + propertyPrefix + ".algorithm=AES-256-GCM or a raw 256-bit AES-GCM key.");
        }
        warnUnauthenticatedPbeOptIn(algorithm);
        return buildCleanRoomPbeEncryptor(algorithm);
    }

    private StringEncryptor createPasswordGcmDefault() {
        if (configProps.isQuantumSafeOnly() && configProps.isPasswordGcmDualRead()) {
            throw new IllegalStateException(propertyPrefix + ".quantum-safe-only=true rejects "
                    + propertyPrefix + ".password-gcm-dual-read=true because legacy PBE fallback is unauthenticated.");
        }
        SimpleGCMConfig config = new SimpleGCMConfig();
        config.setSecretKeyPassword(getRequired(configProps::getPassword, propertyPrefix + ".password"));
        config.setSecretKeySalt(get(configProps::getGcmSecretKeySalt, propertyPrefix + ".gcm-secret-key-salt", null));
        config.setSecretKeyAlgorithm(get(configProps::getGcmSecretKeyAlgorithm, propertyPrefix + ".gcm-secret-key-algorithm", "PBKDF2WithHmacSHA256"));
        config.setPerEncryptionSalt(get(configProps::isGcmPerEncryptionSalt, propertyPrefix + ".gcm-per-encryption-salt", false));
        config.setProviderName(get(configProps::getProviderName, propertyPrefix + ".provider-name", null));
        config.setProviderClassName(get(configProps::getProviderClassName, propertyPrefix + ".provider-class-name", null));
        if (configProps.getGcmMaxDecryptionIterations() != null && !configProps.getGcmMaxDecryptionIterations().trim().isEmpty()) {
            config.setMaxDecryptionIterations(Integer.parseInt(configProps.getGcmMaxDecryptionIterations().trim()));
        }
        if (configProps.getGcmDerivedKeyCacheSize() != null) {
            config.setDerivedKeyCacheSize(configProps.getGcmDerivedKeyCacheSize());
        }
        config.setSecretKeyIterations(getIterations(configProps.getKeyObtentionIterationsInt(), config.getSecretKeyAlgorithm()));
        String configuredIvClass = get(configProps::getIvGeneratorClassname, propertyPrefix + ".iv-generator-classname",
                "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator");
        // GCM always requires a 12-byte IV; substitute SecureRandomIvGenerator when a NoIvGenerator is configured
        // (preserving NoIvGenerator for the legacy PBE reader if dual-read is enabled).
        String gcmIvClass;
        if (isNoIvGeneratorClass(configuredIvClass)) {
            if (!configProps.isPasswordGcmDualRead()) {
                log.warn("{}.iv-generator-classname={} is incompatible with AES-GCM; using SecureRandomIvGenerator instead.",
                        propertyPrefix, configuredIvClass);
            }
            gcmIvClass = "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator";
        } else {
            gcmIvClass = configuredIvClass;
        }
        config.setIvGeneratorClassName(gcmIvClass);
        StringEncryptor gcmEncryptor = new SimpleGCMStringEncryptor(config);
        if (!configProps.isPasswordGcmDualRead()) {
            return gcmEncryptor;
        }
        String legacyAlgorithm = get(configProps::getPasswordGcmLegacyAlgorithm,
                propertyPrefix + ".password-gcm-legacy-algorithm", "PBEWITHHMACSHA512ANDAES_256");
        if (isPasswordGcmAlgorithm(legacyAlgorithm)) {
            throw new IllegalArgumentException(propertyPrefix + ".password-gcm-legacy-algorithm must be a PBE algorithm, not " + legacyAlgorithm);
        }
        StringEncryptor legacyPbeEncryptor = buildCleanRoomPbeEncryptor(legacyAlgorithm);
        return new DualReadPasswordGcmEncryptor(gcmEncryptor, legacyPbeEncryptor);
    }

    private StringEncryptor buildCleanRoomPbeEncryptor(String algorithm) {
        JasyptCompatiblePBEConfig config = new JasyptCompatiblePBEConfig();
        config.setPassword(getRequired(configProps::getPassword, propertyPrefix + ".password"));
        config.setAlgorithm(algorithm);
        int iterations = getIterations(configProps.getKeyObtentionIterationsInt(), config.getAlgorithm());
        config.setKeyObtentionIterations(iterations);
        String poolSize = get(configProps::getPoolSize, propertyPrefix + ".pool-size", "1");
        if (poolSize != null && !poolSize.trim().isEmpty()) {
            int parsedPoolSize = Integer.parseInt(poolSize.trim());
            if (parsedPoolSize <= 0) {
                throw new IllegalArgumentException(propertyPrefix + ".pool-size must be a positive integer");
            }
        }
        config.setProviderName(get(configProps::getProviderName, propertyPrefix + ".provider-name", null));
        config.setProviderClassName(get(configProps::getProviderClassName, propertyPrefix + ".provider-class-name", null));
        String saltClass = get(configProps::getSaltGeneratorClassname, propertyPrefix + ".salt-generator-classname",
                "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator");
        config.setSaltGenerator(resolveSaltGenerator(saltClass));
        String ivClass = get(configProps::getIvGeneratorClassname, propertyPrefix + ".iv-generator-classname",
                "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator");
        config.setIvGenerator(resolveIvGenerator(ivClass));
        config.setStringOutputType(get(configProps::getStringOutputType, propertyPrefix + ".string-output-type", "base64"));
        StringEncryptor encryptor = new JasyptCompatiblePBEStringEncryptor(config);
        return iterations == KeyDerivationDefaults.LEGACY_ITERATIONS ? encryptor : new IterationsHintEncryptor(encryptor, iterations, propertyPrefix);
    }

    /**
     * Returns {@code true} when {@code algorithm} selects authenticated password-mode AES-256-GCM
     * ({@code AES-256-GCM} or {@code AES/GCM/NoPadding}, case-insensitive).
     *
     * @param algorithm configured algorithm name
     * @return {@code true} if the algorithm selects password-mode AES-GCM
     */
    public static boolean isPasswordGcmAlgorithm(String algorithm) {
        if (algorithm == null) {
            return false;
        }
        String normalized = algorithm.trim().toUpperCase(Locale.ROOT);
        return "AES-256-GCM".equals(normalized) || "AES/GCM/NOPADDING".equals(normalized);
    }

    private static boolean isNoIvGeneratorClass(String className) {
        if (className == null) {
            return false;
        }
        String trimmed = className.trim();
        return "org.jasypt.iv.NoIvGenerator".equals(trimmed)
                || "com.ulisesbocchio.jasyptspringboot.crypto.NoIvGenerator".equals(trimmed);
    }

    private void warnWeakAsymmetricConfigIfNeeded(SimpleAsymmetricConfig config) {
        String alg = config.getAlgorithm() == null ? "" : config.getAlgorithm().trim().toUpperCase(Locale.ROOT);
        boolean legacyPadding = "RSA".equals(alg) || alg.contains("PKCS1");
        if ((legacyPadding || !config.isHybrid() || !config.isStrictHybrid() || !config.isHybridAuthenticatedEnvelope())
                && LOGGED_ADVISORIES.add("asymmetric-legacy-override")) {
            log.warn("Asymmetric encryptor is configured with weakened legacy settings (algorithm={}, hybrid={}, strictHybrid={}, hybridAuthenticated={}). "
                    + "Prefer the 7.0 defaults (RSA/ECB/OAEPWithSHA-256AndMGF1Padding, strict authenticated v2 hybrid) and migrate existing values with 'upgrade --old-major-version=6'.",
                    config.getAlgorithm(), config.isHybrid(), config.isStrictHybrid(), config.isHybridAuthenticatedEnvelope());
        }
        if (config.getMinKeyBits() < 2048 && LOGGED_ADVISORIES.add("asymmetric-min-key-bits")) {
            log.warn("{}.asymmetric-min-key-bits={} is below the recommended 2048-bit RSA minimum.",
                    propertyPrefix, config.getMinKeyBits());
        }
    }

    private void warnUnauthenticatedPbeOptIn(String algorithm) {
        if (LOGGED_ADVISORIES.add("pbe-unauthenticated-opt-in")) {
            log.warn("Password-based encryption is using legacy unauthenticated PBE ({}). "
                    + "Prefer the 7.0 default ({}.algorithm=AES-256-GCM) and migrate existing values with 'upgrade --old-major-version=6' "
                    + "(or enable {}.password-gcm-dual-read=true during rolling migration).",
                    algorithm, propertyPrefix, propertyPrefix);
        }
    }

    private static final class DualReadPasswordGcmEncryptor implements StringEncryptor {
        private final StringEncryptor gcmEncryptor;
        private final StringEncryptor legacyPbeEncryptor;

        private DualReadPasswordGcmEncryptor(StringEncryptor gcmEncryptor, StringEncryptor legacyPbeEncryptor) {
            this.gcmEncryptor = gcmEncryptor;
            this.legacyPbeEncryptor = legacyPbeEncryptor;
        }

        @Override
        public String encrypt(String message) {
            return gcmEncryptor.encrypt(message);
        }

        @Override
        public String decrypt(String encryptedMessage) {
            if (encryptedMessage == null) {
                return gcmEncryptor.decrypt(null);
            }
            String stripped = stripAsciiWhitespace(encryptedMessage);
            if (hasGcmMagicHeader(stripped)) {
                // Never downgrade JSB\x02 authenticated payloads to unauthenticated PBE on failure.
                return gcmEncryptor.decrypt(stripped);
            }
            return legacyPbeEncryptor.decrypt(encryptedMessage);
        }

        private static boolean hasGcmMagicHeader(String candidate) {
            try {
                byte[] decoded = Base64.getDecoder().decode(candidate);
                if (decoded.length < GCM_PASSWORD_MAGIC.length) {
                    return false;
                }
                for (int i = 0; i < GCM_PASSWORD_MAGIC.length; i++) {
                    if (decoded[i] != GCM_PASSWORD_MAGIC[i]) {
                        return false;
                    }
                }
                return true;
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

        private static String stripAsciiWhitespace(String input) {
            int len = input.length();
            StringBuilder sb = null;
            for (int i = 0; i < len; i++) {
                char c = input.charAt(i);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                    if (sb == null) {
                        sb = new StringBuilder(len);
                        sb.append(input, 0, i);
                    }
                } else if (sb != null) {
                    sb.append(c);
                }
            }
            return sb == null ? input : sb.toString();
        }
    }

    private static SaltGenerator resolveSaltGenerator(String className) {
        if (className == null || className.isBlank() || GeneratorRegistry.isKnownSaltAlias(className)) {
            return GeneratorRegistry.resolveSaltGenerator(className);
        }
        try {
            Class<?> clazz = GeneratorRegistry.loadClassWithoutInit(className.trim());
            if (SaltGenerator.class.isAssignableFrom(clazz)) {
                return (SaltGenerator) clazz.getDeclaredConstructor().newInstance();
            }
            throw new IllegalArgumentException("Configured salt generator class " + className
                    + " does not implement " + SaltGenerator.class.getName());
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to instantiate salt generator class " + className, e);
        }
    }

    private static IvGenerator resolveIvGenerator(String className) {
        if (className == null || className.isBlank() || GeneratorRegistry.isKnownIvAlias(className)) {
            return GeneratorRegistry.resolveIvGenerator(className);
        }
        try {
            Class<?> clazz = GeneratorRegistry.loadClassWithoutInit(className.trim());
            if (IvGenerator.class.isAssignableFrom(clazz)) {
                return (IvGenerator) clazz.getDeclaredConstructor().newInstance();
            }
            throw new IllegalArgumentException("Configured IV generator class " + className
                    + " does not implement " + IvGenerator.class.getName());
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to instantiate IV generator class " + className, e);
        }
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
     * Since 6.0 the default number of iterations is no longer the 1000 of earlier versions, and a password-based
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
            } catch (EncryptionException e) {
                throw new EncryptionException(
                        "Decryption failed with " + iterations + " key obtention iterations. Either the password is wrong, or the value was encrypted with another number of iterations. "
                                + "Versions before 6.0 used " + KeyDerivationDefaults.LEGACY_ITERATIONS + " by default: set " + propertyPrefix + ".key-obtention-iterations="
                                + KeyDerivationDefaults.LEGACY_ITERATIONS + " to keep reading such a value, or re-encrypt it.",
                        e);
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
