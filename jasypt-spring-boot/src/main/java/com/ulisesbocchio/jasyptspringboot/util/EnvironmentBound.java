package com.ulisesbocchio.jasyptspringboot.util;

import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A value bound from an environment that is still being populated. The encryptable environments are read, and so
 * need their detector and filter, before Spring Boot has loaded the application's config files. Binding once on
 * first use would keep the defaults forever, so the value is bound again whenever the environment's list of
 * property sources has changed since the last time.
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
public final class EnvironmentBound<T> implements Supplier<T> {

    private final ConfigurableEnvironment environment;
    private final Function<ConfigurableEnvironment, T> binder;
    private final AtomicReference<Binding<T>> binding = new AtomicReference<>();

    /**
     * <p>Constructor for EnvironmentBound.</p>
     *
     * @param environment the environment to bind from
     * @param binder creates the value from the environment
     */
    public EnvironmentBound(ConfigurableEnvironment environment, Function<ConfigurableEnvironment, T> binder) {
        this.environment = environment;
        this.binder = binder;
    }

    /** {@inheritDoc} */
    @Override
    public T get() {
        Binding<T> current = binding.get();
        if (current != null && current.isCurrent(environment)) {
            return current.value;
        }
        // Sources first: one added while binding makes the next call bind again.
        PropertySource<?>[] sources = snapshotSources(environment);
        Binding<T> updated = new Binding<>(sources, binder.apply(environment));
        binding.compareAndSet(current, updated);
        return updated.value;
    }

    private static PropertySource<?>[] snapshotSources(ConfigurableEnvironment environment) {
        List<PropertySource<?>> list = new ArrayList<>();
        for (PropertySource<?> source : environment.getPropertySources()) {
            list.add(source);
        }
        return list.toArray(new PropertySource<?>[0]);
    }

    private static final class Binding<T> {
        private final PropertySource<?>[] sources;
        private final T value;

        private Binding(PropertySource<?>[] sources, T value) {
            this.sources = sources;
            this.value = value;
        }

        private boolean isCurrent(ConfigurableEnvironment environment) {
            int index = 0;
            for (PropertySource<?> source : environment.getPropertySources()) {
                if (index == sources.length || sources[index++] != source) {
                    return false;
                }
            }
            return index == sources.length;
        }
    }
}
