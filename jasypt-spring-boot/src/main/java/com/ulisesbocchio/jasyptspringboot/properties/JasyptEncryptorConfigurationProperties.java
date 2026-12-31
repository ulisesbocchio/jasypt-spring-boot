package com.ulisesbocchio.jasyptspringboot.properties;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.caching.CacheMode;
import com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Argon2id;
import com.ulisesbocchio.jasyptspringboot.encryptor.KeyDerivationDefaults;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMByteEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography.KeyFormat;
import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.bind.handler.IgnoreErrorsBindHandler;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.core.ResolvableType;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;

import java.lang.annotation.Annotation;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;

/**
 * Partially used to load {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter} config.
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 * @since 1.5
 */
@SuppressWarnings("ConfigurationProperties")
@ConfigurationProperties(prefix = "jasypt.encryptor", ignoreUnknownFields = true)
@Data
public class JasyptEncryptorConfigurationProperties {

    /**
     * Binds {@code jasypt.encryptor.*} from the given environment.
     * <p>
     * Safe to call with the live application environment, including from a custom
     * {@code jasyptStringEncryptor} bean while it is being created: binding runs against an
     * unwrapped copy of the environment's property sources (see {@link EnvCopy}), so it never
     * decrypts {@code ENC(...)} values and cannot recurse into the encryptor being created.
     * Binding directly with {@code Binder.get(environment)} is not safe for that: Boot copies
     * the whole system-environment map while binding, which decrypts every encrypted
     * environment variable and can overflow the stack (issue #485).
     *
     * @param environment a {@link org.springframework.core.env.ConfigurableEnvironment} object
     * @return a {@link com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties} object
     */
    public static JasyptEncryptorConfigurationProperties bindConfigProps(ConfigurableEnvironment environment) {
        final BindHandler handler = new IgnoreErrorsBindHandler(BindHandler.DEFAULT);
        final Binder binder = Binder.get(new EnvCopy(environment).get());
        final JasyptEncryptorConfigurationProperties config = new JasyptEncryptorConfigurationProperties();

        final ResolvableType type = ResolvableType.forClass(JasyptEncryptorConfigurationProperties.class);
        final Annotation annotation = AnnotationUtils.findAnnotation(JasyptEncryptorConfigurationProperties.class,
                ConfigurationProperties.class);
        final Annotation[] annotations = new Annotation[]{annotation};
        final Bindable<?> target = Bindable.of(type).withExistingValue(config).withAnnotations(annotations);

        binder.bind("jasypt.encryptor", target, handler);
        return config;
    }

    /**
     * Whether to use JDK/Cglib (depending on classpath availability) proxy with an AOP advice as a decorator for
     * existing {@link org.springframework.core.env.PropertySource} or just simply use targeted wrapper Classes. Default
     * Value is {@code false}.
     */
    private Boolean proxyPropertySources = false;

    /**
     * Define a list of {@link org.springframework.core.env.PropertySource} to skip from wrapping/proxying. Properties held
     * in classes on this list will not be eligible for decryption. Default Value is {@code empty list}.
     */
    private List<String> skipPropertySources = Collections.emptyList();

    /**
     * Specify the name of bean to override jasypt-spring-boot's default properties based
     * {@link com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor}. Default Value is {@code jasyptStringEncryptor}.
     */
    private String bean = "jasyptStringEncryptor";

    /**
     * Master Password used for Encryption/Decryption of properties.
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor
     * @see com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEStringEncryptor
     * @see SimpleGCMConfig#getSecretKeyPassword()
     */
    @ToString.Exclude
    private String password;

    /**
     * Encryption/Decryption Algorithm to be used with {@code jasypt.encryptor.password}.
     * Default Value is {@code "AES-256-GCM"} (authenticated AES-256-GCM password encryption).
     * Set to a legacy PBE algorithm such as {@code "PBEWITHHMACSHA512ANDAES_256"} to explicitly opt into
     * Jasypt-wire-compatible PBE encryption.
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor
     * @see com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEStringEncryptor
     * @see SimpleGCMConfig#getAlgorithm()
     */
    private String algorithm = "AES-256-GCM";

