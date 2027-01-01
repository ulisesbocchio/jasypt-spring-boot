package com.ulisesbocchio.jasyptspringboot.vault.transit;

/**
 * Minimal client abstraction for HashiCorp Vault Transit encrypt/decrypt endpoints
 * ({@code /v1/{mount}/encrypt/{keyName}} and {@code /v1/{mount}/decrypt/{keyName}}).
 *
 * @since 7.3.0
 */
public interface VaultTransitClient {

    /**
     * Encrypts Base64-encoded plaintext bytes using Vault Transit and returns the Vault ciphertext token
     * (for example {@code "vault:v1:..."}).
     *
     * @param base64Plaintext Base64-encoded 32-byte DEK
     * @return Vault ciphertext token
     */
    String encrypt(String base64Plaintext);

    /**
     * Decrypts a Vault Transit ciphertext token back to Base64-encoded plaintext bytes.
     *
     * @param vaultCiphertext Vault ciphertext token (for example {@code "vault:v1:..."})
     * @return Base64-encoded 32-byte DEK
     */
    String decrypt(String vaultCiphertext);
}
