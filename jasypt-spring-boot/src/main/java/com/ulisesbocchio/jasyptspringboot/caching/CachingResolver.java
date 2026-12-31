package com.ulisesbocchio.jasyptspringboot.caching;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.exception.DecryptionException;
import com.ulisesbocchio.jasyptspringboot.resolver.DefaultPropertyResolver;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.PropertySource;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * <p>CachingResolver class.</p>
 * Handles the actual caching and resolution logic.
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
@Slf4j
public class CachingResolver {
    private static final ThreadLocal<Integer> RESOLUTION_DEPTH = new ThreadLocal<>();
    private static final ScheduledExecutorService TTL_EVICTOR = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "jasypt-cache-ttl-evictor");
        t.setDaemon(true);
        return t;
    });

    private final EncryptablePropertyResolver resolver;
    private final EncryptablePropertyFilter filter;
    /**
     * -- GETTER --
     *  <p>Get the delegate PropertySource.</p>
     *
     * @return the delegate PropertySource
     */
    @Getter
    private final PropertySource<?> delegate;
    private final CachePolicy cachePolicy;
    private final LongSupplier nanoTimeSupplier;
    private final ConcurrentHashMap<String, CachedValue> cache;
    private final Object cacheWriteLock = new Object();
    private final AtomicLong generation = new AtomicLong();
    private final ThreadLocal<Set<String>> activeFilterEvaluations = new ThreadLocal<>();

    /**
     * <p>Constructor for CachingResolver.</p>
     *
     * @param resolver a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver} object
     * @param filter   a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter} object
     * @param delegate the delegate PropertySource to retrieve values from
     */
    public CachingResolver(EncryptablePropertyResolver resolver, EncryptablePropertyFilter filter, PropertySource<?> delegate) {
        this(resolver, filter, delegate, CachePolicy.memory(), System::nanoTime);
    }

    /**
     * Creates a {@link CachingResolver} with an explicit {@link CachePolicy}.
     *
     * @param resolver    property value resolver
     * @param filter      property filter
     * @param delegate    delegate property source
     * @param cachePolicy cache retention policy ({@code null} defaults to {@link CachePolicy#memory()})
     * @since 7.1.0
     */
    public CachingResolver(EncryptablePropertyResolver resolver, EncryptablePropertyFilter filter, PropertySource<?> delegate, CachePolicy cachePolicy) {
        this(resolver, filter, delegate, cachePolicy, System::nanoTime);
    }

    CachingResolver(EncryptablePropertyResolver resolver, EncryptablePropertyFilter filter, PropertySource<?> delegate,
                    CachePolicy cachePolicy, LongSupplier nanoTimeSupplier) {
        this.resolver = resolver;
        this.filter = filter;
        this.delegate = delegate;
        this.cachePolicy = cachePolicy == null ? CachePolicy.memory() : cachePolicy;
        this.nanoTimeSupplier = nanoTimeSupplier == null ? System::nanoTime : nanoTimeSupplier;
        this.cache = new ConcurrentHashMap<>();
    }

    /**
     * <p>Resolve property with caching.</p>
     * Retrieves the property value from the delegate and resolves it if needed.
     * The purpose of this cache is to reduce the cost of decryption,
     * so it's not a bad idea to read the original property every time, it's generally fast.
     *
     * @param name the property name
     * @return the resolved property value or the original value
     */
    public Object resolveProperty(String name) {
        Object originalValue = delegate.getProperty(name);

        if (!(originalValue instanceof String)) {
            //Because we read the original property every time, if it isn't a String,
            // there's no point in caching it.
            return originalValue;
        }

        Set<String> activeNames = activeFilterEvaluations.get();
        boolean inFilterForName = activeNames != null && activeNames.contains(name);
        if (!inFilterForName && !isIncludedByFilter(name)) {
            if (cache.containsKey(name)) {
                cache.remove(name);
            }
            DefaultPropertyResolver.markNestedExcluded();
            return originalValue;
        }

        CachePolicy activePolicy = cachePolicy.resolve();
        CacheMode mode = activePolicy.getMode();
        if (mode == CacheMode.NONE) {
            if (!cache.isEmpty()) {
                synchronized (cacheWriteLock) {
                    cache.clear();
                }
            }
        }
        CachedValue cachedValue = mode == CacheMode.NONE ? null : cache.get(name);
        if (cachedValue != null && mode == CacheMode.TTL
                && cachedValue.expiresAtNanos - nanoTimeSupplier.getAsLong() <= 0) {
            cache.remove(name, cachedValue);
            cachedValue = null;
        }
        if (cachedValue != null && cachedValue.generation == generation.get()
                && Objects.equals(originalValue, cachedValue.originValue)
                // A value left encrypted is only good for as long as another source overrides the property.
                && (!cachedValue.undecryptable || resolver.isOverridden(delegate, name))) {
            // If the original property has not changed, it is safe to return the cached result.
            if (!Objects.equals(cachedValue.originValue, cachedValue.resolvedValue)) {
                DefaultPropertyResolver.markNestedDecryption();
            }
            return cachedValue.resolvedValue;
        }

        if (inFilterForName) {
            return originalValue;
        }

        // originalValue must be String here and filter included it
        String originStringValue = (String) originalValue;
        Integer depthObj = RESOLUTION_DEPTH.get();
        int depth = depthObj != null ? depthObj : 0;
        long startGeneration = generation.get();
        String resolved;
        boolean undecryptable = false;
        RESOLUTION_DEPTH.set(depth + 1);
        try {
            resolved = resolver.resolvePropertyValue(originStringValue);
        } catch (DecryptionException | EncryptionException e) {
            if (!resolver.isOverridden(delegate, name)) {
                throw e;
            }
            // The environment never returns this value, so reading the source directly must not fail on it.
            log.debug("Property '{}' of property source '{}' cannot be decrypted and is left as is: a property source of higher precedence overrides it", name, delegate.getName());
            resolved = originStringValue;
            undecryptable = true;
        } finally {
            if (depth == 0) {
                RESOLUTION_DEPTH.remove();
            } else {
                RESOLUTION_DEPTH.set(depth);
            }
        }
        if (mode == CacheMode.NONE || depth > 0 || generation.get() != startGeneration) {
            // Caching disabled, read while another property is being resolved on this thread, or while a cache
            // refresh occurred concurrently: do not publish an entry to the cache.
            return resolved;
        }
        if (!isIncludedByFilter(name)) {
            cache.remove(name);
            return resolved;
        }
        synchronized (cacheWriteLock) {
            CachePolicy publishPolicy = cachePolicy.resolve();
            CacheMode publishMode = publishPolicy.getMode();
            if (publishMode == CacheMode.NONE || generation.get() != startGeneration) {
                if (publishMode == CacheMode.NONE) {
                    cache.clear();
                }
                return resolved;
            }
            long ttlNanos = publishMode == CacheMode.TTL ? publishPolicy.getTtlNanos() : 0L;
            long expiresAtNanos = publishMode == CacheMode.TTL ? nanoTimeSupplier.getAsLong() + ttlNanos : 0L;
            CachedValue newCachedValue = new CachedValue(originStringValue, resolved, undecryptable, startGeneration, expiresAtNanos);
            // If the mapping relationship in the cache changes during
            // the calculation process, then ignore it directly.
            boolean stored;
            if (cachedValue == null) {
                stored = cache.putIfAbsent(name, newCachedValue) == null;
            } else {
                stored = cache.replace(name, cachedValue, newCachedValue);
            }
            if (stored && publishMode == CacheMode.TTL) {
                scheduleEviction(name, newCachedValue, ttlNanos);
            }
        }
        // return the result calculated this time
        return resolved;
    }

    private void scheduleEviction(String name, CachedValue entry, long ttlNanos) {
        WeakReference<ConcurrentHashMap<String, CachedValue>> cacheRef = new WeakReference<>(cache);
        WeakReference<CachedValue> entryRef = new WeakReference<>(entry);
        TTL_EVICTOR.schedule(() -> {
            ConcurrentHashMap<String, CachedValue> map = cacheRef.get();
            CachedValue expected = entryRef.get();
            if (map != null && expected != null) {
                map.remove(name, expected);
            }
        }, Math.max(1L, ttlNanos), TimeUnit.NANOSECONDS);
    }

    int cacheSize() {
        return cache.size();
    }

    private boolean isIncludedByFilter(String name) {
        Set<String> activeNames = activeFilterEvaluations.get();
        boolean created = activeNames == null;
        if (created) {
            activeNames = new HashSet<>();
            activeFilterEvaluations.set(activeNames);
        }
        activeNames.add(name);
        try {
            return filter.shouldInclude(delegate, name);
        } finally {
            activeNames.remove(name);
            if (created || activeNames.isEmpty()) {
                activeFilterEvaluations.remove();
            }
        }
    }

    /**
     * <p>Refresh the cache.</p>
     */
    public void refresh() {
        log.info("CachingResolver cache refreshed");
        synchronized (cacheWriteLock) {
            generation.incrementAndGet();
            cache.clear();
        }
    }

    @AllArgsConstructor
    static class CachedValue {
        private final String originValue;
        private final String resolvedValue;
        private final boolean undecryptable;
        private final long generation;
        private final long expiresAtNanos;
    }
}

