package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.annotation.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.caching.NewPropertySourcesListener;
import org.junit.jupiter.api.Test;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.PropertySource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An application that only uses {@link EncryptablePropertySource} gets encryptable properties for the annotated
 * files and nothing else. A refresh used to wrap every other property source of the environment as well.
 */
class AnnotatedPropertySourcesOnlyTest {

    @Test
    void theRestOfTheEnvironmentIsLeftAloneAlsoAfterARefresh() {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(AnnotatedConfig.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .properties("jasypt.encryptor.refreshed-event-classes=" + RefreshEvent.class.getName())
                .run()) {
            List<String> wrappedAtStartup = wrappedSources(context);

            context.publishEvent(new RefreshEvent());

            assertThat(context.getEnvironment().getProperty("annotated.key")).isEqualTo("annotated value");
            assertThat(wrappedAtStartup).hasSize(1);
            assertThat(wrappedSources(context)).isEqualTo(wrappedAtStartup);
            assertThat(context.getBeanNamesForType(NewPropertySourcesListener.class)).isEmpty();
        }
    }

    private static List<String> wrappedSources(ConfigurableApplicationContext context) {
        return context.getEnvironment().getPropertySources().stream()
                .filter(source -> source instanceof com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource)
                .map(PropertySource::getName)
                .toList();
    }

    @Configuration
    @EncryptablePropertySource("classpath:annotated-only.properties")
    static class AnnotatedConfig {
    }

    static class RefreshEvent extends ApplicationEvent {
        RefreshEvent() {
            super("test");
        }
    }
}
