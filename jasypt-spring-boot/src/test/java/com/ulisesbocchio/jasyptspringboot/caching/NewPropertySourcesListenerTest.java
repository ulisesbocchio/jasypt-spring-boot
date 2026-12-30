package com.ulisesbocchio.jasyptspringboot.caching;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter;
import com.ulisesbocchio.jasyptspringboot.InterceptionMode;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.resolver.DefaultLazyPropertyResolver;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.PriorityOrdered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Property sources that are replaced after startup (issue #402): the configuration client swaps its property
 * source for a new one and publishes an event, and the listeners of that event read the new values.
 */
class NewPropertySourcesListenerTest {

    private final StandardEnvironment environment = new StandardEnvironment();
    private final EncryptablePropertySourceConverter converter = new EncryptablePropertySourceConverter(InterceptionMode.WRAPPER,
            Collections.emptyList(), value -> value.startsWith("ENC(") ? "decrypted " + value.substring(4, value.length() - 1) : value, (source, name) -> true);

    @Test
    void wrapsASourceThatReplacedAWrappedOne() {
        environment.getPropertySources().addFirst(new MapPropertySource("remote", Map.of("secret", "ENC(first)")));
        converter.convertPropertySources(environment.getPropertySources());
        NewPropertySourcesListener listener = new NewPropertySourcesListener(environment, converter);
        assertThat(environment.getProperty("secret")).isEqualTo("decrypted first");

        environment.getPropertySources().replace("remote", new MapPropertySource("remote", Map.of("secret", "ENC(second)")));
        assertThat(environment.getProperty("secret")).isEqualTo("ENC(second)");
        listener.onApplicationEvent(new PayloadApplicationEvent<>(this, "any event"));

        assertThat(environment.getPropertySources().get("remote")).isInstanceOf(EncryptablePropertySource.class);
        assertThat(environment.getProperty("secret")).isEqualTo("decrypted second");
    }

    @Test
    void leavesWrappedSourcesAlone() {
        environment.getPropertySources().addFirst(new MapPropertySource("remote", Map.of("secret", "ENC(first)")));
        converter.convertPropertySources(environment.getPropertySources());
        List<PropertySource<?>> before = environment.getPropertySources().stream().toList();

        new NewPropertySourcesListener(environment, converter).onApplicationEvent(new PayloadApplicationEvent<>(this, "any event"));

        assertThat(environment.getPropertySources().stream().toList()).containsExactlyElementsOf(before);
    }

    @Test
    void wrapsBeforeTheListenersThatComeFirstReadTheEnvironment() {
        List<String> seen = new ArrayList<>();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            ConfigurableEnvironment contextEnvironment = context.getEnvironment();
            contextEnvironment.getPropertySources().addFirst(new MapPropertySource("remote", Map.of("secret", "ENC(first)")));
            converter.convertPropertySources(contextEnvironment.getPropertySources());
            context.registerBean("reader", ConfigurationChangeReader.class, () -> new ConfigurationChangeReader(contextEnvironment, seen));
            context.registerBean(NewPropertySourcesListener.class, () -> new NewPropertySourcesListener(contextEnvironment, converter));
            context.refresh();

            contextEnvironment.getPropertySources().replace("remote", new MapPropertySource("remote", Map.of("secret", "ENC(second)")));
            context.publishEvent(new ConfigurationChange());
        }

        assertThat(seen).containsExactly("decrypted second");
    }

    @Test
    void refreshesExistingCachesWhenDecryptEmbeddedPolicyFlipsOnStandardEnvironment() {
        StringEncryptor encryptor = new StringEncryptor() {
            @Override
            public String encrypt(String message) {
                return "enc:" + message;
            }

            @Override
            public String decrypt(String encryptedMessage) {
                if (!encryptedMessage.startsWith("enc:")) {
                    throw new EncryptionException();
                }
                return encryptedMessage.substring("enc:".length());
            }
        };
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("app", Map.of("config", "password: ENC(enc:secret)")));
        DefaultLazyPropertyResolver resolver = new DefaultLazyPropertyResolver(new DefaultPropertyDetector(), encryptor, env, env);
        EncryptablePropertySourceConverter envConverter = new EncryptablePropertySourceConverter(
                InterceptionMode.WRAPPER, Collections.emptyList(), resolver, (source, name) -> true);
        envConverter.convertPropertySources(env.getPropertySources());
        NewPropertySourcesListener listener = new NewPropertySourcesListener(env, envConverter);

        // Cached as raw value before decrypt-embedded is enabled
        assertThat(env.getProperty("config")).isEqualTo("password: ENC(enc:secret)");

        // Adding a source that enables decrypt-embedded and firing a generic application event refreshes existing caches
        env.getPropertySources().addFirst(new MapPropertySource("flag", Map.of("jasypt.encryptor.property.decrypt-embedded", "true")));
        listener.onApplicationEvent(new PayloadApplicationEvent<>(this, new ConfigurationChange()));
        assertThat(env.getProperty("config")).isEqualTo("password: secret");

        // Removing the flag source and firing a generic event refreshes caches back to raw value
        env.getPropertySources().remove("flag");
        listener.onApplicationEvent(new PayloadApplicationEvent<>(this, new ConfigurationChange()));
        assertThat(env.getProperty("config")).isEqualTo("password: ENC(enc:secret)");
    }

    static class ConfigurationChange {
    }

    /**
     * Reads the new value as soon as it hears about the change, and is among the first to hear about it: Nacos
     * updates {@code @NacosValue} fields from a listener like this one.
     */
    static class ConfigurationChangeReader implements ApplicationListener<PayloadApplicationEvent<ConfigurationChange>>, PriorityOrdered {
        private final ConfigurableEnvironment environment;
        private final List<String> seen;

        ConfigurationChangeReader(ConfigurableEnvironment environment, List<String> seen) {
            this.environment = environment;
            this.seen = seen;
        }

        @Override
        public void onApplicationEvent(PayloadApplicationEvent<ConfigurationChange> event) {
            seen.add(environment.getProperty("secret"));
        }

        @Override
        public int getOrder() {
            return Ordered.HIGHEST_PRECEDENCE + 1;
        }
    }
}
