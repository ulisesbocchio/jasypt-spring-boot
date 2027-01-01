package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultLazyPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import com.ulisesbocchio.jasyptspringboot.filter.DefaultLazyPropertyFilter;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.resolver.DefaultPropertyResolver;
import org.springframework.boot.context.properties.bind.AbstractBindHandler;
import org.springframework.boot.context.properties.bind.BindContext;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationProperty;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.IterableConfigurationPropertySource;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Decrypts scalar and typed property values while Spring Boot {@code ConfigData} integrations bind their
 * bootstrap properties. The handler is deliberately inert unless {@code jasypt.encryptor.early=true}
 * is set in the binding sources.
 * <p>
 * Preserves exact Spring Boot property-source precedence, supports relaxed binding and placeholder resolution
 * for {@code jasypt.encryptor.*} flags, respects {@code jasypt.encryptor.property.filter.*} (including original
 * camelCase/raw source keys) and {@code jasypt.encryptor.skip-property-sources}, excludes {@code jasypt.encryptor.*},
 * honors {@code jasypt.encryptor.property.decrypt-embedded} (including aliased embedded values and literal {@code ${...}}
 * preservation), supports typed conversion recovery (e.g. {@code Integer}, {@code Duration}), preserves root sources
 * during nested collection element binding, skips values already coming from an {@link EncryptablePropertySource},
 * and refreshes its cached state whenever sources or effective encryptor settings change.
 */
final class EarlyEncryptablePropertiesBindHandler extends AbstractBindHandler {

    private static final ConfigurationPropertyName EARLY_PROPERTY =
            ConfigurationPropertyName.of(EarlyEncryptablePropertySourcesEnvironmentPostProcessor.EARLY_PROPERTY);
    private static final ConfigurationPropertyName JASYPT_ENCRYPTOR_PREFIX =
            ConfigurationPropertyName.of("jasypt.encryptor");
    private static final ConfigurationPropertyName DECRYPT_EMBEDDED_PROPERTY =
            ConfigurationPropertyName.of("jasypt.encryptor.property.decrypt-embedded");
    private static final ConfigurationPropertyName SKIP_PROPERTY =
            ConfigurationPropertyName.of("jasypt.encryptor.skip-property-sources");
    private static final String CONFIGURATION_PROPERTIES_CLASS =
            "org.springframework.boot.context.properties.source.ConfigurationPropertySourcesPropertySource";
    private static final String DYNAMIC_VALUES_CLASS =
            "org.springframework.test.context.support.DynamicValuesPropertySource";

    private static final StandardEnvironment UNESCAPE_ENVIRONMENT = createEmptyEnvironment();
    private static final ThreadLocal<AliasTracking> ALIAS_TRACKING = new ThreadLocal<>();

    private final AtomicReference<CachedState> cachedState = new AtomicReference<>();
    private final AtomicReference<List<ConfigurationPropertySource>> rootSources = new AtomicReference<>(Collections.emptyList());

    EarlyEncryptablePropertiesBindHandler() {
        super(BindHandler.DEFAULT);
    }

    @Override
    public <T> Bindable<T> onStart(ConfigurationPropertyName name, Bindable<T> target, BindContext context) {
        if (context.getDepth() == 0) {
            List<ConfigurationPropertySource> current = collectSources(context);
            if (!current.isEmpty()) {
                rootSources.set(List.copyOf(current));
            }
        }
        return super.onStart(name, target, context);
    }

    @Override
    public Object onSuccess(ConfigurationPropertyName name, Bindable<?> target, BindContext context, Object result) {
        Object bound = super.onSuccess(name, target, context, result);
        if (bound == null) {
            return null;
        }
        if (bound instanceof String value) {
            if (value.isEmpty()) {
                return bound;
            }
            String decrypted = decryptIfEligible(name, context, value);
            return decrypted != null ? decrypted : bound;
        }
        // Non-String scalar targets whose converter accepted raw "ENC(...)" without failing (e.g., char[], Path,
        // or permissive custom converters) never trigger onFailure; returning the decrypted String here lets
        // Spring Boot's Binder convert it to the target type using the original Binder's BindConverter.
        ConfigurationProperty originProperty = context.getConfigurationProperty();
        String decrypted = decryptOriginIfEligible(name, context, originProperty);
        return decrypted != null ? decrypted : bound;
    }

