package com.ulisesbocchio.jasyptspringboot.crypto;

/**
 * Generates initialization vectors (IVs) for symmetric and password-based ciphers.
 * @since 6.2.0
 */
public interface IvGenerator {

    /**
     * Generates an IV of the requested length in bytes, or an empty array when no IV is used.
     *
     * @param lengthBytes number of IV bytes to generate
     * @return generated IV bytes (or empty array)
     */
    byte[] generateIv(int lengthBytes);

    /**
     * Whether the plain IV is prepended to encrypted payloads so decryption can recover it.
     *
     * @return {@code true} if the IV is embedded in ciphertext output
     */
    boolean includePlainIvInEncryptionResults();
}
