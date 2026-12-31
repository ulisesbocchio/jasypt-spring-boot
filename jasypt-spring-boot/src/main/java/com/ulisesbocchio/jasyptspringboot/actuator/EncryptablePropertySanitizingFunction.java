package com.ulisesbocchio.jasyptspringboot.actuator;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultLazyPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.springframework.boot.actuate.endpoint.SanitizableData;
import org.springframework.boot.actuate.endpoint.SanitizingFunction;
import org.springframework.boot.origin.OriginTrackedValue;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Spring Boot Actuator {@link SanitizingFunction} that masks any property backed by an encrypted ({@code ENC(...)})
 * value — directly, via relaxed binding (for example kebab-case to camelCase in {@code /actuator/configprops}), or
 * transitively via {@code ${...}} placeholder aliases — as well as all {@code jasypt.encryptor.*} encryption settings
 * and master secrets, preventing decrypted secrets and cryptographic configuration from leaking through
 * {@code /actuator/env} or {@code /actuator/configprops} when {@code show-values} is enabled.
 *
 * @since 7.1.0
 */
public class EncryptablePropertySanitizingFunction implements SanitizingFunction {

    private static final String CONFIGURATION_PROPERTIES_SOURCE_NAME = "configurationProperties";
    private static final int MAX_PLACEHOLDER_DEPTH = 16;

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
        Set<String> visitedKeys = new HashSet<>();
        if (key != null && !key.isEmpty()) {
            visitedKeys.add(normalizeKey(key));
        }
        PropertySource<?> source = data.getPropertySource();
        if (source != null && hasEncryptedOrAliasedRawValue(source, key, decryptEmbedded,
                Collections.newSetFromMap(new IdentityHashMap<>()), visitedKeys, 0)) {
            return data.withSanitizedValue();
        }
        if (key != null && !key.isEmpty() && keyResolvesToEncrypted(key, decryptEmbedded, visitedKeys, 0)) {
            return data.withSanitizedValue();
        }
        return data;
    }

    private boolean keyResolvesToEncrypted(String key, boolean decryptEmbedded,
                                           Set<String> visitedKeys, int depth) {
        if (key == null || key.isEmpty() || depth > MAX_PLACEHOLDER_DEPTH) {
            return false;
        }
        if (isSensitiveJasyptKey(key)) {
            return true;
        }
        Set<PropertySource<?>> visitedSources = Collections.newSetFromMap(new IdentityHashMap<>());
        for (PropertySource<?> candidate : environment.getPropertySources()) {
            if (CONFIGURATION_PROPERTIES_SOURCE_NAME.equals(candidate.getName())) {
                continue;
            }
            if (hasEncryptedOrAliasedRawValue(candidate, key, decryptEmbedded, visitedSources, visitedKeys, depth)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasEncryptedOrAliasedRawValue(PropertySource<?> source, String key, boolean decryptEmbedded,
                                                  Set<PropertySource<?>> visitedSources,
                                                  Set<String> visitedKeys, int depth) {
        if (source == null || key == null || !visitedSources.add(source)) {
            return false;
        }
        PropertySource<?> raw = unwrapToRaw(source);
        if (raw == null || raw instanceof EncryptablePropertySource) {
            return false;
        }
        if (raw instanceof CompositePropertySource composite) {
            for (PropertySource<?> child : composite.getPropertySources()) {
                if (hasEncryptedOrAliasedRawValue(child, key, decryptEmbedded, visitedSources, visitedKeys, depth)) {
                    return true;
                }
            }
            return false;
        }
        for (String str : readRawStringValues(raw, key)) {
            if (rawStringIsEncryptedOrAliasesSecret(str, decryptEmbedded, visitedKeys, depth)) {
                return true;
            }
        }
        return false;
    }

    private boolean rawStringIsEncryptedOrAliasesSecret(String str, boolean decryptEmbedded,
                                                        Set<String> visitedKeys, int depth) {
        if (isEncryptedOrEmbedded(str, decryptEmbedded)) {
            return true;
        }
        if (depth >= MAX_PLACEHOLDER_DEPTH) {
            return str.contains("${");
        }
        if (!str.contains("${")) {
            return false;
        }
        String resolvedWhole = resolveRawPlaceholders(str);
        if (resolvedWhole != null && isEncryptedOrEmbedded(resolvedWhole, decryptEmbedded)) {
            return true;
        }
        for (String placeholderBody : extractPlaceholderBodies(str)) {
            int colonIdx = findTopLevelColon(placeholderBody);
            String referencedKey = (colonIdx >= 0 ? placeholderBody.substring(0, colonIdx) : placeholderBody).trim();
            if (!referencedKey.isEmpty()) {
                if (referencedKey.contains("${")) {
                    if (rawStringIsEncryptedOrAliasesSecret(referencedKey, decryptEmbedded, visitedKeys, depth + 1)) {
                        return true;
                    }
                    String resolvedKey = resolveRawPlaceholders(referencedKey);
                    if (resolvedKey == null || resolvedKey.contains("${")) {
                        return true;
                    }
                    referencedKey = resolvedKey.trim();
                }
                if (!referencedKey.isEmpty()) {
                    if (isSensitiveJasyptKey(referencedKey)) {
                        return true;
                    }
                    String normalizedRef = normalizeKey(referencedKey);
                    if (visitedKeys.add(normalizedRef)) {
                        try {
                            if (keyResolvesToEncrypted(referencedKey, decryptEmbedded, visitedKeys, depth + 1)) {
                                return true;
                            }
                        } finally {
                            visitedKeys.remove(normalizedRef);
                        }
                    }
                }
            }
            if (colonIdx >= 0) {
                String defaultPart = placeholderBody.substring(colonIdx + 1);
                if (rawStringIsEncryptedOrAliasesSecret(defaultPart, decryptEmbedded, visitedKeys, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private String resolveRawPlaceholders(String expr) {
        try {
            return new EnvCopy(environment).get().resolvePlaceholders(expr);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static List<String> readRawStringValues(PropertySource<?> raw, String key) {
        List<String> values = new ArrayList<>(2);
        Object exact = unwrapOriginTracked(raw.getProperty(key));
        if (exact instanceof String str) {
            values.add(str);
        }
        if (raw instanceof EnumerablePropertySource<?> enumerable) {
            String normalizedTarget = normalizeKey(key);
            if (!normalizedTarget.isEmpty()) {
                for (String candidateName : enumerable.getPropertyNames()) {
                    if (candidateName == null || candidateName.equals(key)) {
                        continue;
                    }
                    if (normalizeKey(candidateName).equals(normalizedTarget)) {
                        Object val = unwrapOriginTracked(raw.getProperty(candidateName));
                        if (val instanceof String str) {
                            values.add(str);
                        }
                    }
                }
            }
        }
        return values;
    }

    private static Object unwrapOriginTracked(Object value) {
        return value instanceof OriginTrackedValue tracked ? tracked.getValue() : value;
    }

    private static List<String> extractPlaceholderBodies(String text) {
        List<String> bodies = new ArrayList<>();
        int idx = 0;
        int len = text.length();
        while (idx < len - 1) {
            int start = text.indexOf("${", idx);
            if (start < 0) {
                break;
            }
            int depth = 1;
            int cursor = start + 2;
            while (cursor < len && depth > 0) {
                if (text.charAt(cursor) == '$' && cursor + 1 < len && text.charAt(cursor + 1) == '{') {
                    depth++;
                    cursor += 2;
                } else if (text.charAt(cursor) == '}') {
                    depth--;
                    if (depth == 0) {
                        bodies.add(text.substring(start + 2, cursor));
                    }
                    cursor++;
                } else {
                    cursor++;
                }
            }
            idx = cursor;
        }
        return bodies;
    }

    private static int findTopLevelColon(String expr) {
        int depth = 0;
        for (int i = 0; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (c == '$' && i + 1 < expr.length() && expr.charAt(i + 1) == '{') {
                depth++;
                i++;
            } else if (c == '}' && depth > 0) {
                depth--;
            } else if (c == ':' && depth == 0) {
                return i;
            }
        }
        return -1;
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
        if (prefix == null || prefix.isEmpty()) {
            return false;
        }
        int start = value.indexOf(prefix);
        if (start < 0) {
            return false;
        }
        if (suffix == null || suffix.isEmpty()) {
            return start + prefix.length() < value.length();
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
        String lower = key.toLowerCase(Locale.ROOT);
        int len = lower.length();
        int idx = 0;
        while (idx < len && isSeparator(lower.charAt(idx))) {
            idx++;
        }
        int firstStart = idx;
        while (idx < len && !isSeparator(lower.charAt(idx))) {
            idx++;
        }
        if (!"jasypt".equals(lower.substring(firstStart, idx))) {
            return false;
        }
        while (idx < len && isSeparator(lower.charAt(idx))) {
            idx++;
        }
        int secondStart = idx;
        while (idx < len && !isSeparator(lower.charAt(idx))) {
            idx++;
        }
        return "encryptor".equals(lower.substring(secondStart, idx));
    }

    private static boolean isSeparator(char c) {
        return c == '.' || c == '-' || c == '_';
    }

    private static String normalizeKey(String key) {
        if (key == null || key.isEmpty()) {
            return "";
        }
        StringBuilder normalized = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c != '.' && c != '-' && c != '_' && c != '[' && c != ']') {
                normalized.append(Character.toLowerCase(c));
            }
        }
        return normalized.toString();
    }
}