    /**
     * Migration helper for password-based authenticated AES-GCM ({@code jasypt.encryptor.password} with
     * {@code jasypt.encryptor.algorithm=AES-256-GCM} or {@code AES/GCM/NoPadding}): when {@code true}, new values are
     * encrypted as authenticated AES-256-GCM ({@code JSB\x02} header) while existing legacy PBE ciphertexts without
     * the {@code JSB\x02} header remain decryptable using {@link #passwordGcmLegacyAlgorithm}. Values carrying the
     * {@code JSB\x02} header are never downgraded to PBE on authentication failure. Default Value is {@code false}.
     * Since 6.2.0.
     */
    private boolean passwordGcmDualRead = false;

    /**
     * Legacy PBE algorithm used to decrypt non-{@code JSB\x02} ciphertexts when {@link #passwordGcmDualRead} is
     * enabled. Default Value is {@code "PBEWITHHMACSHA512ANDAES_256"}. Since 6.2.0.
     */
    private String passwordGcmLegacyAlgorithm = "PBEWITHHMACSHA512ANDAES_256";

    /**
     * Cipher transformation for asymmetric encryption. Defaults to {@code RSA/ECB/OAEPWithSHA-256AndMGF1Padding} in 7.0+.
     * Set to {@code RSA} (with {@code asymmetric-hybrid=false}, {@code asymmetric-strict-hybrid=false}) only when reading
     * legacy 6.x raw-RSA values. Since 6.0.0 (default hardened in 7.0.0).
     */
    private String asymmetricAlgorithm = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";

    /**
     * Whether asymmetric encryption uses the versioned RSA-wrapped AES-GCM hybrid envelope. Defaults to {@code true} in 7.0+.
     * Since 6.0.0 (default changed to {@code true} in 7.0.0).
     */
    private boolean asymmetricHybrid = true;

    /**
     * When {@code true}, requires incoming asymmetric ciphertexts to match {@link #asymmetricHybrid}
     * (rejecting raw-RSA downgrade in hybrid mode and hybrid envelopes in raw mode). Defaults to {@code true} in 7.0+.
     * Since 6.1.4 (default changed to {@code true} in 7.0.0).
     */
    private boolean asymmetricStrictHybrid = true;

    /**
     * When {@code true} with {@link #asymmetricHybrid}, writes the v2 hybrid envelope using a 256-bit AES DEK and
     * GCM AAD over the envelope header and wrapped key. Decryption accepts both v1 and v2 envelopes.
     * Defaults to {@code true} in 7.0+. Since 6.1.4 (default changed to {@code true} in 7.0.0).
     */
    private boolean asymmetricHybridAuthenticated = true;

    /**
     * When {@code true}, decryption rejects legacy v1 hybrid asymmetric envelopes ({@code JASYPT-HYBRID-GCM\0},
     * 128-bit DEK without GCM AAD) and accepts only authenticated v2 hybrid envelopes ({@code JASYPT-HYBRID-GCM2\0}).
     * Defaults to {@code false} in 7.1.x. Since 7.1.0.
     */
    private boolean asymmetricRejectV1Hybrid = false;

    /**
     * Minimum RSA key modulus size in bits. Defaults to {@code 2048} in 7.0+ ({@code 0} disables validation).
     * Since 6.1.4 (default changed to {@code 2048} in 7.0.0).
     */
    private int asymmetricMinKeyBits = 2048;

    /**
     * Policy guard that fails fast if a quantum-vulnerable or unauthenticated mode (classical RSA, legacy PBE,
     * {@code password-gcm-dual-read}, {@code gcm-legacy-decryption}, or raw AES keys smaller than 256 bits) is
     * configured. Only authenticated AES-256-GCM modes are permitted when {@code true}. Defaults to {@code false}.
     * Since 7.1.0.
     */
    private boolean quantumSafeOnly = false;

    /**
     * Whether to auto-configure a Spring Boot Actuator {@code SanitizingFunction} that masks every property backed
     * by an encrypted ({@code ENC(...)}) value (including placeholder aliases and relaxed names) as well as all
     * {@code jasypt.encryptor.*} encryption settings in {@code /actuator/env} and {@code /actuator/configprops}
     * regardless of property name. Defaults to {@code true}. Since 7.1.0.
     */
    private boolean sanitizeActuator = true;

    /**
     * Controls how decrypted property values are cached in memory: {@code MEMORY} (default, caches until change or
     * refresh), {@code NONE} (zero heap retention; decrypts on every lookup), or {@code TTL} (evicts entries after
     * {@link #cacheTtl}). Since 7.1.0.
     */
    private CacheMode cacheMode = CacheMode.MEMORY;

