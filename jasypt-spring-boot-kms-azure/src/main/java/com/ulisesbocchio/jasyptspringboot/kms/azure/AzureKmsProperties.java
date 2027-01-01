package com.ulisesbocchio.jasyptspringboot.kms.azure;

import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsEnvelopeEncryptor;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Configuration properties for Azure Key Vault envelope encryption ({@code jasypt.encryptor.kms.azure.*}).
 *
 * @since 7.3.0
 */
@ConfigurationProperties(prefix = "jasypt.encryptor.kms.azure")
public class AzureKmsProperties {

    /**
     * Full Azure Key Vault key identifier URL
     * (e.g. {@code https://my-vault.vault.azure.net/keys/app-key/0123456789abcdef}).
     */
    private String keyIdentifier;

    /**
     * Key wrap algorithm used by Azure Key Vault CryptographyClient. Default: {@code RSA-OAEP-256}.
     */
    private String wrapAlgorithm = "RSA-OAEP-256";

    /**
     * Optional short {@code kid} stamped into the {@code JSB\x03} header (1–64 UTF-8 bytes) for key-ring attribution and CBOMs.
     */
    private String keyAliasId;

    /**
     * TTL for the bounded unwrapped-DEK cache ({@code 0s} disables caching). Default: {@code 5m}.
     */
    private Duration cacheTtl = KmsEnvelopeEncryptor.DEFAULT_CACHE_TTL;

    /**
     * Maximum number of unwrapped DEKs kept in the bounded LRU cache ({@code 0} disables caching). Default: {@code 64}.
     */
    private int cacheMaxEntries = KmsEnvelopeEncryptor.DEFAULT_CACHE_MAX_ENTRIES;

    public String getKeyIdentifier() {
        return keyIdentifier;
    }

    public void setKeyIdentifier(String keyIdentifier) {
        this.keyIdentifier = keyIdentifier;
    }

    public String getWrapAlgorithm() {
        return wrapAlgorithm;
    }

    public void setWrapAlgorithm(String wrapAlgorithm) {
        this.wrapAlgorithm = wrapAlgorithm;
    }

    public String getKeyAliasId() {
        return keyAliasId;
    }

    public void setKeyAliasId(String keyAliasId) {
        this.keyAliasId = keyAliasId;
    }

    public Duration getCacheTtl() {
        return cacheTtl;
    }

    public void setCacheTtl(Duration cacheTtl) {
        this.cacheTtl = cacheTtl;
    }

    public int getCacheMaxEntries() {
        return cacheMaxEntries;
    }

    public void setCacheMaxEntries(int cacheMaxEntries) {
        this.cacheMaxEntries = cacheMaxEntries;
    }
}
