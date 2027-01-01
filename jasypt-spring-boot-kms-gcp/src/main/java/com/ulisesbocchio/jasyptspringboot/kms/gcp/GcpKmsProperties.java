package com.ulisesbocchio.jasyptspringboot.kms.gcp;

import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsEnvelopeEncryptor;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Configuration properties for Google Cloud KMS envelope encryption ({@code jasypt.encryptor.kms.gcp.*}).
 *
 * @since 7.3.0
 */
@ConfigurationProperties(prefix = "jasypt.encryptor.kms.gcp")
public class GcpKmsProperties {

    /**
     * Full Google Cloud KMS CryptoKey resource name
     * (e.g. {@code projects/my-project/locations/global/keyRings/my-ring/cryptoKeys/my-key}).
     */
    private String keyResourceName;

    /**
     * Optional additional authenticated data (UTF-8) forwarded to GCP KMS Encrypt and Decrypt requests.
     */
    private String additionalAuthenticatedData;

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

    public String getKeyResourceName() {
        return keyResourceName;
    }

    public void setKeyResourceName(String keyResourceName) {
        this.keyResourceName = keyResourceName;
    }

    public String getAdditionalAuthenticatedData() {
        return additionalAuthenticatedData;
    }

    public void setAdditionalAuthenticatedData(String additionalAuthenticatedData) {
        this.additionalAuthenticatedData = additionalAuthenticatedData;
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
