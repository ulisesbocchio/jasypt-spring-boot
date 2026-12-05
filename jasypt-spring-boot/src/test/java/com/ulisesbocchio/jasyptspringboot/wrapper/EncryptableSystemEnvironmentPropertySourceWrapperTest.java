package com.ulisesbocchio.jasyptspringboot.wrapper;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.caching.EncryptableMapWrapper;
import com.ulisesbocchio.jasyptspringboot.filter.DefaultPropertyFilter;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.support.SystemEnvironmentPropertySourceEnvironmentPostProcessor;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class EncryptableSystemEnvironmentPropertySourceWrapperTest {

    private static final String NAME = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;

    private static final EncryptablePropertyResolver RESOLVER = value -> value.startsWith("ENC(") ? "decrypted" : value;

    private final Map<String, Object> rawMap = Map.of("MY_PWD", "ENC(secret)", "PLAIN", "plain");

    @Test
    public void rawMapStaysAvailableUntilSpringBootHasRebuiltTheSource() {
        EncryptableSystemEnvironmentPropertySourceWrapper wrapper = wrap(new SystemEnvironmentPropertySource(NAME, rawMap));

        assertThat(wrapper.getSource()).isSameAs(rawMap);
        assertThat(wrapper.getProperty("MY_PWD")).isEqualTo("decrypted");
    }

    @Test
    public void mapDecryptsAsSoonAsTheSourceRebuiltBySpringBootIsWrapped() {
        EncryptableSystemEnvironmentPropertySourceWrapper wrapper = wrap(rebuiltBySpringBoot());

        assertThat(wrapper.getSource()).isInstanceOf(EncryptableMapWrapper.class);
        // What Spring Boot does to answer relaxed lookups such as my.pwd
        Map<String, Object> snapshot = new HashMap<>(wrapper.getSource());
        assertThat(snapshot).containsEntry("MY_PWD", "decrypted").containsEntry("PLAIN", "plain");
        assertThat(wrapper.getProperty("MY_PWD")).isEqualTo("decrypted");
    }

    @Test
    public void springBootRebuildsOnTheRawMapWhenTheSourceIsAlreadyWrapped() {
        StandardEnvironment environment = new StandardEnvironment();
        MutablePropertySources sources = environment.getPropertySources();
        sources.replace(NAME, wrap(new SystemEnvironmentPropertySource(NAME, rawMap)));

        new SystemEnvironmentPropertySourceEnvironmentPostProcessor().postProcessEnvironment(environment, new SpringApplication());

        assertThat(sources.get(NAME)).isNotInstanceOf(EncryptableSystemEnvironmentPropertySourceWrapper.class);
        assertThat(sources.get(NAME).getSource()).isSameAs(rawMap);
    }

    private SystemEnvironmentPropertySource rebuiltBySpringBoot() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().replace(NAME, new SystemEnvironmentPropertySource(NAME, rawMap));
        new SystemEnvironmentPropertySourceEnvironmentPostProcessor().postProcessEnvironment(environment, new SpringApplication());
        return (SystemEnvironmentPropertySource) environment.getPropertySources().get(NAME);
    }

    private static EncryptableSystemEnvironmentPropertySourceWrapper wrap(SystemEnvironmentPropertySource source) {
        return new EncryptableSystemEnvironmentPropertySourceWrapper(source, RESOLVER, new DefaultPropertyFilter());
    }
}
