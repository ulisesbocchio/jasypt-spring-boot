package com.ulisesbocchio.jasyptcli;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;

import java.util.HashMap;
import java.util.Map;

public final class CliPasswordEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    static final String PASSWORD_PROPERTY = "jasypt.cli.password";
    static final String LITERAL_PROPERTY = "jasypt.cli.password-literal";
    static final String ALGORITHM_PROPERTY = "jasypt.cli.algorithm";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        PropertySource<?> defaults = environment.getPropertySources().get("defaultProperties");
        if (defaults == null) {
            return;
        }

        Object selectedPassword = defaults.getProperty(PASSWORD_PROPERTY);
        Object selectedLiteral = defaults.getProperty(LITERAL_PROPERTY);
        Object selectedAlgorithm = defaults.getProperty(ALGORITHM_PROPERTY);
        if (selectedPassword == null && selectedAlgorithm == null) {
            return;
        }

        stripCliTransportProperties(environment, defaults);

        Map<String, Object> overrides = new HashMap<>();
        if (selectedPassword != null) {
            String password = selectedPassword.toString();
            if (!Boolean.TRUE.equals(selectedLiteral)) {
                try {
                    password = environment.resolveRequiredPlaceholders(password);
                } catch (IllegalArgumentException exception) {
                    throw new IllegalStateException("Unable to resolve --password placeholder");
                }
            }
            overrides.put("jasypt.encryptor.password", new StringBuilder(password));
        }
        if (selectedAlgorithm != null) {
            overrides.put("jasypt.encryptor.algorithm", selectedAlgorithm.toString());
        }

        environment.getPropertySources().addFirst(new MapPropertySource("jasyptCliPassword", overrides));
    }

    private static void stripCliTransportProperties(ConfigurableEnvironment environment, PropertySource<?> defaults) {
        if (!(defaults instanceof MapPropertySource)) {
            return;
        }
        Map<String, Object> sourceMap = ((MapPropertySource) defaults).getSource();
        if (!sourceMap.containsKey(PASSWORD_PROPERTY)
                && !sourceMap.containsKey(LITERAL_PROPERTY)
                && !sourceMap.containsKey(ALGORITHM_PROPERTY)) {
            return;
        }
        Map<String, Object> sanitized = new HashMap<>(sourceMap);
        sanitized.remove(PASSWORD_PROPERTY);
        sanitized.remove(LITERAL_PROPERTY);
        sanitized.remove(ALGORITHM_PROPERTY);
        environment.getPropertySources().replace("defaultProperties", new MapPropertySource("defaultProperties", sanitized));
    }

    @Override
    public int getOrder() {
        // Run after config data is loaded but before Jasypt's early source wrapping.
        return Ordered.HIGHEST_PRECEDENCE + 90;
    }
}
