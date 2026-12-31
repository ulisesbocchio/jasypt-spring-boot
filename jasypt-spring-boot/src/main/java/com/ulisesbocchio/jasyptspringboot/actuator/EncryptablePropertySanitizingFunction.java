package com.ulisesbocchio.jasyptspringboot.actuator;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultLazyPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.springframework.boot.actuate.endpoint.SanitizableData;
import org.springframework.boot.actuate.endpoint.SanitizingFunction;
import org.springframework.boot.origin.OriginTrackedValue;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Spring Boot Actuator {@link SanitizingFunction} that masks any property backed by an encrypted ({@code ENC(...)})
 * value — regardless of property name — as well as {@code jasypt.encryptor.*} master secret properties, preventing
 * decrypted secrets from leaking through {@code /actuator/env} or {@code /actuator/configprops} when
 * {@code show-values} is enabled.
 *
 * @since 7.1.0
 */
public class EncryptablePropertySanitizingFunction implements SanitizingFunction {

    private static final String CONFIGURATION_PROPERTIES_SOURCE_NAME = "configurationProperties";

    private static final Set<String> SENSITIVE_JASYPT_KEYS = Set.of(
            "jasyptencryptorpassword",
            "jasyptencryptorprivatekeystring",
            "jasyptencryptorgcmsecretkeystring",
            "jasyptencryptorgcmsecretkeypassword"
    );

    private final ConfigurableEnvironment environment;
    private final EncryptablePropertyDetector detector;

    /**
     * Creates an {@link EncryptablePropertySanitizingFunction}.
     *
     * @param environment active Spring {@link ConfigurableEnvironment}
     * @param detector    active {@link EncryptablePropertyDetector}
     */
    public EncryptablePropertySanitizingFunction(ConfigurableEnvironment environment,
                                                 EncryptablePropertyDetector detector) {
        this.environment = environment;
        this.detector = detector;
    }

    @Override
    public SanitizableData apply(SanitizableData data) {
        if (data == null || data.getValue() == null) {
            return data;
        }
        String key = data.getKey();
        if (isSensitiveJasyptKey(key)) {
            return data.withSanitizedValue();
        }
        boolean decryptEmbedded = isDecryptEmbeddedEnabled();
        if (data.getValue() instanceof String currentString && isEncryptedOrEmbedded(currentString, decryptEmbedded)) {
            return data.withSanitizedValue();
        }
        PropertySource<?> source = data.getPropertySource();
        if (source != null && hasEncryptedRawValue(source, key, decryptEmbedded, Collections.newSetFromMap(new IdentityHashMap<>()))) {
            return data.withSanitizedValue();
        }
        if (key != null && !key.isEmpty()) {
            Set<PropertySource<?>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            for (PropertySource<?> candidate : environment.getPropertySources()) {
                if (CONFIGURATION_PROPERTIES_SOURCE_NAME.equals(candidate.getName())) {
                    continue;
                }
                if (hasEncryptedRawValue(candidate, key, decryptEmbedded, visited)) {
                    return data.withSanitizedValue();
                }
            }
        }
        return data;
    }

    private boolean hasEncryptedRawValue(PropertySource<?> source, String key, boolean decryptEmbedded,
                                         Set<PropertySource<?>> visited) {
        if (source == null || key == null || !visited.add(source)) {
            return false;
        }
        PropertySource<?> raw = unwrapToRaw(source);
        if (raw == null || raw instanceof EncryptablePropertySource) {
            return false;
        }
        if (raw instanceof CompositePropertySource composite) {
            for (PropertySource<?> child : composite.getPropertySources()) {
                if (hasEncryptedRawValue(child, key, decryptEmbedded, visited)) {
                    return true;
                }
            }
            return false;
        }
        Object rawValue = readRawProperty(raw, key);
        if (rawValue instanceof OriginTrackedValue tracked) {
            rawValue = tracked.getValue();
        }
        if (rawValue instanceof String str) {
            return isEncryptedOrEmbedded(str, decryptEmbedded);
        }
        return false;
    }

    private static Object readRawProperty(PropertySource<?> raw, String key) {
        return raw.getProperty(key);
    }

    private static PropertySource<?> unwrapToRaw(PropertySource<?> source) {
        PropertySource<?> current = source;
        Set<PropertySource<?>> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        while (current instanceof EncryptablePropertySource<?> encryptable && seen.add(current)) {
            current = encryptable.getDelegate();
        }
        return current;
    }

    private boolean isEncryptedOrEmbedded(String value, boolean decryptEmbedded) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        if (detector.isEncrypted(value)) {
            return true;
        }
        if (!decryptEmbedded) {
            return false;
        }
        DefaultPropertyDetector delimiterDetector = resolveDelimiterDetector();
        if (delimiterDetector == null) {
            return false;
        }
        String prefix = delimiterDetector.getPrefix();
        String suffix = delimiterDetector.getSuffix();
        if (prefix == null || suffix == null || prefix.isEmpty() || suffix.isEmpty()) {
            return false;
        }
        int start = value.indexOf(prefix);
        if (start < 0) {
            return false;
        }
        int end = value.indexOf(suffix, start + prefix.length());
        return end > start + prefix.length();
    }

    private DefaultPropertyDetector resolveDelimiterDetector() {
        EncryptablePropertyDetector current = detector;
        while (current instanceof DefaultLazyPropertyDetector lazy) {
            EncryptablePropertyDetector delegate = lazy.getDelegate();
            if (delegate == null || delegate == current) {
                break;
            }
            current = delegate;
        }
        return current instanceof DefaultPropertyDetector delimiter ? delimiter : null;
    }

    private boolean isDecryptEmbeddedEnabled() {
        try {
            return JasyptEncryptorConfigurationProperties.bindConfigProps(environment)
                    .getProperty()
                    .isDecryptEmbedded();
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isSensitiveJasyptKey(String key) {
        if (key == null || key.isEmpty()) {
            return false;
        }
        StringBuilder normalized = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c != '.' && c != '-' && c != '_') {
                normalized.append(Character.toLowerCase(c));
            }
        }
        return SENSITIVE_JASYPT_KEYS.contains(normalized.toString());
    }
}