    @Override
    public Object onFailure(ConfigurationPropertyName name, Bindable<?> target, BindContext context, Exception error) throws Exception {
        String decrypted = decryptOriginIfEligible(name, context, context.getConfigurationProperty());
        if (decrypted != null) {
            // Returning the decrypted String directly lets Binder.handleBindError convert it
            // using the original Binder's BindConverter (preserving custom converters/editors).
            return decrypted;
        }
        return super.onFailure(name, target, context, error);
    }

    private String decryptOriginIfEligible(
            ConfigurationPropertyName name,
            BindContext context,
            ConfigurationProperty originProperty) {
        if (originProperty == null
                || !Objects.equals(name, originProperty.getName())
                || !(originProperty.getValue() instanceof String rawValue)
                || rawValue.isEmpty()
                || isJasyptEncryptorProperty(name)) {
            return null;
        }
        List<ConfigurationPropertySource> sources = effectiveSources(context);
        if (!isEarlyEnabled(sources)) {
            return null;
        }
        Object rawUnderlying = originProperty.getSource() != null
                ? originProperty.getSource().getUnderlyingSource()
                : null;
        if (rawUnderlying instanceof EncryptablePropertySource) {
            return null;
        }
        CachedState state = stateFor(sources);
        PropertySource<?> originSource = originSourceFor(originProperty, rawUnderlying);
        if (isSkippedSource(originSource, state.skipClasses)
                || !isIncludedByFilter(state.filter, originSource, name)) {
            return null;
        }
        String decrypted = resolveFromRawValue(state, rawValue);
        return decrypted != null && !decrypted.equals(rawValue) ? decrypted : null;
    }

    private String decryptIfEligible(ConfigurationPropertyName name, BindContext context, String value) {
        if (isJasyptEncryptorProperty(name)) {
            return null;
        }
        List<ConfigurationPropertySource> sources = effectiveSources(context);
        if (!isEarlyEnabled(sources)) {
            return null;
        }
        ConfigurationProperty originProperty = context.getConfigurationProperty();
        Object rawUnderlying = originProperty != null && originProperty.getSource() != null
                ? originProperty.getSource().getUnderlyingSource()
                : null;
        if (rawUnderlying instanceof EncryptablePropertySource) {
            // Source is already wrapped and decrypted; never re-scan or double-decrypt plaintext.
            return null;
        }
        CachedState state = stateFor(sources);
        PropertySource<?> originSource = originSourceFor(originProperty, rawUnderlying);
        if (isSkippedSource(originSource, state.skipClasses)) {
            return null;
        }
        if (!isIncludedByFilter(state.filter, originSource, name)) {
            return null;
        }
        String rawOrigin = originProperty != null && originProperty.getValue() instanceof String s ? s : null;
        return resolveValue(state, value, rawOrigin);
    }

    private static String resolveFromRawValue(CachedState state, String rawValue) {
        if (rawValue.contains("${")) {
            return resolveTemplateAlias(state, rawValue, rawValue);
        }
        return resolveValue(state, rawValue, rawValue);
    }

    private static String resolveValue(CachedState state, String value, String rawOrigin) {
        // When Binder already resolved a placeholder before calling onSuccess (e.g., included.alias=${excluded.secret}
        // or included.alias=${vendor.dsn}), resolve from the raw template through the filter- and decrypt-aware
        // resolutionEnvironment so exclusions are preserved AND embedded ciphertexts in included targets decrypt.
        if (rawOrigin != null && rawOrigin.contains("${") && !rawOrigin.equals(value)) {
            return resolveTemplateAlias(state, value, rawOrigin);
        }

        String resolved = state.resolver.resolvePropertyValue(value);
        if (resolved == null || resolved.equals(value)) {
            return resolved;
        }
        if (state.decryptEmbedded) {
            // DefaultPropertyResolver escapes literal "${...}" inside decrypted segments as "\${...}"
            // for Spring's post-lookup placeholder stage; Binder already ran placeholders before onSuccess,
            // so strip the resolver-added escape without evaluating any placeholders.
            return UNESCAPE_ENVIRONMENT.resolvePlaceholders(resolved);
        }
        return resolved;
    }

