package com.ulisesbocchio.jasyptspringboot.encryptor;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.SneakyThrows;
import org.jasypt.iv.IvGenerator;
import org.jasypt.salt.SaltGenerator;
import org.jasypt.salt.ZeroSaltGenerator;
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
 */
@Data
@NoArgsConstructor
public class SimpleGCMConfig {
    private ResourceLoader resourceLoader = new DefaultResourceLoader();
    private Resource secretKeyResource;
    private String secretKeyLocation;
    private String secretKey;
    private String secretKeyPassword;
    private String secretKeySalt;
    private String algorithm = "AES/GCM/NoPadding";
    private String secretKeyAlgorithm = "PBKDF2WithHmacSHA256";
    /**
     * PBKDF2 iterations used to derive the key from {@link #secretKeyPassword} when encrypting. The value is stored in
     * every encrypted value, so decryption does not depend on it.
     */
    private int secretKeyIterations = KeyDerivationDefaults.HMAC_SHA256_ITERATIONS;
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
                                                .map(resourceLoader::getResource)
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

    /**
     * The generator of the salt used to derive the key from the password when encrypting: the configured generator or
     * salt, otherwise a random one. The salt is stored in every encrypted value.
     *
     * @return a {@link org.jasypt.salt.SaltGenerator} object
     */
    public SaltGenerator getSecretKeySaltGenerator() {
        return Optional.ofNullable(getConfiguredSaltGenerator()).orElseGet(SecureRandomSaltGenerator::new);
    }

    /**
     * The generator of the salt for the values described in {@link #isLegacyDecryption()}: the configured generator
     * or salt, otherwise the all-zero salt that versions before 6.0 fell back to.
     *
     * @return a {@link org.jasypt.salt.SaltGenerator} object
     */
    public SaltGenerator getLegacySecretKeySaltGenerator() {
        return Optional.ofNullable(getConfiguredSaltGenerator()).orElseGet(ZeroSaltGenerator::new);
    }

    @SneakyThrows
    private Provider instantiateProvider(String className) {
        return (Provider) Class.forName(className).getDeclaredConstructor().newInstance();
    }

    public Optional<Provider> getActualProvider() {
        return Optional.ofNullable(providerClassName)
                .filter(name -> !name.trim().isEmpty())
                .map(this::instantiateProvider);
    }

    @SneakyThrows
    private IvGenerator instantiateIvGenerator() {
        return (IvGenerator)Class.forName(this.ivGeneratorClassName).newInstance();
    }

    /**
     * <p>getActualIvGenerator.</p>
     *
     * @return a {@link org.jasypt.iv.IvGenerator} object
     */
    public IvGenerator getActualIvGenerator() {
        return Optional.ofNullable(ivGenerator).orElseGet(this::instantiateIvGenerator);
    }
}
