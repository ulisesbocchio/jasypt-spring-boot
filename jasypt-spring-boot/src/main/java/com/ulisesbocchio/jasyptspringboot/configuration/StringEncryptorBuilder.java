package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.GeneratorRegistry;
import com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEConfig;
import com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.PostQuantumKeys;
import com.ulisesbocchio.jasyptspringboot.encryptor.KeyDerivationDefaults;
import com.ulisesbocchio.jasyptspringboot.encryptor.KeyRingStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMByteEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.WrappedDekStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography;
import com.ulisesbocchio.jasyptspringboot.util.KeyResourceLocations;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.util.FileCopyUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.Provider;
import java.security.Security;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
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
        StringEncryptor base;
        if (isKeyRingConfig()) {
            base = createKeyRing();
        } else if (isJsb3Config()) {
            base = createJsb3Default();
        } else if (isPBEConfig()) {
            base = createPBEDefault();
        } else if (isAsymmetricConfig()) {
            base = createAsymmetricDefault();
        } else if (isGCMConfig()) {
            base = createGCMDefault();
        } else {
            throw new IllegalStateException("either '" + propertyPrefix + ".password', '" + propertyPrefix + ".keys' (multi-key ring), '" + propertyPrefix + ".suite' / PQ keys, one of ['" + propertyPrefix + ".private-key-string', '" + propertyPrefix + ".private-key-location'] for asymmetric encryption, or one of ['" + propertyPrefix + ".gcm-secret-key-string', '" + propertyPrefix + ".gcm-secret-key-location', '" + propertyPrefix + ".gcm-secret-key-password'] for AES/GCM encryption must be provided");
        }
        if (configProps.getWrappedDek() != null && !configProps.getWrappedDek().isBlank()) {
            String effectiveKid = configProps.getActiveKeyId() != null && !configProps.getActiveKeyId().isBlank()
                    ? configProps.getActiveKeyId()
                    : configProps.getKeyId();
            return new WrappedDekStringEncryptor(base, configProps.getWrappedDek(), effectiveKid, resolveConfiguredProvider());
        }
        return base;
    }

    private boolean isKeyRingConfig() {
        return (configProps.getKeys() != null && !configProps.getKeys().isEmpty())
                || (configProps.getActiveKeyId() != null && !configProps.getActiveKeyId().isBlank());
    }

    private boolean isJsb3Config() {
        return (configProps.getSuite() != null && !configProps.getSuite().isBlank())
                || configProps.getPqPublicKeyString() != null
                || configProps.getPqPublicKeyLocation() != null
                || configProps.getPqPrivateKeyString() != null
                || configProps.getPqPrivateKeyLocation() != null;
    }

    private StringEncryptor createKeyRing() {
        Map<String, JasyptEncryptorConfigurationProperties.KeyRingEntry> entries = configProps.getKeys();
        if (entries == null || entries.isEmpty()) {
            throw new IllegalStateException(propertyPrefix + ".active-key-id is set, but " + propertyPrefix + ".keys is empty");
        }
        String activeKid = configProps.getActiveKeyId();
        if (activeKid == null || activeKid.isBlank()) {
            if (entries.size() == 1) {
                activeKid = entries.keySet().iterator().next();
            } else {
                throw new IllegalStateException(propertyPrefix + ".active-key-id is required when multiple entries are defined in " + propertyPrefix + ".keys");
            }
        }
        Provider provider = resolveConfiguredProvider();
        ResourceLoader resourceLoader = new DefaultResourceLoader();
        Map<String, StringEncryptor> ring = new LinkedHashMap<>();
        for (Map.Entry<String, JasyptEncryptorConfigurationProperties.KeyRingEntry> entry : entries.entrySet()) {
            String kid = entry.getKey();
            JasyptEncryptorConfigurationProperties.KeyRingEntry cfg = entry.getValue();
            if (cfg == null) {
                throw new IllegalStateException("Key ring entry '" + propertyPrefix + ".keys." + kid + "' must not be null");
            }
            ring.put(kid, buildJsb3FromEntry(kid, cfg, provider, resourceLoader));
        }
        StringEncryptor fallback = null;
        if (isPBEConfig()) {
            fallback = createPBEDefault();
        } else if (isAsymmetricConfig()) {
            fallback = createAsymmetricDefault();
        } else if (isGCMConfig()) {
            fallback = createGCMDefault();
        }
        return new KeyRingStringEncryptor(activeKid, ring, fallback);
    }

    private StringEncryptor createJsb3Default() {
        Provider provider = resolveConfiguredProvider();
        ResourceLoader resourceLoader = new DefaultResourceLoader();
        String pubPem = resolveKeyText(configProps.getPqPublicKeyString(), configProps.getPqPublicKeyLocation(), resourceLoader);
        String privPem = resolveKeyText(configProps.getPqPrivateKeyString(), configProps.getPqPrivateKeyLocation(), resourceLoader);
        String rawKeyB64 = resolveKeyText(configProps.getGcmSecretKeyString(), configProps.getGcmSecretKeyLocation(), resourceLoader);
        Jsb3Suite suite = resolveJsb3Suite(configProps.getSuite(), pubPem, privPem, rawKeyB64, configProps.getPassword(), provider);
        Jsb3Encryptor.Config.Builder b = Jsb3Encryptor.Config.builder(suite)
                .keyId(configProps.getKeyId())
                .provider(provider);
        applyJsb3KeyMaterial(b, suite, rawKeyB64, configProps.getPassword(), pubPem, privPem,
                configProps.getArgon2(), configProps.getKeyObtentionIterationsInt(),
                configProps.getGcmSecretKeyAlgorithm(), parseMaxIterations(configProps.getGcmMaxDecryptionIterations()));
        return new Jsb3Encryptor(b.build());
    }

    private StringEncryptor buildJsb3FromEntry(String kid,
                                               JasyptEncryptorConfigurationProperties.KeyRingEntry entry,
                                               Provider provider,
                                               ResourceLoader resourceLoader) {
        String pubPem = resolveKeyText(entry.getPqPublicKeyString(), entry.getPqPublicKeyLocation(), resourceLoader);
        String privPem = resolveKeyText(entry.getPqPrivateKeyString(), entry.getPqPrivateKeyLocation(), resourceLoader);
        String rawKeyB64 = resolveKeyText(entry.getGcmSecretKeyString(), entry.getGcmSecretKeyLocation(), resourceLoader);
        Jsb3Suite suite = resolveJsb3Suite(entry.getSuite(), pubPem, privPem, rawKeyB64, entry.getPassword(), provider);
        Jsb3Encryptor.Config.Builder b = Jsb3Encryptor.Config.builder(suite)
                .keyId(kid)
                .provider(provider);
        JasyptEncryptorConfigurationProperties.Argon2ConfigurationProperties argon2 =
                entry.getArgon2() != null
                        ? entry.getArgon2().mergeWith(configProps.getArgon2())
                        : configProps.getArgon2();
        Integer iters = entry.getKeyObtentionIterations() != null
                ? entry.getKeyObtentionIterations()
                : configProps.getKeyObtentionIterationsInt();
        String prfAlg = entry.getGcmSecretKeyAlgorithm() != null
                ? entry.getGcmSecretKeyAlgorithm()
                : configProps.getGcmSecretKeyAlgorithm();
        applyJsb3KeyMaterial(b, suite, rawKeyB64, entry.getPassword(), pubPem, privPem, argon2, iters, prfAlg,
                parseMaxIterations(configProps.getGcmMaxDecryptionIterations()));
        return new Jsb3Encryptor(b.build());
    }

    private static Integer parseMaxIterations(String raw) {
        return (raw != null && !raw.isBlank()) ? Integer.parseInt(raw.trim()) : null;
    }

    private static Jsb3Suite resolveJsb3Suite(String explicitSuite, String pubPem, String privPem,
                                              String rawKeyB64, String password, Provider provider) {
        if (explicitSuite != null && !explicitSuite.isBlank()) {
            return Jsb3Suite.parse(explicitSuite);
        }
        if (privPem != null && !privPem.isBlank()) {
            return PostQuantumKeys.decodePrivateKey(privPem, provider).suite();
        }
        if (pubPem != null && !pubPem.isBlank()) {
            return PostQuantumKeys.decodePublicKey(pubPem, provider).suite();
        }
        if (rawKeyB64 != null && !rawKeyB64.isBlank()) {
            return Jsb3Suite.XAES_256_GCM;
        }
        if (password != null && !password.isEmpty()) {
            return Jsb3Suite.ARGON2ID_XAES_256_GCM;
        }
        throw new IllegalStateException("Unable to infer JSB3 suite: provide suite or key material");
    }

    private static void applyJsb3KeyMaterial(Jsb3Encryptor.Config.Builder b,
                                             Jsb3Suite suite,
                                             String rawKeyB64,
                                             String password,
                                             String pubPem,
                                             String privPem,
                                             JasyptEncryptorConfigurationProperties.Argon2ConfigurationProperties argon2,
                                             Integer iterations,
                                             String prfAlgorithm,
                                             Integer maxPbkdf2Iterations) {
        switch (suite) {
            case XAES_256_GCM -> b.rawKeyBase64(rawKeyB64);
            case ARGON2ID_XAES_256_GCM -> {
                b.password(password);
                if (argon2 != null) {
                    b.argon2MemoryKiB(argon2.getMemoryKib())
                            .argon2Iterations(argon2.getIterations())
                            .argon2Parallelism(argon2.getParallelism())
                            .argon2MaxMemoryKiB(argon2.getMaxMemoryKib())
                            .argon2MaxIterations(argon2.getMaxIterations())
                            .argon2MaxParallelism(argon2.getMaxParallelism());
                }
            }
            case PBKDF2_XAES_256_GCM -> {
                b.password(password);
                int prf = (prfAlgorithm != null && prfAlgorithm.toUpperCase(Locale.ROOT).contains("SHA512"))
                        ? Jsb3Encryptor.PBKDF2_PRF_SHA512
                        : Jsb3Encryptor.PBKDF2_PRF_SHA256;
                b.pbkdf2Prf(prf);
                if (iterations != null) {
                    b.pbkdf2Iterations(iterations);
                }
                if (maxPbkdf2Iterations != null) {
                    b.pbkdf2MaxIterations(maxPbkdf2Iterations);
                }
            }
            case ML_KEM_1024_AES_256_GCM, X25519_ML_KEM_768_AES_256_GCM, P384_ML_KEM_1024_AES_256_GCM -> {
                b.pqPublicKey(pubPem);
                b.pqPrivateKey(privPem);
            }
            case KMS_ENVELOPE_XAES_256_GCM -> throw new IllegalStateException(
                    "Suite 'kms-envelope' requires an optional Cloud KMS / Vault starter module "
                            + "(jasypt-spring-boot-kms-aws, jasypt-spring-boot-kms-gcp, jasypt-spring-boot-kms-azure, "
                            + "or jasypt-spring-boot-vault-transit) or a custom KmsEnvelopeEncryptor bean");
        }
    }

    private static String resolveKeyText(String inline, String location, ResourceLoader resourceLoader) {
        if (inline != null && !inline.isBlank()) {
            return inline;
        }
        if (location != null && !location.isBlank()) {
            Resource resource = KeyResourceLocations.load(resourceLoader, location);
            try {
                return new String(FileCopyUtils.copyToByteArray(resource.getInputStream()), StandardCharsets.UTF_8).trim();
            } catch (IOException e) {
                throw new IllegalStateException("Unable to read key resource from location: " + location, e);
            }
        }
        return null;
    }

    private Provider resolveConfiguredProvider() {
        String className = configProps.getProviderClassName();
        if (className != null && !className.isBlank()) {
            try {
                Class<?> clazz = GeneratorRegistry.loadClassWithoutInit(className.trim());
                if (!Provider.class.isAssignableFrom(clazz)) {
                    throw new IllegalArgumentException("Configured provider class " + className + " does not extend java.security.Provider");
                }
                return (Provider) clazz.getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Unable to instantiate provider class " + className, e);
            }
        }
        String name = configProps.getProviderName();
        if (name != null && !name.isBlank()) {
            Provider p = Security.getProvider(name.trim());
            if (p == null) {
                throw new IllegalStateException("Configured JCA provider not registered: " + name);
            }
            return p;
        }
        return null;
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
