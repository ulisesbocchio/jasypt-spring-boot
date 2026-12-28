package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.environment.EncryptableEnvironment;
import com.ulisesbocchio.jasyptspringboot.util.ClassUtils;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.PropertySources;
import org.springframework.core.env.StandardEnvironment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Need a copy of the environment without the Enhanced property sources to avoid circular dependencies.
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
public class EnvCopy {
    StandardEnvironment copy;

    /**
     * <p>Constructor for EnvCopy.</p>
     *
     * @param environment a {@link org.springframework.core.env.ConfigurableEnvironment} object
     */
    public EnvCopy(final ConfigurableEnvironment environment) {
        copy = new StandardEnvironment() {
            @Override
            protected void customizePropertySources(MutablePropertySources propertySources) {
                // Only mirror sources actually present in the supplied environment.
            }
        };
        PropertySources sources = environment.getPropertySources();
        if (sources == null && environment instanceof EncryptableEnvironment) {
            sources = ((EncryptableEnvironment) environment).getOriginalPropertySources();
        }
        Optional.ofNullable(sources).ifPresent(s -> s.forEach(this::addLast));
    }

    private PropertySource<?> getOriginal(PropertySource<?> propertySource) {
        return getOriginal(propertySource, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    @SuppressWarnings({"rawtypes"})
    private PropertySource<?> getOriginal(PropertySource<?> propertySource, Set<PropertySource<?>> visited) {
        PropertySource<?> current = propertySource;
        while (current instanceof EncryptablePropertySource) {
            PropertySource<?> delegate = ((EncryptablePropertySource) current).getDelegate();
            if (delegate == null || delegate == current) {
                break;
            }
            current = delegate;
        }
        if (!(current instanceof CompositePropertySource)) {
            return current;
        }
        if (!visited.add(current)) {
            return null;
        }
        // Unwrap wrapped children nested inside an unwrapped composite too, so binding
        // from this copy can never decrypt (#485). Rebuild only when a descendant
        // actually changed, preserving composite subtypes (e.g. bootstrap) otherwise.
        CompositePropertySource composite = (CompositePropertySource) current;
        List<PropertySource<?>> children = new ArrayList<>();
        boolean changed = false;
        for (PropertySource<?> child : composite.getPropertySources()) {
            PropertySource<?> originalChild = getOriginal(child, visited);
            if (originalChild != child) {
                changed = true;
            }
            if (originalChild == null) {
                continue;
            }
            if (!originalChild.getClass().getName()
                    .equals("org.springframework.boot.context.properties.source.ConfigurationPropertySourcesPropertySource")) {
                children.add(originalChild);
            } else {
                changed = true;
            }
        }
        if (!changed) {
            return current;
        }
        CompositePropertySource copy = new CompositePropertySource(composite.getName());
        children.forEach(copy::addPropertySource);
        return copy;
    }

    /**
     * <p>isAllowed.</p>
     *
     * @param propertySource a {@link org.springframework.core.env.PropertySource} object
     * @return a boolean
     */
    public boolean isAllowed(PropertySource<?> propertySource) {
        final PropertySource<?> original = getOriginal(propertySource);
        return !original.getClass().getName().equals("org.springframework.boot.context.properties.source.ConfigurationPropertySourcesPropertySource");
    }

    /**
     * <p>addFirst.</p>
     *
     * @param propertySource a {@link org.springframework.core.env.PropertySource} object
     */
    public void addFirst(PropertySource<?> propertySource) {
        if (isAllowed(propertySource)) {
            final PropertySource<?> original = getOriginal(propertySource);
            copy.getPropertySources().addFirst(original);
        }
    }

    /**
     * <p>addLast.</p>
     *
     * @param propertySource a {@link org.springframework.core.env.PropertySource} object
     */
    public void addLast(PropertySource<?> propertySource) {
        if (isAllowed(propertySource)) {
            final PropertySource<?> original = getOriginal(propertySource);
            copy.getPropertySources().addLast(original);
        }
    }

    /**
     * <p>addBefore.</p>
     *
     * @param relativePropertySourceName a {@link java.lang.String} object
     * @param propertySource a {@link org.springframework.core.env.PropertySource} object
     */
    public void addBefore(String relativePropertySourceName, PropertySource<?> propertySource) {
        if (isAllowed(propertySource)) {
            final PropertySource<?> original = getOriginal(propertySource);
            copy.getPropertySources().addBefore(relativePropertySourceName, original);
        }
    }

    /**
     * <p>addAfter.</p>
     *
     * @param relativePropertySourceName a {@link java.lang.String} object
     * @param propertySource a {@link org.springframework.core.env.PropertySource} object
     */
    public void addAfter(String relativePropertySourceName, PropertySource<?> propertySource) {
        if (isAllowed(propertySource)) {
            final PropertySource<?> original = getOriginal(propertySource);
            copy.getPropertySources().addAfter(relativePropertySourceName, original);
        }
    }

    /**
     * Inserts {@code propertySource} at the position matching {@code liveSources} when
     * {@code relativePropertySourceName} is excluded from this copy (for example {@code configurationProperties}).
     *
     * @param liveSources the authoritative property sources after the mutation
     * @param relativePropertySourceName the relative source name passed by the caller
     * @param propertySource the added property source
     * @param before whether the caller invoked {@code addBefore} ({@code true}) or {@code addAfter} ({@code false})
     */
    public void addRelative(PropertySources liveSources, String relativePropertySourceName, PropertySource<?> propertySource, boolean before) {
        if (!isAllowed(propertySource)) {
            return;
        }
        final PropertySource<?> original = getOriginal(propertySource);
        if (copy.getPropertySources().contains(relativePropertySourceName)) {
            if (before) {
                copy.getPropertySources().addBefore(relativePropertySourceName, original);
            } else {
                copy.getPropertySources().addAfter(relativePropertySourceName, original);
            }
            return;
        }
        String previousAllowed = null;
        String nextAllowed = null;
        boolean seenInserted = false;
        for (PropertySource<?> ps : liveSources) {
            if (ps.getName().equals(original.getName())) {
                seenInserted = true;
                continue;
            }
            if (!copy.getPropertySources().contains(ps.getName())) {
                continue;
            }
            if (!seenInserted) {
                previousAllowed = ps.getName();
            } else {
                nextAllowed = ps.getName();
                break;
            }
        }
        if (nextAllowed != null) {
            copy.getPropertySources().addBefore(nextAllowed, original);
        } else if (previousAllowed != null) {
            copy.getPropertySources().addAfter(previousAllowed, original);
        } else {
            copy.getPropertySources().addLast(original);
        }
    }

    /**
     * <p>replace.</p>
     *
     * @param name a {@link java.lang.String} object
     * @param propertySource a {@link org.springframework.core.env.PropertySource} object
     */
    public void replace(String name, PropertySource<?> propertySource) {
        if(isAllowed(propertySource)) {
            if(copy.getPropertySources().contains(name)) {
                final PropertySource<?> original = getOriginal(propertySource);
                copy.getPropertySources().replace(name, original);
            }
        }
    }

    /**
     * <p>remove.</p>
     *
     * @param name a {@link java.lang.String} object
     * @return a {@link org.springframework.core.env.PropertySource} object
     */
    public PropertySource<?> remove(String name) {
        return copy.getPropertySources().remove(name);
    }

    /**
     * <p>get.</p>
     *
     * @return a {@link org.springframework.core.env.ConfigurableEnvironment} object
     */
    public ConfigurableEnvironment get() {
        return copy;
    }
}
