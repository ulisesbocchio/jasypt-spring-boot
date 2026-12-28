package com.ulisesbocchio.jasyptmavenplugin.encrypt;

import java.util.Objects;
import java.util.Properties;
import java.util.function.UnaryOperator;

/**
 * {@link Properties} subclass that transparently decrypts property values wrapped in the configured
 * encryption prefix and suffix (default {@code ENC(...)}), without depending on {@code org.jasypt.properties.EncryptableProperties}.
 */
final class DecryptingProperties extends Properties {

    private static final long serialVersionUID = 1L;

    private final transient UnaryOperator<String> decryptor;
    private final String prefix;
    private final String suffix;

    DecryptingProperties(UnaryOperator<String> decryptor, String prefix, String suffix) {
        this.decryptor = Objects.requireNonNull(decryptor, "Decryptor cannot be null");
        this.prefix = Objects.requireNonNull(prefix, "Prefix cannot be null");
        this.suffix = Objects.requireNonNull(suffix, "Suffix cannot be null");
    }

    @Override
    public String getProperty(String key) {
        return decode(super.getProperty(key));
    }

    @Override
    public String getProperty(String key, String defaultValue) {
        String value = super.getProperty(key);
        return value == null ? decode(defaultValue) : decode(value);
    }

    @Override
    public synchronized Object get(Object key) {
        Object value = super.get(key);
        return value instanceof String text ? decode(text) : value;
    }

    private String decode(String value) {
        if (value == null || prefix.isEmpty() || suffix.isEmpty()) {
            return value;
        }
        String trimmed = value.trim();
        if (trimmed.length() >= prefix.length() + suffix.length()
                && trimmed.startsWith(prefix)
                && trimmed.endsWith(suffix)) {
            String inner = trimmed.substring(prefix.length(), trimmed.length() - suffix.length());
            return decryptor.apply(inner);
        }
        return value;
    }
}
