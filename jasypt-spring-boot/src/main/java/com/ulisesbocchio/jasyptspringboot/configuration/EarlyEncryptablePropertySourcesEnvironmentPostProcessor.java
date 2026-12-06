package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.environment.EnvironmentInitializer;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Optionally wraps property sources before application context bean definition processing.
 * This is useful for integrations that read credentials from the environment from a
 * {@code BeanDefinitionRegistryPostProcessor}.
 */
public class EarlyEncryptablePropertySourcesEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String EARLY_PROPERTY = "jasypt.encryptor.early";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.getProperty(EARLY_PROPERTY, Boolean.class, false)) {
            new EnvironmentInitializer(null, null, null, null, null, null, null).initializeBootstrap(environment);
        }
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 100;
    }
}
