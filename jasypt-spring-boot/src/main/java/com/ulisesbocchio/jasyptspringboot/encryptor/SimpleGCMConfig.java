package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.crypto.GeneratorRegistry;
import com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.ZeroSaltGenerator;
import com.ulisesbocchio.jasyptspringboot.util.KeyResourceLocations;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.SneakyThrows;
import lombok.ToString;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.Provider;
import java.util.Optional;

/**
 * <p>SimpleGCMConfig class.</p>
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 * @since 3.0.4
 */
@Data
@NoArgsConstructor
public class SimpleGCMConfig {
    /** Default capacity of the password-mode derived-key LRU cache. */
    public static final int DEFAULT_DERIVED_KEY_CACHE_SIZE = 512;

    private ResourceLoader resourceLoader = new DefaultResourceLoader();
    private Resource secretKeyResource;
    private String secretKeyLocation;
    @ToString.Exclude
    private String secretKey;
    @ToString.Exclude
    private String secretKeyPassword;
    private String secretKeySalt;
    /**
     * Minimum raw AES key size in bits ({@code 0} by default in 7.1.x for backwards compatibility with existing
     * 128-bit/192-bit raw keys; set to {@code 256} to enforce NIST/CNSA 2.0 AES-256 keys).
     * Ignored for non-extractable HSM/PKCS#11 {@link SecretKey} instances whose {@link SecretKey#getEncoded()} returns {@code null}.
     *
     * @since 7.1.0
     */
    private int minKeyBits = 0;
    /**
     * When {@code true} in password mode (without an explicit fixed salt), generates a fresh random 16-byte salt
     * for every {@code encrypt()} call instead of reusing one salt per encryptor instance. Defaults to {@code false}.
     *
     * @since 7.1.0
     */
    private boolean perEncryptionSalt = false;
    private String algorithm = "AES/GCM/NoPadding";
    private String secretKeyAlgorithm = "PBKDF2WithHmacSHA256";
    /**
     * PBKDF2 iterations used to derive the key from {@link #secretKeyPassword} when encrypting. The value is stored in
     * every encrypted value, so decryption does not depend on this setting, but the stored count must not exceed
     * {@link #maxDecryptionIterations}.
     */
    private int secretKeyIterations = KeyDerivationDefaults.HMAC_SHA256_ITERATIONS;
    /**
     * Maximum iteration count accepted from a password-mode ciphertext header. This is a trusted local resource
     * limit, independent of the configured encryption and legacy-decryption iteration counts. Raise it explicitly
     * when reading values written with a higher count, including values encrypted by this instance. Valid values
     * are 1 through {@link SimpleGCMByteEncryptor#MAX_KEY_ITERATIONS}; the default is 1,000,000.
     */
    private int maxDecryptionIterations = 1_000_000;
    /**
     * Maximum number of distinct {@code (salt, iterations)} PBKDF2 derived keys retained in the password-mode LRU
     * cache. Must be positive; defaults to {@value #DEFAULT_DERIVED_KEY_CACHE_SIZE}.
     */
    private int derivedKeyCacheSize = DEFAULT_DERIVED_KEY_CACHE_SIZE;
    /**
     * Whether values written in password mode by versions before 6.0 can still be decrypted. Those values do not
     * carry their salt and iteration count, so their key is derived from {@link #getLegacySecretKeySaltGenerator()}
     * and {@link #legacySecretKeyIterations}. New values are never written that way.
     */
    private boolean legacyDecryption = false;
    /**
     * PBKDF2 iterations for the values described in {@link #legacyDecryption}.
     */
    private int legacySecretKeyIterations = KeyDerivationDefaults.LEGACY_ITERATIONS;
    @ToString.Exclude
    private SecretKey actualKey = null;
    private SaltGenerator saltGenerator = null;
    private IvGenerator ivGenerator = null;
    private String ivGeneratorClassName = "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator";
    private String providerName;
    private String providerClassName;

    private Resource loadResource(Resource asResource, String asString, String asLocation) {
        return Optional.ofNullable(asResource)
                .orElseGet(() ->
                        Optional.ofNullable(asString)
                                .map(pk -> (Resource) new ByteArrayResource(pk.getBytes(StandardCharsets.UTF_8)))
                                .orElseGet(() ->
                                        Optional.ofNullable(asLocation)
                                                .map(location -> KeyResourceLocations.load(resourceLoader, location))
                                                .orElseThrow(() -> new IllegalArgumentException("Unable to load secret key. Either resource, key as string, or resource location must be provided"))));
    }

