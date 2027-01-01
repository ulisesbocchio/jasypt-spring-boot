package com.ulisesbocchio.jasyptspringboot.vault.transit;

import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsEnvelopeEncryptor;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Configuration properties for HashiCorp Vault Transit envelope encryption ({@code jasypt.encryptor.kms.vault.*}).
 *
 * @since 7.3.0
 */
@ConfigurationProperties(prefix = "jasypt.encryptor.kms.vault")
public class VaultTransitProperties {

    /**
     * Vault server base URI (e.g. {@code https://vault.example.com:8200}). HTTPS is enforced for non-loopback hosts
     * unless {@code allow-insecure-http=true}.
     */
    private String uri;

    /**
     * Vault authentication token (optional when {@code token-file} or {@code VAULT_TOKEN} environment variable is set).
     */
    private String token;

    /**
     * Optional filesystem path containing the Vault authentication token (e.g. Vault Agent sink file).
     */
    private String tokenFile;

    /**
     * Optional Vault Enterprise / HCP Vault namespace ({@code X-Vault-Namespace} header).
     */
    private String namespace;

    /**
     * Vault Transit secrets engine mount path. Default: {@code transit}.
     */
    private String mount = "transit";

    /**
     * Vault Transit encryption key name.
     */
    private String keyName;

    /**
     * Optional UTF-8 key-derivation context (Base64-encoded before sending to Vault when using derived transit keys).
     */
    private String context;

    /**
     * Explicitly allow plaintext {@code http://} for non-loopback Vault URIs. Default: {@code false}.
     */
    private boolean allowInsecureHttp = false;

    /**
     * HTTP connect timeout for Vault Transit requests. Default: {@code 5s}.
     */
    private Duration connectTimeout = Duration.ofSeconds(5);

    /**
     * HTTP read timeout for Vault Transit requests. Default: {@code 10s}.
     */
    private Duration readTimeout = Duration.ofSeconds(10);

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

    public String getUri() {
        return uri;
    }

    public void setUri(String uri) {
        this.uri = uri;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getTokenFile() {
        return tokenFile;
    }

    public void setTokenFile(String tokenFile) {
        this.tokenFile = tokenFile;
    }

    public String getNamespace() {
        return namespace;
    }

    public void setNamespace(String namespace) {
        this.namespace = namespace;
    }

    public String getMount() {
        return mount;
    }

    public void setMount(String mount) {
        this.mount = mount;
    }

    public String getKeyName() {
        return keyName;
    }

    public void setKeyName(String keyName) {
        this.keyName = keyName;
    }

    public String getContext() {
        return context;
    }

    public void setContext(String context) {
        this.context = context;
    }

    public boolean isAllowInsecureHttp() {
        return allowInsecureHttp;
    }

    public void setAllowInsecureHttp(boolean allowInsecureHttp) {
        this.allowInsecureHttp = allowInsecureHttp;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getReadTimeout() {
        return readTimeout;
    }

    public void setReadTimeout(Duration readTimeout) {
        this.readTimeout = readTimeout;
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

    @Override
    public String toString() {
        return "VaultTransitProperties{uri='" + uri + "', token='[REDACTED]', tokenFile='" + tokenFile
                + "', namespace='" + namespace + "', mount='" + mount + "', keyName='" + keyName + "'}";
    }
}
