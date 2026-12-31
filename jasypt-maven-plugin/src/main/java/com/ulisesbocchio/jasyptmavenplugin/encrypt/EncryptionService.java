package com.ulisesbocchio.jasyptmavenplugin.encrypt;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.WrappedDekStringEncryptor;
import lombok.extern.slf4j.Slf4j;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.util.regex.Pattern.DOTALL;

/**
 * A service for encrypting and decrypting Strings.
 *
 * @author Rupert Madden-Abbott
 * @version $Id: $Id
 */
@Slf4j
public class EncryptionService {
    private static final Pattern LOGGABLE_KEY = Pattern.compile("[A-Za-z0-9_.-]+");

    private final StringEncryptor encryptor;

    /**
     * <p>Constructor for EncryptionService.</p>
     *
     * @param encryptor a {@link StringEncryptor} object
     */
    public EncryptionService(final StringEncryptor encryptor) {
        this.encryptor = encryptor;
    }

    /**
     * A placeholder ends at the first suffix that follows its prefix, whatever comes after it. A value can therefore
     * not contain the suffix.
     */
    private static Pattern firstSuffixPattern(final String prefix, final String suffix) {
        return Pattern.compile(Pattern.quote(prefix) + "(.*?)" + Pattern.quote(suffix), DOTALL);
    }

    /**
     * Replace every placeholder bounded by {@code sourcePrefix} and the first following {@code sourceSuffix}.
     * Uses a linear {@code indexOf} scan for non-empty delimiters to avoid quadratic regex backtracking on
     * inputs with many unclosed prefixes while preserving exact first-closing-suffix semantics.
     */
    private String replaceAll(
            final String templateText,
            final String sourcePrefix,
            final String sourceSuffix,
            final String targetPrefix,
            final String targetSuffix,
            final Function<String, String> mutator
    ) {
        return replaceAll(templateText, sourcePrefix, sourceSuffix, targetPrefix, targetSuffix, mutator, new StringEncryptor[0]);
    }

    private String replaceAll(
            final String templateText,
            final String sourcePrefix,
            final String sourceSuffix,
            final String targetPrefix,
            final String targetSuffix,
            final Function<String, String> mutator,
            final StringEncryptor... preserveWrappedDekFrom
    ) {
        if (sourcePrefix.isEmpty() || sourceSuffix.isEmpty()) {
            return replaceAllWithRegex(templateText, firstSuffixPattern(sourcePrefix, sourceSuffix),
                    targetPrefix, targetSuffix, mutator, preserveWrappedDekFrom);
        }
        int start = templateText.indexOf(sourcePrefix);
        if (start < 0) {
            return templateText;
        }
        int prefixLen = sourcePrefix.length();
        int suffixLen = sourceSuffix.length();
        StringBuilder result = null;
        int cursor = 0;
        int line = 1;
        int counted = 0;
        int previousEnd = 0;
        while (start >= 0) {
            int contentStart = start + prefixLen;
            int end = templateText.indexOf(sourceSuffix, contentStart);
            if (end < 0) {
                break;
            }
            String matched = templateText.substring(contentStart, end);
            int matchEnd = end + suffixLen;
            if (isPreservedWrappedDek(matched, preserveWrappedDekFrom)) {
                if (log.isDebugEnabled()) {
                    line += lineBreaks(templateText, counted, start);
                    counted = start;
                    log.debug("Preserving wrapped-dek metadata for {}", describe(templateText, start, previousEnd, line));
                }
                previousEnd = matchEnd;
                start = templateText.indexOf(sourcePrefix, matchEnd);
                continue;
            }
            String replacement = targetPrefix + mutator.apply(matched) + targetSuffix;
            if (log.isDebugEnabled()) {
                line += lineBreaks(templateText, counted, start);
                counted = start;
                log.debug("Converting {}", describe(templateText, start, previousEnd, line));
            }
            previousEnd = matchEnd;
            if (result == null) {
                result = new StringBuilder(templateText.length());
            }
            result.append(templateText, cursor, start);
            result.append(replacement);
            cursor = matchEnd;
            start = templateText.indexOf(sourcePrefix, cursor);
        }
        if (result == null) {
            return templateText;
        }
        result.append(templateText, cursor, templateText.length());
        return result.toString();
    }

