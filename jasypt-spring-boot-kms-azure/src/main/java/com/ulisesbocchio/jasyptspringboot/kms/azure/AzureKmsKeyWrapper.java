package com.ulisesbocchio.jasyptspringboot.kms.azure;

import com.azure.security.keyvault.keys.cryptography.CryptographyClient;
import com.azure.security.keyvault.keys.cryptography.models.KeyWrapAlgorithm;
import com.azure.security.keyvault.keys.cryptography.models.UnwrapResult;
import com.azure.security.keyvault.keys.cryptography.models.WrapResult;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsKeyWrapper;

import java.util.Objects;

/**
 * {@link KmsKeyWrapper} backed by Azure Key Vault Keys {@link CryptographyClient}.
 *
 * @since 7.3.0
 */
public final class AzureKmsKeyWrapper implements KmsKeyWrapper {

    /** Canonical provider identifier stamped into {@code JSB\x03} {@code 0x20} headers. */
    public static final String PROVIDER_ID = "azure-kv";

    private final CryptographyClient cryptographyClient;
    private final KeyWrapAlgorithm wrapAlgorithm;

    public AzureKmsKeyWrapper(CryptographyClient cryptographyClient, KeyWrapAlgorithm wrapAlgorithm) {
        this.cryptographyClient = Objects.requireNonNull(cryptographyClient, "cryptographyClient must not be null");
        this.wrapAlgorithm = Objects.requireNonNull(wrapAlgorithm, "wrapAlgorithm must not be null");
    }

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public byte[] wrapKey(byte[] plaintextDek) {
        try {
            WrapResult result = cryptographyClient.wrapKey(wrapAlgorithm, plaintextDek);
            return result.getEncryptedKey();
        } catch (RuntimeException e) {
            throw new EncryptionException("Azure Key Vault wrapKey failed with algorithm " + wrapAlgorithm, e);
        }
    }

    @Override
    public byte[] unwrapKey(byte[] wrappedDek) {
        try {
            UnwrapResult result = cryptographyClient.unwrapKey(wrapAlgorithm, wrappedDek);
            return result.getKey();
        } catch (RuntimeException e) {
            throw new EncryptionException("Azure Key Vault unwrapKey failed with algorithm " + wrapAlgorithm, e);
        }
    }
}