    /**
     * Time-to-live for cached decrypted property values when {@link #cacheMode} is {@link CacheMode#TTL}.
     * Must be positive; defaults to 5 minutes ({@code PT5M}). Since 7.1.0.
     */
    private Duration cacheTtl = Duration.ofMinutes(5);

    /**
     * Unified {@code JSB\x03} cryptographic suite: {@code xaes-256-gcm}, {@code argon2id-xaes-256-gcm},
     * {@code pbkdf2-xaes-256-gcm}, {@code ml-kem-1024}, {@code x25519-ml-kem-768}, or {@code p384-ml-kem-1024}.
     * Opt-in in 7.2.x; when unset, existing 7.0/7.1 modes apply. Since 7.2.0.
     */
    private String suite = null;

    /**
     * Optional key identifier ({@code kid}, up to 64 UTF-8 bytes) stamped into {@code JSB\x03} headers for
     * live multi-key rotation and auditing. Since 7.2.0.
     */
    private String keyId = null;

    /**
     * Inline PEM or Base64 Post-Quantum ({@code ML-KEM-1024}) or PQ/T hybrid ({@code X25519+ML-KEM-768},
     * {@code P-384+ML-KEM-1024}) public key used for encryption. Since 7.2.0.
     */
    private String pqPublicKeyString = null;

    /**
     * Spring {@link org.springframework.core.io.Resource} location ({@code classpath:} or {@code file:}) for a
     * Post-Quantum or PQ/T hybrid public key. Since 7.2.0.
     */
    private String pqPublicKeyLocation = null;

    /**
     * Inline PEM or Base64 Post-Quantum or PQ/T hybrid private key used for decryption. Since 7.2.0.
     */
    @ToString.Exclude
    private String pqPrivateKeyString = null;

    /**
     * Spring {@link org.springframework.core.io.Resource} location ({@code classpath:} or {@code file:}) for a
     * Post-Quantum or PQ/T hybrid private key. Since 7.2.0.
     */
    private String pqPrivateKeyLocation = null;

    /**
     * Optional SOPS-style wrapped 256-bit Data Encryption Key ({@code ENC(...)}) encrypted with the configured master
     * encryptor (such as {@code p384-ml-kem-1024} or a key ring). Keeps individual property ciphertexts compact
     * (~116-char {@code XAES-256-GCM}) while wrapping the DEK with post-quantum public-key encryption. Since 7.2.0.
     */
    @ToString.Exclude
    private String wrappedDek = null;

    /**
     * Active key ID in {@link #keys} used for encrypting new values in a live multi-key rotation ring.
     * Decryption dispatches in O(1) using each {@code JSB\x03} ciphertext's header {@code kid}. Since 7.2.0.
     */
    private String activeKeyId = null;

    /**
     * Named key entries for a live multi-key rotation ring ({@code jasypt.encryptor.keys.<kid>.*}). Since 7.2.0.
     */
    private Map<String, KeyRingEntry> keys = new LinkedHashMap<>();

    /**
     * RFC 9106 {@code Argon2id} parameters and DoS decryption bounds for {@code suite=argon2id-xaes-256-gcm}.
     * Since 7.2.0.
     */
    @NestedConfigurationProperty
    private Argon2ConfigurationProperties argon2 = new Argon2ConfigurationProperties();

    /**
     * Number of hashing iterations used to derive the encryption key from the password. When not set, the default
     * depends on the hash the algorithm uses: {@code 600000} for the default {@code AES-256-GCM}
     * ({@code PBKDF2WithHmacSHA256}) and other non-SHA-512 algorithms, and {@code 210000} for PBE algorithms based on
     * HMAC-SHA512 (such as {@code PBEWITHHMACSHA512ANDAES_256}). Versions before 6.0 defaulted to {@code 1000}.
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor
     * @see SimpleGCMConfig#getSecretKeyIterations()
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.KeyDerivationDefaults
     */
    private String keyObtentionIterations = null;

    /**
     * The size of the pool of encryptors to be created. Default Value is {@code "1"}.
     */
    private String poolSize = "1";

    /**
     * The name of the {@link java.security.Provider} implementation to be used by the encryptor for obtaining the
     * encryption algorithm. Default Value is {@code null}.
     */
    private String providerName = null;

    /**
     * The class name of the {@link java.security.Provider} implementation to be used by the encryptor for obtaining the
     * encryption algorithm. Default Value is {@code null}.
     */
    private String providerClassName = null;

