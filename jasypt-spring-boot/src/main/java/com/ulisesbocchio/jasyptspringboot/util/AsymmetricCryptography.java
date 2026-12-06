package com.ulisesbocchio.jasyptspringboot.util;

import lombok.SneakyThrows;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.util.FileCopyUtils;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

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
    private static final int HYBRID_IV_LENGTH = 12;
    private static final int HYBRID_TAG_LENGTH = 128;
    private final ResourceLoader resourceLoader;
    private final String algorithm;

    /**
     * <p>Constructor for AsymmetricCryptography.</p>
     *
     * @param resourceLoader a {@link org.springframework.core.io.ResourceLoader} object
     */
    public AsymmetricCryptography(ResourceLoader resourceLoader) {
        this(resourceLoader, "RSA");
    }

    public AsymmetricCryptography(ResourceLoader resourceLoader, String algorithm) {
        this.resourceLoader = resourceLoader;
        this.algorithm = algorithm;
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
        return getPrivateKey(resourceLoader.getResource(resourceLocation), format);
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
        KeyFactory kf = KeyFactory.getInstance("RSA");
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
        return getPublicKey(resourceLoader.getResource(resourceLocation), format);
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
        KeyFactory kf = KeyFactory.getInstance("RSA");
        return kf.generatePublic(spec);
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
        final Cipher cipher = Cipher.getInstance(algorithm);
        cipher.init(Cipher.ENCRYPT_MODE, key);
        return cipher.doFinal(msg);
    }

    @SneakyThrows
    public byte[] encryptHybrid(byte[] msg, PublicKey key) {
        KeyGenerator keyGenerator = KeyGenerator.getInstance("AES");
        keyGenerator.init(128);
        SecretKey secretKey = keyGenerator.generateKey();
        byte[] iv = new byte[HYBRID_IV_LENGTH];
        new SecureRandom().nextBytes(iv);

        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(HYBRID_TAG_LENGTH, iv));
        byte[] encryptedMessage = aes.doFinal(msg);
        byte[] encryptedKey = encrypt(secretKey.getEncoded(), key);

        return ByteBuffer.allocate(HYBRID_HEADER.length + Integer.BYTES * 2 + encryptedKey.length + iv.length + encryptedMessage.length)
                .put(HYBRID_HEADER)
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
        if (isHybrid(msg)) {
            return decryptHybrid(msg, key);
        }
        return decryptRsa(msg, key);
    }

    @SneakyThrows
    private byte[] decryptRsa(byte[] msg, PrivateKey key) {
        final Cipher cipher = Cipher.getInstance(algorithm);
        cipher.init(Cipher.DECRYPT_MODE, key);
        return cipher.doFinal(msg);
    }

    @SneakyThrows
    private byte[] decryptHybrid(byte[] msg, PrivateKey key) {
        ByteBuffer format = ByteBuffer.wrap(msg);
        format.position(HYBRID_HEADER.length);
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
        byte[] encryptedMessage = new byte[format.remaining()];
        format.get(encryptedMessage);

        SecretKey secretKey = new SecretKeySpec(decryptRsa(encryptedKey, key), "AES");
        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(HYBRID_TAG_LENGTH, iv));
        return aes.doFinal(encryptedMessage);
    }

    private static boolean isHybrid(byte[] msg) {
        if (msg.length < HYBRID_HEADER.length + Integer.BYTES * 2) {
            return false;
        }
        for (int i = 0; i < HYBRID_HEADER.length; i++) {
            if (msg[i] != HYBRID_HEADER[i]) {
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
