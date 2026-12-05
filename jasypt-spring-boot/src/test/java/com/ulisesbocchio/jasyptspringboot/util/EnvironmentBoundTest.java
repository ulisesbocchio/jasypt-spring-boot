package com.ulisesbocchio.jasyptspringboot.util;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class EnvironmentBoundTest {

    private final ConfigurableEnvironment environment = new StandardEnvironment();
    private final MutablePropertySources sources = environment.getPropertySources();
    private final AtomicInteger bindings = new AtomicInteger();
    private final EnvironmentBound<String> bound = new EnvironmentBound<>(environment, env -> {
        bindings.incrementAndGet();
        return env.getProperty("environment-bound.value", "default");
    });

    @Test
    void bindsOnFirstUseAndKeepsTheValueWhileThePropertySourcesStayTheSame() {
        assertThat(bindings.get()).isZero();

        assertThat(bound.get()).isEqualTo("default");
        assertThat(bound.get()).isEqualTo("default");
        assertThat(bound.get()).isEqualTo("default");

        assertThat(bindings.get()).isEqualTo(1);
    }

    @Test
    void bindsAgainWhenAPropertySourceIsAdded() {
        assertThat(bound.get()).isEqualTo("default");

        sources.addLast(new MapPropertySource("late", Map.of("environment-bound.value", "late")));

        assertThat(bound.get()).isEqualTo("late");
        assertThat(bound.get()).isEqualTo("late");
        assertThat(bindings.get()).isEqualTo(2);
    }

    @Test
    void bindsAgainWhenAPropertySourceIsReplaced() {
        sources.addLast(new MapPropertySource("config", Map.of("environment-bound.value", "first")));
        assertThat(bound.get()).isEqualTo("first");

        sources.replace("config", new MapPropertySource("config", Map.of("environment-bound.value", "second")));

        assertThat(bound.get()).isEqualTo("second");
        assertThat(bindings.get()).isEqualTo(2);
    }

    @Test
    void bindsAgainWhenAPropertySourceIsRemoved() {
        sources.addLast(new MapPropertySource("config", Map.of("environment-bound.value", "configured")));
        assertThat(bound.get()).isEqualTo("configured");

        sources.remove("config");

        assertThat(bound.get()).isEqualTo("default");
        assertThat(bindings.get()).isEqualTo(2);
    }

    @Test
    void bindsAgainWhenPropertySourcesChangeOrder() {
        sources.addLast(new MapPropertySource("first", Map.of("environment-bound.value", "first")));
        sources.addLast(new MapPropertySource("second", Map.of("environment-bound.value", "second")));
        assertThat(bound.get()).isEqualTo("first");

        sources.addFirst(sources.remove("second"));

        assertThat(bound.get()).isEqualTo("second");
        assertThat(bindings.get()).isEqualTo(2);
    }

    @Test
    void bindsAgainWhenAPropertySourceWasAddedWhileBinding() {
        EnvironmentBound<String> addsWhileBinding = new EnvironmentBound<>(environment, env -> {
            String value = env.getProperty("environment-bound.value", "default");
            if (bindings.incrementAndGet() == 1) {
                sources.addLast(new MapPropertySource("late", Map.of("environment-bound.value", "late")));
            }
            return value;
        });

        assertThat(addsWhileBinding.get()).isEqualTo("default");
        assertThat(addsWhileBinding.get()).isEqualTo("late");
        assertThat(bindings.get()).isEqualTo(2);
    }
}