    private String replaceAllWithRegex(
            final String templateText,
            final Pattern pattern,
            final String targetPrefix,
            final String targetSuffix,
            final Function<String, String> mutator,
            final StringEncryptor... preserveWrappedDekFrom
    ) {
        Matcher matcher = pattern.matcher(templateText);
        StringBuilder result = new StringBuilder();
        String replacement;
        int line = 1;
        int counted = 0;
        int previousEnd = 0;
        while (matcher.find()) {
            String matched = matcher.group(1);
            if (isPreservedWrappedDek(matched, preserveWrappedDekFrom)) {
                if (log.isDebugEnabled()) {
                    line += lineBreaks(templateText, counted, matcher.start());
                    counted = matcher.start();
                    log.debug("Preserving wrapped-dek metadata for {}", describe(templateText, matcher.start(), previousEnd, line));
                }
                previousEnd = matcher.end();
                matcher.appendReplacement(result, "");
                result.append(matcher.group(0));
                continue;
            }
            replacement = targetPrefix + mutator.apply(matched) + targetSuffix;
            if (log.isDebugEnabled()) {
                line += lineBreaks(templateText, counted, matcher.start());
                counted = matcher.start();
                log.debug("Converting {}", describe(templateText, matcher.start(), previousEnd, line));
            }
            previousEnd = matcher.end();
            matcher.appendReplacement(result, "");
            result.append(replacement);
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static int lineBreaks(final String text, final int from, final int to) {
        int count = 0;
        for (int i = from; i < to; i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        return count;
    }

    /**
     * Identifies a conversion without including any of the value. If an earlier placeholder extends into this
     * line, omit the key too: the text before this placeholder could itself be part of that earlier secret.
     */
    private static String describe(final String text, final int start, final int previousEnd, final int line) {
        int lineStart = text.lastIndexOf('\n', start - 1) + 1;
        if (previousEnd <= lineStart) {
            String before = text.substring(lineStart, start);
            int equals = before.indexOf('=');
            int colon = before.indexOf(':');
            int separator = equals < 0 ? colon : colon < 0 ? equals : Math.min(equals, colon);
            String key = separator < 0 ? "" : before.substring(0, separator).trim();
            if (LOGGABLE_KEY.matcher(key).matches()) {
                return "the value of '" + key + "' on line " + line;
            }
        }
        return "a value on line " + line;
    }

    /**
     * Decrypt all placeholders in the input.
     *
     * @param input the string to scan for placeholders and decrypt
     * @return the input with decrypted placeholders.
     * @param encryptPrefix a {@link java.lang.String} object
     * @param encryptSuffix a {@link java.lang.String} object
     * @param decryptPrefix a {@link java.lang.String} object
     * @param decryptSuffix a {@link java.lang.String} object
     */
    private static boolean isPreservedWrappedDek(String matched, StringEncryptor... candidateEncryptors) {
        if (candidateEncryptors == null) {
            return false;
        }
        for (StringEncryptor candidateEncryptor : candidateEncryptors) {
            StringEncryptor resolved = candidateEncryptor instanceof DefaultLazyEncryptor lazy
                    ? lazy.unwrap()
                    : candidateEncryptor;
            if (resolved instanceof WrappedDekStringEncryptor wde && wde.isWrappedDekValue(matched)) {
                return true;
            }
        }
        return false;
    }

    public String decrypt(final String input, String encryptPrefix, String encryptSuffix, String decryptPrefix, String decryptSuffix) {
        return replaceAll(input, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix, this::decryptValue, this.encryptor);
    }

    /**
     * Decrypt a value
     *
     * @param value the value
     * @return decrypted value
     * @throws java.lang.IllegalStateException if the value cannot be decrypted with the configured encryptor
     */
    public String decryptValue(String value) {
        try {
            return encryptor.decrypt(value);
        } catch (EncryptionException e) {
            throw new IllegalStateException("could not decrypt value. Check that the password, the algorithm"
                    + " and the other jasypt.encryptor.* settings are the ones the value was encrypted with", e);
        }
    }

    /**
     * Encrypt all placeholders in the input. A placeholder ends at the first suffix that follows its prefix.
     *
     * @param input the string to scan for placeholders and encrypt
     * @return the input with encrypted placeholders.
     * @param encryptPrefix a {@link java.lang.String} object
     * @param encryptSuffix a {@link java.lang.String} object
     * @param decryptPrefix a {@link java.lang.String} object
     * @param decryptSuffix a {@link java.lang.String} object
     */
    public String encrypt(final String input, String encryptPrefix, String encryptSuffix, String decryptPrefix, String decryptSuffix) {
        return replaceAll(input, decryptPrefix, decryptSuffix, encryptPrefix, encryptSuffix,
                this::encryptValue);
    }

    private static String decodePlaintext(String value) {
        if (!value.startsWith("base64:")) {
            return value;
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(Base64.getDecoder().decode(value.substring("base64:".length()))))
                    .toString();
        } catch (IllegalArgumentException | CharacterCodingException e) {
            throw new IllegalArgumentException("Invalid base64 plaintext marker", e);
        }
    }

    /**
     * Encrypt a value
     *
     * @param value the value
     * @return encrypted value
     */
    public String encryptValue(String value) {
        return encryptor.encrypt(decodePlaintext(value));
    }

    /**
     * Re-encrypt all encrypted placeholders in the input: each one is decrypted by the old service and encrypted
     * again by this one. The decrypted values never appear in the text, so they may contain anything.
     *
     * @param input         the string to scan for encrypted placeholders
     * @param oldService    the service that can decrypt the placeholders as they are now
     * @param encryptPrefix a {@link java.lang.String} object
     * @param encryptSuffix a {@link java.lang.String} object
     * @return the input with re-encrypted placeholders.
     */
    public String reencrypt(final String input, final EncryptionService oldService, String encryptPrefix, String encryptSuffix) {
        WrappedDekStringEncryptor destDek = unwrapWrappedDek(this.encryptor);
        WrappedDekStringEncryptor oldDek = unwrapWrappedDek(oldService.encryptor);
        String result = replaceAll(input, encryptPrefix, encryptSuffix, encryptPrefix, encryptSuffix,
                value -> {
                    if (destDek != null && destDek.isWrappedDekValue(value)) {
                        return destDek.wrappedDek();
                    }
                    if (oldDek != null && oldDek.isWrappedDekValue(value)) {
                        if (destDek == null) {
                            throw new IllegalStateException("Refusing to reencrypt a file containing jasypt.encryptor.wrapped-dek "
                                    + "into a direct (non-wrapped-dek) target; remove wrapped-dek from the file first or specify a destination wrapped-dek");
                        }
                        return destDek.wrappedDek();
                    }
                    return encryptor.encrypt(oldService.decryptValue(value));
                });
        // Also handle raw (unwrapped, non-ENC(...)) wrapped-dek tokens, including .properties backslash-folded lines
        if (oldDek != null) {
            result = replaceRawWrappedDekToken(result, oldDek.wrappedDek(),
                    destDek != null ? destDek.wrappedDek() : null);
        }
        return result;
    }

    /**
     * Scans {@code text} in linear time for raw occurrences of {@code oldToken}, tolerating Java {@code .properties}
     * backslash-newline continuations ({@code \LF} / {@code \CRLF} + leading whitespace) and {@code \=} padding escapes.
     * Replaces matches with {@code newToken} when non-null, or fails fast when {@code newToken} is {@code null}.
     */
    private static String replaceRawWrappedDekToken(String text, String oldToken, String newToken) {
        if (oldToken == null || oldToken.isEmpty() || text.isEmpty()) {
            return text;
        }
        int textLen = text.length();
        int tokLen = oldToken.length();
        char firstChar = oldToken.charAt(0);
        StringBuilder out = null;
        int cursor = 0;
        for (int i = 0; i < textLen; i++) {
            char c = text.charAt(i);
            boolean firstPossible = (c == firstChar)
                    || (firstChar == '=' && c == '\\' && i + 1 < textLen && text.charAt(i + 1) == '=');
            if (!firstPossible) {
                continue;
            }
            int pos = i;
            int k = 0;
            while (k < tokLen && pos < textLen) {
                if (k > 0) {
                    pos = skipPropertiesContinuation(text, pos);
                }
                if (pos >= textLen) {
                    break;
                }
                char tc = oldToken.charAt(k);
                if (tc == '=' && pos + 1 < textLen && text.charAt(pos) == '\\' && text.charAt(pos + 1) == '=') {
                    pos += 2;
                    k++;
                } else if (text.charAt(pos) == tc) {
                    pos++;
                    k++;
                } else {
                    break;
                }
            }
            if (k == tokLen) {
                if (newToken == null) {
                    throw new IllegalStateException("Refusing to reencrypt a file containing jasypt.encryptor.wrapped-dek "
                            + "into a direct (non-wrapped-dek) target; remove wrapped-dek from the file first or specify a destination wrapped-dek");
                }
                if (!oldToken.equals(newToken)) {
                    if (out == null) {
                        out = new StringBuilder(textLen);
                    }
                    out.append(text, cursor, i);
                    out.append(newToken);
                    cursor = pos;
                }
                i = pos - 1;
            }
        }
        if (out == null) {
            return text;
        }
        out.append(text, cursor, textLen);
        return out.toString();
    }

    private static int skipPropertiesContinuation(String text, int pos) {
        int len = text.length();
        while (pos + 1 < len && text.charAt(pos) == '\\') {
            char next = text.charAt(pos + 1);
            if (next == '\n') {
                pos += 2;
            } else if (next == '\r') {
                pos += (pos + 2 < len && text.charAt(pos + 2) == '\n') ? 3 : 2;
            } else {
                break;
            }
            while (pos < len) {
                char ws = text.charAt(pos);
                if (ws == ' ' || ws == '\t' || ws == '\f') {
                    pos++;
                } else {
                    break;
                }
            }
        }
        return pos;
    }

    private static WrappedDekStringEncryptor unwrapWrappedDek(StringEncryptor candidate) {
        StringEncryptor resolved = candidate instanceof DefaultLazyEncryptor lazy
                ? lazy.unwrap()
                : candidate;
        return resolved instanceof WrappedDekStringEncryptor wde ? wde : null;
    }

    /**
     * Returns a {@link java.util.Properties} instance that decrypts {@code ENC(...)} values on read.
     *
     * @return decrypting {@link java.util.Properties}
     */
    public java.util.Properties createDecryptingProperties() {
        return createDecryptingProperties("ENC(", ")");
    }

    /**
     * Returns a {@link java.util.Properties} instance that decrypts values wrapped in {@code encryptPrefix} and
     * {@code encryptSuffix} on read.
     *
     * @param encryptPrefix encrypted value prefix
     * @param encryptSuffix encrypted value suffix
     * @return decrypting {@link java.util.Properties}
     */
    public java.util.Properties createDecryptingProperties(String encryptPrefix, String encryptSuffix) {
        return new DecryptingProperties(this::decryptValue, encryptPrefix, encryptSuffix);
    }
}
