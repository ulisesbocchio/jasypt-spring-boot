package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultLazyPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import com.ulisesbocchio.jasyptspringboot.filter.DefaultLazyPropertyFilter;
import com.ulisesbocchio.jasyptspringboot.resolver.DefaultPropertyResolver;
import org.springframework.boot.context.properties.bind.AbstractBindHandler;
import org.springframework.boot.context.properties.bind.BindContext;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationProperty;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Decrypts scalar string values while Spring Boot {@code ConfigData} integrations bind their
 * bootstrap properties. The handler is deliberately inert unless {@code jasypt.encryptor.early=true}
 * is set in the binding sources.
 * <p>
 * Preserves exact Spring Boot property-source precedence, respects {@code jasypt.encryptor.property.filter.*}
 * and {@code jasypt.encryptor.skip-property-sources}, excludes {@code jasypt.encryptor.*}, honors
 * {@code jasypt.encryptor.property.decrypt-embedded}, skips values already coming from an
 * {@link EncryptablePropertySource}, and refreshes its view when new sources are added mid-bootstrap.
 */
final class EarlyEncryptablePropertiesBindHandler extends AbstractBindHandler {

    private static final ConfigurationPropertyName EARLY_PROPERTY =
            ConfigurationPropertyName.of(EarlyEncryptablePropertySourcesEnvironmentPostProcessor.EARLY_PROPERTY);
    private static final ConfigurationPropertyName JASYPT_ENCRYPTOR_PREFIX =
            ConfigurationPropertyName.of("jasypt.encryptor");
    private static final String DECRYPT_EMBEDDED_PROPERTY = "jasypt.encryptor.property.decrypt-embedded";
    private static final String SKIP_PROPERTY = "jasypt.encryptor.skip-property-sources";
    private static final String CONFIGURATION_PROPERTIES_CLASS =
            "org.springframework.boot.context.properties.source.ConfigurationPropertySourcesPropertySource";
    private static final String DYNAMIC_VALUES_CLASS =
            "org.springframework.test.context.support.DynamicValuesPropertySource";

    private final AtomicReference<CachedState> cachedState = new AtomicReference<>();

    EarlyEncryptablePropertiesBindHandler() {
        super(BindHandler.DEFAULT);
    }

    @Override
    public Object onSuccess(ConfigurationPropertyName name, Bindable<?> target, BindContext context, Object result) {
        Object bound = super.onSuccess(name, target, context, result);
        if (!(bound instanceof String value) || value.isEmpty()) {
            return bound;
        }
        if (isJasyptEncryptorProperty(name)) {
            return bound;
        }
        List<ConfigurationPropertySource> sources = collectSources(context);
        if (!isEarlyEnabled(sources)) {
            return bound;
        }
        ConfigurationProperty originProperty = context.getConfigurationProperty();
        Object rawUnderlying = originProperty != null && originProperty.getSource() != null
                ? originProperty.getSource().getUnderlyingSource()
                : null;
        if (rawUnderlying instanceof EncryptablePropertySource) {
            // Source is already wrapped and decrypted; never re-scan or double-decrypt plaintext.
            return bound;
        }
        CachedState state = stateFor(sources);
        PropertySource<?> originSource = originSourceFor(originProperty, rawUnderlying);
        if (isSkippedSource(originSource, state.skipClasses)) {
            return bound;
        }
        String propertyName = name != null ? name.toString() : "";
        if (!state.filter.shouldInclude(originSource, propertyName)) {
            return bound;
        }
        return state.resolver.resolvePropertyValue(value);
    }

    private static boolean isJasyptEncryptorProperty(ConfigurationPropertyName name) {
        return name != null && (JASYPT_ENCRYPTOR_PREFIX.equals(name) || JASYPT_ENCRYPTOR_PREFIX.isAncestorOf(name));
    }

    private static List<ConfigurationPropertySource> collectSources(BindContext context) {
        List<ConfigurationPropertySource> sources = new ArrayList<>();
        context.getSources().forEach(sources::add);
        return sources;
    }

    private static boolean isEarlyEnabled(List<ConfigurationPropertySource> sources) {
        for (ConfigurationPropertySource source : sources) {
            ConfigurationProperty property = source.getConfigurationProperty(EARLY_PROPERTY);
            if (property != null && property.getValue() != null) {
                return Boolean.parseBoolean(property.getValue().toString().trim());
            }
        }
        return false;
    }

    private CachedState stateFor(List<ConfigurationPropertySource> sources) {
        CachedState existing = cachedState.get();
        if (existing != null && existing.matches(sources)) {
            return existing;
        }
        CachedState created = createState(sources);
        cachedState.compareAndSet(existing, created);
        return created;
    }

    private static CachedState createState(List<ConfigurationPropertySource> sources) {
        ConfigurableEnvironment environment = buildEnvironment(sources);
        EncryptablePropertyFilter filter = new DefaultLazyPropertyFilter(environment);
        EncryptablePropertyResolver resolver = new DefaultPropertyResolver(
                new DefaultLazyEncryptor(environment),
                new DefaultLazyPropertyDetector(environment),
                environment,
                () -> environment.getProperty(DECRYPT_EMBEDDED_PROPERTY, Boolean.class, false));
        List<Class<PropertySource<?>>> skipClasses = new Binder(sources)
                .bind(SKIP_PROPERTY, Bindable.listOf(String.class))
                .orElse(Collections.emptyList()).stream()
                .map(EncryptablePropertySourceConverter::getPropertiesClass)
                .collect(Collectors.toList());
        return new CachedState(List.copyOf(sources), resolver, filter, skipClasses);
    }

