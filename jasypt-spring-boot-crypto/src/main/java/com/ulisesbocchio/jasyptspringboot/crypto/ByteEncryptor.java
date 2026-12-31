package com.ulisesbocchio.jasyptspringboot.crypto;

/**
 * Library-owned SPI for encrypting and decrypting byte arrays without requiring {@code org.jasypt} types.
 * @since 6.2.0
 */
public interface ByteEncryptor {

    /**
     * Encrypts a plaintext byte array.
     *
     * @param message plaintext bytes
     * @return encrypted bytes
     */
    byte[] encrypt(byte[] message);

    /**
     * Decrypts a previously encrypted byte array.
     *
     * @param encryptedMessage encrypted bytes
     * @return decrypted plaintext bytes
     */
    byte[] decrypt(byte[] encryptedMessage);
}