    /**
     * A {@link com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator} implementation to be used by the encryptor.
     * Default Value is {@code "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator"}.
     */
    private String saltGeneratorClassname = "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator";

    /**
     * An {@link com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator} implementation to be used by the encryptor.
     * Default Value is {@code "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator"}.
     */
    private String ivGeneratorClassname = "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator";

    /**
     * Specify the form in which String output will be encoded. {@code "base64"} or {@code "hexadecimal"}. Default Value
     * is {@code "base64"}.
     */
    private String stringOutputType = "base64";

    /**
     * Specify a PEM/DER base64 encoded string. PEM encoded keys can simply omit the "BEGIN/END PRIVATE KEY" header/footer
     * and just specify the base64 encoded key. This property takes precedence over {@link #setPrivateKeyLocation(String)}
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor
     * @see SimpleAsymmetricConfig#getPrivateKey()
     */
    @ToString.Exclude
    private String privateKeyString = null;

    /**
     * Specify a PEM/DER private key location, in Spring's resource nomenclature (i.e. classpath:resource/path or file:/path/to/file)
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor
     * @see SimpleAsymmetricConfig#getPrivateKeyLocation()
     */
    private String privateKeyLocation = null;

    /**
     * Specify the private key format to use: DER (default) or PEM
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor
     * @see SimpleAsymmetricConfig#getPrivateKeyFormat()
     */
    private KeyFormat privateKeyFormat = KeyFormat.DER;

    /**
     * Specify a PEM/DER base64 encoded string. PEM encoded keys can simply omit the "BEGIN/END PUBLIC KEY" header/footer
     * and just specify the base64 encoded key. This property takes precedence over {@link #setPrivateKeyLocation(String)}
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor
     * @see SimpleAsymmetricConfig#getPublicKey()
     */
    private String publicKeyString = null;

    /**
     * Specify a PEM/DER public key location, in Spring's resource nomenclature (i.e. classpath:resource/path or file:/path/to/file)
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor
     * @see SimpleAsymmetricConfig#getPublicKeyLocation()
     */
    private String publicKeyLocation = null;

    /**
     * Specify the public key format to use: DER (default) or PEM
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor
     * @see SimpleAsymmetricConfig#getPublicKeyFormat()
     */
    private KeyFormat publicKeyFormat = KeyFormat.DER;

    /**
     * Specify a secret key String in base64 for the GCM Algorithm
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor
     * @see SimpleGCMConfig#getSecretKey()
     */
    @ToString.Exclude
    private String gcmSecretKeyString = null;

    /**
     * Specify a secret key resource location in base64 for the GCM Algorithm
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor
     * @see SimpleGCMConfig#getSecretKeyLocation()
     */
    private String gcmSecretKeyLocation = null;

    /**
     * Specify a password for the GCM Algorithm
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor
     * @see SimpleGCMConfig#getSecretKeyPassword()
     */
    @ToString.Exclude
    private String gcmSecretKeyPassword = null;

    /**
     * Specify a 16 byte salt as a base64 String to derive the key from the master password when using GCM encryption.
     * When not set, a random salt is generated. Either way the salt is stored in each encrypted value, so it is not
     * needed to decrypt values written by version 6.0 or later.
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor
     * @see SimpleGCMConfig#getSecretKeySalt()
     */
    private String gcmSecretKeySalt = null;

    /**
     * Maximum iteration count accepted from a password-mode AES-GCM ciphertext header. Defaults to 1,000,000.
     * Raise this trusted local limit to read values created with a higher count. It does not limit the explicitly
     * configured legacy iteration count. Since 6.1.4.
     *
     * @see SimpleGCMConfig#getMaxDecryptionIterations()
     */
    private String gcmMaxDecryptionIterations = null;

    /**
     * Minimum raw AES-GCM key size in bits ({@code 0} by default in 7.1.x for backwards compatibility with existing
     * 128-bit/192-bit raw keys; set to {@code 256} to enforce NIST/CNSA 2.0 AES-256 keys). Automatically enforced
     * as {@code 256} when {@link #quantumSafeOnly} is {@code true}. Non-extractable HSM/PKCS#11 keys are unaffected.
     * Since 7.1.0.
     */
    private int gcmMinKeyBits = 0;

