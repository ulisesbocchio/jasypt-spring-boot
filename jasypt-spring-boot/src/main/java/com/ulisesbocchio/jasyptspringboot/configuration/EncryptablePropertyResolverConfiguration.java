package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.*;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultLazyPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import com.ulisesbocchio.jasyptspringboot.filter.DefaultLazyPropertyFilter;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.resolver.DefaultLazyPropertyResolver;
import com.ulisesbocchio.jasyptspringboot.util.Singleton;
import org.jasypt.encryption.StringEncryptor;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.context.properties.bind.BindResult;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Fallback;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * <p>EncryptablePropertyResolverConfiguration class.</p>
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
@Configuration
public class EncryptablePropertyResolverConfiguration {

    private static final String ENCRYPTOR_BEAN_PROPERTY = "jasypt.encryptor.bean";
    private static final String DEFAULT_ENCRYPTOR_BEAN_NAME = "jasyptStringEncryptor";
    private static final String DETECTOR_BEAN_PROPERTY = "jasypt.encryptor.property.detector-bean";
    private static final String DEFAULT_DETECTOR_BEAN_NAME = "encryptablePropertyDetector";
    private static final String RESOLVER_BEAN_PROPERTY = "jasypt.encryptor.property.resolver-bean";
    private static final String DEFAULT_RESOLVER_BEAN_NAME = "encryptablePropertyResolver";
    private static final String FILTER_BEAN_PROPERTY = "jasypt.encryptor.property.filter-bean";
    private static final String DEFAULT_FILTER_BEAN_NAME = "encryptablePropertyFilter";

    private static final String ENCRYPTOR_BEAN_NAME = "lazyJasyptStringEncryptor";
    private static final String DETECTOR_BEAN_NAME = "lazyEncryptablePropertyDetector";
    private static final String CONFIG_SINGLETON = "configPropsSingleton";
    /** Constant <code>RESOLVER_BEAN_NAME="lazyEncryptablePropertyResolver"</code> */
    public static final String RESOLVER_BEAN_NAME = "lazyEncryptablePropertyResolver";
    /** Constant <code>FILTER_BEAN_NAME="lazyEncryptablePropertyFilter"</code> */
    public static final String FILTER_BEAN_NAME = "lazyEncryptablePropertyFilter";

    /**
     * <p>encryptablePropertySourceConverter.</p>
     *
     * @param environment a {@link org.springframework.core.env.ConfigurableEnvironment} object
     * @param propertyResolver a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver} object
     * @param propertyFilter a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter} object
     * @return a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter} object
     */
    @Bean
    public static EncryptablePropertySourceConverter encryptablePropertySourceConverter(ConfigurableEnvironment environment, @Qualifier(RESOLVER_BEAN_NAME)  EncryptablePropertyResolver propertyResolver, @Qualifier(FILTER_BEAN_NAME) EncryptablePropertyFilter propertyFilter) {
        final Binder binder = Binder.get(new EnvCopy(environment).get());
        final boolean proxyPropertySources = binder.bind("jasypt.encryptor.proxy-property-sources", Boolean.class).orElse(false);
        final List<String> skipPropertySources = binder.bind("jasypt.encryptor.skip-property-sources", Bindable.listOf(String.class))
                .orElseGet(Collections::emptyList);
        final List<Class<PropertySource<?>>> skipPropertySourceClasses = skipPropertySources.stream().map(EncryptablePropertySourceConverter::getPropertiesClass).collect(Collectors.toList());
        final InterceptionMode interceptionMode = proxyPropertySources ? InterceptionMode.PROXY : InterceptionMode.WRAPPER;
        return new EncryptablePropertySourceConverter(interceptionMode, skipPropertySourceClasses, propertyResolver, propertyFilter);
    }

    /**
     * <p>envCopy.</p>
     *
     * @param environment a {@link org.springframework.core.env.ConfigurableEnvironment} object
     * @return a {@link com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy} object
     * @deprecated Unused internally since live environment binding was introduced; scheduled for removal in 7.0.
     * Use {@link JasyptEncryptorConfigurationProperties#bindConfigProps(ConfigurableEnvironment)} instead.
     */
    @Deprecated(since = "6.2.0", forRemoval = true)
    @SuppressWarnings("unchecked")
    @Bean
    public EnvCopy envCopy(final ConfigurableEnvironment environment) {
        return new EnvCopy(environment);
    }

