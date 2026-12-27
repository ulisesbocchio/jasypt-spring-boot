package com.ulisesbocchio.jasyptcli;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;

import java.util.Map;

public final class CliPasswordEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    static final String PASSWORD_PROPERTY = "jasypt.cli.password";
    static final String LITERAL_PROPERTY = "jasypt.cli.password-literal";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        PropertySource<?> defaults = environment.getPropertySources().get("defaultProperties");
        if (defaults == null) {
            return;
        }

        Object selectedPassword = defaults.getProperty(PASSWORD_PROPERTY);
        if (selectedPassword == null) {
            return;
        }
        String password = selectedPassword.toString();
        if (!Boolean.TRUE.equals(defaults.getProperty(LITERAL_PROPERTY))) {
            try {
                password = environment.resolveRequiredPlaceholders(password);
            } catch (IllegalArgumentException exception) {
                throw new IllegalStateException("Unable to resolve --password placeholder");
            }
        }

        environment.getPropertySources().addFirst(new MapPropertySource("jasyptCliPassword",
                Map.of("jasypt.encryptor.password", new StringBuilder(password))));
    }

    @Override
    public int getOrder() {
        // Run after config data is loaded but before Jasypt's early source wrapping.
        return Ordered.HIGHEST_PRECEDENCE + 90;
    }
}
