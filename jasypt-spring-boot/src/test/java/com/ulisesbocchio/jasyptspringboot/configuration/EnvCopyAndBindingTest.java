package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter;
import com.ulisesbocchio.jasyptspringboot.InterceptionMode;
import com.ulisesbocchio.jasyptspringboot.environment.StandardEncryptableEnvironment;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.jasypt.encryption.StringEncryptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EnvCopyAndBindingTest {

    @Test
    void envCopyCapturesLaterSourcesFromStandardEncryptableEnvironmentAndUnwrapsAllLayers() {
        StandardEncryptableEnvironment environment = StandardEncryptableEnvironment.builder().build();
        Map<String, Object> appProps = new LinkedHashMap<>();
        appProps.put("jasypt.encryptor.password", "synthetic-secret");
        appProps.put("jasypt.encryptor.property.filter.exclude-names[0]", "^custom\\.excluded\\..*");
        appProps.put("jasypt.encryptor.property.filter.exclude-names[1]", "^other\\..*");
        MapPropertySource appSource = new MapPropertySource("applicationConfig", appProps);
        environment.getPropertySources().addFirst(appSource);

        EnvCopy copy = new EnvCopy(environment);

        PropertySource<?> copiedApp = copy.get().getPropertySources().get("applicationConfig");
        assertThat(copiedApp).isSameAs(appSource);
        assertThat(copiedApp).isInstanceOf(EnumerablePropertySource.class);
        assertThat(copiedApp).isNotInstanceOf(EncryptablePropertySource.class);

        JasyptEncryptorConfigurationProperties bound = JasyptEncryptorConfigurationProperties.bindConfigProps(copy.get());
        assertThat(bound.getPassword()).isEqualTo("synthetic-secret");
        assertThat(bound.getProperty().getFilter().getExcludeNames())
                .containsExactly("^custom\\.excluded\\..*", "^other\\..*");
    }

    @Test
    void envCopyUnwrapsMultiLayerWrappersWithoutInvokingResolver() {
        AtomicBoolean resolverCalled = new AtomicBoolean(false);
        EncryptablePropertySourceConverter converter = new EncryptablePropertySourceConverter(
                InterceptionMode.WRAPPER,
                Collections.emptyList(),
                value -> {
                    resolverCalled.set(true);
                    return value;
                },
                (source, name) -> true
        );
        StandardEnvironment env = new StandardEnvironment();
        MapPropertySource original = new MapPropertySource("wrapped", Map.of(
                "jasypt.encryptor.property.filter.include-names[0]", "^app\\..*"
        ));
        env.getPropertySources().addFirst(converter.makeEncryptable(original));

        EnvCopy copy = new EnvCopy(env);

        PropertySource<?> copied = copy.get().getPropertySources().get("wrapped");
        assertThat(copied).isSameAs(original);
        assertThat(JasyptEncryptorConfigurationProperties.bindConfigProps(copy.get())
                .getProperty().getFilter().getIncludeNames())
                .containsExactly("^app\\..*");
        assertThat(resolverCalled).isFalse();
    }

    @ParameterizedTest
    @EnumSource(InterceptionMode.class)
    void addBeforeAndAfterConfigurationPropertiesWorksAndUnknownRelativeThrowsIllegalArgument(InterceptionMode psMode) {
        StandardEncryptableEnvironment environment = StandardEncryptableEnvironment.builder()
                .propertySourcesInterceptionMode(psMode)
                .build();
        ConfigurationPropertySources.attach(environment);

        MapPropertySource beforeSource = new MapPropertySource("beforeConfigProps", Map.of("k", "before"));
        MapPropertySource afterSource = new MapPropertySource("afterConfigProps", Map.of("k", "after"));
        environment.getPropertySources().addBefore("configurationProperties", beforeSource);
        environment.getPropertySources().addAfter("configurationProperties", afterSource);

        assertThat(environment.getProperty("k")).isEqualTo("before");
        EnvCopy copy = new EnvCopy(environment);
        assertThat(copy.get().getProperty("k")).isEqualTo("before");

        assertThatThrownBy(() -> environment.getPropertySources()
                .addBefore("doesNotExist", new MapPropertySource("never", Map.of())))
                .isExactlyInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> environment.getPropertySources()
                .addAfter("doesNotExist", new MapPropertySource("never", Map.of())))
                .isExactlyInstanceOf(IllegalArgumentException.class);

        // Passing an already-installed source with an unknown anchor must fail without removing it.
        assertThatThrownBy(() -> environment.getPropertySources().addBefore("doesNotExist", beforeSource))
                .isExactlyInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> environment.getPropertySources().addAfter("doesNotExist", afterSource))
                .isExactlyInstanceOf(IllegalArgumentException.class);
        assertThat(environment.getPropertySources().contains("beforeConfigProps")).isTrue();
        assertThat(environment.getPropertySources().contains("afterConfigProps")).isTrue();
    }

    @Test
    void envCopyDoesNotReintroduceRemovedSystemSourcesAndDirectRelativeMethodsRequireAnchor() {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        env.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        env.getPropertySources().addFirst(new MapPropertySource("only", Map.of("k", "v")));

        EnvCopy copy = new EnvCopy(env);
        assertThat(copy.get().getPropertySources().contains(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME)).isFalse();
        assertThat(copy.get().getPropertySources().contains(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME)).isFalse();
        assertThat(copy.get().getPropertySources().contains("only")).isTrue();

        assertThatThrownBy(() -> copy.addBefore("missing", new MapPropertySource("x", Map.of())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> copy.addAfter("missing", new MapPropertySource("x", Map.of())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void getPropertiesClassFallsBackToDefiningClassLoaderWhenTcclCannotSeeClass() {
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        ClassLoader blind = new ClassLoader(null) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                throw new ClassNotFoundException(name);
            }
        };
        Thread.currentThread().setContextClassLoader(blind);
        try {
            Class<PropertySource<?>> loaded = EncryptablePropertySourceConverter.getPropertiesClass(
                    PropertiesPropertySource.class.getName());
            assertThat(loaded).isEqualTo(PropertiesPropertySource.class);
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    @Test
    void converterBindsYamlIndexedSkipPropertySourcesAndRelaxedProxyFlag() {
        StandardEnvironment env = new StandardEnvironment();
        Map<String, Object> yamlFlattened = new LinkedHashMap<>();
        yamlFlattened.put("jasypt.encryptor.skip-property-sources[0]", PropertiesPropertySource.class.getName());
        yamlFlattened.put("jasypt.encryptor.proxyPropertySources", "true");
        env.getPropertySources().addFirst(new MapPropertySource("yaml", yamlFlattened));

        EncryptablePropertySourceConverter converter = EncryptablePropertyResolverConfiguration
                .encryptablePropertySourceConverter(env, value -> value, (source, name) -> true);

        PropertiesPropertySource skipped = new PropertiesPropertySource("props", new Properties());
        MapPropertySource wrapped = new MapPropertySource("map", Map.of("a", "b"));
        assertThat(converter.makeEncryptable(skipped)).isSameAs(skipped);
        PropertySource<?> converted = converter.makeEncryptable(wrapped);
        assertThat(converted).isInstanceOf(EncryptablePropertySource.class);
        assertThat(AopUtils.isAopProxy(converted)).isTrue();
    }

    @Test
    void customBeanNamePropertiesSupportRelaxedCamelCaseBinding() {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("camel", Map.of(
                "jasypt.encryptor.property.detectorBean", "customDetector",
                "jasypt.encryptor.property.filterBean", "customFilter",
                "jasypt.encryptor.property.resolverBean", "customResolver"
        )));
        EnvCopy envCopy = new EnvCopy(env);
        DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
        EncryptablePropertyDetector customDetector = new EncryptablePropertyDetector() {
            @Override
            public boolean isEncrypted(String property) {
                return property != null && property.startsWith("CUSTOM(");
            }

            @Override
            public String unwrapEncryptedValue(String property) {
                return property.substring("CUSTOM(".length(), property.length() - 1);
            }
        };
        EncryptablePropertyFilter customFilter = (source, name) -> "allowed".equals(name);
        EncryptablePropertyResolver customResolver = value -> "resolved:" + value;
        bf.registerSingleton("customDetector", customDetector);
        bf.registerSingleton("customFilter", customFilter);
        bf.registerSingleton("customResolver", customResolver);

        EncryptablePropertyResolverConfiguration config = new EncryptablePropertyResolverConfiguration();
        EncryptablePropertyDetector detector = config.encryptablePropertyDetector(envCopy, bf);
        EncryptablePropertyFilter filter = config.encryptablePropertyFilter(envCopy, bf);
        EncryptablePropertyResolver resolver = config.encryptablePropertyResolver(detector, new StringEncryptor() {
            @Override
            public String encrypt(String message) {
                return message;
            }

            @Override
            public String decrypt(String encryptedMessage) {
                return encryptedMessage;
            }
        }, bf, envCopy, env);

        assertThat(detector.isEncrypted("CUSTOM(x)")).isTrue();
        assertThat(filter.shouldInclude(new MapPropertySource("s", Map.of()), "allowed")).isTrue();
        assertThat(filter.shouldInclude(new MapPropertySource("s", Map.of()), "denied")).isFalse();
        assertThat(resolver.resolvePropertyValue("abc")).isEqualTo("resolved:abc");
    }

    private static final AtomicBoolean CANARY_INITIALIZED = new AtomicBoolean(false);

    @Test
    void getPropertiesClassChecksTypeBeforeInitializingClass() {
        assertThatThrownBy(() -> EncryptablePropertySourceConverter.getPropertiesClass(
                EnvCopyAndBindingTest.class.getName() + "$NonPropertySourceCanary"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not implement");
        assertThat(CANARY_INITIALIZED).isFalse();
    }

    static final class NonPropertySourceCanary {
        static {
            CANARY_INITIALIZED.set(true);
        }
    }
}
