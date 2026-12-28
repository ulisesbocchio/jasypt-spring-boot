package com.ulisesbocchio.jasyptcli;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public final class CliPasswordEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    static final String PASSWORD_PROPERTY = "jasypt.cli.password";
    static final String LITERAL_PROPERTY = "jasypt.cli.password-literal";
    static final String GCM_PASSWORD_PROPERTY = "jasypt.cli.gcm-password";
    static final String GCM_LITERAL_PROPERTY = "jasypt.cli.gcm-password-literal";
    static final String ALGORITHM_PROPERTY = "jasypt.cli.algorithm";
    static final String OVERRIDE_PREFIX = "jasypt.cli.override.";

    private static final Set<String> LITERAL_OVERRIDE_KEYS = Set.of(
            "gcm-secret-key-string",
            "gcm-secret-key-salt",
            "private-key-string",
            "public-key-string"
    );

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        PropertySource<?> defaults = environment.getPropertySources().get("defaultProperties");
        if (defaults == null) {
            return;
        }

        Object selectedPassword = defaults.getProperty(PASSWORD_PROPERTY);
        Object selectedLiteral = defaults.getProperty(LITERAL_PROPERTY);
        Object selectedGcmPassword = defaults.getProperty(GCM_PASSWORD_PROPERTY);
        Object selectedGcmLiteral = defaults.getProperty(GCM_LITERAL_PROPERTY);
        Object selectedAlgorithm = defaults.getProperty(ALGORITHM_PROPERTY);
        Map<String, String> directOverrides = collectDirectOverrides(defaults);

        if (selectedPassword == null && selectedGcmPassword == null
                && selectedAlgorithm == null && directOverrides.isEmpty()) {
            return;
        }

        stripCliTransportProperties(environment, defaults);

        Map<String, Object> overrides = new HashMap<>();
        if (selectedPassword != null) {
            String password = resolvePassword(environment, selectedPassword.toString(),
                    Boolean.TRUE.equals(selectedLiteral), "--password");
            overrides.put("jasypt.encryptor.password", new StringBuilder(password));
        }
        if (selectedGcmPassword != null) {
            String gcmPassword = resolvePassword(environment, selectedGcmPassword.toString(),
                    Boolean.TRUE.equals(selectedGcmLiteral), "--gcm-secret-key-password");
            overrides.put("jasypt.encryptor.gcm-secret-key-password", new StringBuilder(gcmPassword));
        }
        if (selectedAlgorithm != null) {
            overrides.put("jasypt.encryptor.algorithm", selectedAlgorithm.toString());
        }
        for (Map.Entry<String, String> entry : directOverrides.entrySet()) {
            String suffix = entry.getKey();
            String value = entry.getValue();
            overrides.put("jasypt.encryptor." + suffix,
                    LITERAL_OVERRIDE_KEYS.contains(suffix) ? new StringBuilder(value) : value);
        }

        environment.getPropertySources().addFirst(new MapPropertySource("jasyptCliPassword", overrides));
    }

    private static String resolvePassword(ConfigurableEnvironment environment, String password,
                                          boolean literal, String optionName) {
        if (literal) {
            return password;
        }
        try {
            return environment.resolveRequiredPlaceholders(password);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Unable to resolve " + optionName + " placeholder");
        }
    }

    private static Map<String, String> collectDirectOverrides(PropertySource<?> defaults) {
        if (!(defaults instanceof MapPropertySource mapSource)) {
            return Map.of();
        }
        Map<String, String> result = new HashMap<>();
        for (Map.Entry<String, Object> entry : mapSource.getSource().entrySet()) {
            if (entry.getKey().startsWith(OVERRIDE_PREFIX) && entry.getValue() != null) {
                result.put(entry.getKey().substring(OVERRIDE_PREFIX.length()), entry.getValue().toString());
            }
        }
        return result;
    }

    private static void stripCliTransportProperties(ConfigurableEnvironment environment, PropertySource<?> defaults) {
        if (!(defaults instanceof MapPropertySource mapSource)) {
            return;
        }
        Map<String, Object> sourceMap = mapSource.getSource();
        boolean hasTransport = false;
        for (String key : sourceMap.keySet()) {
            if (isTransportProperty(key)) {
                hasTransport = true;
                break;
            }
        }
        if (!hasTransport) {
            return;
        }
        Map<String, Object> sanitized = new HashMap<>(sourceMap);
        sanitized.keySet().removeIf(CliPasswordEnvironmentPostProcessor::isTransportProperty);
        environment.getPropertySources().replace("defaultProperties", new MapPropertySource("defaultProperties", sanitized));
    }

    private static boolean isTransportProperty(String key) {
        return PASSWORD_PROPERTY.equals(key)
                || LITERAL_PROPERTY.equals(key)
                || GCM_PASSWORD_PROPERTY.equals(key)
                || GCM_LITERAL_PROPERTY.equals(key)
                || ALGORITHM_PROPERTY.equals(key)
                || key.startsWith(OVERRIDE_PREFIX);
    }

    @Override
    public int getOrder() {
        // Run after config data is loaded but before Jasypt's early source wrapping.
        return Ordered.HIGHEST_PRECEDENCE + 90;
    }
}