    /**
     * <p>loadSecretKeyResource.</p>
     *
     * @return a {@link org.springframework.core.io.Resource} object
     */
    public Resource loadSecretKeyResource() {
        return loadResource(secretKeyResource, secretKey, secretKeyLocation);
    }

    /**
     * <p>getSecretKeyPasswordChars.</p>
     *
     * @return an array of {@link char} objects
     */
    public char[] getSecretKeyPasswordChars() {
        return secretKeyPassword.toCharArray();
    }

    private SaltGenerator getConfiguredSaltGenerator() {
        return saltGenerator != null ?
                saltGenerator :
                (secretKeySalt == null ?
                        null :
                        new FixedBase64ByteArraySaltGenerator(secretKeySalt));
    }

    boolean hasExplicitSalt() {
        if (secretKeySalt != null) {
            return true;
        }
        if (saltGenerator == null) {
            return false;
        }
        return !(saltGenerator instanceof SecureRandomSaltGenerator)
                && !(saltGenerator instanceof com.ulisesbocchio.jasyptspringboot.crypto.RandomSaltGenerator);
    }

    /**
     * The generator of the salt used to derive the key from the password when encrypting: the configured generator or
     * salt, otherwise a random one. The salt is stored in every encrypted value.
     *
     * @return a {@link SaltGenerator} object
     */
    public SaltGenerator getSecretKeySaltGenerator() {
        return Optional.ofNullable(getConfiguredSaltGenerator()).orElseGet(SecureRandomSaltGenerator::new);
    }

    /**
     * The generator of the salt for the values described in {@link #isLegacyDecryption()}: the configured generator
     * or salt, otherwise the all-zero salt that versions before 6.0 fell back to.
     *
     * @return a {@link SaltGenerator} object
     */
    public SaltGenerator getLegacySecretKeySaltGenerator() {
        return Optional.ofNullable(getConfiguredSaltGenerator()).orElseGet(ZeroSaltGenerator::new);
    }

    @SneakyThrows
    private Provider instantiateProvider(String className) {
        Class<?> clazz = loadClassWithoutInit(className);
        if (!Provider.class.isAssignableFrom(clazz)) {
            throw new IllegalArgumentException("Configured provider class " + className + " does not extend " + Provider.class.getName());
        }
        return (Provider) clazz.getDeclaredConstructor().newInstance();
    }

    public Optional<Provider> getActualProvider() {
        return Optional.ofNullable(providerClassName)
                .filter(name -> !name.trim().isEmpty())
                .map(this::instantiateProvider);
    }

    @SneakyThrows
    private IvGenerator instantiateIvGenerator() {
        if (this.ivGeneratorClassName == null || this.ivGeneratorClassName.isBlank()
                || GeneratorRegistry.isKnownIvAlias(this.ivGeneratorClassName)) {
            return GeneratorRegistry.resolveIvGenerator(this.ivGeneratorClassName);
        }
        Class<?> clazz = loadClassWithoutInit(this.ivGeneratorClassName.trim());
        if (!IvGenerator.class.isAssignableFrom(clazz)) {
            throw new IllegalArgumentException("Configured IV generator class " + this.ivGeneratorClassName + " does not implement " + IvGenerator.class.getName());
        }
        return (IvGenerator) clazz.getDeclaredConstructor().newInstance();
    }

    private static Class<?> loadClassWithoutInit(String className) throws ClassNotFoundException {
        try {
            return Class.forName(className, false, org.springframework.util.ClassUtils.getDefaultClassLoader());
        } catch (ClassNotFoundException e) {
            return Class.forName(className, false, SimpleGCMConfig.class.getClassLoader());
        }
    }

    /**
     * <p>getActualIvGenerator.</p>
     *
     * @return a {@link IvGenerator} object
     */
    public IvGenerator getActualIvGenerator() {
        return Optional.ofNullable(ivGenerator).orElseGet(this::instantiateIvGenerator);
    }
}
