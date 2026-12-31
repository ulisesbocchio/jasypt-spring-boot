package com.ulisesbocchio.jasyptspringboot.crypto;

/**
 * Library-owned SPI for encrypting and decrypting strings without requiring {@code org.jasypt} types.
 * <p>
 * Implementations registered as Spring beans (for example under the default name {@code jasyptStringEncryptor})
 * are accepted alongside legacy {@code org.jasypt.encryption.StringEncryptor} beans starting in 6.2 and become
 * the primary SPI in 7.0.
 * @since 6.2.0
 */
public interface StringEncryptor {

    /**
     * Encrypts a plaintext string.
     *
     * @param message plaintext string (may be {@code null} depending on implementation)
     * @return encrypted string representation
     */
    String encrypt(String message);

    /**
     * Decrypts a previously encrypted string.
     *
     * @param encryptedMessage encrypted string representation
     * @return decrypted plaintext string
     */
    String decrypt(String encryptedMessage);
}
