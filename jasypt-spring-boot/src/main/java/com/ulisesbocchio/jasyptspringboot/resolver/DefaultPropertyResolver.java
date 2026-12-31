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
import org.springframework.core.env.AbstractPropertyResolver;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;
import org.springframework.util.PlaceholderResolutionException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    private static final int MAX_PLACEHOLDER_NESTING_DEPTH = 32;
    private static final ThreadLocal<Integer> PLACEHOLDER_TRACKING_DEPTH = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> NESTED_DECRYPTION_OBSERVED = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> NESTED_EXCLUSION_OBSERVED = new ThreadLocal<>();

    private final Environment environment;
    private final StringEncryptor encryptor;
    private final EncryptablePropertyDetector detector;
    private final Supplier<Boolean> decryptEmbedded;
    private final ThreadLocal<Boolean> isResolving = new ThreadLocal<>();
    private final ThreadLocal<Deque<String>> trailingEscapeTokens = new ThreadLocal<>();

    /**
     * Records that a wrapped property lookup on the current thread returned already-decrypted plaintext
     * (whether freshly decrypted or served from {@link com.ulisesbocchio.jasyptspringboot.caching.CachingResolver}),
     * so an enclosing embedded-mode placeholder lookup will not re-scan that plaintext for encrypted fragments.
     */
    public static void markNestedDecryption() {
        Integer depth = PLACEHOLDER_TRACKING_DEPTH.get();
        if (depth != null && depth > 0) {
            NESTED_DECRYPTION_OBSERVED.set(Boolean.TRUE);
        }
    }

    /**
     * Records that a wrapped property lookup on the current thread was excluded by
     * {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter}, so an enclosing embedded-mode
     * placeholder lookup will not decrypt the excluded property's literal value.
     */
    public static void markNestedExcluded() {
        Integer depth = PLACEHOLDER_TRACKING_DEPTH.get();
        if (depth != null && depth > 0) {
            NESTED_EXCLUSION_OBSERVED.set(Boolean.TRUE);
        }
    }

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
        Character escape = AbstractPropertyResolver.getDefaultEscapeCharacter();
        if (isSingleWholeValue(value, prefix, suffix, escape)) {
            return decryptWholeValue(value, value, delimiterDetector, true);
        }
        if (value.contains(prefix)) {
            return resolveEmbeddedFragments(value, delimiterDetector, prefix, suffix, escape, 0);
        }
        if (!value.contains("${") || computePlaceholderEnds(value, escape).isEmpty()) {
            return value;
        }
        PlaceholderResolution resolution = resolvePlaceholderTrackingDecryption(value, escape);
        if (resolution.decryptedDuringLookup || resolution.excludedDuringLookup) {
            // A referenced wrapped property was already decrypted or explicitly excluded by filter;
            // never re-scan its plaintext or decrypt an excluded property.
            return value;
        }
        if (isSingleWholeValue(resolution.value, prefix, suffix, escape)) {
            return decryptWholeValue(value, resolution.value, delimiterDetector, true);
        }
        String trimmedResolved = resolution.value.trim();
        if (trimmedResolved.startsWith(prefix) && trimmedResolved.endsWith(suffix)) {
            return resolveEmbeddedFragments(trimmedResolved, delimiterDetector, prefix, suffix, escape, 0);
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

    private String decryptWholeValue(String originalValue, String resolvedValue, EncryptablePropertyDetector activeDetector, boolean embeddedMode) {
        String unwrappedProperty = activeDetector.unwrapEncryptedValue(resolvedValue.trim());
        if (unwrappedProperty.contains("${") && Boolean.TRUE.equals(isResolving.get())) {
            // Read again while one of its own placeholders is being resolved: leave it for the outer call.
            return originalValue;
        }
        String failureMessage = embeddedMode
                ? "Unable to decrypt property. Decryption of Properties failed, make sure encryption/decryption passwords match"
                : "Unable to decrypt property: " + originalValue + " resolved to: " + resolvedValue + ". Decryption of Properties failed,  make sure encryption/decryption " +
                "passwords match";
        String decrypted = decryptUnwrappedValue(unwrappedProperty, failureMessage, true);
        return embeddedMode ? escapeDecryptedPlaceholders(decrypted) : decrypted;
    }

    private String decryptUnwrappedValue(String unwrappedProperty, String failureMessage, boolean markDecryption) {
        try {
            String resolvedProperty = resolvePlaceholders(unwrappedProperty);
            String decrypted = encryptor.decrypt(resolvedProperty);
            if (markDecryption) {
                markNestedDecryption();
            }
            return decrypted;
        } catch (EncryptionOperationNotPossibleException e) {
            throw new DecryptionException(failureMessage, e);
        }
    }

    private DefaultPropertyDetector resolveDelimiterDetector() {
        EncryptablePropertyDetector current = detector;
        while (current != null && current.getClass() == DefaultLazyPropertyDetector.class) {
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

    private static boolean isSingleWholeValue(String candidate, String prefix, String suffix, Character escape) {
        String trimmed = candidate.trim();
        if (trimmed.length() < prefix.length() + suffix.length()
                || !trimmed.startsWith(prefix)
                || !trimmed.endsWith(suffix)) {
            return false;
        }
        int contentStart = prefix.length();
        int firstSuffix = findClosingSuffix(trimmed, contentStart, suffix, escape);
        if (firstSuffix != trimmed.length() - suffix.length()) {
            return false;
        }
        String unwrapped = trimmed.substring(contentStart, firstSuffix);
        return !unwrapped.trim().isEmpty() && (prefix.equals(suffix) || !unwrapped.contains(prefix));
    }

    private String resolveEmbeddedFragments(String originalValue, DefaultPropertyDetector delimiterDetector,
                                            String prefix, String suffix, Character escape, int depth) {
        Boolean previousObserved = NESTED_DECRYPTION_OBSERVED.get();
        List<Segment> segments = new ArrayList<>();
        if (!collectEmbeddedFragments(originalValue, delimiterDetector, prefix, suffix, escape, depth, segments)) {
            if (previousObserved == null) {
                NESTED_DECRYPTION_OBSERVED.remove();
            } else {
                NESTED_DECRYPTION_OBSERVED.set(previousObserved);
            }
            return originalValue;
        }
        markNestedDecryption();
        return renderSegments(segments, escape);
    }

    private boolean collectEmbeddedFragments(String originalValue, DefaultPropertyDetector delimiterDetector,
                                             String prefix, String suffix, Character escape, int depth,
                                             List<Segment> out) {
        if (depth >= MAX_PLACEHOLDER_NESTING_DEPTH) {
            throw new DecryptionException("Unable to decrypt property: placeholder nesting depth exceeded maximum of "
                    + MAX_PLACEHOLDER_NESTING_DEPTH);
        }
        int startSize = out.size();
        Map<Integer, Integer> placeholderEnds = computePlaceholderEnds(originalValue, escape);
        int cursor = 0;
        int len = originalValue.length();
        boolean modified = false;
        int nextPrefix = originalValue.indexOf(prefix);
        int nextPlaceholder = originalValue.indexOf("${");
        while (cursor < len) {
            if (nextPrefix >= 0 && nextPrefix < cursor) {
                nextPrefix = originalValue.indexOf(prefix, cursor);
            }
            if (nextPlaceholder >= 0 && nextPlaceholder < cursor) {
                nextPlaceholder = originalValue.indexOf("${", cursor);
            }
            if (nextPrefix < 0 && nextPlaceholder < 0) {
                break;
            }
            if (nextPlaceholder >= 0 && (nextPrefix < 0 || nextPlaceholder < nextPrefix)) {
                Integer closeBrace = placeholderEnds.get(nextPlaceholder);
                if (closeBrace == null) {
                    if (nextPlaceholder - 1 >= cursor
                            && isEscaped(originalValue, nextPlaceholder, escape)
                            && nextValidPlaceholderEnd(originalValue, nextPlaceholder) >= 0) {
                        appendSegment(out, originalValue.substring(cursor, nextPlaceholder - 1), SegmentKind.TEMPLATE);
                        appendSegment(out, originalValue.substring(nextPlaceholder - 1, nextPlaceholder + 2), SegmentKind.TEMPLATE_ESCAPED_PREFIX);
                    } else {
                        appendSegment(out, originalValue.substring(cursor, nextPlaceholder + 2), SegmentKind.TEMPLATE);
                    }
                    cursor = nextPlaceholder + 2;
                    continue;
                }
                appendSegment(out, originalValue.substring(cursor, nextPlaceholder), SegmentKind.TEMPLATE);
                String placeholderToken = originalValue.substring(nextPlaceholder, closeBrace + 1);
                if (!placeholderToken.contains(prefix)) {
                    if (endsWithLiteralEscape(out, escape)) {
                        if (!resolvePlaceholderForTrailingEscape(placeholderToken, out)) {
                            out.subList(startSize, out.size()).clear();
                            return false;
                        }
                        modified = true;
                    } else {
                        // Leave regular placeholders (e.g. ${stored}, ${redis.host}) for Spring without re-scanning.
                        appendSegment(out, placeholderToken, SegmentKind.TEMPLATE);
                    }
                    cursor = closeBrace + 1;
                    continue;
                }
                if (Boolean.TRUE.equals(isResolving.get())) {
                    out.subList(startSize, out.size()).clear();
                    return false;
                }
                if (resolvePlaceholderContainingPrefix(placeholderToken, delimiterDetector, prefix, suffix, escape, depth + 1, out)) {
                    modified = true;
                } else if (endsWithLiteralEscape(out, escape)) {
                    if (!resolvePlaceholderForTrailingEscape(placeholderToken, out)) {
                        out.subList(startSize, out.size()).clear();
                        return false;
                    }
                    modified = true;
                } else {
                    appendSegment(out, placeholderToken, SegmentKind.TEMPLATE);
                }
                cursor = closeBrace + 1;
                continue;
            }
            appendSegment(out, originalValue.substring(cursor, nextPrefix), SegmentKind.TEMPLATE);
            int contentStart = nextPrefix + prefix.length();
            int suffixIndex = findClosingSuffix(originalValue, contentStart, suffix, placeholderEnds);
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
            if (unwrapped.contains("${") && Boolean.TRUE.equals(isResolving.get())) {
                // Read again while one of its own placeholders is being resolved: leave it for the outer call.
                out.subList(startSize, out.size()).clear();
                return false;
            }
            String resolvedFragment = resolvePlaceholders(unwrapped);
            if (resolvedFragment.trim().isEmpty()) {
                throw new DecryptionException("Unable to decrypt property: empty encrypted fragment '" + prefix + suffix + "'");
            }
            try {
                String decrypted = encryptor.decrypt(resolvedFragment);
                appendSegment(out, decrypted, SegmentKind.LITERAL);
            } catch (EncryptionOperationNotPossibleException e) {
                throw new DecryptionException("Unable to decrypt embedded property fragment. Decryption of Properties failed, make sure encryption/decryption passwords match", e);
            }
            modified = true;
            cursor = suffixIndex + suffix.length();
        }
        if (!modified) {
            out.subList(startSize, out.size()).clear();
            return false;
        }
        appendSegment(out, originalValue.substring(cursor, len), SegmentKind.TEMPLATE);
        return true;
    }

    /**
     * Resolves a {@code ${...}} token immediately preceded by a literal trailing escape character (e.g. {@code \})
     * from a decrypted fragment, because Spring's {@code PlaceholderParser} cannot represent a literal escape
     * character directly before an active placeholder.
     * <p>
     * Uses an independent active-token stack rather than {@link #isResolving} so chained encrypted properties
     * referenced after a trailing escape (e.g. {@code a=ENC(p@ss\)${b}}, {@code b=ENC(p@ss\)${host}}) still
     * decrypt normally while cycles defer cleanly to Spring's circular-placeholder detection.
     */
    private boolean resolvePlaceholderForTrailingEscape(String placeholderToken, List<Segment> out) {
        Deque<String> active = trailingEscapeTokens.get();
        if (active != null && active.contains(placeholderToken)) {
            return false;
        }
        if (active != null && active.size() >= MAX_PLACEHOLDER_NESTING_DEPTH) {
            throw new DecryptionException("Unable to decrypt property: placeholder nesting depth exceeded maximum of "
                    + MAX_PLACEHOLDER_NESTING_DEPTH);
        }
        boolean created = false;
        if (active == null) {
            active = new ArrayDeque<>();
            trailingEscapeTokens.set(active);
            created = true;
        }
        active.push(placeholderToken);
        try {
            String resolved = environment.resolvePlaceholders(placeholderToken);
            appendSegment(out, resolved, SegmentKind.LITERAL);
            return true;
        } finally {
            active.pop();
            if (created) {
                trailingEscapeTokens.remove();
            }
        }
    }

    /**
     * Resolves a {@code ${...}} token whose text contains {@code prefix} (for example, {@code ${key:ENC(...)}} or
     * {@code ${missing:user=${user},pass=ENC(...)}}), selecting the active branch without decrypting unused defaults
     * and without re-scanning plaintext returned by nested wrapped lookups.
     *
     * @return {@code true} when decryption was performed and appended to {@code out}, or {@code false} to leave {@code placeholderToken} intact
     */
    private boolean resolvePlaceholderContainingPrefix(String placeholderToken, DefaultPropertyDetector delimiterDetector,
                                                       String prefix, String suffix, Character escape, int depth,
                                                       List<Segment> out) {
        if (depth >= MAX_PLACEHOLDER_NESTING_DEPTH) {
            throw new DecryptionException("Unable to decrypt property: placeholder nesting depth exceeded maximum of "
                    + MAX_PLACEHOLDER_NESTING_DEPTH);
        }
        int colonIndex = findTopLevelDefaultSeparator(placeholderToken, escape);
        if (colonIndex > 2) {
            String rawKey = placeholderToken.substring(2, colonIndex);
            String keyToken = "${" + rawKey + "}";
            String unescapedKeyToken = "${" + unescapeSeparator(rawKey, escape) + "}";
            PlaceholderResolution primary = resolvePlaceholderTrackingDecryption(keyToken, escape);
            if (primary.resolutionFailed) {
                return false;
            }
            if (!primary.value.equals(keyToken) && !primary.value.equals(unescapedKeyToken)) {
                // Primary property is present; do not touch the unused default branch.
                if (primary.decryptedDuringLookup || primary.excludedDuringLookup || !primary.value.contains(prefix)) {
                    return false;
                }
                if (isSingleWholeValue(primary.value, prefix, suffix, escape)) {
                    String decrypted = decryptUnwrappedValue(delimiterDetector.unwrapEncryptedValue(primary.value.trim()),
                            "Unable to decrypt property. Decryption of Properties failed, make sure encryption/decryption passwords match", false);
                    appendSegment(out, decrypted, SegmentKind.LITERAL);
                    return true;
                }
                return collectEmbeddedFragments(primary.value, delimiterDetector, prefix, suffix, escape, depth, out);
            }
            // Primary property is absent; process the raw default expression directly so nested ${ref} lookups
            // are preserved for Spring rather than marking the entire default as already decrypted.
            String defaultExpr = placeholderToken.substring(colonIndex + 1, placeholderToken.length() - 1);
            if (isSingleWholeValue(defaultExpr, prefix, suffix, escape)) {
                String decrypted = decryptUnwrappedValue(delimiterDetector.unwrapEncryptedValue(defaultExpr.trim()),
                        "Unable to decrypt property. Decryption of Properties failed, make sure encryption/decryption passwords match", false);
                appendSegment(out, decrypted, SegmentKind.LITERAL);
                return true;
            }
            return collectEmbeddedFragments(defaultExpr, delimiterDetector, prefix, suffix, escape, depth, out);
        }
        PlaceholderResolution branch = resolvePlaceholderTrackingDecryption(placeholderToken, escape);
        if (branch.decryptedDuringLookup
                || branch.excludedDuringLookup
                || !branch.value.contains(prefix)
                || branch.value.equals(placeholderToken)) {
            return false;
        }
        if (isSingleWholeValue(branch.value, prefix, suffix, escape)) {
            String decrypted = decryptUnwrappedValue(delimiterDetector.unwrapEncryptedValue(branch.value.trim()),
                    "Unable to decrypt property. Decryption of Properties failed, make sure encryption/decryption passwords match", false);
            appendSegment(out, decrypted, SegmentKind.LITERAL);
            return true;
        }
        return collectEmbeddedFragments(branch.value, delimiterDetector, prefix, suffix, escape, depth, out);
    }

    private static int findTopLevelDefaultSeparator(String placeholderToken, Character escape) {
        int depth = 0;
        int len = placeholderToken.length();
        for (int i = 0; i < len; i++) {
            char c = placeholderToken.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
            } else if (c == ':' && depth == 1 && !isEscaped(placeholderToken, i, escape)) {
                return i;
            }
        }
        return -1;
    }

    private PlaceholderResolution resolvePlaceholderTrackingDecryption(String expression, Character escape) {
        Integer previousDepthObj = PLACEHOLDER_TRACKING_DEPTH.get();
        int previousDepth = previousDepthObj != null ? previousDepthObj : 0;
        boolean previousObserved = Boolean.TRUE.equals(NESTED_DECRYPTION_OBSERVED.get());
        boolean previousExcluded = Boolean.TRUE.equals(NESTED_EXCLUSION_OBSERVED.get());
        PLACEHOLDER_TRACKING_DEPTH.set(previousDepth + 1);
        NESTED_DECRYPTION_OBSERVED.set(Boolean.FALSE);
        NESTED_EXCLUSION_OBSERVED.set(Boolean.FALSE);
        boolean observed = false;
        boolean excluded = false;
        try {
            if (!expression.contains("${") || computePlaceholderEnds(expression, escape).isEmpty()
                    || Boolean.TRUE.equals(isResolving.get())) {
                return new PlaceholderResolution(expression, false, false, false);
            }
            try {
                isResolving.set(Boolean.TRUE);
                String resolved = environment.resolvePlaceholders(expression);
                observed = Boolean.TRUE.equals(NESTED_DECRYPTION_OBSERVED.get());
                excluded = Boolean.TRUE.equals(NESTED_EXCLUSION_OBSERVED.get());
                return new PlaceholderResolution(resolved, observed, excluded, false);
            } catch (PlaceholderResolutionException e) {
                observed = Boolean.TRUE.equals(NESTED_DECRYPTION_OBSERVED.get());
                excluded = Boolean.TRUE.equals(NESTED_EXCLUSION_OBSERVED.get());
                return new PlaceholderResolution(expression, observed, excluded, true);
            } finally {
                isResolving.remove();
            }
        } finally {
            if (previousDepth == 0) {
                PLACEHOLDER_TRACKING_DEPTH.remove();
                NESTED_DECRYPTION_OBSERVED.remove();
                NESTED_EXCLUSION_OBSERVED.remove();
            } else {
                PLACEHOLDER_TRACKING_DEPTH.set(previousDepth);
                NESTED_DECRYPTION_OBSERVED.set(previousObserved || observed);
                NESTED_EXCLUSION_OBSERVED.set(previousExcluded || excluded);
            }
        }
    }

    private static boolean isEscaped(String text, int index, Character escape) {
        return escape != null && index > 0 && text.charAt(index - 1) == escape;
    }

    private static String unescapeSeparator(String key, Character escape) {
        if (escape == null || key.indexOf(':') < 0) {
            return key;
        }
        StringBuilder sb = null;
        int cursor = 0;
        int idx = key.indexOf(':');
        while (idx >= 0) {
            if (isEscaped(key, idx, escape)) {
                if (sb == null) {
                    sb = new StringBuilder(key.length());
                }
                sb.append(key, cursor, idx - 1).append(':');
                cursor = idx + 1;
            }
            idx = key.indexOf(':', idx + 1);
        }
        if (sb == null) {
            return key;
        }
        return sb.append(key, cursor, key.length()).toString();
    }

    private static int nextValidPlaceholderEnd(String text, int startIndex) {
        int index = startIndex + 2;
        int withinNested = 0;
        int len = text.length();
        while (index < len) {
            char c = text.charAt(index);
            if (c == '}') {
                if (withinNested > 0) {
                    withinNested--;
                    index++;
                } else {
                    return index;
                }
            } else if (c == '{') {
                withinNested++;
                index++;
            } else {
                index++;
            }
        }
        return -1;
    }

    private static void appendSegment(List<Segment> out, String text, SegmentKind kind) {
        if (text == null) {
            return;
        }
        if (text.isEmpty() && kind != SegmentKind.LITERAL) {
            return;
        }
        out.add(new Segment(text, kind));
    }

    private static boolean endsWithLiteralEscape(List<Segment> out, Character escape) {
        if (escape == null || out.isEmpty()) {
            return false;
        }
        boolean crossedLiteral = false;
        for (int i = out.size() - 1; i >= 0; i--) {
            Segment segment = out.get(i);
            if (segment.text.isEmpty()) {
                if (segment.kind == SegmentKind.LITERAL) {
                    crossedLiteral = true;
                }
                continue;
            }
            return segment.text.charAt(segment.text.length() - 1) == escape
                    && (segment.kind == SegmentKind.LITERAL || crossedLiteral);
        }
        return false;
    }

    private static String renderSegments(List<Segment> segments, Character escape) {
        int totalLen = 0;
        for (Segment segment : segments) {
            totalLen += segment.text.length();
        }
        StringBuilder rawBuilder = new StringBuilder(totalLen);
        SegmentKind[] kinds = new SegmentKind[totalLen];
        boolean[] collapsedLiteralBefore = new boolean[totalLen + 1];
        int offset = 0;
        for (Segment segment : segments) {
            String text = segment.text;
            int segLen = text.length();
            if (segLen == 0) {
                if (segment.kind == SegmentKind.LITERAL) {
                    collapsedLiteralBefore[offset] = true;
                }
                continue;
            }
            rawBuilder.append(text);
            Arrays.fill(kinds, offset, offset + segLen, segment.kind);
            offset += segLen;
        }
        String raw = rawBuilder.toString();
        if (escape == null || !raw.contains("${")) {
            return raw;
        }
        StringBuilder escaped = null;
        int cursor = 0;
        int pos = raw.indexOf("${");
        while (pos >= 0) {
            int end = nextValidPlaceholderEnd(raw, pos);
            if (end >= 0 && shouldEscapePlaceholder(kinds, collapsedLiteralBefore, pos, end)) {
                if (escaped == null) {
                    escaped = new StringBuilder(totalLen + 8);
                }
                escaped.append(raw, cursor, pos);
                escaped.append(escape.charValue());
                escaped.append("${");
                cursor = pos + 2;
            }
            pos = raw.indexOf("${", pos + 2);
        }
        if (escaped == null) {
            return raw;
        }
        escaped.append(raw, cursor, totalLen);
        return escaped.toString();
    }

    private static boolean shouldEscapePlaceholder(SegmentKind[] kinds, boolean[] collapsedLiteralBefore, int start, int end) {
        if (kinds[start] == SegmentKind.TEMPLATE_ESCAPED_PREFIX) {
            return false;
        }
        return kinds[start] == SegmentKind.LITERAL
                || kinds[start + 1] == SegmentKind.LITERAL
                || kinds[end] == SegmentKind.LITERAL
                || collapsedLiteralBefore[start + 1];
    }

    private static String escapeDecryptedPlaceholders(String decrypted) {
        if (decrypted == null || !decrypted.contains("${")) {
            return decrypted;
        }
        Character escape = AbstractPropertyResolver.getDefaultEscapeCharacter();
        if (escape == null) {
            return decrypted;
        }
        int len = decrypted.length();
        int pos = decrypted.indexOf("${");
        StringBuilder escaped = null;
        int cursor = 0;
        while (pos >= 0) {
            if (nextValidPlaceholderEnd(decrypted, pos) >= 0) {
                if (escaped == null) {
                    escaped = new StringBuilder(len + 8);
                }
                escaped.append(decrypted, cursor, pos);
                escaped.append(escape.charValue());
                escaped.append("${");
                cursor = pos + 2;
            }
            pos = decrypted.indexOf("${", pos + 2);
        }
        if (escaped == null) {
            return decrypted;
        }
        escaped.append(decrypted, cursor, len);
        return escaped.toString();
    }

    private static Map<Integer, Integer> computePlaceholderEnds(String text, Character escape) {
        if (!text.contains("${")) {
            return Collections.emptyMap();
        }
        Map<Integer, Integer> ends = new HashMap<>();
        Deque<Integer> stack = new ArrayDeque<>();
        int len = text.length();
        for (int i = 0; i < len; i++) {
            if (text.startsWith("${", i)) {
                // Even an escaped \${ consumes a matching } for enclosing placeholders in Spring's PlaceholderParser.
                stack.push(isEscaped(text, i, escape) ? -1 : i);
                i++;
            } else if (text.charAt(i) == '{') {
                if (!stack.isEmpty()) {
                    stack.push(-1);
                }
            } else if (text.charAt(i) == '}' && !stack.isEmpty()) {
                int start = stack.pop();
                if (start >= 0) {
                    ends.put(start, i);
                }
            }
        }
        return ends;
    }

    private static int findClosingSuffix(String text, int fromIndex, String suffix, Character escape) {
        return findClosingSuffix(text, fromIndex, suffix, computePlaceholderEnds(text, escape));
    }

    private static int findClosingSuffix(String text, int fromIndex, String suffix, Map<Integer, Integer> placeholderEnds) {
        int pos = fromIndex;
        int len = text.length();
        while (pos < len) {
            if (text.startsWith("${", pos)) {
                Integer closeBrace = placeholderEnds.get(pos);
                if (closeBrace != null) {
                    pos = closeBrace + 1;
                    continue;
                }
            }
            if (text.startsWith(suffix, pos)) {
                return pos;
            }
            pos++;
        }
        return -1;
    }

    private enum SegmentKind {
        TEMPLATE,
        TEMPLATE_ESCAPED_PREFIX,
        LITERAL
    }

    private static final class Segment {
        private final String text;
        private final SegmentKind kind;

        private Segment(String text, SegmentKind kind) {
            this.text = text;
            this.kind = kind;
        }
    }

    private static final class PlaceholderResolution {
        private final String value;
        private final boolean decryptedDuringLookup;
        private final boolean excludedDuringLookup;
        private final boolean resolutionFailed;

        private PlaceholderResolution(String value, boolean decryptedDuringLookup, boolean excludedDuringLookup, boolean resolutionFailed) {
            this.value = value;
            this.decryptedDuringLookup = decryptedDuringLookup;
            this.excludedDuringLookup = excludedDuringLookup;
            this.resolutionFailed = resolutionFailed;
        }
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
        if (!value.contains("${") || Boolean.TRUE.equals(isResolving.get())) {
            return value;
        }
        try {
            isResolving.set(Boolean.TRUE);
            return environment.resolvePlaceholders(value);
        } catch (PlaceholderResolutionException e) {
            // Not ours to report: Spring raises the same error when the property itself is read.
            return value;
        } finally {
            isResolving.remove();
        }
    }
}
