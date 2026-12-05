package com.ulisesbocchio.jasyptspringbootstarter;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter;
import com.ulisesbocchio.jasyptspringboot.InterceptionMode;
import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import com.ulisesbocchio.jasyptspringboot.exception.DecryptionException;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.cloud.bootstrap.config.BootstrapPropertySource;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.cloud.context.refresh.ContextRefresher;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.PriorityOrdered;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What a refresh of the application does to encryptable property sources: Spring Cloud's own refresh (issue #397),
 * libraries that look for their property sources in the environment before they reload (issue #293), and
 * property sources that are added or replaced after startup (issue #402).
 */
class PropertySourceRefreshTest {

    // "mypassword", encrypted with the password of the test application
    private static final String MY_SECRET = "ENC(Z6c9SmlxJ9ShZYSC657hGl1750La6/l+WHS0FTwVE/V2K5iVIzCYVesKXaEuIYoV)";

    private ConfigurableApplicationContext context;

    @AfterEach
    void closeContext() {
        if (context != null) {
            context.close();
        }
    }

    // #397: a profile with its own encryptor password overrides an encrypted property of the base configuration.
    // Spring Cloud reads every property of every source to find out what a refresh changed.

    @Test
    void refreshWorksWhileAnOverriddenValueCannotBeDecrypted() {
        ConfigurableEnvironment environment = start(WebApplicationType.NONE,
                new MapPropertySource("profile", Map.of("shared-secret", MY_SECRET)),
                new MapPropertySource("base", Map.of("shared-secret", encryptedWithAnotherPassword())));
        assertThat(environment.getProperty("shared-secret")).isEqualTo("mypassword");

        context.getBean(ContextRefresher.class).refresh();

        assertThat(environment.getProperty("shared-secret")).isEqualTo("mypassword");
    }

    @Test
    void refreshStillFailsOnAValueThatIsInUseAndCannotBeDecrypted() {
        start(WebApplicationType.NONE,
                new MapPropertySource("base", Map.of("broken-secret", encryptedWithAnotherPassword())));

        assertThatThrownBy(() -> context.getBean(ContextRefresher.class).refresh()).isInstanceOf(DecryptionException.class);
    }

    // #402: a refresh replaces the configuration files with freshly loaded, unwrapped ones

    @Test
    void sourcesReplacedByARefreshAreWrappedBeforeAnyListenerReadsThem() {
        ConfigurableEnvironment environment = start(WebApplicationType.NONE);
        PropertySource<?> before = applicationProperties(environment);

        context.getBean(ContextRefresher.class).refresh();

        assertThat(applicationProperties(environment)).as("the refresh replaced the property source")
                .isNotSameAs(before).isInstanceOf(EncryptablePropertySource.class);
        assertThat(context.getBean(FirstToHearAboutChanges.class).seen).containsExactly("mypassword");
        assertThat(environment.getProperty("my-secret")).isEqualTo("mypassword");
    }

    @Test
    void sourcesAddedWhileTheWebServerStartsAreWrapped() {
        ConfigurableEnvironment environment = start(WebApplicationType.SERVLET);

        assertThat(environment.getProperty("local.server.port")).isNotNull();
        assertThat(environment.getPropertySources().get("server.ports")).isInstanceOf(EncryptablePropertySource.class);
    }

    // #293: Spring Cloud Kubernetes reaches the config map it watches through BootstrapPropertySource.getDelegate()

    @ParameterizedTest
    @EnumSource(InterceptionMode.class)
    void bootstrapPropertySourceStaysReachable(InterceptionMode mode) {
        MapPropertySource configMap = new MapPropertySource("configmap.demo", Map.of("secret", "ENC(value)"));
        BootstrapPropertySource<Map<String, Object>> bootstrap = new BootstrapPropertySource<>(configMap);
        EncryptablePropertySourceConverter converter = new EncryptablePropertySourceConverter(mode, Collections.emptyList(),
                value -> "ENC(value)".equals(value) ? "decrypted" : value, (source, name) -> true);

        PropertySource<?> converted = converter.makeEncryptable(bootstrap);

        assertThat(converted).isInstanceOf(EncryptablePropertySource.class).isInstanceOf(CompositePropertySource.class);
        assertThat(converted.getName()).isEqualTo(bootstrap.getName());
        assertThat(converted.getProperty("secret")).isEqualTo("decrypted");
        assertThat(((CompositePropertySource) converted).getPropertySources()).containsExactly(bootstrap);
        assertThat(bootstrap.getDelegate()).isSameAs(configMap);
    }

    private ConfigurableEnvironment start(WebApplicationType webApplicationType, PropertySource<?>... sources) {
        context = new SpringApplicationBuilder(Config.class)
                .web(webApplicationType)
                .bannerMode(Banner.Mode.OFF)
                .properties("server.port=0")
                .initializers(applicationContext -> {
                    for (PropertySource<?> source : sources) {
                        applicationContext.getEnvironment().getPropertySources().addLast(source);
                    }
                })
                .run();
        return context.getEnvironment();
    }

    private static PropertySource<?> applicationProperties(ConfigurableEnvironment environment) {
        return environment.getPropertySources().stream()
                .filter(source -> source.getName().contains("application.properties"))
                .findFirst().orElseThrow();
    }

    private static String encryptedWithAnotherPassword() {
        MockEnvironment settings = new MockEnvironment().withProperty("jasypt.encryptor.password", "another password");
        StringEncryptor writer = new DefaultLazyEncryptor(settings);
        MockEnvironment applicationSettings = new MockEnvironment();
        try {
            applicationSettings.getPropertySources().addFirst(new PropertiesPropertySource("test-application",
                    PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        StringEncryptor reader = new DefaultLazyEncryptor(applicationSettings);
        // AES-CBC can accept a wrong key when random bytes happen to form valid padding. Select a ciphertext
        // that this application's actual settings reject, as the plugin's TestEncryptors.rejectedBy does.
        for (int attempt = 0; attempt < 100; attempt++) {
            String encrypted = writer.encrypt("for another password");
            try {
                reader.decrypt(encrypted);
            } catch (EncryptionOperationNotPossibleException rejected) {
                return "ENC(" + encrypted + ")";
            }
        }
        throw new IllegalStateException("The application's encryptor did not reject the wrong-password fixture");
    }

    @Configuration
    @EnableAutoConfiguration
    static class Config {
        @Bean
        FirstToHearAboutChanges firstToHearAboutChanges(Environment environment) {
            return new FirstToHearAboutChanges(environment);
        }
    }

    /**
     * Reads a property as soon as it hears about a change, ahead of the listeners that have no priority.
     */
    static class FirstToHearAboutChanges implements ApplicationListener<EnvironmentChangeEvent>, PriorityOrdered {
        private final Environment environment;
        private final List<String> seen = new ArrayList<>();

        FirstToHearAboutChanges(Environment environment) {
            this.environment = environment;
        }

        @Override
        public void onApplicationEvent(EnvironmentChangeEvent event) {
            seen.add(environment.getProperty("my-secret"));
        }

        @Override
        public int getOrder() {
            return Ordered.LOWEST_PRECEDENCE;
        }
    }
}