    private static String resolveTemplateAlias(CachedState state, String alreadyResolvedByBinder, String rawOrigin) {
        if (state.decryptEmbedded) {
            String resolvedFromTemplate = state.resolver.resolvePropertyValue(rawOrigin);
            if (resolvedFromTemplate == null) {
                return alreadyResolvedByBinder;
            }
            return state.resolutionEnvironment.resolvePlaceholders(resolvedFromTemplate);
        }
        // Non-embedded mode: evaluate placeholders through the filter- and decrypt-aware environment while
        // tracking whether any referenced property was already decrypted or explicitly excluded.
        AliasTracking tracking = new AliasTracking();
        ALIAS_TRACKING.set(tracking);
        String resolvedTemplate;
        try {
            resolvedTemplate = state.resolutionEnvironment.resolvePlaceholders(rawOrigin);
        } finally {
            ALIAS_TRACKING.remove();
        }
        if (tracking.excluded || tracking.decrypted) {
            return resolvedTemplate;
        }
        return state.resolver.resolvePropertyValue(resolvedTemplate);
    }

    private static boolean isJasyptEncryptorProperty(ConfigurationPropertyName name) {
        return name != null && (JASYPT_ENCRYPTOR_PREFIX.equals(name) || JASYPT_ENCRYPTOR_PREFIX.isAncestorOf(name));
    }

    private static boolean isIncludedByFilter(
            EncryptablePropertyFilter filter,
            PropertySource<?> originSource,
            ConfigurationPropertyName canonicalName) {
        String canonical = canonicalName != null ? canonicalName.toString() : "";
        String original = resolveOriginalPropertyName(originSource, canonicalName);
        return filter.shouldInclude(originSource, original != null ? original : canonical);
    }

    private static String resolveOriginalPropertyName(
            PropertySource<?> originSource,
            ConfigurationPropertyName canonicalName) {
        if (originSource == null || canonicalName == null) {
            return null;
        }
        String canonical = canonicalName.toString();
        if (originSource instanceof EnumerablePropertySource<?> enumerable) {
            // Check exact physical property names first (avoids SystemEnvironmentPropertySource.containsProperty
            // relaxed matching hiding the original env-var key such as VENDOR_CONFIG_PASSWORD).
            String relaxedMatch = null;
            for (String candidate : enumerable.getPropertyNames()) {
                if (canonical.equals(candidate)) {
                    return candidate;
                }
                if (relaxedMatch == null && canonicalName.equals(toConfigurationPropertyName(candidate))) {
                    relaxedMatch = candidate;
                }
            }
            return relaxedMatch;
        }
        return originSource.containsProperty(canonical) ? canonical : null;
    }

    private static List<ConfigurationPropertySource> collectSources(BindContext context) {
        List<ConfigurationPropertySource> sources = new ArrayList<>();
        context.getSources().forEach(sources::add);
        return sources;
    }

    private List<ConfigurationPropertySource> effectiveSources(BindContext context) {
        List<ConfigurationPropertySource> current = collectSources(context);
        if (context.getDepth() == 0) {
            if (!current.isEmpty()) {
                rootSources.set(List.copyOf(current));
            }
            return current;
        }
        List<ConfigurationPropertySource> roots = rootSources.get();
        if (roots.isEmpty()) {
            return current;
        }
        // During indexed collection/map element binding, Boot may restrict context.getSources() to the
        // element's lower-priority source. Preserve root sources first in precedence order, then append
        // any current sources not already present so higher-priority encryptor settings are never shadowed.
        Set<ConfigurationPropertySource> present = Collections.newSetFromMap(new IdentityHashMap<>());
        List<ConfigurationPropertySource> merged = new ArrayList<>(roots.size() + current.size());
        for (ConfigurationPropertySource src : roots) {
            if (present.add(src)) {
                merged.add(src);
            }
        }
        for (ConfigurationPropertySource src : current) {
            if (present.add(src)) {
                merged.add(src);
            }
        }
        return merged;
    }

    private static boolean isEarlyEnabled(List<ConfigurationPropertySource> sources) {
        boolean hasEarlyProperty = false;
        for (ConfigurationPropertySource source : sources) {
            ConfigurationProperty property = source.getConfigurationProperty(EARLY_PROPERTY);
            if (property != null && property.getValue() != null) {
                hasEarlyProperty = true;
                String raw = property.getValue().toString().trim();
                if ("true".equalsIgnoreCase(raw)) {
                    return true;
                }
                if ("false".equalsIgnoreCase(raw)) {
                    return false;
                }
                break;
            }
        }
        if (!hasEarlyProperty) {
            return false;
        }
        ConfigurableEnvironment configEnvironment = buildEnvironment(sources);
        Binder configBinder = new Binder(sources, new PropertySourcesPlaceholdersResolver(configEnvironment));
        return Boolean.TRUE.equals(configBinder.bind(EARLY_PROPERTY, Bindable.of(Boolean.class), BindHandler.DEFAULT).orElse(false));
    }

