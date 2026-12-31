package com.ulisesbocchio.jasyptspringboot.util;

import lombok.SneakyThrows;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.util.FileCopyUtils;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.interfaces.RSAKey;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;

/**
 * <p>AsymmetricCryptography class.</p>
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
public class AsymmetricCryptography {

    private static final String PRIVATE_KEY_HEADER = "-----BEGIN PRIVATE KEY-----";
    private static final String PUBLIC_KEY_HEADER = "-----BEGIN PUBLIC KEY-----";
    private static final String PRIVATE_KEY_FOOTER = "-----END PRIVATE KEY-----";
    private static final String PUBLIC_KEY_FOOTER = "-----END PUBLIC KEY-----";
    private static final byte[] HYBRID_HEADER = "JASYPT-HYBRID-GCM\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] HYBRID_V2_HEADER = "JASYPT-HYBRID-GCM2\0".getBytes(StandardCharsets.US_ASCII);
    private static final int HYBRID_IV_LENGTH = 12;
    private static final int HYBRID_TAG_LENGTH = 128;
    private final ResourceLoader resourceLoader;
    private final String algorithm;
    private final Provider provider;
    private final String providerName;

    private static final class SecureRandomHolder {
        private static final SecureRandom INSTANCE = new SecureRandom();
    }

    /**
     * <p>Constructor for AsymmetricCryptography.</p>
     *
     * @param resourceLoader a {@link org.springframework.core.io.ResourceLoader} object
     */
    public AsymmetricCryptography(ResourceLoader resourceLoader) {
        this(resourceLoader, "RSA");
    }

    public AsymmetricCryptography(ResourceLoader resourceLoader, String algorithm) {
        this(resourceLoader, algorithm, null, null);
    }

    /**
     * Constructs an {@link AsymmetricCryptography} instance with optional JCA provider routing.
     *
     * @param resourceLoader loader used to resolve key resources
     * @param algorithm JCA RSA cipher transformation
     * @param provider explicit JCA {@link Provider}, or {@code null}
     * @param providerName JCA provider name (used when {@code provider} is {@code null}), or {@code null}
     */
    public AsymmetricCryptography(ResourceLoader resourceLoader, String algorithm, Provider provider, String providerName) {
        this.resourceLoader = resourceLoader;
        this.algorithm = algorithm;
        this.provider = provider;
        this.providerName = providerName != null && !providerName.trim().isEmpty() ? providerName.trim() : null;
    }

    @SneakyThrows
    private byte[] getResourceBytes(Resource resource) {
        return FileCopyUtils.copyToByteArray(resource.getInputStream());
    }

    @SneakyThrows
    private byte[] decodePem(byte[] bytes, String... headers) {
        String pem = new String(bytes, StandardCharsets.UTF_8);
        for (String header : headers) {
            pem = pem.replace(header, "");
        }
        return Base64.getMimeDecoder().decode(pem);
    }

    /**
     * <p>getPrivateKey.</p>
     *
     * @param resourceLocation a {@link java.lang.String} object
     * @param format a {@link com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography.KeyFormat} object
     * @return a {@link java.security.PrivateKey} object
     */
    @SneakyThrows
    public PrivateKey getPrivateKey(String resourceLocation, KeyFormat format) {
        return getPrivateKey(KeyResourceLocations.load(resourceLoader, resourceLocation), format);
    }

    /**
     * <p>getPrivateKey.</p>
     *
     * @param resource a {@link org.springframework.core.io.Resource} object
     * @param format a {@link com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography.KeyFormat} object
     * @return a {@link java.security.PrivateKey} object
     */
    @SneakyThrows
    public PrivateKey getPrivateKey(Resource resource, KeyFormat format) {
        byte[] keyBytes = getResourceBytes(resource);
        if (format == KeyFormat.PEM) {
            keyBytes = decodePem(keyBytes, PRIVATE_KEY_HEADER, PRIVATE_KEY_FOOTER);
        }
        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
        KeyFactory kf = createKeyFactory("RSA");
        return kf.generatePrivate(spec);
    }

    /**
     * <p>getPublicKey.</p>
     *
     * @param resourceLocation a {@link java.lang.String} object
     * @param format a {@link com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography.KeyFormat} object
     * @return a {@link java.security.PublicKey} object
     */
    @SneakyThrows
    public PublicKey getPublicKey(String resourceLocation, KeyFormat format) {
        return getPublicKey(KeyResourceLocations.load(resourceLoader, resourceLocation), format);
    }

    /**
     * <p>getPublicKey.</p>
     *
     * @param resource a {@link org.springframework.core.io.Resource} object
     * @param format a {@link com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography.KeyFormat} object
     * @return a {@link java.security.PublicKey} object
     */
    @SneakyThrows
    public PublicKey getPublicKey(Resource resource, KeyFormat format) {
        byte[] keyBytes = getResourceBytes(resource);
        if (format == KeyFormat.PEM) {
            keyBytes = decodePem(keyBytes, PUBLIC_KEY_HEADER, PUBLIC_KEY_FOOTER);
        }
        X509EncodedKeySpec spec = new X509EncodedKeySpec(keyBytes);
        KeyFactory kf = createKeyFactory("RSA");
        return kf.generatePublic(spec);
    }

    /**
     * Validates that an RSA key meets the configured minimum modulus size (when {@code minKeyBits > 0}).
     *
     * @param key the RSA key to validate
     * @param minKeyBits minimum required key size in bits ({@code <= 0} disables validation)
     */
    public static void validateMinKeyBits(RSAKey key, int minKeyBits) {
        if (minKeyBits > 0) {
            int bitLength = key.getModulus().bitLength();
            if (bitLength < minKeyBits) {
                throw new IllegalArgumentException(
                        "RSA key size " + bitLength + " bits is below the configured minimum of " + minKeyBits + " bits");
            }
        }
    }

    /**
     * <p>encrypt.</p>
     *
     * @param msg an array of {@link byte} objects
     * @param key a {@link java.security.PublicKey} object
     * @return an array of {@link byte} objects
     */
    @SneakyThrows
    public byte[] encrypt(byte[] msg, PublicKey key) {
        final Cipher cipher = createCipher(algorithm);
        OAEPParameterSpec oaepSpec = oaepPrimarySpec(algorithm);
        if (oaepSpec != null) {
            cipher.init(Cipher.ENCRYPT_MODE, key, oaepSpec);
        } else {
            cipher.init(Cipher.ENCRYPT_MODE, key);
        }
        return cipher.doFinal(msg);
    }

    @SneakyThrows
    private byte[] wrapKey(SecretKey secretKey, PublicKey key) {
        final Cipher cipher = createCipher(algorithm);
        OAEPParameterSpec oaepSpec = oaepPrimarySpec(algorithm);
        if (oaepSpec != null) {
            cipher.init(Cipher.WRAP_MODE, key, oaepSpec);
        } else {
            cipher.init(Cipher.WRAP_MODE, key);
        }
        return cipher.wrap(secretKey);
    }

    @SneakyThrows
    public byte[] encryptHybrid(byte[] msg, PublicKey key) {
        return encryptHybrid(msg, key, false);
    }

    /**
     * Encrypts {@code msg} with an ephemeral AES-GCM key wrapped by RSA.
     * When {@code authenticatedEnvelope} is {@code true}, writes the v2 envelope using a 256-bit AES key
     * and binds {@code header || encryptedKeyLength || ivLength || encryptedKey} as GCM AAD.
     *
     * @param msg plaintext bytes
     * @param key recipient RSA public key
     * @param authenticatedEnvelope whether to emit the authenticated v2 hybrid envelope
     * @return serialized hybrid ciphertext
     */
    @SneakyThrows
    public byte[] encryptHybrid(byte[] msg, PublicKey key, boolean authenticatedEnvelope) {
        SecureRandom random = SecureRandomHolder.INSTANCE;
        KeyGenerator keyGenerator = createKeyGenerator("AES");
        keyGenerator.init(authenticatedEnvelope ? 256 : 128, random);
        SecretKey secretKey = keyGenerator.generateKey();
        byte[] iv = new byte[HYBRID_IV_LENGTH];
        random.nextBytes(iv);

        byte[] encodedKey = secretKey.getEncoded();
        final byte[] encryptedKey;
        if (encodedKey != null) {
            try {
                encryptedKey = encrypt(encodedKey, key);
            } finally {
                Arrays.fill(encodedKey, (byte) 0);
            }
        } else {
            encryptedKey = wrapKey(secretKey, key);
        }

        byte[] header = authenticatedEnvelope ? HYBRID_V2_HEADER : HYBRID_HEADER;
        byte[] aad = authenticatedEnvelope
                ? ByteBuffer.allocate(header.length + Integer.BYTES * 2 + encryptedKey.length)
                        .put(header)
                        .putInt(encryptedKey.length)
                        .putInt(iv.length)
                        .put(encryptedKey)
                        .array()
                : null;

        Cipher aes = createCipher("AES/GCM/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(HYBRID_TAG_LENGTH, iv));
        if (aad != null) {
            aes.updateAAD(aad);
        }
        byte[] encryptedMessage = aes.doFinal(msg);

        return ByteBuffer.allocate(header.length + Integer.BYTES * 2 + encryptedKey.length + iv.length + encryptedMessage.length)
                .put(header)
                .putInt(encryptedKey.length)
                .putInt(iv.length)
                .put(encryptedKey)
                .put(iv)
                .put(encryptedMessage)
                .array();
    }

    /**
     * <p>decrypt.</p>
     *
     * @param msg an array of {@link byte} objects
     * @param key a {@link java.security.PrivateKey} object
     * @return an array of {@link byte} objects
     */
    @SneakyThrows
    public byte[] decrypt(byte[] msg, PrivateKey key) {
        if (isHybridV2(msg)) {
            return decryptHybrid(msg, key, HYBRID_V2_HEADER, true);
        }
        if (isHybrid(msg)) {
            return decryptHybrid(msg, key, HYBRID_HEADER, false);
        }
        return decryptRsa(msg, key);
    }

    /**
     * Decrypts a ciphertext while optionally enforcing whether it must match the configured hybrid mode.
     *
     * @param msg ciphertext bytes
     * @param key recipient RSA private key
     * @param expectHybrid expected hybrid mode when {@code strictHybrid} is enabled
     * @param strictHybrid when {@code true}, rejects raw RSA in hybrid mode and hybrid envelopes in raw mode
     * @return decrypted plaintext bytes
     */
    @SneakyThrows
    public byte[] decrypt(byte[] msg, PrivateKey key, boolean expectHybrid, boolean strictHybrid) {
        return decrypt(msg, key, expectHybrid, strictHybrid, false);
    }

    /**
     * Decrypts a ciphertext while optionally enforcing hybrid mode and rejecting legacy unauthenticated v1 hybrid envelopes.
     *
     * @param msg            ciphertext bytes
     * @param key            recipient RSA private key
     * @param expectHybrid   expected hybrid mode when {@code strictHybrid} is enabled
     * @param strictHybrid   when {@code true}, rejects raw RSA in hybrid mode and hybrid envelopes in raw mode
     * @param rejectV1Hybrid when {@code true}, rejects legacy v1 hybrid envelopes ({@code JASYPT-HYBRID-GCM\0}, 128-bit DEK, no AAD)
     * @return decrypted plaintext bytes
     * @since 7.1.0
     */
    @SneakyThrows
    public byte[] decrypt(byte[] msg, PrivateKey key, boolean expectHybrid, boolean strictHybrid, boolean rejectV1Hybrid) {
        boolean v2 = isHybridV2(msg);
        boolean v1 = !v2 && isHybrid(msg);
        boolean hybridEnvelope = v1 || v2;
        if (strictHybrid && hybridEnvelope != expectHybrid) {
            throw new IllegalArgumentException(expectHybrid
                    ? "Expected hybrid asymmetric ciphertext but received non-hybrid payload"
                    : "Received hybrid asymmetric ciphertext while hybrid mode is disabled");
        }
        if (v1 && rejectV1Hybrid) {
            throw new IllegalArgumentException(
                    "Legacy unauthenticated v1 hybrid asymmetric ciphertext (JASYPT-HYBRID-GCM, 128-bit DEK, no AAD) "
                            + "is rejected because asymmetric-reject-v1-hybrid is enabled; re-encrypt to authenticated v2 hybrid (JASYPT-HYBRID-GCM2)");
        }
        if (v2) {
            return decryptHybrid(msg, key, HYBRID_V2_HEADER, true);
        }
        if (v1) {
            return decryptHybrid(msg, key, HYBRID_HEADER, false);
        }
        return decryptRsa(msg, key);
    }

    private byte[] decryptRsa(byte[] msg, PrivateKey key) throws GeneralSecurityException {
        OAEPParameterSpec oaepSpec = oaepPrimarySpec(algorithm);
        if (oaepSpec != null) {
            try {
                final Cipher cipher = createCipher(algorithm);
                cipher.init(Cipher.DECRYPT_MODE, key, oaepSpec);
                return cipher.doFinal(msg);
            } catch (GeneralSecurityException primaryFailure) {
                OAEPParameterSpec legacySpec = oaepLegacySha1MgfSpec(algorithm);
                if (legacySpec != null) {
                    try {
                        final Cipher fallback = createCipher(algorithm);
                        fallback.init(Cipher.DECRYPT_MODE, key, legacySpec);
                        return fallback.doFinal(msg);
                    } catch (GeneralSecurityException fallbackFailure) {
                        primaryFailure.addSuppressed(fallbackFailure);
                    }
                }
                throw primaryFailure;
            }
        }
        final Cipher cipher = createCipher(algorithm);
        cipher.init(Cipher.DECRYPT_MODE, key);
        return cipher.doFinal(msg);
    }

    private Cipher createCipher(String transformation) throws GeneralSecurityException {
        if (provider != null) {
            return Cipher.getInstance(transformation, provider);
        }
        if (providerName != null) {
            return Cipher.getInstance(transformation, providerName);
        }
        return Cipher.getInstance(transformation);
    }

    private KeyFactory createKeyFactory(String keyAlgorithm) throws GeneralSecurityException {
        if (provider != null) {
            return KeyFactory.getInstance(keyAlgorithm, provider);
        }
        if (providerName != null) {
            return KeyFactory.getInstance(keyAlgorithm, providerName);
        }
        return KeyFactory.getInstance(keyAlgorithm);
    }

    private KeyGenerator createKeyGenerator(String keyAlgorithm) throws GeneralSecurityException {
        if (provider != null) {
            return KeyGenerator.getInstance(keyAlgorithm, provider);
        }
        if (providerName != null) {
            return KeyGenerator.getInstance(keyAlgorithm, providerName);
        }
        return KeyGenerator.getInstance(keyAlgorithm);
    }

    private SecretKey unwrapAesKey(byte[] encryptedKey, PrivateKey key) throws GeneralSecurityException {
        OAEPParameterSpec oaepSpec = oaepPrimarySpec(algorithm);
        if (oaepSpec != null) {
            try {
                final Cipher cipher = createCipher(algorithm);
                cipher.init(Cipher.UNWRAP_MODE, key, oaepSpec);
                return (SecretKey) cipher.unwrap(encryptedKey, "AES", Cipher.SECRET_KEY);
            } catch (GeneralSecurityException primaryFailure) {
                OAEPParameterSpec legacySpec = oaepLegacySha1MgfSpec(algorithm);
                if (legacySpec != null) {
                    try {
                        final Cipher fallback = createCipher(algorithm);
                        fallback.init(Cipher.UNWRAP_MODE, key, legacySpec);
                        return (SecretKey) fallback.unwrap(encryptedKey, "AES", Cipher.SECRET_KEY);
                    } catch (GeneralSecurityException fallbackFailure) {
                        primaryFailure.addSuppressed(fallbackFailure);
                    }
                }
                throw primaryFailure;
            }
        }
        final Cipher cipher = createCipher(algorithm);
        cipher.init(Cipher.UNWRAP_MODE, key);
        return (SecretKey) cipher.unwrap(encryptedKey, "AES", Cipher.SECRET_KEY);
    }

    private static String normalizeTransformation(String transformation) {
        if (transformation == null) {
            return null;
        }
        String[] parts = transformation.split("/", -1);
        StringBuilder normalized = new StringBuilder(transformation.length());
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                normalized.append('/');
            }
            normalized.append(parts[i].trim());
        }
        return normalized.toString().toUpperCase(Locale.ROOT);
    }

    private static OAEPParameterSpec oaepPrimarySpec(String transformation) {
        String normalized = normalizeTransformation(transformation);
        if (normalized == null) {
            return null;
        }
        switch (normalized) {
            case "RSA/ECB/OAEPWITHSHA-256ANDMGF1PADDING":
                return new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);
            case "RSA/ECB/OAEPWITHSHA-384ANDMGF1PADDING":
                return new OAEPParameterSpec("SHA-384", "MGF1", MGF1ParameterSpec.SHA384, PSource.PSpecified.DEFAULT);
            case "RSA/ECB/OAEPWITHSHA-512ANDMGF1PADDING":
                return new OAEPParameterSpec("SHA-512", "MGF1", MGF1ParameterSpec.SHA512, PSource.PSpecified.DEFAULT);
            default:
                return null;
        }
    }

    private static OAEPParameterSpec oaepLegacySha1MgfSpec(String transformation) {
        String normalized = normalizeTransformation(transformation);
        if (normalized == null) {
            return null;
        }
        switch (normalized) {
            case "RSA/ECB/OAEPWITHSHA-256ANDMGF1PADDING":
                return new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT);
            case "RSA/ECB/OAEPWITHSHA-384ANDMGF1PADDING":
                return new OAEPParameterSpec("SHA-384", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT);
            case "RSA/ECB/OAEPWITHSHA-512ANDMGF1PADDING":
                return new OAEPParameterSpec("SHA-512", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT);
            default:
                return null;
        }
    }

    @SneakyThrows
    private byte[] decryptHybrid(byte[] msg, PrivateKey key, byte[] header, boolean authenticatedEnvelope) {
        ByteBuffer format = ByteBuffer.wrap(msg);
        format.position(header.length);
        int encryptedKeyLength = format.getInt();
        int ivLength = format.getInt();
        if (encryptedKeyLength <= 0 || ivLength != HYBRID_IV_LENGTH
                || (long) encryptedKeyLength + ivLength + HYBRID_TAG_LENGTH / Byte.SIZE > format.remaining()) {
            throw new IllegalArgumentException("Invalid hybrid asymmetric ciphertext");
        }
        byte[] encryptedKey = new byte[encryptedKeyLength];
        format.get(encryptedKey);
        byte[] iv = new byte[ivLength];
        format.get(iv);
        int ciphertextOffset = format.position();
        int ciphertextLength = format.remaining();

        Cipher aes = createCipher("AES/GCM/NoPadding");
        GCMParameterSpec gcmSpec = new GCMParameterSpec(HYBRID_TAG_LENGTH, iv);
        try {
            byte[] rawAesKey = decryptRsa(encryptedKey, key);
            SecretKey secretKey;
            try {
                secretKey = new SecretKeySpec(rawAesKey, "AES");
            } finally {
                Arrays.fill(rawAesKey, (byte) 0);
            }
            aes.init(Cipher.DECRYPT_MODE, secretKey, gcmSpec);
        } catch (GeneralSecurityException | UnsupportedOperationException decryptFailure) {
            try {
                SecretKey unwrappedKey = unwrapAesKey(encryptedKey, key);
                aes = createCipher("AES/GCM/NoPadding");
                aes.init(Cipher.DECRYPT_MODE, unwrappedKey, gcmSpec);
            } catch (GeneralSecurityException | UnsupportedOperationException unwrapFailure) {
                decryptFailure.addSuppressed(unwrapFailure);
                throw decryptFailure;
            }
        }
        if (authenticatedEnvelope) {
            aes.updateAAD(msg, 0, header.length + Integer.BYTES * 2 + encryptedKeyLength);
        }
        return aes.doFinal(msg, ciphertextOffset, ciphertextLength);
    }

    private static boolean isHybrid(byte[] msg) {
        return hasHeader(msg, HYBRID_HEADER);
    }

    private static boolean isHybridV2(byte[] msg) {
        return hasHeader(msg, HYBRID_V2_HEADER);
    }

    private static boolean hasHeader(byte[] msg, byte[] header) {
        if (msg == null || msg.length < header.length + Integer.BYTES * 2) {
            return false;
        }
        for (int i = 0; i < header.length; i++) {
            if (msg[i] != header[i]) {
                return false;
            }
        }
        return true;
    }

    public enum KeyFormat {
        DER,
        PEM;
    }
}
