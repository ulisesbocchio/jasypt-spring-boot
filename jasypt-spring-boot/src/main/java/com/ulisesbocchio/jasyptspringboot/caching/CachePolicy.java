package com.ulisesbocchio.jasyptspringboot.caching;

import org.springframework.util.Assert;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Caching policy for {@link CachingResolver}. Supports both immutable static policies and dynamically resolved
 * policies (for custom {@code EncryptableEnvironment} instances created before application configuration loads).
 *
 * @since 7.1.0
 */
public final class CachePolicy {

    /** Default TTL when {@link CacheMode#TTL} is selected without an explicit duration. */
    public static final Duration DEFAULT_TTL = Duration.ofMinutes(5);

    private static final CachePolicy MEMORY_INSTANCE = new CachePolicy(CacheMode.MEMORY, Duration.ZERO, null);
    private static final CachePolicy NONE_INSTANCE = new CachePolicy(CacheMode.NONE, Duration.ZERO, null);

    private final CacheMode mode;
    private final Duration ttl;
    private final Supplier<CachePolicy> supplier;

    private CachePolicy(CacheMode mode, Duration ttl, Supplier<CachePolicy> supplier) {
        this.mode = mode;
        this.ttl = ttl;
        this.supplier = supplier;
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
        return new CachePolicy(CacheMode.TTL, ttl, null);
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
     * Returns a dynamically resolved {@link CachePolicy} backed by {@code supplier}.
     *
     * @param supplier supplier returning the active policy (falls back to {@link #memory()} if it returns {@code null})
     * @return dynamic cache policy
     */
    public static CachePolicy dynamic(Supplier<CachePolicy> supplier) {
        Assert.notNull(supplier, "cache policy supplier must not be null");
        return new CachePolicy(null, null, supplier);
    }

    /**
     * Resolves a consistent snapshot of this policy (returns {@code this} for static policies).
     *
     * @return resolved static policy
     */
    public CachePolicy resolve() {
        if (supplier == null) {
            return this;
        }
        CachePolicy resolved = supplier.get();
        if (resolved == null) {
            return MEMORY_INSTANCE;
        }
        return resolved.supplier == null ? resolved : resolved.resolve();
    }

    /**
     * Returns the configured {@link CacheMode}.
     *
     * @return cache mode
     */
    public CacheMode getMode() {
        return resolve().mode;
    }

    /**
     * Returns the configured TTL (positive for {@link CacheMode#TTL}, {@link Duration#ZERO} otherwise).
     *
     * @return TTL duration
     */
    public Duration getTtl() {
        return resolve().ttl;
    }

    long getTtlNanos() {
        return resolve().ttl.toNanos();
    }
}
