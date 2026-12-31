package com.ulisesbocchio.jasyptspringboot;

import com.ulisesbocchio.jasyptspringboot.aop.EncryptableMutablePropertySourcesInterceptor;
import com.ulisesbocchio.jasyptspringboot.aop.EncryptablePropertySourceMethodInterceptor;
import com.ulisesbocchio.jasyptspringboot.caching.CachePolicy;
import com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy;
import com.ulisesbocchio.jasyptspringboot.util.ClassUtils;
import com.ulisesbocchio.jasyptspringboot.wrapper.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.env.*;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static java.util.stream.Collectors.toList;

/**
 * <p>EncryptablePropertySourceConverter class.</p>
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
@Slf4j
public class EncryptablePropertySourceConverter {

    @SuppressWarnings("ArraysAsListWithZeroOrOneArgument")
    private static final List<String> DEFAULT_SKIP_PROPERTY_SOURCE_CLASSES = Arrays.asList(
            "org.springframework.core.env.PropertySource$StubPropertySource",
            "org.springframework.boot.context.properties.source.ConfigurationPropertySourcesPropertySource",
            "org.springframework.test.context.support.DynamicValuesPropertySource"
    );
    /**
     * Property sources that other libraries look for by type, on top of {@link CompositePropertySource}. Spring
     * Cloud Kubernetes, for one, reaches the config map behind a {@code BootstrapPropertySource} to detect changes.
     */
    private static final List<String> NESTED_PROPERTY_SOURCE_CLASSES = Arrays.asList(
            "org.springframework.cloud.bootstrap.config.BootstrapPropertySource"
    );
    private final InterceptionMode interceptionMode;
    private final List<Class<?>> nestedPropertySourceClasses;
    private final List<Class<PropertySource<?>>> skipPropertySourceClasses;
    private final EncryptablePropertyResolver propertyResolver;
    private final EncryptablePropertyFilter propertyFilter;
    private final CachePolicy cachePolicy;

    /**
     * <p>Constructor for EncryptablePropertySourceConverter.</p>
     *
     * @param interceptionMode a {@link com.ulisesbocchio.jasyptspringboot.InterceptionMode} object
     * @param skipPropertySourceClasses a {@link java.util.List} object
     * @param propertyResolver a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver} object
     * @param propertyFilter a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter} object
     */
    public EncryptablePropertySourceConverter(InterceptionMode interceptionMode, List<Class<PropertySource<?>>> skipPropertySourceClasses, EncryptablePropertyResolver propertyResolver, EncryptablePropertyFilter propertyFilter) {
        this(interceptionMode, skipPropertySourceClasses, propertyResolver, propertyFilter, CachePolicy.memory());
    }

    /**
     * Creates an {@link EncryptablePropertySourceConverter} with an explicit {@link CachePolicy}.
     *
     * @param interceptionMode          wrapping or proxying mode
     * @param skipPropertySourceClasses property source classes to leave unwrapped
     * @param propertyResolver          property value resolver
     * @param propertyFilter            property filter
     * @param cachePolicy               cache retention policy ({@code null} defaults to {@link CachePolicy#memory()})
     * @since 7.1.0
     */
    public EncryptablePropertySourceConverter(InterceptionMode interceptionMode, List<Class<PropertySource<?>>> skipPropertySourceClasses, EncryptablePropertyResolver propertyResolver, EncryptablePropertyFilter propertyFilter, CachePolicy cachePolicy) {
        this.interceptionMode = interceptionMode;
        this.skipPropertySourceClasses = Stream.concat(skipPropertySourceClasses.stream(), defaultSkipPropertySourceClasses().stream()).collect(toList());
        this.propertyResolver = propertyResolver;
        this.propertyFilter = propertyFilter;
        this.cachePolicy = cachePolicy == null ? CachePolicy.memory() : cachePolicy;
        this.nestedPropertySourceClasses = nestedPropertySourceClasses();
    }

    static List<Class<?>> nestedPropertySourceClasses() {
        ClassLoader classLoader = EncryptablePropertySourceConverter.class.getClassLoader();
        return NESTED_PROPERTY_SOURCE_CLASSES.stream()
                // spring-cloud-context is optional
                .filter(className -> org.springframework.util.ClassUtils.isPresent(className, classLoader))
                .map(className -> org.springframework.util.ClassUtils.resolveClassName(className, classLoader))
                .collect(toList());
    }

    static List<Class<PropertySource<?>>> defaultSkipPropertySourceClasses() {
        return DEFAULT_SKIP_PROPERTY_SOURCE_CLASSES.stream()
                // spring-test is optional and is normally absent from production applications.
                .filter(className -> org.springframework.util.ClassUtils.isPresent(className, EncryptablePropertySourceConverter.class.getClassLoader()))
                .map(EncryptablePropertySourceConverter::getPropertiesClass)
                .collect(toList());
    }

    /**
     * <p>getPropertiesClass.</p>
     *
     * @param className a {@link java.lang.String} object
     * @return a {@link java.lang.Class} object
     */
    @SuppressWarnings("unchecked")
    public static Class<PropertySource<?>> getPropertiesClass(String className) {
        try {
            Class<?> clazz;
            try {
                clazz = Class.forName(className, false, org.springframework.util.ClassUtils.getDefaultClassLoader());
            } catch (ClassNotFoundException e) {
                clazz = Class.forName(className, false, EncryptablePropertySourceConverter.class.getClassLoader());
            }
            if (PropertySource.class.isAssignableFrom(clazz)) {
                return (Class<PropertySource<?>>) clazz;
            }
            throw new IllegalArgumentException(String.format("Invalid jasypt.encryptor.skip-property-sources: Class %s does not implement %s", className, PropertySource.class.getName()));
        } catch (ClassNotFoundException e) {
            throw new IllegalArgumentException(String.format("Invalid jasypt.encryptor.skip-property-sources: Class %s not found", className), e);
        }
    }

    /**
     * <p>convertPropertySources.</p>
     *
     * @param propSources a {@link org.springframework.core.env.MutablePropertySources} object
     */
    public void convertPropertySources(MutablePropertySources propSources) {
        propSources.stream()
                .filter(ps -> !(ps instanceof EncryptablePropertySource))
                .map(this::makeEncryptable)
                .collect(toList())
                .forEach(ps -> propSources.replace(ps.getName(), ps));
    }

    /**
     * Wraps the property sources that are not wrapped yet: the ones that were added to the environment, or that
     * replaced a wrapped one, since the last conversion. Cheap enough to call often when there is nothing to do.
     *
     * @param propSources a {@link org.springframework.core.env.MutablePropertySources} object
     * @return whether any property source was wrapped
     */
    public boolean convertNewPropertySources(MutablePropertySources propSources) {
        List<PropertySource<?>> newSources = null;
        for (PropertySource<?> propertySource : propSources) {
            if (!(propertySource instanceof EncryptablePropertySource) && !isSkipped(propertySource)) {
                if (newSources == null) {
                    newSources = new ArrayList<>();
                }
                newSources.add(propertySource);
            }
        }
        if (newSources == null) {
            return false;
        }
        boolean converted = false;
        // Events arrive on several threads at once: one of them wraps a new source, the others find it done
        synchronized (propSources) {
            for (PropertySource<?> propertySource : newSources) {
                if (propSources.get(propertySource.getName()) == propertySource) {
                    propSources.replace(propertySource.getName(), makeEncryptable(propertySource));
                    converted = true;
                }
            }
        }
        return converted;
    }

    private boolean isSkipped(PropertySource<?> propertySource) {
        for (Class<PropertySource<?>> skipClass : skipPropertySourceClasses) {
            if (skipClass.equals(propertySource.getClass())) {
                return true;
            }
        }
        return false;
    }

    /**
     * <p>makeEncryptable.</p>
     *
     * @param propertySource a {@link org.springframework.core.env.PropertySource} object
     * @param <T> a T class
     * @return a {@link org.springframework.core.env.PropertySource} object
     */
    @SuppressWarnings("unchecked")
    public <T> PropertySource<T> makeEncryptable(PropertySource<T> propertySource) {
        if (propertySource instanceof EncryptablePropertySource || isSkipped(propertySource)) {
            if (!(propertySource instanceof EncryptablePropertySource)) {
                log.info("Skipping PropertySource {} [{}", propertySource.getName(), propertySource.getClass());
            }
            return propertySource;
        }
        PropertySource<T> encryptablePropertySource = convertPropertySource(propertySource);
        log.info("Converting PropertySource {} [{}] to {}", propertySource.getName(), propertySource.getClass().getName(),
                AopUtils.isAopProxy(encryptablePropertySource) ? "AOP Proxy" : encryptablePropertySource.getClass().getSimpleName());
        return encryptablePropertySource;
    }

    /**
     * <p>proxyMutablePropertySources.</p>
     *
     * @param propertySources a {@link org.springframework.core.env.MutablePropertySources} object
     * @param envCopy a {@link com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy} object
     * @return a {@link org.springframework.core.env.MutablePropertySources} object
     */
    public MutablePropertySources proxyMutablePropertySources(MutablePropertySources propertySources, EnvCopy envCopy) {
        ProxyFactory proxyFactory = new ProxyFactory();
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addInterface(PropertySources.class);
        proxyFactory.setTarget(propertySources);
        proxyFactory.addAdvice(new EncryptableMutablePropertySourcesInterceptor(this, envCopy));
        return (MutablePropertySources) proxyFactory.getProxy();
    }

    /**
     * <p>convertMutablePropertySources.</p>
     *
     * @param mode a {@link com.ulisesbocchio.jasyptspringboot.InterceptionMode} object
     * @param originalPropertySources a {@link org.springframework.core.env.MutablePropertySources} object
     * @param envCopy a {@link com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy} object
     * @return a {@link org.springframework.core.env.MutablePropertySources} object
     */
    public MutablePropertySources convertMutablePropertySources(InterceptionMode mode, MutablePropertySources originalPropertySources, EnvCopy envCopy) {
        return InterceptionMode.PROXY == mode ?
            proxyMutablePropertySources(originalPropertySources, envCopy) :
            new EncryptableMutablePropertySourcesWrapper(originalPropertySources, this, envCopy);
    }

    private <T> PropertySource<T> convertPropertySource(PropertySource<T> propertySource) {
        return interceptionMode == InterceptionMode.PROXY
                ? proxyPropertySource(propertySource) : instantiatePropertySource(propertySource);
    }

    @SuppressWarnings("unchecked")
    private <T> PropertySource<T> proxyPropertySource(PropertySource<T> propertySource) {
        //can't be proxied with CGLib because of methods being final. So fallback to wrapper for Command Line Arguments only.
        if (CommandLinePropertySource.class.isAssignableFrom(propertySource.getClass())
                // Other PropertySource classes like org.springframework.boot.env.OriginTrackedMapPropertySource
                // are final classes as well
                || Modifier.isFinal(propertySource.getClass().getModifiers())
                // A proxy would answer their getDelegate() with the proxied source instead of the nested one
                || isNestedPropertySource(propertySource)) {
            return instantiatePropertySource(propertySource);
        }
        ProxyFactory proxyFactory = new ProxyFactory();
        proxyFactory.setTargetClass(propertySource.getClass());
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addInterface(EncryptablePropertySource.class);
        proxyFactory.setTarget(propertySource);
        proxyFactory.addAdvice(new EncryptablePropertySourceMethodInterceptor<>(propertySource, propertyResolver, propertyFilter, cachePolicy));
        return (PropertySource<T>) proxyFactory.getProxy();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private <T> PropertySource<T> instantiatePropertySource(PropertySource<T> propertySource) {
        PropertySource<T> encryptablePropertySource;
        if (needsProxyAnyway(propertySource)) {
            encryptablePropertySource = proxyPropertySource(propertySource);
        } else if (propertySource instanceof SystemEnvironmentPropertySource) {
            encryptablePropertySource = (PropertySource<T>) new EncryptableSystemEnvironmentPropertySourceWrapper((SystemEnvironmentPropertySource) propertySource, propertyResolver, propertyFilter, cachePolicy);
        } else if (propertySource instanceof MapPropertySource) {
            encryptablePropertySource = (PropertySource<T>) new EncryptableMapPropertySourceWrapper((MapPropertySource) propertySource, propertyResolver, propertyFilter, cachePolicy);
        } else if (propertySource instanceof CompositePropertySource || isNestedPropertySource(propertySource)) {
            // Keeps the original sources reachable for libraries that look for them by type
            encryptablePropertySource = (PropertySource<T>) new EncryptableCompositePropertySourceWrapper((EnumerablePropertySource<?>) propertySource, propertyResolver, propertyFilter, cachePolicy);
        } else if (propertySource instanceof EnumerablePropertySource) {
            encryptablePropertySource = new EncryptableEnumerablePropertySourceWrapper<>((EnumerablePropertySource) propertySource, propertyResolver, propertyFilter, cachePolicy);
        } else {
            encryptablePropertySource = new EncryptablePropertySourceWrapper<>(propertySource, propertyResolver, propertyFilter, cachePolicy);
        }
        return encryptablePropertySource;
    }

    private boolean isNestedPropertySource(PropertySource<?> propertySource) {
        return propertySource instanceof EnumerablePropertySource
                && nestedPropertySourceClasses.stream().anyMatch(nestedClass -> nestedClass.isInstance(propertySource));
    }

    @SuppressWarnings("unchecked")
    private static boolean needsProxyAnyway(PropertySource<?> ps) {
        return needsProxyAnyway((Class<? extends PropertySource<?>>) ps.getClass());
    }

    private static boolean needsProxyAnyway(Class<? extends PropertySource<?>> psClass) {
        return needsProxyAnyway(psClass.getName());
    }

    /**
     * Some Spring Boot code actually casts property sources to this specific type so must be proxied.
     */
    @SuppressWarnings({"ConstantConditions", "SimplifyStreamApiCallChains"})
    private static boolean needsProxyAnyway(String className) {
        // Turned off for now
        return Stream.of(
//                "org.springframework.boot.context.config.ConfigFileApplicationListener$ConfigurationPropertySources",
//                "org.springframework.boot.context.properties.source.ConfigurationPropertySourcesPropertySource"
        ).anyMatch(className::equals);
    }
}
