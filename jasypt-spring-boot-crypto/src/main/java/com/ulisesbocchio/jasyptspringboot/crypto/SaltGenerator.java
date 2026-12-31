package com.ulisesbocchio.jasyptspringboot.crypto;

/**
 * Generates salts for password-based key derivation.
 * @since 6.2.0
 */
public interface SaltGenerator {

    /**
     * Generates a salt of the requested length in bytes.
     *
     * @param lengthBytes number of salt bytes to generate
     * @return generated salt bytes
     */
    byte[] generateSalt(int lengthBytes);

    /**
     * Whether the plain salt is prepended to encrypted payloads so decryption can recover it.
     *
     * @return {@code true} if the salt is embedded in ciphertext output
     */
    boolean includePlainSaltInEncryptionResults();
}