    /**
     * When {@code true} in password-mode AES-GCM without an explicit {@link #gcmSecretKeySalt}, generates a fresh
     * random 16-byte salt per {@code encrypt()} call instead of reusing one salt per encryptor instance.
     * Defaults to {@code false}. Since 7.1.0.
     */
    private boolean gcmPerEncryptionSalt = false;

    /**
     * Maximum number of distinct {@code (salt, iterations)} PBKDF2 derived keys kept in the password-mode AES-GCM
     * LRU cache. Must be positive; defaults to {@code 512}. Since 6.2.0.
     *
     * @see SimpleGCMConfig#getDerivedKeyCacheSize()
     */
    private Integer gcmDerivedKeyCacheSize = null;

    /**
     * Whether values encrypted with {@code jasypt.encryptor.gcm-secret-key-password} by versions before 6.0 can still
     * be decrypted. Those values do not carry their salt and iteration count, so their key is derived with
     * {@code jasypt.encryptor.gcm-secret-key-salt}, or an all-zero salt when that is not set, and with
     * {@code jasypt.encryptor.key-obtention-iterations}, or {@code 1000} when that is not set. Only meant for the
     * time it takes to re-encrypt those values. Default Value is {@code false}. Since 6.0.0.
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor
     * @see SimpleGCMConfig#isLegacyDecryption()
     */
    private Boolean gcmLegacyDecryption = false;

    /**
     * Specify the class names of extra {@link org.springframework.context.ApplicationEvent} events that should trigger a property cache refresh.
     * @see com.ulisesbocchio.jasyptspringboot.caching.RefreshScopeRefreshedEventListener
     */
    private List<String> refreshedEventClasses = emptyList();

    /**
     * Specify an algorithm for the secret key when used with master password
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor
     * @see SimpleGCMConfig#getSecretKeyAlgorithm() ()
     */
    private String gcmSecretKeyAlgorithm = "PBKDF2WithHmacSHA256";

    /**
     * Whether to reset and re-initialize the logging system once the property sources are encryptable, so that
     * encrypted properties used in the logging configuration get decrypted. Set it to {@code false} when the
     * logging configuration uses no encrypted properties and the application customizes logging before the
     * application context is refreshed, since the reset discards such customizations. Default Value is {@code true}.
     * Since 5.0.0.
     */
    private boolean resetLoggingSystem = true;

    /**
     * Whether to wrap property sources during Spring Boot environment preparation, before bean definition post-processors run.
     * This is an opt-in integration for clients that read encrypted values from a {@code BeanDefinitionRegistryPostProcessor}.
     * It uses the built-in encryptor, detector, filter, and resolver; custom beans must not be relied on in this phase.
     * Since 6.0.0.
     */
    private boolean early = false;

    @NestedConfigurationProperty
    private PropertyConfigurationProperties property = new PropertyConfigurationProperties();

    /**
     * <p>getKeyObtentionIterationsInt.</p>
     *
     * @return the configured number of iterations, or {@code null} when it is left to the default
     */
    public Integer getKeyObtentionIterationsInt() {
        return keyObtentionIterations == null ? null : Integer.valueOf(keyObtentionIterations.trim());
    }

    /**
     * Makes these properties describe how versions 6.x encrypted: password mode uses legacy PBE
     * ({@link #passwordGcmLegacyAlgorithm}, default {@code PBEWITHHMACSHA512ANDAES_256}) and asymmetric mode
     * uses raw {@code RSA} without strict/authenticated hybrid enforcement or minimum key-size checks.
     *
     * @since 7.0.0
     */
    public void applyDefaultsBeforeVersion7() {
        if (com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder.isPasswordGcmAlgorithm(algorithm)) {
            algorithm = passwordGcmLegacyAlgorithm;
            passwordGcmDualRead = false;
        }
        asymmetricAlgorithm = "RSA";
        asymmetricHybrid = false;
        asymmetricStrictHybrid = false;
        asymmetricHybridAuthenticated = false;
        asymmetricMinKeyBits = 0;
        // Clear 7.2+ JSB3 / key-ring / wrapped-dek selectors so upgrade reads pre-7.x ciphertexts with pre-7.x defaults
        suite = null;
        keyId = null;
        activeKeyId = null;
        keys = new LinkedHashMap<>();
        wrappedDek = null;
        pqPublicKeyString = null;
        pqPublicKeyLocation = null;
        pqPrivateKeyString = null;
        pqPrivateKeyLocation = null;
    }

