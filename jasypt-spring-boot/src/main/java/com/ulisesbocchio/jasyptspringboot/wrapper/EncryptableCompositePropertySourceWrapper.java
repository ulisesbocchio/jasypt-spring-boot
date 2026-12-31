package com.ulisesbocchio.jasyptspringboot.wrapper;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.caching.CachePolicy;
import com.ulisesbocchio.jasyptspringboot.caching.CachingDelegateEncryptablePropertySource;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;

import java.util.Collection;
import java.util.Collections;

/**
 * Wrapper that decrypts the properties of a property source and keeps the sources it is made of reachable.
 * <p>
 * Libraries find the property sources they manage by walking the environment and looking into every
 * {@link CompositePropertySource}. Spring Cloud Kubernetes finds its config map and secret sources that way to
 * detect changes, and Spring Cloud reads nested sources to tell which properties a refresh changed. A wrapper
 * that is not a {@link CompositePropertySource} hides those sources.
 * <p>
 * {@link #getProperty(String)} decrypts. {@link #getPropertySources()} returns the original sources, which
 * return the values as they are stored.
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
public class EncryptableCompositePropertySourceWrapper extends CompositePropertySource implements EncryptablePropertySource<Object> {

    private final EnumerablePropertySource<?> original;
    private final CachingDelegateEncryptablePropertySource<Object> encryptableDelegate;

    /**
     * <p>Constructor for EncryptableCompositePropertySourceWrapper.</p>
     *
     * @param delegate the property source to wrap. When it is a {@link CompositePropertySource} its nested sources
     *                 are exposed, otherwise the source itself is exposed as the only nested source
     * @param resolver a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver} object
     * @param filter   a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter} object
     */
    @SuppressWarnings("unchecked")
    public EncryptableCompositePropertySourceWrapper(EnumerablePropertySource<?> delegate, EncryptablePropertyResolver resolver, EncryptablePropertyFilter filter) {
        this(delegate, resolver, filter, CachePolicy.memory());
    }

    /**
     * Creates an {@link EncryptableCompositePropertySourceWrapper} with an explicit {@link CachePolicy}.
     *
     * @since 7.1.0
     */
    @SuppressWarnings("unchecked")
    public EncryptableCompositePropertySourceWrapper(EnumerablePropertySource<?> delegate, EncryptablePropertyResolver resolver, EncryptablePropertyFilter filter, CachePolicy cachePolicy) {
        super(delegate.getName());
        this.original = delegate;
        this.encryptableDelegate = new CachingDelegateEncryptablePropertySource<>((PropertySource<Object>) delegate, resolver, filter, cachePolicy);
    }

    /** {@inheritDoc} */
    @Override
    public Object getProperty(String name) {
        return encryptableDelegate.getProperty(name);
    }

    /** {@inheritDoc} */
    @Override
    public boolean containsProperty(String name) {
        return original.containsProperty(name);
    }

    /** {@inheritDoc} */
    @Override
    public String[] getPropertyNames() {
        return original.getPropertyNames();
    }

    /** {@inheritDoc} */
    @Override
    public Collection<PropertySource<?>> getPropertySources() {
        if (original instanceof CompositePropertySource) {
            return ((CompositePropertySource) original).getPropertySources();
        }
        return Collections.singletonList(original);
    }

    /** {@inheritDoc} */
    @Override
    public Object getSource() {
        return original.getSource();
    }

    /** {@inheritDoc} */
    @Override
    public void addPropertySource(PropertySource<?> propertySource) {
        composite().addPropertySource(propertySource);
        refresh();
    }

    /** {@inheritDoc} */
    @Override
    public void addFirstPropertySource(PropertySource<?> propertySource) {
        composite().addFirstPropertySource(propertySource);
        refresh();
    }

    /** {@inheritDoc} */
    @Override
    public PropertySource<Object> getDelegate() {
        return encryptableDelegate;
    }

    /** {@inheritDoc} */
    @Override
    public String toString() {
        return getClass().getSimpleName() + " {name='" + getName() + "', propertySources=" + getPropertySources() + "}";
    }

    private CompositePropertySource composite() {
        if (original instanceof CompositePropertySource) {
            return (CompositePropertySource) original;
        }
        throw new UnsupportedOperationException("Property source '" + getName() + "' is not a CompositePropertySource");
    }
}
