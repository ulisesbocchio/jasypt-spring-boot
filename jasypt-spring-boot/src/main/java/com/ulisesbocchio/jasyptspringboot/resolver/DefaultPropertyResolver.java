package com.ulisesbocchio.jasyptspringboot.resolver;

import static java.util.Objects.requireNonNull;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultLazyPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.exception.DecryptionException;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;
import org.springframework.util.PlaceholderResolutionException;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * <p>DefaultPropertyResolver class.</p>
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
public class DefaultPropertyResolver implements EncryptablePropertyResolver {

    /**
     * Not a real source: Spring Boot's view over all the others, which finds every property of the environment.
     */
    private static final String CONFIGURATION_PROPERTIES_SOURCE_NAME = "configurationProperties";

    private final Environment environment;
    private final StringEncryptor encryptor;
    private final EncryptablePropertyDetector detector;
    private final Supplier<Boolean> decryptEmbedded;
    private final ThreadLocal<Boolean> isResolving = ThreadLocal.withInitial(() -> false);
    private final ThreadLocal<Boolean> decryptedInNestedCall = ThreadLocal.withInitial(() -> false);

    /**
     * <p>Constructor for DefaultPropertyResolver.</p>
     *
     * @param encryptor a {@link org.jasypt.encryption.StringEncryptor} object
     * @param environment a {@link org.springframework.core.env.Environment} object
     */
    public DefaultPropertyResolver(StringEncryptor encryptor, Environment environment) {
        this(encryptor, new DefaultPropertyDetector(), environment, () -> false);
    }

    /**
     * <p>Constructor for DefaultPropertyResolver.</p>
     *
     * @param encryptor a {@link org.jasypt.encryption.StringEncryptor} object
     * @param detector a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector} object
     * @param environment a {@link org.springframework.core.env.Environment} object
     */
    public DefaultPropertyResolver(StringEncryptor encryptor, EncryptablePropertyDetector detector, Environment environment) {
        this(encryptor, detector, environment, () -> false);
    }

    /**
     * <p>Constructor for DefaultPropertyResolver.</p>
     *
     * @param encryptor a {@link org.jasypt.encryption.StringEncryptor} object
     * @param detector a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector} object
     * @param environment a {@link org.springframework.core.env.Environment} object
     * @param decryptEmbedded whether to decrypt encrypted fragments embedded in larger property values
     */
    public DefaultPropertyResolver(StringEncryptor encryptor, EncryptablePropertyDetector detector, Environment environment, boolean decryptEmbedded) {
        this(encryptor, detector, environment, () -> decryptEmbedded);
    }

    /**
     * <p>Constructor for DefaultPropertyResolver.</p>
     *
     * @param encryptor a {@link org.jasypt.encryption.StringEncryptor} object
     * @param detector a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector} object
     * @param environment a {@link org.springframework.core.env.Environment} object
     * @param decryptEmbedded supplier indicating whether to decrypt encrypted fragments embedded in larger property values
     */
    public DefaultPropertyResolver(StringEncryptor encryptor, EncryptablePropertyDetector detector, Environment environment, Supplier<Boolean> decryptEmbedded) {
        this.encryptor = requireNonNull(encryptor, "encryptor can't be null");
        this.detector = requireNonNull(detector, "detector can't be null");
        this.environment = requireNonNull(environment, "environment can't be null");
        this.decryptEmbedded = requireNonNull(decryptEmbedded, "decryptEmbedded can't be null");
    }

