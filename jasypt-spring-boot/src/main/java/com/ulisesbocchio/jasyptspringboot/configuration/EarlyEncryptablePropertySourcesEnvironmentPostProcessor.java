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
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;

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
        Binder binder = unwrappedBinder(environment);
        if (!binder.bind(EARLY_PROPERTY, Boolean.class).orElse(false)) {
            return;
        }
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

    private static Binder unwrappedBinder(ConfigurableEnvironment environment) {
        MutablePropertySources sources = new MutablePropertySources();
        for (PropertySource<?> source : environment.getPropertySources()) {
            PropertySource<?> original = unwrap(source);
            if (original != null && !(original instanceof EncryptablePropertySource)
                    && !CONFIGURATION_PROPERTIES_CLASS.equals(original.getClass().getName())) {
                sources.addLast(original);
            }
        }
        return new Binder(ConfigurationPropertySources.from(sources),
                new PropertySourcesPlaceholdersResolver(sources),
                ApplicationConversionService.getSharedInstance());
    }

    private static PropertySource<?> unwrap(PropertySource<?> source) {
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
