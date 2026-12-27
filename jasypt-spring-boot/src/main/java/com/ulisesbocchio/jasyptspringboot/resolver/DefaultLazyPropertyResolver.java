package com.ulisesbocchio.jasyptspringboot.resolver;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.CustomBeanLookup;
import com.ulisesbocchio.jasyptspringboot.util.EnvironmentBound;
import com.ulisesbocchio.jasyptspringboot.util.Singleton;
import lombok.extern.slf4j.Slf4j;
import org.jasypt.encryption.StringEncryptor;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;

import java.util.function.Supplier;

import static com.ulisesbocchio.jasyptspringboot.util.Functional.tap;

/**
 * Default Resolver bean that delegates to a custom defined {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver} or creates a new {@link com.ulisesbocchio.jasyptspringboot.resolver.DefaultPropertyResolver}
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
@Slf4j
public class DefaultLazyPropertyResolver implements EncryptablePropertyResolver {

    private Singleton<EncryptablePropertyResolver> singleton;
    private final Environment environment;

    /**
     * <p>Constructor for DefaultLazyPropertyResolver.</p>
     *
     * @param propertyDetector a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector} object
     * @param encryptor a {@link org.jasypt.encryption.StringEncryptor} object
     * @param customResolverBeanName a {@link java.lang.String} object
     * @param isCustom a boolean
     * @param bf a {@link org.springframework.beans.factory.BeanFactory} object
     * @param environment a {@link org.springframework.core.env.Environment} object
     */
    public DefaultLazyPropertyResolver(EncryptablePropertyDetector propertyDetector, StringEncryptor encryptor, String customResolverBeanName, boolean isCustom, BeanFactory bf, Environment environment) {
        this(propertyDetector, encryptor, customResolverBeanName, isCustom, bf, environment, null);
    }

    /**
     * <p>Constructor for DefaultLazyPropertyResolver.</p>
     *
     * @param propertyDetector a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector} object
     * @param encryptor a {@link org.jasypt.encryption.StringEncryptor} object
     * @param customResolverBeanName a {@link java.lang.String} object
     * @param isCustom a boolean
     * @param bf a {@link org.springframework.beans.factory.BeanFactory} object
     * @param environment a {@link org.springframework.core.env.Environment} object
     * @param configEnvironment an unwrapped {@link org.springframework.core.env.ConfigurableEnvironment} used to bind resolver settings, or {@code null}
     */
    public DefaultLazyPropertyResolver(EncryptablePropertyDetector propertyDetector, StringEncryptor encryptor, String customResolverBeanName, boolean isCustom, BeanFactory bf, Environment environment, ConfigurableEnvironment configEnvironment) {
        this.environment = environment;
        singleton = new Singleton<>(() ->
                CustomBeanLookup.find(bf, customResolverBeanName, EncryptablePropertyResolver.class)
                        .map(tap(bean -> log.info("Found Custom Resolver Bean {} with name: {}", bean, customResolverBeanName)))
                        .orElseGet(() -> {
                            if (isCustom) {
                                throw new IllegalStateException(String.format("Property Resolver custom Bean not found with name '%s'", customResolverBeanName));
                            }
                            log.info("Property Resolver custom Bean not found with name '{}'. Initializing Default Property Resolver", customResolverBeanName);
                            return createDefault(propertyDetector, encryptor, environment, configEnvironment);
                        }));
    }

    /**
     * <p>Constructor for DefaultLazyPropertyResolver.</p>
     *
     * @param propertyDetector a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector} object
     * @param encryptor a {@link org.jasypt.encryption.StringEncryptor} object
     * @param environment a {@link org.springframework.core.env.Environment} object
     */
    public DefaultLazyPropertyResolver(EncryptablePropertyDetector propertyDetector, StringEncryptor encryptor, Environment environment) {
        this(propertyDetector, encryptor, environment, null);
    }

    /**
     * <p>Constructor for DefaultLazyPropertyResolver.</p>
     *
     * @param propertyDetector a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector} object
     * @param encryptor a {@link org.jasypt.encryption.StringEncryptor} object
     * @param environment a {@link org.springframework.core.env.Environment} object
     * @param configEnvironment an unwrapped {@link org.springframework.core.env.ConfigurableEnvironment} used to bind resolver settings, or {@code null}
     */
    public DefaultLazyPropertyResolver(EncryptablePropertyDetector propertyDetector, StringEncryptor encryptor, Environment environment, ConfigurableEnvironment configEnvironment) {
        this.environment = environment;
        singleton = new Singleton<>(() -> createDefault(propertyDetector, encryptor, environment, configEnvironment));
    }

    private DefaultPropertyResolver createDefault(EncryptablePropertyDetector propertyDetector, StringEncryptor encryptor, Environment environment, ConfigurableEnvironment configEnvironment) {
        Supplier<Boolean> decryptEmbedded = configEnvironment == null
                ? () -> false
                : new EnvironmentBound<>(configEnvironment, env -> JasyptEncryptorConfigurationProperties.bindConfigProps(env).getProperty().isDecryptEmbedded());
        return new DefaultPropertyResolver(encryptor, propertyDetector, environment, decryptEmbedded);
    }

    /** {@inheritDoc} */
    @Override
    public String resolvePropertyValue(String value) {
        return singleton.get().resolvePropertyValue(value);
    }

    /**
     * {@inheritDoc}
     * <p>
     * A custom resolver bean that does not answer the question itself gets the answer of the environment.
     */
    @Override
    public boolean isOverridden(PropertySource<?> source, String name) {
        EncryptablePropertyResolver resolver = singleton.get();
        if (resolver.isOverridden(source, name)) {
            return true;
        }
        return !(resolver instanceof DefaultPropertyResolver) && DefaultPropertyResolver.isOverridden(environment, source, name);
    }
}