    /**
     * Makes these properties describe how versions 3.x, 4.x and 5.x encrypted: every setting whose default changed in
     * 6.0 or 7.0 gets the default it had before 6.0, and AES-GCM with a password also reads the format written before 6.0.
     * This is how the {@code upgrade} tooling reads values it is about to re-encrypt.
     *
     * @since 6.0.0
     */
    public void applyDefaultsBeforeVersion6() {
        applyDefaultsBeforeVersion7();
        if (keyObtentionIterations == null) {
            keyObtentionIterations = String.valueOf(KeyDerivationDefaults.LEGACY_ITERATIONS);
        }
        gcmLegacyDecryption = true;
    }

    @Data
    public static class PropertyConfigurationProperties {

        /**
         * Specify the name of the bean to be provided for a custom
         * {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector}. Default value is
         * {@code "encryptablePropertyDetector"}
         */
        private String detectorBean = "encryptablePropertyDetector";

        /**
         * Specify the name of the bean to be provided for a custom
         * {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver}. Default value is
         * {@code "encryptablePropertyResolver"}
         */
        private String resolverBean = "encryptablePropertyResolver";

        /**
         * Specify the name of the bean to be provided for a custom {@link EncryptablePropertyFilter}. Default value is
         * {@code "encryptablePropertyFilter"}
         */
        private String filterBean = "encryptablePropertyFilter";

        /**
         * Specify a custom {@link String} to identify as prefix of encrypted properties. Default value is
         * {@code "ENC("}
         */
        private String prefix = "ENC(";

        /**
         * Specify a custom {@link String} to identify as suffix of encrypted properties. Default value is {@code ")"}
         */
        private String suffix = ")";

        /**
         * Whether to decrypt encrypted fragments (such as {@code ENC(...)}) embedded within larger single-line or
         * multi-line property values while preserving surrounding text and line breaks. Requires a delimiter-based
         * {@link com.ulisesbocchio.jasyptspringboot.detector.DefaultPropertyDetector} with non-empty prefix and suffix.
         * Default value is {@code false}, which decrypts only when the entire property value is wrapped by the
         * configured detector. Since 6.1.4.
         */
        private boolean decryptEmbedded = false;

        @NestedConfigurationProperty
        private FilterConfigurationProperties filter = new FilterConfigurationProperties();

        @Data
        public static class FilterConfigurationProperties {

            /**
             * Specify the property sources name patterns to be included for decryption
             * by{@link EncryptablePropertyFilter}. Default value is {@code null}
             */
            private List<String> includeSources = null;

            /**
             * Specify the property sources name patterns to be EXCLUDED for decryption
             * by{@link EncryptablePropertyFilter}. Default value is {@code null}
             */
            private List<String> excludeSources = null;

            /**
             * Specify the property name patterns to be included for decryption by{@link EncryptablePropertyFilter}.
             * Default value is {@code null}
             */
            private List<String> includeNames = null;

            /**
             * Specify the property name patterns to be EXCLUDED for decryption by{@link EncryptablePropertyFilter}.
             * A pattern has to match the whole property name. Default value is
             * {@code (?i)^jasypt[._]encryptor[._].*}, the configuration of this library, also when it is given as
             * environment variables: with a custom prefix and an empty suffix, for one, the value of
             * {@code jasypt.encryptor.property.prefix} would otherwise read as an encrypted value.
             */
            private List<String> excludeNames = singletonList("(?i)^jasypt[._]encryptor[._].*");
        }
    }

    /**
     * RFC 9106 {@code Argon2id} work factors and decryption DoS bounds.
     *
     * @since 7.2.0
     */
    @Data
    public static class Argon2ConfigurationProperties {
        /** Memory cost in KiB for encryption (default {@code 19456} = 19 MiB per OWASP). Since 7.2.0. */
        private int memoryKib = Argon2id.DEFAULT_MEMORY_KIB;
        /** Time cost / iterations for encryption (default {@code 2}). Since 7.2.0. */
        private int iterations = Argon2id.DEFAULT_ITERATIONS;
        /** Parallelism / lanes for encryption (default {@code 1}). Since 7.2.0. */
        private int parallelism = Argon2id.DEFAULT_PARALLELISM;
        /** Maximum memory cost in KiB accepted from untrusted ciphertext headers (default {@code 65536} = 64 MiB). Since 7.2.0. */
        private int maxMemoryKib = Argon2id.DEFAULT_MAX_MEMORY_KIB;
        /** Maximum iterations accepted from untrusted ciphertext headers (default {@code 10}). Since 7.2.0. */
        private int maxIterations = Argon2id.DEFAULT_MAX_ITERATIONS;
        /** Maximum parallelism accepted from untrusted ciphertext headers (default {@code 4}). Since 7.2.0. */
        private int maxParallelism = Argon2id.DEFAULT_MAX_PARALLELISM;
    }

