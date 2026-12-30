package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter;
import com.ulisesbocchio.jasyptspringboot.InterceptionMode;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultLazyPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import com.ulisesbocchio.jasyptspringboot.filter.DefaultLazyPropertyFilter;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.wrapper.EncryptableSystemEnvironmentPropertySourceWrapper;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression tests for issues #484 and #485: encryptor configuration must be bound
 * from the live environment's sources at first use, without decrypting anything
 * while binding.
 */
class EncryptorConfigBindingTest {

    // #485: binding jasypt.encryptor.* from the live, wrapped environment must not
    // decrypt ENC() values. Boot copies the whole system-environment map while
    // binding, so an encrypted environment variable used to recurse into the
    // encryptor being created and overflow the stack.
    @Test
    void bindConfigPropsOnLiveWrappedEnvironmentDoesNotDecrypt() {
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

        StandardEnvironment environment = new StandardEnvironment();
        Map<String, Object> systemEnvironment = new LinkedHashMap<>();
        systemEnvironment.put("CENTER_SECRET", "ENC(synthetic-ciphertext)");
        systemEnvironment.put("JASYPT_ENCRYPTOR_PASSWORD", "synthetic-secret");
        PropertySource<?> wrappedSystemEnvironment = converter.makeEncryptable(
                new SystemEnvironmentPropertySource(
                        StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, systemEnvironment));
        ((EncryptableSystemEnvironmentPropertySourceWrapper) wrappedSystemEnvironment).setWrapGetSource(true);
        environment.getPropertySources().replace(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, wrappedSystemEnvironment);
        environment.getPropertySources().addFirst(converter.makeEncryptable(new MapPropertySource(
                "configCenter", Map.of("center.other-secret", "ENC(synthetic-ciphertext)"))));
        ConfigurationPropertySources.attach(environment);

        JasyptEncryptorConfigurationProperties bound =
                JasyptEncryptorConfigurationProperties.bindConfigProps(environment);

        assertThat(resolverCalled).isFalse();
        // Relaxed environment-variable naming still binds.
        assertThat(bound.getPassword()).isEqualTo("synthetic-secret");
    }

    // #484: the default encryptor binds on first use from the live environment, so a
    // password source added after the lazy encryptor was created is still seen.
    @Test
    void defaultLazyEncryptorSeesPasswordSourceAddedAfterCreation() {
        StandardEnvironment environment = new StandardEnvironment();
        StringEncryptor encryptor = new DefaultLazyEncryptor(environment);

        environment.getPropertySources().addFirst(new MapPropertySource("lateConfigCenter",
                Map.of("jasypt.encryptor.password", "synthetic-secret")));

        String encrypted = encryptor.encrypt("hello");
        assertThat(encryptor.decrypt(encrypted)).isEqualTo("hello");
    }

    // #484 sweep: detector and filter settings are likewise read from the live
    // environment on first use, not from a snapshot taken at bean creation.
    @Test
    void lazyDetectorAndFilterSeeSourcesAddedAfterCreation() {
        StandardEnvironment environment = new StandardEnvironment();
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        DefaultLazyPropertyDetector detector =
                new DefaultLazyPropertyDetector(environment, "encryptablePropertyDetector", false, beanFactory);
        DefaultLazyPropertyFilter filter =
                new DefaultLazyPropertyFilter(environment, "encryptablePropertyFilter", false, beanFactory);

        environment.getPropertySources().addFirst(new MapPropertySource("lateConfigCenter", Map.of(
                "jasypt.encryptor.property.prefix", "SECRET[",
                "jasypt.encryptor.property.suffix", "]",
                "jasypt.encryptor.property.filter.exclude-names[0]", "^excluded\\..*")));

        assertThat(detector.isEncrypted("SECRET[abc]")).isTrue();
        assertThat(detector.unwrapEncryptedValue("SECRET[abc]")).isEqualTo("abc");
        assertThat(filter.shouldInclude(new MapPropertySource("s", Map.of()), "excluded.prop")).isFalse();
        assertThat(filter.shouldInclude(new MapPropertySource("s", Map.of()), "included.prop")).isTrue();
    }

    // #484 wiring: detector/filter beans from EncryptablePropertyResolverConfiguration
    // must not lock in defaults on an early plain property read; a late source with
    // custom prefix/suffix and filter exclusions still takes effect.
    @Test
    void wiringLateDetectorAndFilterAfterPlainRead() {
        StandardEnvironment environment = new StandardEnvironment();
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        EncryptablePropertyResolverConfiguration config = new EncryptablePropertyResolverConfiguration();
        var detector = config.encryptablePropertyDetector(environment, beanFactory);
        var filter = config.encryptablePropertyFilter(environment, beanFactory);

        // Plain reads before the late source arrives (startup logging/spring.* lookups).
        assertThat(detector.isEncrypted("plain-value")).isFalse();
        assertThat(filter.shouldInclude(new MapPropertySource("s", Map.of()), "excluded.prop")).isTrue();

        environment.getPropertySources().addFirst(new MapPropertySource("lateConfigCenter", Map.of(
                "jasypt.encryptor.property.prefix", "SECRET[",
                "jasypt.encryptor.property.suffix", "]",
                "jasypt.encryptor.property.filter.exclude-names[0]", "^excluded\\..*")));

        assertThat(detector.isEncrypted("SECRET[abc]")).isTrue();
        assertThat(detector.unwrapEncryptedValue("SECRET[abc]")).isEqualTo("abc");
        assertThat(filter.shouldInclude(new MapPropertySource("s", Map.of()), "excluded.prop")).isFalse();
    }

    // #485 defense-in-depth: wrapped children nested inside an unwrapped composite
    // (including a self-referencing composite) must not decrypt during binding.
    @Test
    void bindConfigPropsUnwrapsNestedCompositeChildren() {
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
        CompositePropertySource inner = new CompositePropertySource("inner");
        inner.addPropertySource(converter.makeEncryptable(new MapPropertySource("wrappedChild", Map.of(
                "jasypt.encryptor.password", "synthetic-secret",
                "center.secret", "ENC(synthetic-ciphertext)"))));
        CompositePropertySource outer = new CompositePropertySource("outer");
        outer.addPropertySource(inner);
        outer.addPropertySource(outer);

        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(outer);
        ConfigurationPropertySources.attach(environment);

        JasyptEncryptorConfigurationProperties bound =
                JasyptEncryptorConfigurationProperties.bindConfigProps(environment);

        assertThat(resolverCalled).isFalse();
        assertThat(bound.getPassword()).isEqualTo("synthetic-secret");
    }
}
