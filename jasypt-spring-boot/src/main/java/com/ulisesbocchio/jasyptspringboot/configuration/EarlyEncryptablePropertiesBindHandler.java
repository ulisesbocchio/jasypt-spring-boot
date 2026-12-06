package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultLazyPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import com.ulisesbocchio.jasyptspringboot.resolver.DefaultPropertyResolver;
import org.springframework.boot.context.properties.bind.AbstractBindHandler;
import org.springframework.boot.context.properties.bind.BindContext;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.source.ConfigurationProperty;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

final class EarlyEncryptablePropertiesBindHandler extends AbstractBindHandler {

    private static final String EARLY_PROPERTY = EarlyEncryptablePropertySourcesEnvironmentPostProcessor.EARLY_PROPERTY;
    private final AtomicReference<EncryptablePropertyResolver> resolver = new AtomicReference<>();

    EarlyEncryptablePropertiesBindHandler() {
        super(BindHandler.DEFAULT);
    }

    @Override
    public Object onSuccess(ConfigurationPropertyName name, Bindable<?> target, BindContext context, Object result) {
        Object bound = super.onSuccess(name, target, context, result);
        if (!(bound instanceof String value) || !isEarlyEnabled(context)) {
            return bound;
        }
        return resolver(context).resolvePropertyValue(value);
    }

    private boolean isEarlyEnabled(BindContext context) {
        Object value = findProperty(context, EARLY_PROPERTY);
        return value != null && Boolean.parseBoolean(value.toString());
    }

    private EncryptablePropertyResolver resolver(BindContext context) {
        EncryptablePropertyResolver existing = resolver.get();
        if (existing != null) {
            return existing;
        }
        EncryptablePropertyResolver created = createResolver(context);
        if (resolver.compareAndSet(null, created)) {
            return created;
        }
        return resolver.get();
    }

    private EncryptablePropertyResolver createResolver(BindContext context) {
        ConfigurableEnvironment environment = environment(context);
        return new DefaultPropertyResolver(
                new DefaultLazyEncryptor(environment),
                new DefaultLazyPropertyDetector(environment),
                environment);
    }

    private ConfigurableEnvironment environment(BindContext context) {
        StandardEnvironment environment = new StandardEnvironment();
        List<ConfigurationPropertySource> sources = new ArrayList<>();
        context.getSources().forEach(sources::add);
        for (int i = sources.size() - 1; i >= 0; i--) {
            ConfigurationPropertySource configurationSource = sources.get(i);
            environment.getPropertySources().addLast(new PropertySource<>(
                    "jasypt-early-bind-" + i) {
                @Override
                public Object getProperty(String name) {
                    ConfigurationProperty property = configurationSource.getConfigurationProperty(ConfigurationPropertyName.of(name));
                    return property == null ? null : property.getValue();
                }
            });
        }
        return environment;
    }

    private Object findProperty(BindContext context, String name) {
        ConfigurationPropertyName propertyName = ConfigurationPropertyName.of(name);
        for (ConfigurationPropertySource source : context.getSources()) {
            ConfigurationProperty property = source.getConfigurationProperty(propertyName);
            if (property != null) {
                return property.getValue();
            }
        }
        return null;
    }
}