    /**
     * Per-key partial {@code Argon2id} overrides inside a key ring entry. Unset ({@code null}) fields inherit the
     * top-level {@link Argon2ConfigurationProperties} values.
     *
     * @since 7.2.0
     */
    @Data
    public static class Argon2OverrideProperties {
        /** Optional memory cost override in KiB. Since 7.2.0. */
        private Integer memoryKib;
        /** Optional time cost / iterations override. Since 7.2.0. */
        private Integer iterations;
        /** Optional parallelism / lanes override. Since 7.2.0. */
        private Integer parallelism;
        /** Optional max memory cost ceiling override in KiB. Since 7.2.0. */
        private Integer maxMemoryKib;
        /** Optional max iterations ceiling override. Since 7.2.0. */
        private Integer maxIterations;
        /** Optional max parallelism ceiling override. Since 7.2.0. */
        private Integer maxParallelism;

        /** Merges any non-null override fields onto {@code base}, returning a complete {@link Argon2ConfigurationProperties}. */
        public Argon2ConfigurationProperties mergeWith(Argon2ConfigurationProperties base) {
            Argon2ConfigurationProperties effective = new Argon2ConfigurationProperties();
            Argon2ConfigurationProperties defaults = base != null ? base : new Argon2ConfigurationProperties();
            effective.setMemoryKib(memoryKib != null ? memoryKib : defaults.getMemoryKib());
            effective.setIterations(iterations != null ? iterations : defaults.getIterations());
            effective.setParallelism(parallelism != null ? parallelism : defaults.getParallelism());
            effective.setMaxMemoryKib(maxMemoryKib != null ? maxMemoryKib : defaults.getMaxMemoryKib());
            effective.setMaxIterations(maxIterations != null ? maxIterations : defaults.getMaxIterations());
            effective.setMaxParallelism(maxParallelism != null ? maxParallelism : defaults.getMaxParallelism());
            return effective;
        }
    }

    /**
     * Individual key definition inside a live multi-key rotation ring ({@code jasypt.encryptor.keys.<kid>.*}).
     *
     * @since 7.2.0
     */
    @Data
    public static class KeyRingEntry {
        /** {@code JSB\x03} suite for this key entry (auto-inferred when omitted). Since 7.2.0. */
        private String suite;
        /** Master password for password-based suites ({@code argon2id-xaes-256-gcm} or {@code pbkdf2-xaes-256-gcm}). Since 7.2.0. */
        @ToString.Exclude
        private String password;
        /** Base64 256-bit raw key for {@code xaes-256-gcm}. Since 7.2.0. */
        @ToString.Exclude
        private String gcmSecretKeyString;
        /** Spring resource location for a Base64 256-bit raw key. Since 7.2.0. */
        private String gcmSecretKeyLocation;
        /** Inline PEM/Base64 PQ or PQ/T hybrid public key. Since 7.2.0. */
        private String pqPublicKeyString;
        /** Spring resource location for a PQ or PQ/T hybrid public key. Since 7.2.0. */
        private String pqPublicKeyLocation;
        /** Inline PEM/Base64 PQ or PQ/T hybrid private key. Since 7.2.0. */
        @ToString.Exclude
        private String pqPrivateKeyString;
        /** Spring resource location for a PQ or PQ/T hybrid private key. Since 7.2.0. */
        private String pqPrivateKeyLocation;
        /** Optional PBKDF2 iterations override for {@code pbkdf2-xaes-256-gcm}. Since 7.2.0. */
        private Integer keyObtentionIterations;
        /** Optional PBKDF2 PRF algorithm ({@code PBKDF2WithHmacSHA256} or {@code PBKDF2WithHmacSHA512}). Since 7.2.0. */
        private String gcmSecretKeyAlgorithm;
        /** Optional partial Argon2id parameters override for this key entry (unset fields inherit global {@code argon2.*}). Since 7.2.0. */
        @NestedConfigurationProperty
        private Argon2OverrideProperties argon2;
    }
}
