package com.ulisesbocchio.jasyptspringboot.properties;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy;
import com.ulisesbocchio.jasyptspringboot.encryptor.KeyDerivationDefaults;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography.KeyFormat;
import lombok.Data;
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
import java.util.Collections;
import java.util.List;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;

/**
 * Partially used to load {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter} config.
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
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
     * {@link org.jasypt.encryption.StringEncryptor}. Default Value is {@code jasyptStringEncryptor}.
     */
    private String bean = "jasyptStringEncryptor";

    /**
     * Master Password used for Encryption/Decryption of properties.
     *
     * @see org.jasypt.encryption.pbe.PBEStringEncryptor
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor
     * @see org.jasypt.encryption.pbe.config.StringPBEConfig#getPassword()
     * @see SimpleGCMConfig#getSecretKeyPassword()
     */
    private String password;

    /**
     * Encryption/Decryption Algorithm to be used by Jasypt. Default Value is {@code "PBEWITHHMACSHA512ANDAES_256"}.
     * Set to {@code "AES-256-GCM"} (or {@code "AES/GCM/NoPadding"}) with {@code jasypt.encryptor.password} to opt in
     * to authenticated AES-256-GCM password encryption ahead of 7.0.
     *
     * @see org.jasypt.encryption.pbe.PBEStringEncryptor
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor
     * @see org.jasypt.encryption.pbe.config.StringPBEConfig#getAlgorithm()
     * @see SimpleGCMConfig#getAlgorithm()
     */
    private String algorithm = "PBEWITHHMACSHA512ANDAES_256";

    /**
     * Opt-in migration helper for password-based authenticated AES-GCM ({@code jasypt.encryptor.password} with
     * {@code jasypt.encryptor.algorithm=AES-256-GCM} or {@code AES/GCM/NoPadding}): when {@code true}, new values are
     * encrypted as authenticated AES-256-GCM ({@code JSB\x02} header) while existing legacy PBE ciphertexts without
     * the {@code JSB\x02} header remain decryptable using {@link #passwordGcmLegacyAlgorithm}. Values carrying the
     * {@code JSB\x02} header are never downgraded to PBE on authentication failure. Default Value is {@code false}.
     */
    private boolean passwordGcmDualRead = false;

    /**
     * Legacy PBE algorithm used to decrypt non-{@code JSB\x02} ciphertexts when {@link #passwordGcmDualRead} is
     * enabled. Default Value is {@code "PBEWITHHMACSHA512ANDAES_256"}.
     */
    private String passwordGcmLegacyAlgorithm = "PBEWITHHMACSHA512ANDAES_256";

    /**
     * Cipher transformation for asymmetric encryption. Defaults to {@code RSA}, preserving the historical provider
     * default. A full transformation such as {@code RSA/ECB/PKCS1Padding} can be supplied for portability.
     */
    private String asymmetricAlgorithm = "RSA";

    /**
     * Whether asymmetric encryption should use the versioned RSA-wrapped AES-GCM format for values longer than RSA
     * can encrypt directly. Existing raw-RSA ciphertext remains decryptable unless {@link #asymmetricStrictHybrid}
     * is also enabled.
     */
    private boolean asymmetricHybrid = false;

    /**
     * Opt-in hardening for asymmetric decryption: when {@code true}, requires incoming ciphertexts to match
     * {@link #asymmetricHybrid} (rejecting raw-RSA downgrade in hybrid mode and hybrid envelopes in raw mode).
     * Defaults to {@code false} in 6.x for backwards compatibility.
     */
    private boolean asymmetricStrictHybrid = false;

    /**
     * Opt-in hardening for hybrid asymmetric encryption: when {@code true} with {@link #asymmetricHybrid},
     * writes the v2 hybrid envelope using a 256-bit AES DEK and GCM AAD over the envelope header and wrapped key.
     * Decryption always accepts both v1 and v2 envelopes. Defaults to {@code false} in 6.x for compatibility
     * with older readers.
     */
    private boolean asymmetricHybridAuthenticated = false;

    /**
     * Optional minimum RSA key modulus size in bits (for example {@code 2048}). {@code 0} disables validation in 6.x.
     */
    private int asymmetricMinKeyBits = 0;

    /**
     * Number of hashing iterations used to derive the encryption key from the password. When not set, the default
     * depends on the hash the algorithm uses: {@code 210000} for algorithms based on HMAC-SHA512, such as the default
     * {@code PBEWITHHMACSHA512ANDAES_256}, and {@code 600000} otherwise, which includes AES-GCM with a password. Versions
     * before 6.0 defaulted to {@code 1000}; set that value explicitly to keep reading values they encrypted with
     * {@code jasypt.encryptor.password}.
     *
     * @see org.jasypt.encryption.pbe.PBEStringEncryptor
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor
     * @see org.jasypt.encryption.pbe.config.StringPBEConfig#getKeyObtentionIterations()
     * @see SimpleGCMConfig#getSecretKeyIterations()
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.KeyDerivationDefaults
     */
    private String keyObtentionIterations = null;

    /**
     * The size of the pool of encryptors to be created. Default Value is {@code "1"}.
     *
     * @see org.jasypt.encryption.pbe.PBEStringEncryptor
     * @see org.jasypt.encryption.pbe.config.StringPBEConfig#getPoolSize()
     */
    private String poolSize = "1";

    /**
     * The name of the {@link java.security.Provider} implementation to be used by the encryptor for obtaining the
     * encryption algorithm. Default Value is {@code null}.
     *
     * @see org.jasypt.encryption.pbe.PBEStringEncryptor
     * @see org.jasypt.encryption.pbe.config.StringPBEConfig#getProviderName()
     */
    private String providerName = null;

    /**
     * The class name of the {@link java.security.Provider} implementation to be used by the encryptor for obtaining the
     * encryption algorithm. Default Value is {@code null}.
     *
     * @see org.jasypt.encryption.pbe.PBEStringEncryptor
     * @see org.jasypt.encryption.pbe.config.SimpleStringPBEConfig#setProviderClassName(String)
     */
    private String providerClassName = null;

    /**
     * A {@link org.jasypt.salt.SaltGenerator} implementation to be used by the encryptor. Default Value is
     * {@code "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator"}.
     *
     * @see org.jasypt.encryption.pbe.PBEStringEncryptor
     * @see org.jasypt.encryption.pbe.config.StringPBEConfig#getSaltGenerator()
     */
    private String saltGeneratorClassname = "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator";

    /**
     * A {@link org.jasypt.iv.IvGenerator} implementation to be used by the encryptor. Default Value is
     * {@code "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator"}.
     *
     * @see org.jasypt.encryption.pbe.PBEStringEncryptor
     * @see org.jasypt.encryption.pbe.config.StringPBEConfig#getIvGenerator()
     */
    private String ivGeneratorClassname = "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator";

    /**
     * Specify the form in which String output will be encoded. {@code "base64"} or {@code "hexadecimal"}. Default Value
     * is {@code "base64"}.
     *
     * @see org.jasypt.encryption.pbe.PBEStringEncryptor
     * @see org.jasypt.encryption.pbe.config.StringPBEConfig#getStringOutputType()
     */
    private String stringOutputType = "base64";

    /**
     * Specify a PEM/DER base64 encoded string. PEM encoded keys can simply omit the "BEGIN/END PRIVATE KEY" header/footer
     * and just specify the base64 encoded key. This property takes precedence over {@link #setPrivateKeyLocation(String)}
     *
     * @see com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor
     * @see SimpleAsymmetricConfig#getPrivateKey()
     */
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
     * configured legacy iteration count.
     *
     * @see SimpleGCMConfig#getMaxDecryptionIterations()
     */
    private String gcmMaxDecryptionIterations = null;

    /**
     * Maximum number of distinct {@code (salt, iterations)} PBKDF2 derived keys kept in the password-mode AES-GCM
     * LRU cache. Must be positive; defaults to {@code 512}.
     *
     * @see SimpleGCMConfig#getDerivedKeyCacheSize()
     */
    private Integer gcmDerivedKeyCacheSize = null;

    /**
     * Whether values encrypted with {@code jasypt.encryptor.gcm-secret-key-password} by versions before 6.0 can still
     * be decrypted. Those values do not carry their salt and iteration count, so their key is derived with
     * {@code jasypt.encryptor.gcm-secret-key-salt}, or an all-zero salt when that is not set, and with
     * {@code jasypt.encryptor.key-obtention-iterations}, or {@code 1000} when that is not set. Only meant for the
     * time it takes to re-encrypt those values. Default Value is {@code false}.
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
     */
    private boolean resetLoggingSystem = true;

    /**
     * Whether to wrap property sources during Spring Boot environment preparation, before bean definition post-processors run.
     * This is an opt-in integration for clients that read encrypted values from a {@code BeanDefinitionRegistryPostProcessor}.
     * It uses the built-in encryptor, detector, filter, and resolver; custom beans must not be relied on in this phase.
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
     * Makes these properties describe how versions 3.x, 4.x and 5.x encrypted: every setting whose default changed in 6.0
     * and that is not set gets the default it had before, and AES-GCM with a password also reads the format written
     * before 6.0. This is how the Maven plugin's {@code upgrade} goal reads the values it is about to re-encrypt.
     */
    public void applyDefaultsBeforeVersion6() {
        if (keyObtentionIterations == null) {
            keyObtentionIterations = String.valueOf(KeyDerivationDefaults.LEGACY_ITERATIONS);
        }
        gcmLegacyDecryption = true;
    }

    /**
     * Compatibility alias for callers that used the pre-6.0 migration helper name.
     *
     * @deprecated use {@link #applyDefaultsBeforeVersion6()}; scheduled for removal in 7.0.
     */
    @Deprecated(since = "6.2.0", forRemoval = true)
    public void applyDefaultsBeforeVersion5() {
        applyDefaultsBeforeVersion6();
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
         * configured detector.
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
}