    private static ConfigurableEnvironment buildEnvironment(List<ConfigurationPropertySource> sources) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        for (int i = 0; i < sources.size(); i++) {
            ConfigurationPropertySource configurationSource = sources.get(i);
            Object underlying = configurationSource.getUnderlyingSource();
            if (underlying instanceof PropertySource<?> propertySource) {
                PropertySource<?> unwrapped = unwrapRecursively(propertySource, Collections.newSetFromMap(new IdentityHashMap<>()));
                if (unwrapped != null && !CONFIGURATION_PROPERTIES_CLASS.equals(unwrapped.getClass().getName())
                        && !environment.getPropertySources().contains(unwrapped.getName())) {
                    environment.getPropertySources().addLast(unwrapped);
                    continue;
                }
            }
            environment.getPropertySources().addLast(adaptConfigurationSource("jasypt-early-bind-" + i, configurationSource));
        }
        return environment;
    }

    private static PropertySource<?> adaptConfigurationSource(String name, ConfigurationPropertySource configurationSource) {
        return new PropertySource<>(name, configurationSource) {
            @Override
            public Object getProperty(String propName) {
                ConfigurationPropertyName cpName = toConfigurationPropertyName(propName);
                if (cpName == null) {
                    return null;
                }
                ConfigurationProperty property = configurationSource.getConfigurationProperty(cpName);
                return property == null ? null : property.getValue();
            }
        };
    }

    private static ConfigurationPropertyName toConfigurationPropertyName(String propName) {
        if (propName == null || propName.isEmpty()) {
            return null;
        }
        ConfigurationPropertyName direct = ConfigurationPropertyName.ofIfValid(propName);
        if (direct != null) {
            return direct;
        }
        String normalized = propName.toLowerCase(Locale.ROOT).replace('_', '.');
        ConfigurationPropertyName adapted = ConfigurationPropertyName.ofIfValid(normalized);
        if (adapted != null) {
            return adapted;
        }
        try {
            return ConfigurationPropertyName.adapt(propName, '.');
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static PropertySource<?> originSourceFor(ConfigurationProperty originProperty, Object rawUnderlying) {
        if (rawUnderlying instanceof PropertySource<?> propertySource) {
            return propertySource;
        }
        String sourceName = originProperty != null && originProperty.getSource() != null
                ? originProperty.getSource().toString()
                : "jasypt-early-bind";
        return new PropertySource<>(sourceName) {
            @Override
            public Object getProperty(String name) {
                return null;
            }
        };
    }

    private static boolean isSkippedSource(PropertySource<?> source, List<Class<PropertySource<?>>> skipClasses) {
        if (source == null) {
            return false;
        }
        if (DYNAMIC_VALUES_CLASS.equals(source.getClass().getName())) {
            return true;
        }
        for (Class<PropertySource<?>> skipClass : skipClasses) {
            if (skipClass.isInstance(source)) {
                return true;
            }
        }
        return false;
    }

    private static PropertySource<?> unwrapRecursively(PropertySource<?> source, Set<PropertySource<?>> visited) {
        PropertySource<?> current = unwrapSingle(source);
        if (current == null || current instanceof EncryptablePropertySource) {
            return null;
        }
        if (!(current instanceof CompositePropertySource composite)) {
            return current;
        }
        if (!visited.add(current)) {
            return null;
        }
        CompositePropertySource copy = new CompositePropertySource(composite.getName());
        for (PropertySource<?> child : composite.getPropertySources()) {
            PropertySource<?> unwrappedChild = unwrapRecursively(child, visited);
            if (unwrappedChild != null && !CONFIGURATION_PROPERTIES_CLASS.equals(unwrappedChild.getClass().getName())) {
                copy.addPropertySource(unwrappedChild);
            }
        }
        return copy;
    }

    private static PropertySource<?> unwrapSingle(PropertySource<?> source) {
        PropertySource<?> current = source;
        Set<PropertySource<?>> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        while (current instanceof EncryptablePropertySource && seen.add(current)) {
            current = ((EncryptablePropertySource<?>) current).getDelegate();
        }
        return current;
    }

    private static final class CachedState {
        private final List<ConfigurationPropertySource> sources;
        private final EncryptablePropertyResolver resolver;
        private final EncryptablePropertyFilter filter;
        private final List<Class<PropertySource<?>>> skipClasses;

        private CachedState(List<ConfigurationPropertySource> sources,
                            EncryptablePropertyResolver resolver,
                            EncryptablePropertyFilter filter,
                            List<Class<PropertySource<?>>> skipClasses) {
            this.sources = sources;
            this.resolver = resolver;
            this.filter = filter;
            this.skipClasses = skipClasses;
        }

        private boolean matches(List<ConfigurationPropertySource> candidate) {
            if (sources.size() != candidate.size()) {
                return false;
            }
            for (int i = 0; i < sources.size(); i++) {
                if (sources.get(i) != candidate.get(i)) {
                    return false;
                }
            }
            return true;
        }
    }
}
