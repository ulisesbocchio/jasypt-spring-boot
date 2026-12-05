package com.ulisesbocchio.jasyptspringboot.util;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Lazily supplies a single instance obtained from another supplier.
 * <p>
 * The first instance to be published is the only one {@link #get()} ever returns, to every thread, and the original
 * supplier is not called again once an instance is published. When a single thread makes the first call, which is the
 * normal case, the original supplier runs exactly once. If the original supplier throws, nothing is published and the
 * next call tries again.
 * <p>
 * No lock is held while the original supplier runs, and no thread waits for another one to finish it. The suppliers
 * used in this library look beans up in the bean factory, which may need Spring's singleton lock, while a thread that
 * already owns that lock (because it is creating a bean) may be asking for this instance. Having either thread wait
 * for the other at this point is a deadlock. So threads that race on the very first call each run the original
 * supplier, and the results of all but the first to finish are discarded.
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
public final class Singleton<R> implements Supplier<R> {

    private final AtomicReference<Instance<R>> instance = new AtomicReference<>();
    private volatile Supplier<R> original;

    /**
     * <p>from.</p>
     *
     * @param original a {@link java.util.function.Supplier} object
     * @param <R> a R class
     * @return a {@link com.ulisesbocchio.jasyptspringboot.util.Singleton} object
     */
    public static <R> Singleton<R> from(final Supplier<R> original) {
        return new Singleton<>(original);
    }

    /**
     * <p>from.</p>
     *
     * @param original a {@link java.util.function.Function} object
     * @param arg0 a T object
     * @param <T> a T class
     * @param <R> a R class
     * @return a {@link com.ulisesbocchio.jasyptspringboot.util.Singleton} object
     */
    public static <T, R> Singleton<R> from(final Function<T, R> original, T arg0) {
        return fromLazy(original, () -> arg0);
    }

    /**
     * <p>from.</p>
     *
     * @param original a {@link java.util.function.BiFunction} object
     * @param arg0 a T object
     * @param arg1 a U object
     * @param <T> a T class
     * @param <U> a U class
     * @param <R> a R class
     * @return a {@link com.ulisesbocchio.jasyptspringboot.util.Singleton} object
     */
    public static <T, U, R> Singleton<R> from(final BiFunction<T, U, R> original, T arg0, U arg1) {
        return fromLazy(original, () -> arg0, () -> arg1);
    }

    /**
     * <p>fromLazy.</p>
     *
     * @param original a {@link java.util.function.Function} object
     * @param arg0Supplier a {@link java.util.function.Supplier} object
     * @param <T> a T class
     * @param <R> a R class
     * @return a {@link com.ulisesbocchio.jasyptspringboot.util.Singleton} object
     */
    public static <T, R> Singleton<R> fromLazy(final Function<T, R> original, Supplier<T> arg0Supplier) {
        return from(() -> original.apply(arg0Supplier.get()));
    }

    /**
     * <p>fromLazy.</p>
     *
     * @param original a {@link java.util.function.BiFunction} object
     * @param arg0Supplier a {@link java.util.function.Supplier} object
     * @param arg1Supplier a {@link java.util.function.Supplier} object
     * @param <T> a T class
     * @param <U> a U class
     * @param <R> a R class
     * @return a {@link com.ulisesbocchio.jasyptspringboot.util.Singleton} object
     */
    public static <T, U, R> Singleton<R> fromLazy(final BiFunction<T, U, R> original, Supplier<T> arg0Supplier, Supplier<U> arg1Supplier) {
        return from(() -> original.apply(arg0Supplier.get(), arg1Supplier.get()));
    }

    /**
     * <p>Constructor for Singleton.</p>
     *
     * @param original a {@link java.util.function.Supplier} object
     */
    public Singleton(final Supplier<R> original) {
        this.original = Objects.requireNonNull(original, "original");
    }

    /** {@inheritDoc} */
    @Override
    public R get() {
        Instance<R> published = instance.get();
        if (published == null) {
            published = publish();
        }
        return published.value();
    }

    private Instance<R> publish() {
        final Supplier<R> supplier = original;
        // Cleared only after an instance is published, so when it is null there is one to return.
        if (supplier != null) {
            instance.compareAndSet(null, new Instance<>(supplier.get()));
            // Not needed anymore, and it may reference configuration that holds secrets.
            original = null;
        }
        return instance.get();
    }

    // Tells a published null apart from nothing published yet.
    private record Instance<R>(R value) {
    }
}
