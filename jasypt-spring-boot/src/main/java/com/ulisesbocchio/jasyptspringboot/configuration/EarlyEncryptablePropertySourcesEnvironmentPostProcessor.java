package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter;
import com.ulisesbocchio.jasyptspringboot.InterceptionMode;
import com.ulisesbocchio.jasyptspringboot.environment.EncryptableEnvironment;
import com.ulisesbocchio.jasyptspringboot.environment.EnvironmentInitializer;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.core.Ordered;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Optionally wraps property sources before application context bean definition processing.
 * This is useful for integrations that read credentials from the environment from a
 * {@code BeanDefinitionRegistryPostProcessor}.
 */
public class EarlyEncryptablePropertySourcesEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String EARLY_PROPERTY = "jasypt.encryptor.early";
    private static final String PROXY_PROPERTY = "jasypt.encryptor.proxy-property-sources";
    private static final String SKIP_PROPERTY = "jasypt.encryptor.skip-property-sources";
    private static final String CONFIGURATION_PROPERTIES_CLASS =
            "org.springframework.boot.context.properties.source.ConfigurationPropertySourcesPropertySource";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment instanceof EncryptableEnvironment) {
            return;
        }
        MutablePropertySources unwrappedSources = unwrapPropertySources(environment);
        if (!isEarlyEnabled(environment, unwrappedSources)) {
            return;
        }
        Binder binder = binderFor(unwrappedSources);
        InterceptionMode interceptionMode = binder.bind(PROXY_PROPERTY, Boolean.class).orElse(false)
                ? InterceptionMode.PROXY
                : InterceptionMode.WRAPPER;
        List<Class<PropertySource<?>>> skipClasses = binder.bind(SKIP_PROPERTY, Bindable.listOf(String.class))
                .orElse(Collections.emptyList()).stream()
                .map(EncryptablePropertySourceConverter::getPropertiesClass)
                .collect(Collectors.toList());
        new EnvironmentInitializer(interceptionMode, null, skipClasses, null, null, null, null)
                .initializeBootstrap(environment);
    }

    private static boolean isEarlyEnabled(ConfigurableEnvironment environment,
                                          MutablePropertySources unwrappedSources) {
        if (hasPrewrappedEarlyProperty(environment)) {
            return resolveEarlyFromLiveEnvironment(environment);
        }
        String rawValue = new Binder(ConfigurationPropertySources.from(unwrappedSources))
                .bind(EARLY_PROPERTY, String.class)
                .orElse(null);
        if (rawValue == null) {
            return false;
        }
        String trimmed = rawValue.trim();
        if ("true".equalsIgnoreCase(trimmed)) {
            return true;
        }
        if ("false".equalsIgnoreCase(trimmed)) {
            return false;
        }
        return resolveEarlyFromLiveEnvironment(environment);
    }

    private static boolean resolveEarlyFromLiveEnvironment(ConfigurableEnvironment environment) {
        if (environment.containsProperty(EARLY_PROPERTY)) {
            return environment.getProperty(EARLY_PROPERTY, Boolean.class, false);
        }
        return Binder.get(environment).bind(EARLY_PROPERTY, Boolean.class).orElse(false);
    }

    private static boolean hasPrewrappedEarlyProperty(ConfigurableEnvironment environment) {
        List<PropertySource<?>> prewrappedDelegates = new ArrayList<>();
        Set<PropertySource<?>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (PropertySource<?> source : environment.getPropertySources()) {
            collectPrewrappedDelegates(source, false, prewrappedDelegates, visited);
        }
        if (prewrappedDelegates.isEmpty()) {
            return false;
        }
        return new Binder(ConfigurationPropertySources.from(prewrappedDelegates))
                .bind(EARLY_PROPERTY, String.class)
                .isBound();
    }

    private static void collectPrewrappedDelegates(PropertySource<?> source, boolean insideEncryptable,
                                                   List<PropertySource<?>> target, Set<PropertySource<?>> visited) {
        if (source == null || !visited.add(source)) {
            return;
        }
        if (source instanceof EncryptablePropertySource) {
            PropertySource<?> unwrapped = unwrapSingle(source);
            if (unwrapped != null && !(unwrapped instanceof EncryptablePropertySource)) {
                collectPrewrappedDelegates(unwrapped, true, target, visited);
            }
            return;
        }
        if (source instanceof CompositePropertySource) {
            for (PropertySource<?> child : ((CompositePropertySource) source).getPropertySources()) {
                collectPrewrappedDelegates(child, insideEncryptable, target, visited);
            }
            return;
        }
        if (insideEncryptable && !CONFIGURATION_PROPERTIES_CLASS.equals(source.getClass().getName())) {
            target.add(source);
        }
    }

    private static MutablePropertySources unwrapPropertySources(ConfigurableEnvironment environment) {
        MutablePropertySources sources = new MutablePropertySources();
        for (PropertySource<?> source : environment.getPropertySources()) {
            PropertySource<?> original = unwrapRecursively(source, Collections.newSetFromMap(new IdentityHashMap<>()));
            if (original != null && !(original instanceof EncryptablePropertySource)
                    && !CONFIGURATION_PROPERTIES_CLASS.equals(original.getClass().getName())) {
                sources.addLast(original);
            }
        }
        return sources;
    }

    private static Binder binderFor(MutablePropertySources sources) {
        return new Binder(ConfigurationPropertySources.from(sources),
                new PropertySourcesPlaceholdersResolver(sources),
                ApplicationConversionService.getSharedInstance());
    }

    private static PropertySource<?> unwrapRecursively(PropertySource<?> source, Set<PropertySource<?>> visited) {
        PropertySource<?> current = unwrapSingle(source);
        if (current == null || current instanceof EncryptablePropertySource) {
            return null;
        }
        if (!(current instanceof CompositePropertySource)) {
            return current;
        }
        if (!visited.add(current)) {
            return null;
        }
        CompositePropertySource originalComposite = (CompositePropertySource) current;
        CompositePropertySource copy = new CompositePropertySource(originalComposite.getName());
        for (PropertySource<?> child : originalComposite.getPropertySources()) {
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

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 100;
    }
}