    private CachedState stateFor(List<ConfigurationPropertySource> sources) {
        ConfigurableEnvironment configEnvironment = buildEnvironment(sources);
        JasyptEncryptorConfigurationProperties configProps =
                JasyptEncryptorConfigurationProperties.bindConfigProps(configEnvironment);
        Binder configBinder = new Binder(sources, new PropertySourcesPlaceholdersResolver(configEnvironment));
        boolean decryptEmbedded = Boolean.TRUE.equals(
                configBinder.bind(DECRYPT_EMBEDDED_PROPERTY, Bindable.of(Boolean.class), BindHandler.DEFAULT).orElse(false));
        List<String> skipClassNames = configBinder
                .bind(SKIP_PROPERTY, Bindable.listOf(String.class), BindHandler.DEFAULT)
                .orElse(Collections.emptyList());

        CachedState existing = cachedState.get();
        if (existing != null && existing.matches(sources, configProps, decryptEmbedded, skipClassNames)) {
            return existing;
        }
        CachedState created = createState(sources, configEnvironment, configProps, decryptEmbedded, skipClassNames);
        cachedState.set(created);
        return created;
    }

    private static CachedState createState(
            List<ConfigurationPropertySource> sources,
            ConfigurableEnvironment configEnvironment,
            JasyptEncryptorConfigurationProperties configProps,
            boolean decryptEmbedded,
            List<String> skipClassNames) {
        EncryptablePropertyFilter filter = new DefaultLazyPropertyFilter(configEnvironment);
        List<Class<PropertySource<?>>> skipClasses = skipClassNames.stream()
                .map(EncryptablePropertySourceConverter::getPropertiesClass)
                .collect(Collectors.toList());

        AtomicReference<EncryptablePropertyResolver> resolverRef = new AtomicReference<>();
        ConfigurableEnvironment resolutionEnvironment =
                buildFilterAndDecryptAwareEnvironment(configEnvironment, filter, skipClasses, resolverRef);
        EncryptablePropertyResolver resolver = new DefaultPropertyResolver(
                new DefaultLazyEncryptor(configEnvironment),
                new DefaultLazyPropertyDetector(configEnvironment),
                resolutionEnvironment,
                () -> decryptEmbedded);
        resolverRef.set(resolver);
        return new CachedState(
                List.copyOf(sources),
                configProps,
                decryptEmbedded,
                List.copyOf(skipClassNames),
                resolver,
                filter,
                skipClasses,
                resolutionEnvironment);
    }