    /** {@inheritDoc} */
    @Override
    public String resolvePropertyValue(String value) {
        if (value == null) {
            return null;
        }
        if (!Boolean.TRUE.equals(decryptEmbedded.get())) {
            return resolveWholeValue(value);
        }
        DefaultPropertyDetector delimiterDetector = resolveDelimiterDetector();
        String prefix = delimiterDetector.getPrefix();
        String suffix = delimiterDetector.getSuffix();
        if (prefix.isEmpty() || suffix.isEmpty()) {
            throw new IllegalStateException("Embedded encrypted fragment decryption requires non-empty prefix and suffix");
        }
        if (isSingleWholeValue(value, prefix, suffix)) {
            return decryptWholeValue(value, value, delimiterDetector, true);
        }
        if (value.contains(prefix)) {
            return resolveEmbeddedFragments(value, prefix, suffix);
        }
        if (!value.contains("${")) {
            return value;
        }
        boolean outerCall = !isResolving.get();
        if (outerCall) {
            decryptedInNestedCall.remove();
        }
        String resolvedValue;
        boolean decryptedDuringLookup;
        try {
            resolvedValue = resolvePlaceholders(value);
            decryptedDuringLookup = outerCall && Boolean.TRUE.equals(decryptedInNestedCall.get());
        } finally {
            if (outerCall) {
                decryptedInNestedCall.remove();
            }
        }
        if (decryptedDuringLookup) {
            // A referenced wrapped property was already decrypted; never re-scan its plaintext.
            return value;
        }
        if (isSingleWholeValue(resolvedValue, prefix, suffix)) {
            return decryptWholeValue(value, resolvedValue, delimiterDetector, true);
        }
        return value;
    }

    private String resolveWholeValue(String value) {
        return Optional.of(value)
                .map(this::resolvePlaceholders)
                .filter(detector::isEncrypted)
                .map(resolvedValue -> decryptWholeValue(value, resolvedValue, detector, false))
                .orElse(value);
    }

    private String decryptWholeValue(String originalValue, String resolvedValue, EncryptablePropertyDetector activeDetector, boolean redactOnError) {
        try {
            String unwrappedProperty = activeDetector.unwrapEncryptedValue(resolvedValue.trim());
            if (isResolving.get() && unwrappedProperty.contains("${")) {
                // Read again while one of its own placeholders is being resolved: leave it for the outer call.
                return originalValue;
            }
            String resolvedProperty = resolvePlaceholders(unwrappedProperty);
            String decrypted = encryptor.decrypt(resolvedProperty);
            if (isResolving.get()) {
                decryptedInNestedCall.set(true);
            }
            return decrypted;
        } catch (EncryptionOperationNotPossibleException e) {
            if (redactOnError) {
                throw new DecryptionException("Unable to decrypt property. Decryption of Properties failed, make sure encryption/decryption passwords match", e);
            }
            throw new DecryptionException("Unable to decrypt property: " + originalValue + " resolved to: " + resolvedValue + ". Decryption of Properties failed,  make sure encryption/decryption " +
                    "passwords match", e);
        }
    }

    private DefaultPropertyDetector resolveDelimiterDetector() {
        EncryptablePropertyDetector current = detector;
        while (current instanceof DefaultLazyPropertyDetector) {
            EncryptablePropertyDetector delegate = ((DefaultLazyPropertyDetector) current).getDelegate();
            if (delegate == null || delegate == current) {
                break;
            }
            current = delegate;
        }
        if (current != null && current.getClass() == DefaultPropertyDetector.class) {
            return (DefaultPropertyDetector) current;
        }
        throw new IllegalStateException("Embedded encrypted fragment decryption requires DefaultPropertyDetector, "
                + "but configured detector is " + (current == null ? "null" : current.getClass().getName())
                + ". Configure jasypt.encryptor.property.prefix/suffix or provide a custom EncryptablePropertyResolver.");
    }

    private static boolean isSingleWholeValue(String candidate, String prefix, String suffix) {
        String trimmed = candidate.trim();
        if (trimmed.length() < prefix.length() + suffix.length()
                || !trimmed.startsWith(prefix)
                || !trimmed.endsWith(suffix)) {
            return false;
        }
        int contentStart = prefix.length();
        int firstSuffix = trimmed.indexOf(suffix, contentStart);
        if (firstSuffix != trimmed.length() - suffix.length()) {
            return false;
        }
        String unwrapped = trimmed.substring(contentStart, firstSuffix);
        return !unwrapped.trim().isEmpty() && (prefix.equals(suffix) || !unwrapped.contains(prefix));
    }

