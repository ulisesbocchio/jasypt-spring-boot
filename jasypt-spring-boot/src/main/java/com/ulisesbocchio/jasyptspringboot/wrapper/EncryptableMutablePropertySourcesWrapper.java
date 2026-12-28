package com.ulisesbocchio.jasyptspringboot.wrapper;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter;
import com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy;
import com.ulisesbocchio.jasyptspringboot.resolver.DefaultLazyPropertyResolver;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.PropertySources;

/**
 * <p>EncryptableMutablePropertySourcesWrapper class.</p>
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
public class EncryptableMutablePropertySourcesWrapper extends MutablePropertySources {
    private final EncryptablePropertySourceConverter propertyConverter;
    private final EnvCopy envCopy;
    private Boolean lastDecryptEmbedded;

    /**
     * <p>Constructor for EncryptableMutablePropertySourcesWrapper.</p>
     *
     * @param propertySources a {@link org.springframework.core.env.PropertySources} object
     * @param propertyConverter a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter} object
     * @param envCopy a {@link com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy} object
     */
    public EncryptableMutablePropertySourcesWrapper(PropertySources propertySources, EncryptablePropertySourceConverter propertyConverter, EnvCopy envCopy) {
        this(propertyConverter, envCopy);
        for (PropertySource<?> propertySource : propertySources) {
            super.addLast(propertySource);
        }
    }

    /**
     * <p>Constructor for EncryptableMutablePropertySourcesWrapper.</p>
     *
     * @param propertyConverter a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter} object
     * @param envCopy a {@link com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy} object
     */
    public EncryptableMutablePropertySourcesWrapper(EncryptablePropertySourceConverter propertyConverter, EnvCopy envCopy) {
        super();
        this.propertyConverter = propertyConverter;
        this.envCopy = envCopy;
    }

    private PropertySource<?> makeEncryptable(PropertySource<?> propertySource) {
        return propertyConverter.makeEncryptable(propertySource);
    }

    /**
     * Reads the current {@code jasypt.encryptor.property.decrypt-embedded} setting from an unwrapped {@link EnvCopy}.
     *
     * @param envCopy the unwrapped environment copy, or {@code null}
     * @return whether embedded fragment decryption is currently enabled
     */
    public static boolean isDecryptEmbedded(EnvCopy envCopy) {
        return envCopy != null && DefaultLazyPropertyResolver.isDecryptEmbedded(envCopy.get().getPropertySources());
    }

    /**
     * Refreshes all encryptable property source caches in {@code sources} if the embedded-decryption setting changed.
     *
     * @param sources the live property sources container
     * @param envCopy the unwrapped environment copy
     * @param decryptEmbeddedBefore the setting value before the mutation
     */
    public static void refreshCachesIfPolicyChanged(PropertySources sources, EnvCopy envCopy, boolean decryptEmbeddedBefore) {
        if (decryptEmbeddedBefore != isDecryptEmbedded(envCopy)) {
            refreshAllPropertySources(sources);
        }
    }

    /**
     * Refreshes all encryptable property sources in {@code sources}.
     *
     * @param sources the live property sources container
     */
    public static void refreshAllPropertySources(PropertySources sources) {
        for (PropertySource<?> source : sources) {
            refreshPropertySource(source);
        }
    }

    private boolean currentDecryptEmbeddedBeforeMutation() {
        if (lastDecryptEmbedded == null) {
            lastDecryptEmbedded = isDecryptEmbedded(envCopy);
        }
        return lastDecryptEmbedded;
    }

    private void refreshCachesIfPolicyChanged(boolean decryptEmbeddedBefore) {
        boolean after = isDecryptEmbedded(envCopy);
        lastDecryptEmbedded = after;
        if (decryptEmbeddedBefore != after) {
            refreshAllPropertySources(this);
        }
    }

    /**
     * Refreshes an encryptable property source (and any nested composite sources) if it already carries a cache.
     *
     * @param propertySource the property source to refresh
     */
    public static void refreshPropertySource(PropertySource<?> propertySource) {
        if (propertySource instanceof EncryptablePropertySource) {
            ((EncryptablePropertySource<?>) propertySource).refresh();
        }
        if (propertySource instanceof CompositePropertySource) {
            ((CompositePropertySource) propertySource).getPropertySources()
                    .forEach(EncryptableMutablePropertySourcesWrapper::refreshPropertySource);
        }
    }

    private PropertySource<?> attach(PropertySource<?> propertySource) {
        if (propertySource instanceof EncryptablePropertySource) {
            refreshPropertySource(propertySource);
        }
        return makeEncryptable(propertySource);
    }

    /** {@inheritDoc} */
    @Override
    public void addFirst(PropertySource<?> propertySource) {
        synchronized (policyLock()) {
            boolean before = currentDecryptEmbeddedBeforeMutation();
            super.addFirst(attach(propertySource));
            if (envCopy != null) {
                envCopy.addFirst(propertySource);
            }
            refreshCachesIfPolicyChanged(before);
        }
    }

    /** {@inheritDoc} */
    @Override
    public void addLast(PropertySource<?> propertySource) {
        synchronized (policyLock()) {
            boolean before = currentDecryptEmbeddedBeforeMutation();
            super.addLast(attach(propertySource));
            if (envCopy != null) {
                envCopy.addLast(propertySource);
            }
            refreshCachesIfPolicyChanged(before);
        }
    }

    /** {@inheritDoc} */
    public void addLastClean(PropertySource<?> propertySource) {
        synchronized (policyLock()) {
            boolean before = currentDecryptEmbeddedBeforeMutation();
            super.addLast(propertySource);
            if (envCopy != null) {
                envCopy.addLast(propertySource);
            }
            refreshCachesIfPolicyChanged(before);
        }
    }

    /** {@inheritDoc} */
    @Override
    public void addBefore(String relativePropertySourceName, PropertySource<?> propertySource) {
        synchronized (policyLock()) {
            assertAnchorPresent(relativePropertySourceName);
            boolean before = currentDecryptEmbeddedBeforeMutation();
            super.addBefore(relativePropertySourceName, attach(propertySource));
            if (envCopy != null) {
                envCopy.addRelative(this, relativePropertySourceName, propertySource, true);
            }
            refreshCachesIfPolicyChanged(before);
        }
    }

    /** {@inheritDoc} */
    @Override
    public void addAfter(String relativePropertySourceName, PropertySource<?> propertySource) {
        synchronized (policyLock()) {
            assertAnchorPresent(relativePropertySourceName);
            boolean before = currentDecryptEmbeddedBeforeMutation();
            super.addAfter(relativePropertySourceName, attach(propertySource));
            if (envCopy != null) {
                envCopy.addRelative(this, relativePropertySourceName, propertySource, false);
            }
            refreshCachesIfPolicyChanged(before);
        }
    }

    private void assertAnchorPresent(String relativePropertySourceName) {
        if (!contains(relativePropertySourceName)) {
            throw new IllegalArgumentException("PropertySource named '" + relativePropertySourceName + "' does not exist");
        }
    }

    /** {@inheritDoc} */
    @Override
    public void replace(String name, PropertySource<?> propertySource) {
        synchronized (policyLock()) {
            boolean before = currentDecryptEmbeddedBeforeMutation();
            super.replace(name, attach(propertySource));
            if (envCopy != null) {
                envCopy.replace(name, propertySource);
            }
            refreshCachesIfPolicyChanged(before);
        }
    }

    /** {@inheritDoc} */
    @Override
    public PropertySource<?> remove(String name) {
        PropertySource<?> ps;
        synchronized (policyLock()) {
            boolean before = currentDecryptEmbeddedBeforeMutation();
            ps = super.remove(name);
            if (envCopy != null) {
                envCopy.remove(name);
            }
            refreshCachesIfPolicyChanged(before);
        }
        // Return the original source unwrapping the Encryptable wrappers. Spring boot does some weird things
        // with property sources by type on its initialization. In particular, BootstrapApplicationListener
        // reorders property sources by removing sources by name and applies type checks which break when
        // the returned property source type is not what Spring Boot expects.
        while (ps instanceof EncryptablePropertySource) {
            ps = ((EncryptablePropertySource<?>) ps).getDelegate();
        }
        return ps;
    }

    private Object policyLock() {
        return envCopy != null ? envCopy : this;
    }
}
