package com.ulisesbocchio.jasyptspringboot.caching;

import org.springframework.util.Assert;

import java.time.Duration;

/**
 * Immutable caching policy for {@link CachingResolver}.
 *
 * @since 7.1.0
 */
public final class CachePolicy {

    /** Default TTL when {@link CacheMode#TTL} is selected without an explicit duration. */
    public static final Duration DEFAULT_TTL = Duration.ofMinutes(5);

    private static final CachePolicy MEMORY_INSTANCE = new CachePolicy(CacheMode.MEMORY, Duration.ZERO);
    private static final CachePolicy NONE_INSTANCE = new CachePolicy(CacheMode.NONE, Duration.ZERO);

    private final CacheMode mode;
    private final Duration ttl;

    private CachePolicy(CacheMode mode, Duration ttl) {
        this.mode = mode;
        this.ttl = ttl;
    }

    /**
     * Returns the default in-memory caching policy.
     *
     * @return {@link CacheMode#MEMORY} policy
     */
    public static CachePolicy memory() {
        return MEMORY_INSTANCE;
    }

    /**
     * Returns a zero-retention policy that never caches decrypted values in memory.
     *
     * @return {@link CacheMode#NONE} policy
     */
    public static CachePolicy none() {
        return NONE_INSTANCE;
    }

    /**
     * Returns a time-bounded caching policy that expires cached entries after {@code ttl}.
     *
     * @param ttl positive duration to keep decrypted entries in memory
     * @return {@link CacheMode#TTL} policy
     */
    public static CachePolicy ttl(Duration ttl) {
        Assert.notNull(ttl, "cache-ttl must not be null when cache-mode is TTL");
        Assert.isTrue(!ttl.isZero() && !ttl.isNegative(), "cache-ttl must be positive when cache-mode is TTL");
        return new CachePolicy(CacheMode.TTL, ttl);
    }

    /**
     * Builds a {@link CachePolicy} from a configured mode and optional TTL.
     *
     * @param mode cache mode (defaults to {@link CacheMode#MEMORY} when {@code null})
     * @param ttl  TTL duration (used only when {@code mode == CacheMode.TTL}; defaults to {@link #DEFAULT_TTL} when {@code null})
     * @return immutable cache policy
     */
    public static CachePolicy of(CacheMode mode, Duration ttl) {
        CacheMode effectiveMode = mode == null ? CacheMode.MEMORY : mode;
        return switch (effectiveMode) {
            case MEMORY -> MEMORY_INSTANCE;
            case NONE -> NONE_INSTANCE;
            case TTL -> ttl(ttl == null ? DEFAULT_TTL : ttl);
        };
    }

    /**
     * Returns the configured {@link CacheMode}.
     *
     * @return cache mode
     */
    public CacheMode getMode() {
        return mode;
    }

    /**
     * Returns the configured TTL (positive for {@link CacheMode#TTL}, {@link Duration#ZERO} otherwise).
     *
     * @return TTL duration
     */
    public Duration getTtl() {
        return ttl;
    }

    long getTtlNanos() {
        return ttl.toNanos();
    }
}