    private static StandardEnvironment createEmptyEnvironment() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        return environment;
    }

    private static ConfigurableEnvironment buildEnvironment(List<ConfigurationPropertySource> sources) {
        StandardEnvironment environment = createEmptyEnvironment();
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

    private static ConfigurableEnvironment buildFilterAndDecryptAwareEnvironment(
            ConfigurableEnvironment configEnvironment,
            EncryptablePropertyFilter filter,
            List<Class<PropertySource<?>>> skipClasses,
            AtomicReference<EncryptablePropertyResolver> resolverRef) {
        StandardEnvironment resolutionEnvironment = createEmptyEnvironment();
        for (PropertySource<?> source : configEnvironment.getPropertySources()) {
            resolutionEnvironment.getPropertySources().addLast(
                    wrapFilterAndDecryptAware(source, filter, skipClasses, resolverRef));
        }
        return resolutionEnvironment;
    }

    private static PropertySource<?> wrapFilterAndDecryptAware(
            PropertySource<?> delegate,
            EncryptablePropertyFilter filter,
            List<Class<PropertySource<?>>> skipClasses,
            AtomicReference<EncryptablePropertyResolver> resolverRef) {
        if (delegate instanceof EnumerablePropertySource<?> enumerable) {
            return new EnumerablePropertySource<Object>(delegate.getName(), delegate) {
                @Override
                public String[] getPropertyNames() {
                    return enumerable.getPropertyNames();
                }

                @Override
                public Object getProperty(String propName) {
                    return getPropertyFilterAndDecryptAware(delegate, propName, filter, skipClasses, resolverRef);
                }
            };
        }
        return new PropertySource<Object>(delegate.getName(), delegate) {
            @Override
            public Object getProperty(String propName) {
                return getPropertyFilterAndDecryptAware(delegate, propName, filter, skipClasses, resolverRef);
            }
        };
    }

    private static Object getPropertyFilterAndDecryptAware(
            PropertySource<?> delegate,
            String propName,
            EncryptablePropertyFilter filter,
            List<Class<PropertySource<?>>> skipClasses,
            AtomicReference<EncryptablePropertyResolver> resolverRef) {
        Object value = delegate.getProperty(propName);
        if (value == null) {
            return null;
        }
        ConfigurationPropertyName cpName = toConfigurationPropertyName(propName);
        boolean included = cpName != null
                ? isIncludedByFilter(filter, delegate, cpName)
                : filter.shouldInclude(delegate, propName);
        if (isJasyptEncryptorProperty(cpName)
                || isSkippedSource(delegate, skipClasses)
                || !included) {
            DefaultPropertyResolver.markNestedExcluded();
            AliasTracking tracking = ALIAS_TRACKING.get();
            if (tracking != null) {
                tracking.excluded = true;
            }
            return value;
        }
        if (value instanceof String strValue) {
            EncryptablePropertyResolver resolver = resolverRef.get();
            if (resolver != null) {
                String resolved = resolver.resolvePropertyValue(strValue);
                if (resolved != null && !resolved.equals(strValue)) {
                    DefaultPropertyResolver.markNestedDecryption();
                    AliasTracking tracking = ALIAS_TRACKING.get();
                    if (tracking != null) {
                        tracking.decrypted = true;
                    }
                }
                return resolved;
            }
        }
        return value;
    }

    private static PropertySource<?> adaptConfigurationSource(String name, ConfigurationPropertySource configurationSource) {
        if (configurationSource instanceof IterableConfigurationPropertySource iterable) {
            return new EnumerablePropertySource<>(name, configurationSource) {
                @Override
                public String[] getPropertyNames() {
                    List<String> names = new ArrayList<>();
                    for (ConfigurationPropertyName cpName : iterable) {
                        names.add(cpName.toString());
                    }
                    return names.toArray(new String[0]);
                }

                @Override
                public Object getProperty(String propName) {
                    return lookupConfigurationProperty(configurationSource, propName);
                }
            };
        }
        return new PropertySource<>(name, configurationSource) {
            @Override
            public Object getProperty(String propName) {
                return lookupConfigurationProperty(configurationSource, propName);
            }
        };
    }

    private static Object lookupConfigurationProperty(ConfigurationPropertySource configurationSource, String propName) {
        ConfigurationPropertyName cpName = toConfigurationPropertyName(propName);
        if (cpName == null) {
            return null;
        }
        ConfigurationProperty property = configurationSource.getConfigurationProperty(cpName);
        return property == null ? null : property.getValue();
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

    private static final class AliasTracking {
        private boolean decrypted;
        private boolean excluded;
    }

    private static final class CachedState {
        private final List<ConfigurationPropertySource> sources;
        private final JasyptEncryptorConfigurationProperties configProps;
        private final boolean decryptEmbedded;
        private final List<String> skipClassNames;
        private final EncryptablePropertyResolver resolver;
        private final EncryptablePropertyFilter filter;
        private final List<Class<PropertySource<?>>> skipClasses;
        private final ConfigurableEnvironment resolutionEnvironment;

        private CachedState(List<ConfigurationPropertySource> sources,
                            JasyptEncryptorConfigurationProperties configProps,
                            boolean decryptEmbedded,
                            List<String> skipClassNames,
                            EncryptablePropertyResolver resolver,
                            EncryptablePropertyFilter filter,
                            List<Class<PropertySource<?>>> skipClasses,
                            ConfigurableEnvironment resolutionEnvironment) {
            this.sources = sources;
            this.configProps = configProps;
            this.decryptEmbedded = decryptEmbedded;
            this.skipClassNames = skipClassNames;
            this.resolver = resolver;
            this.filter = filter;
            this.skipClasses = skipClasses;
            this.resolutionEnvironment = resolutionEnvironment;
        }

        private boolean matches(List<ConfigurationPropertySource> candidate,
                                JasyptEncryptorConfigurationProperties candidateProps,
                                boolean candidateDecryptEmbedded,
                                List<String> candidateSkipClassNames) {
            if (decryptEmbedded != candidateDecryptEmbedded
                    || !Objects.equals(skipClassNames, candidateSkipClassNames)
                    || !Objects.equals(configProps, candidateProps)
                    || sources.size() != candidate.size()) {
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
