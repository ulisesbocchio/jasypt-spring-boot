package com.ulisesbocchio.jasyptspringboot.caching;

/**
 * Controls how decrypted property values are cached in memory by {@link CachingResolver}.
 *
 * @since 7.1.0
 */
public enum CacheMode {
    /**
     * Cache decrypted values in memory until the underlying property value changes or a refresh event occurs (default).
     */
    MEMORY,

    /**
     * Never retain decrypted plaintext values in the resolver cache (decrypts on every property lookup to minimize
     * heap-dump exposure).
     */
    NONE,

    /**
     * Retain decrypted values in memory for at most {@code jasypt.encryptor.cache-ttl} before evicting and
     * re-decrypting on subsequent reads.
     */
    TTL
}
