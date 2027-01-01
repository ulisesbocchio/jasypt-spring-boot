package com.ulisesbocchio.jasyptspringboot.vault.transit;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsKeyWrapper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/**
 * {@link KmsKeyWrapper} backed by HashiCorp Vault Transit ({@link VaultTransitClient}).
 *
 * @since 7.3.0
 */
public final class VaultTransitKeyWrapper implements KmsKeyWrapper {

    /** Canonical provider identifier stamped into {@code JSB\x03} {@code 0x20} headers. */
    public static final String PROVIDER_ID = "vault-transit";

    private final VaultTransitClient client;

    public VaultTransitKeyWrapper(VaultTransitClient client) {
        this.client = Objects.requireNonNull(client, "client must not be null");
    }

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public byte[] wrapKey(byte[] plaintextDek) {
        String encodedDek = Base64.getEncoder().encodeToString(plaintextDek);
        String vaultCiphertext = client.encrypt(encodedDek);
        if (vaultCiphertext == null || vaultCiphertext.isBlank()) {
            throw new EncryptionException("Vault Transit returned empty ciphertext");
        }
        return vaultCiphertext.trim().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public byte[] unwrapKey(byte[] wrappedDek) {
        String vaultCiphertext = new String(wrappedDek, StandardCharsets.UTF_8).trim();
        String base64Plaintext = client.decrypt(vaultCiphertext);
        if (base64Plaintext == null || base64Plaintext.isBlank()) {
            throw new EncryptionException("Vault Transit returned empty plaintext");
        }
        try {
            return Base64.getDecoder().decode(base64Plaintext.trim());
        } catch (IllegalArgumentException e) {
            throw new EncryptionException("Vault Transit returned invalid Base64 plaintext DEK", e);
        }
    }
}
