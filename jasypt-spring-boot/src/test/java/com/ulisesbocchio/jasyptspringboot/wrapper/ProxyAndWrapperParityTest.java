package com.ulisesbocchio.jasyptspringboot.wrapper;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter;
import com.ulisesbocchio.jasyptspringboot.InterceptionMode;
import com.ulisesbocchio.jasyptspringboot.caching.EncryptableMapWrapper;
import com.ulisesbocchio.jasyptspringboot.configuration.EncryptableSystemEnvironmentPropertySourceWrapperGetSourceWrapperEnvironmentListener;
import com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.CommandLinePropertySource;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.SimpleCommandLinePropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class ProxyAndWrapperParityTest {

    private static final EncryptablePropertyResolver DECODER = value ->
            value != null && value.startsWith("ENC(") && value.endsWith(")")
                    ? "dec:" + value.substring(4, value.length() - 1)
                    : value;

    private static final EncryptablePropertyFilter INCLUDE_ALL = (source, name) -> true;

    @Test
    void proxyModeRemoveUnwrapsEncryptablePropertySourceMatchingWrapperMode() {
        StandardEnvironment env = new StandardEnvironment();
        EnvCopy envCopy = new EnvCopy(env);
        EncryptablePropertySourceConverter converter = new EncryptablePropertySourceConverter(
                InterceptionMode.PROXY, Collections.emptyList(), DECODER, INCLUDE_ALL);
        MutablePropertySources proxied = converter.proxyMutablePropertySources(new MutablePropertySources(), envCopy);

        MapPropertySource original = new MapPropertySource("custom", Map.of("k", "ENC(secret)"));
        proxied.addFirst(original);
        assertThat(proxied.get("custom")).isInstanceOf(EncryptablePropertySource.class);

        PropertySource<?> removed = proxied.remove("custom");
        assertThat(removed).isSameAs(original);
    }

    @Test
    void propertySourceWrapperContainsPropertyDoesNotTriggerDecryption() {
        AtomicInteger resolverCalls = new AtomicInteger();
        EncryptablePropertyResolver countingResolver = value -> {
            resolverCalls.incrementAndGet();
            return DECODER.resolvePropertyValue(value);
        };
        PropertySource<Object> plainSource = new PropertySource<>("plain", new Object()) {
            @Override
            public Object getProperty(String name) {
                return "secret".equals(name) ? "ENC(value)" : null;
            }
        };

        EncryptablePropertySourceWrapper<Object> wrapper =
                new EncryptablePropertySourceWrapper<>(plainSource, countingResolver, INCLUDE_ALL);

        assertThat(wrapper.containsProperty("secret")).isTrue();
        assertThat(wrapper.containsProperty("missing")).isFalse();
        assertThat(resolverCalls.get()).isZero();
        assertThat(wrapper.getProperty("secret")).isEqualTo("dec:value");
        assertThat(resolverCalls.get()).isEqualTo(1);
    }

    @Test
    void enumerableWrapperDelegatesContainsPropertyPreservingCommandLineSemantics() {
        AtomicInteger resolverCalls = new AtomicInteger();
        EncryptablePropertyResolver countingResolver = value -> {
            resolverCalls.incrementAndGet();
            return DECODER.resolvePropertyValue(value);
        };
        CommandLinePropertySource<?> cmd = new SimpleCommandLinePropertySource("--flag", "--secret=ENC(v1)", "nonOptionArg");
        EncryptableEnumerablePropertySourceWrapper<?> wrapper =
                new EncryptableEnumerablePropertySourceWrapper<>(cmd, countingResolver, INCLUDE_ALL);

        assertThat(wrapper.containsProperty("flag")).isTrue();
        assertThat(wrapper.containsProperty("secret")).isTrue();
        assertThat(wrapper.containsProperty(CommandLinePropertySource.DEFAULT_NON_OPTION_ARGS_PROPERTY_NAME)).isTrue();
        assertThat(wrapper.containsProperty("absent")).isFalse();
        assertThat(resolverCalls.get()).isZero();
        assertThat(wrapper.getProperty("secret")).isEqualTo("dec:v1");
        assertThat(resolverCalls.get()).isEqualTo(1);
    }

    @Test
    void compositeWrapperDelegatesGetSourceAndRefreshesCacheOnMutation() {
        CompositePropertySource composite = new CompositePropertySource("comp");
        composite.addPropertySource(new MapPropertySource("low", Map.of("k", "ENC(low)")));

        EncryptableCompositePropertySourceWrapper wrapper =
                new EncryptableCompositePropertySourceWrapper(composite, DECODER, INCLUDE_ALL);

        assertThat(wrapper.getSource()).isSameAs(composite.getSource());
        assertThat(wrapper.getProperty("k")).isEqualTo("dec:low");

        // Adding a higher-precedence child invalidates the cached value
        wrapper.addFirstPropertySource(new MapPropertySource("high", Map.of("k", "ENC(high)")));
        assertThat(wrapper.getProperty("k")).isEqualTo("dec:high");

        // Adding a lower-precedence child also refreshes and exposes new keys
        wrapper.addPropertySource(new MapPropertySource("extra", Map.of("extra", "ENC(added)")));
        assertThat(wrapper.getProperty("extra")).isEqualTo("dec:added");
    }

    @Test
    void proxyModeSystemEnvironmentEnablesGetSourceWrappingThroughListener() {
        StandardEnvironment env = new StandardEnvironment();
        SystemEnvironmentPropertySource sysEnv =
                new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                        Map.of("MY_SECRET", "ENC(env-val)"));
        EncryptablePropertySourceConverter converter = new EncryptablePropertySourceConverter(
                InterceptionMode.PROXY, Collections.emptyList(), DECODER, INCLUDE_ALL);
        PropertySource<?> proxied = converter.makeEncryptable(sysEnv);
        env.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, proxied);

        // Before listener runs, raw map is returned
        assertThat(proxied.getSource()).isNotInstanceOf(EncryptableMapWrapper.class);

        EncryptableSystemEnvironmentPropertySourceWrapperGetSourceWrapperEnvironmentListener.enableGetSourceWrapping(env);

        assertThat(proxied.getSource()).isInstanceOf(EncryptableMapWrapper.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) proxied.getSource();
        assertThat(map.get("my.secret")).isEqualTo("dec:env-val");
    }
}
