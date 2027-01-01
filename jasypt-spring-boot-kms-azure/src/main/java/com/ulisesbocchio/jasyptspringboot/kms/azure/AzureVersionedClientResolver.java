package com.ulisesbocchio.jasyptspringboot.kms.azure;

import com.azure.security.keyvault.keys.cryptography.CryptographyClient;

/**
 * Optional strategy bean for resolving version-pinned Azure Key Vault {@link CryptographyClient}
 * instances when unwrapping rotated keys under a versionless {@code key-identifier}.
 * <p>
 * Register a custom bean of this type when using a custom {@link CryptographyClient} with bespoke
 * credentials, HTTP pipeline, or proxy configuration.
 *
 * @since 7.3.0
 */
@FunctionalInterface
public interface AzureVersionedClientResolver {

    /**
     * Returns a {@link CryptographyClient} targeting the given validated versioned key identifier URL.
     *
     * @param versionedKeyIdentifier full versioned key URL (same vault origin and key name already verified)
     * @return client targeting {@code versionedKeyIdentifier}
     */
    CryptographyClient resolve(String versionedKeyIdentifier);
}
