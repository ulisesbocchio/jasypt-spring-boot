package com.ulisesbocchio.jasyptspringboot.kms.aws;

import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsEnvelopeEncryptor;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Configuration properties for AWS KMS envelope encryption ({@code jasypt.encryptor.kms.aws.*}).
 *
 * @since 7.3.0
 */
@ConfigurationProperties(prefix = "jasypt.encryptor.kms.aws")
public class AwsKmsProperties {

    /**
     * AWS KMS key ID, key ARN, alias name (e.g. {@code alias/app-secrets}), or alias ARN.
     */
    private String keyId;

    /**
     * Optional AWS region override (e.g. {@code us-east-1}); uses the AWS SDK default region chain when omitted.
     */
    private String region;

    /**
     * Optional custom KMS endpoint URI (e.g. VPC endpoint or LocalStack for integration testing).
     */
    private String endpointOverride;

    /**
     * Optional AWS KMS encryption context key-value pairs bound to every wrap/unwrap call.
     */
    private Map<String, String> encryptionContext = new LinkedHashMap<>();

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

    public String getKeyId() {
        return keyId;
    }

    public void setKeyId(String keyId) {
        this.keyId = keyId;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getEndpointOverride() {
        return endpointOverride;
    }

    public void setEndpointOverride(String endpointOverride) {
        this.endpointOverride = endpointOverride;
    }

    public Map<String, String> getEncryptionContext() {
        return encryptionContext;
    }

    public void setEncryptionContext(Map<String, String> encryptionContext) {
        this.encryptionContext = encryptionContext == null ? new LinkedHashMap<>() : new LinkedHashMap<>(encryptionContext);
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