    /**
     * <p>stringEncryptor.</p>
     *
     * @param environment a {@link org.springframework.core.env.ConfigurableEnvironment} object
     * @param bf a {@link org.springframework.beans.factory.BeanFactory} object
     * @return a {@link org.jasypt.encryption.StringEncryptor} object
     */
    @Bean(name = ENCRYPTOR_BEAN_NAME)
    @Fallback
    public StringEncryptor stringEncryptor(
            final ConfigurableEnvironment environment,
            final BeanFactory bf) {
        final BindResult<String> customBean = bindBeanName(environment, ENCRYPTOR_BEAN_PROPERTY);
        final String customEncryptorBeanName = customBean.orElse(DEFAULT_ENCRYPTOR_BEAN_NAME);
        final boolean isCustom = customBean.isBound();
        // Bind from the live environment on first use, not from a snapshot taken when this
        // bean was created: sources added later (for example by a configuration-center
        // client during refresh) must still be visible (issue #484).
        // bindConfigProps unwraps the sources, so this cannot recurse into decryption.
        return new DefaultLazyEncryptor(environment, customEncryptorBeanName, isCustom, bf);
    }

    /**
     * <p>encryptablePropertyDetector.</p>
     *
     * @param environment a {@link org.springframework.core.env.ConfigurableEnvironment} object
     * @param bf a {@link org.springframework.beans.factory.BeanFactory} object
     * @return a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector} object
     */
    @Bean(name = DETECTOR_BEAN_NAME)
    @Fallback
    public EncryptablePropertyDetector encryptablePropertyDetector(
            final ConfigurableEnvironment environment,
            final BeanFactory bf) {
        final BindResult<String> customBean = bindBeanName(environment, DETECTOR_BEAN_PROPERTY);
        final String customDetectorBeanName = customBean.orElse(DEFAULT_DETECTOR_BEAN_NAME);
        final boolean isCustom = customBean.isBound();
        return new DefaultLazyPropertyDetector(environment, customDetectorBeanName, isCustom, bf);
    }

    /**
     * <p>configProps.</p>
     *
     * @param environment a {@link org.springframework.core.env.ConfigurableEnvironment} object
     * @return a {@link com.ulisesbocchio.jasyptspringboot.util.Singleton} object
     * @deprecated Unused internally since live environment binding was introduced; scheduled for removal in 7.0.
     * Use {@link JasyptEncryptorConfigurationProperties#bindConfigProps(ConfigurableEnvironment)} instead.
     */
    @Deprecated(since = "6.2.0", forRemoval = true)
    @Bean(name = CONFIG_SINGLETON)
    public Singleton<JasyptEncryptorConfigurationProperties> configProps(
            final ConfigurableEnvironment environment) {
        return new Singleton<>(() -> JasyptEncryptorConfigurationProperties.bindConfigProps(environment));
    }

    /**
     * <p>encryptablePropertyFilter.</p>
     *
     * @param environment a {@link org.springframework.core.env.ConfigurableEnvironment} object
     * @param bf a {@link org.springframework.beans.factory.config.ConfigurableBeanFactory} object
     * @return a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter} object
     */
    @Bean(name = FILTER_BEAN_NAME)
    @Fallback
    public EncryptablePropertyFilter encryptablePropertyFilter(
            final ConfigurableEnvironment environment,
            final ConfigurableBeanFactory bf) {
        final BindResult<String> customBean = bindBeanName(environment, FILTER_BEAN_PROPERTY);
        final String customFilterBeanName = customBean.orElse(DEFAULT_FILTER_BEAN_NAME);
        final boolean isCustom = customBean.isBound();
        return new DefaultLazyPropertyFilter(environment, customFilterBeanName, isCustom, bf);
    }

    /**
     * <p>encryptablePropertyResolver.</p>
     *
     * @param propertyDetector a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector} object
     * @param encryptor a {@link org.jasypt.encryption.StringEncryptor} object
     * @param bf a {@link org.springframework.beans.factory.BeanFactory} object
     * @param environment a {@link org.springframework.core.env.ConfigurableEnvironment} object
     * @return a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver} object
     */
    @Bean(name = RESOLVER_BEAN_NAME)
    @Fallback
    public EncryptablePropertyResolver encryptablePropertyResolver(
            @Qualifier(DETECTOR_BEAN_NAME) final EncryptablePropertyDetector propertyDetector,
            @Qualifier(ENCRYPTOR_BEAN_NAME) final StringEncryptor encryptor, final BeanFactory bf,
            final ConfigurableEnvironment environment) {
        final BindResult<String> customBean = bindBeanName(environment, RESOLVER_BEAN_PROPERTY);
        final String customResolverBeanName = customBean.orElse(DEFAULT_RESOLVER_BEAN_NAME);
        final boolean isCustom = customBean.isBound();
        return new DefaultLazyPropertyResolver(propertyDetector, encryptor, customResolverBeanName, isCustom, bf, environment, environment);
    }

    private static BindResult<String> bindBeanName(ConfigurableEnvironment environment, String propertyName) {
        // Fresh unwrapped copy: bean-name properties in sources added after the EnvCopy
        // snapshot bean was created are still seen, without decrypting anything.
        return Binder.get(new EnvCopy(environment).get()).bind(propertyName, String.class);
    }

}