    private String resolveEmbeddedFragments(String originalValue, String prefix, String suffix) {
        int firstPrefix = originalValue.indexOf(prefix);
        if (firstPrefix < 0) {
            return originalValue;
        }
        StringBuilder result = new StringBuilder(originalValue.length());
        int cursor = 0;
        int prefixIndex = firstPrefix;
        while (prefixIndex >= 0) {
            result.append(originalValue, cursor, prefixIndex);
            int contentStart = prefixIndex + prefix.length();
            int suffixIndex = originalValue.indexOf(suffix, contentStart);
            if (suffixIndex < 0) {
                throw new DecryptionException("Unable to decrypt property: unterminated encrypted fragment starting with '"
                        + prefix + "' (missing closing '" + suffix + "')");
            }
            String unwrapped = originalValue.substring(contentStart, suffixIndex);
            if (!prefix.equals(suffix) && unwrapped.contains(prefix)) {
                throw new DecryptionException("Unable to decrypt property: malformed encrypted fragment containing nested '"
                        + prefix + "' before closing '" + suffix + "'");
            }
            if (unwrapped.trim().isEmpty()) {
                throw new DecryptionException("Unable to decrypt property: empty encrypted fragment '" + prefix + suffix + "'");
            }
            if (isResolving.get() && unwrapped.contains("${")) {
                // Read again while one of its own placeholders is being resolved: leave it for the outer call.
                return originalValue;
            }
            String resolvedFragment = resolvePlaceholders(unwrapped);
            if (resolvedFragment.trim().isEmpty()) {
                throw new DecryptionException("Unable to decrypt property: empty encrypted fragment '" + prefix + suffix + "'");
            }
            try {
                result.append(encryptor.decrypt(resolvedFragment));
                if (isResolving.get()) {
                    decryptedInNestedCall.set(true);
                }
            } catch (EncryptionOperationNotPossibleException e) {
                throw new DecryptionException("Unable to decrypt embedded property fragment. Decryption of Properties failed, make sure encryption/decryption passwords match", e);
            }
            cursor = suffixIndex + suffix.length();
            prefixIndex = originalValue.indexOf(prefix, cursor);
        }
        result.append(originalValue, cursor, originalValue.length());
        return result.toString();
    }

    /** {@inheritDoc} */
    @Override
    public boolean isOverridden(PropertySource<?> source, String name) {
        return isOverridden(environment, source, name);
    }

    /**
     * Tells whether a property source that comes before {@code source} in the environment has the property.
     * The sources are asked without decrypting anything.
     *
     * @param environment the environment the source belongs to
     * @param source      the property source being read, wrapped or not
     * @param name        the name of the property
     * @return false when no earlier source has the property or when the source is not in the environment
     */
    static boolean isOverridden(Environment environment, PropertySource<?> source, String name) {
        if (!(environment instanceof ConfigurableEnvironment)) {
            return false;
        }
        PropertySource<?> target = unwrap(source);
        boolean overridden = false;
        for (PropertySource<?> candidate : ((ConfigurableEnvironment) environment).getPropertySources()) {
            PropertySource<?> original = unwrap(candidate);
            if (original == target || candidate.getName().equals(source.getName())) {
                return overridden;
            }
            if (!overridden && !CONFIGURATION_PROPERTIES_SOURCE_NAME.equals(candidate.getName())) {
                // As the environment does it: a source overrides a property when it has a value for it
                overridden = original.getProperty(name) != null;
            }
        }
        return false;
    }

    private static PropertySource<?> unwrap(PropertySource<?> source) {
        PropertySource<?> original = source;
        while (original instanceof EncryptablePropertySource) {
            PropertySource<?> delegate = ((EncryptablePropertySource<?>) original).getDelegate();
            if (delegate == null || delegate == original) {
                break;
            }
            original = delegate;
        }
        return original;
    }

    /**
     * Resolves placeholders only outside an active environment lookup.
     * <p>
     * Boot 4 may enumerate the system environment while resolving a placeholder.
     * Nested resolution would re-enter that enumeration indefinitely.
     */
    private String resolvePlaceholders(String value) {
        if (!value.contains("${") || isResolving.get()) {
            return value;
        }
        try {
            isResolving.set(true);
            return environment.resolvePlaceholders(value);
        } catch (PlaceholderResolutionException e) {
            // Not ours to report: Spring raises the same error when the property itself is read.
            return value;
        } finally {
            isResolving.remove();
        }
    }
}
