package com.ulisesbocchio.jasyptmavenplugin.encrypt;

import lombok.extern.slf4j.Slf4j;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.jasypt.properties.EncryptableProperties;

import java.util.ArrayList;
import java.util.List;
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
    private static final int MAX_VALUE_LENGTH_IN_MESSAGES = 40;

    private final StringEncryptor encryptor;

    /**
     * <p>Constructor for EncryptionService.</p>
     *
     * @param encryptor a {@link org.jasypt.encryption.StringEncryptor} object
     */
    public EncryptionService(final StringEncryptor encryptor) {
        this.encryptor = encryptor;
    }

    /**
     * A placeholder ends at the first suffix that follows its prefix.
     */
    private static Pattern firstSuffixPattern(final String prefix, final String suffix) {
        return Pattern.compile(Pattern.quote(prefix) + "(.*?)" + Pattern.quote(suffix), DOTALL);
    }

    /**
     * Replace every placeholder found by the pattern in the templateText, according to the replacer.
     *
     * @param templateText the template
     * @param pattern      finds the placeholders; the value is the first capturing group that took part in the match
     * @param targetPrefix property prefix
     * @param targetSuffix property suffix
     * @param mutator      the replacement generator
     * @return the replaced content
     */
    private String replaceAll(
            final String templateText,
            final Pattern pattern,
            final String targetPrefix,
            final String targetSuffix,
            final Function<String, String> mutator
    ) {
        Matcher matcher = pattern.matcher(templateText);
        StringBuffer result = new StringBuffer();
        String replacement;
        int line = 1;
        int counted = 0;
        int previousEnd = 0;
        while (matcher.find()) {
            replacement = targetPrefix + mutator.apply(matchedValue(matcher)) + targetSuffix;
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
     * Says which placeholder is being converted, for the log, without any part of a value: neither the one that was
     * read nor the one that is written. The key is what precedes the first <code>=</code> or <code>:</code> of the
     * line. It is left out when an earlier placeholder reaches into the line, because the text in front of this one
     * could then be part of a secret.
     */
    private static String describe(final String text, final int start, final int previousEnd, final int line) {
        int lineStart = text.lastIndexOf('\n', start - 1) + 1;
        if (previousEnd <= lineStart) {
            String before = text.substring(lineStart, start);
            int equals = before.indexOf('=');
            int colon = before.indexOf(':');
            int separator = equals < 0 ? colon : colon < 0 ? equals : Math.min(equals, colon);
            String key = separator < 0 ? "" : before.substring(0, separator).trim();
            if (!key.isEmpty()) {
                return "the value of '" + key + "' on line " + line;
            }
        }
        return "a value on line " + line;
    }

    private static String matchedValue(final Matcher matcher) {
        for (int group = 1; group <= matcher.groupCount(); group++) {
            if (matcher.group(group) != null) {
                return matcher.group(group);
            }
        }
        return "";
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
    public String decrypt(final String input, String encryptPrefix, String encryptSuffix, String decryptPrefix, String decryptSuffix) {
        return replaceAll(input, firstSuffixPattern(encryptPrefix, encryptSuffix), decryptPrefix, decryptSuffix, this::decryptValue);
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
        } catch (EncryptionOperationNotPossibleException e) {
            throw new IllegalStateException("could not decrypt '" + abbreviate(value) + "'. Check that the password, the algorithm"
                    + " and the other jasypt.encryptor.* settings are the ones the value was encrypted with", e);
        }
    }

    private static String abbreviate(final String value) {
        return value.length() <= MAX_VALUE_LENGTH_IN_MESSAGES ? value : value.substring(0, MAX_VALUE_LENGTH_IN_MESSAGES) + "...";
    }

    /**
     * Encrypt all placeholders in the input, for a file of an unknown format. See
     * {@link #encrypt(String, String, String, String, String, FileFormat)}.
     *
     * @param input the string to scan for placeholders and encrypt
     * @return the input with encrypted placeholders.
     * @param encryptPrefix a {@link java.lang.String} object
     * @param encryptSuffix a {@link java.lang.String} object
     * @param decryptPrefix a {@link java.lang.String} object
     * @param decryptSuffix a {@link java.lang.String} object
     * @throws java.lang.IllegalStateException if the end of a value cannot be told
     */
    public String encrypt(final String input, String encryptPrefix, String encryptSuffix, String decryptPrefix, String decryptSuffix) {
        return encrypt(input, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix, FileFormat.OTHER);
    }

    /**
     * Encrypt all placeholders in the input. A value may contain the suffix when it is clear where the value ends,
     * see the plugin README for the exact rule. When it is not clear, nothing is encrypted: encrypting up to the
     * first suffix could leave the rest of a secret in plain text.
     *
     * @param input the string to scan for placeholders and encrypt
     * @return the input with encrypted placeholders.
     * @param encryptPrefix a {@link java.lang.String} object
     * @param encryptSuffix a {@link java.lang.String} object
     * @param decryptPrefix a {@link java.lang.String} object
     * @param decryptSuffix a {@link java.lang.String} object
     * @param format        what kind of file the input is
     * @throws java.lang.IllegalStateException if the end of a value cannot be told
     */
    public String encrypt(final String input, String encryptPrefix, String encryptSuffix, String decryptPrefix, String decryptSuffix, FileFormat format) {
        if (decryptPrefix.isEmpty() || decryptSuffix.isEmpty()) {
            return replaceAll(input, firstSuffixPattern(decryptPrefix, decryptSuffix), encryptPrefix, encryptSuffix, encryptor::encrypt);
        }
        StringBuilder result = new StringBuilder();
        int position = 0;
        int line = 1;
        int counted = 0;
        int start;
        while ((start = input.indexOf(decryptPrefix, position)) >= 0) {
            line += lineBreaks(input, counted, start);
            counted = start;
            String where = describe(input, start, position, line);
            int valueStart = start + decryptPrefix.length();
            int valueEnd = valueEnd(input, start, decryptPrefix, decryptSuffix, encryptPrefix, format, where);
            if (valueEnd < 0) {
                break;
            }
            log.debug("Converting {}", where);
            result.append(input, position, start)
                    .append(encryptPrefix)
                    .append(encryptor.encrypt(input.substring(valueStart, valueEnd)))
                    .append(encryptSuffix);
            position = valueEnd + decryptSuffix.length();
        }
        return result.append(input, position, input.length()).toString();
    }

    /**
     * Finds the suffix that ends the value of the placeholder that starts at <code>start</code>.
     * <ul>
     * <li>If the rest of the line, up to the next placeholder, has one suffix, that is it.</li>
     * <li>If it has none, the value spans lines and ends at the first suffix that follows.</li>
     * <li>If it has several, the value or the text after it contains the suffix. A placeholder in quotes ends at the
     * suffix that is followed by the closing quote. Any other ends at the last suffix of the line when only blanks
     * follow it, or at the last suffix before a <code>#</code> comment when only blanks are between them. If both
     * of those hold the line can be read in two ways; YAML settles it, because there the <code>#</code> is a
     * comment. Everything else is refused.</li>
     * </ul>
     *
     * @return the index of the suffix, or -1 if there is none
     */
    private static int valueEnd(final String text, final int start, final String prefix, final String suffix,
                                final String otherPrefix, final FileFormat format, final String where) {
        int valueStart = start + prefix.length();
        int lineEnd = lineEnd(text, valueStart);
        int segmentEnd = nextPrefix(text, valueStart, lineEnd, prefix, otherPrefix);
        List<Integer> candidates = occurrences(text, suffix, valueStart, segmentEnd);
        if (candidates.isEmpty()) {
            int end = text.indexOf(suffix, valueStart);
            if (end >= 0) {
                int after = end + suffix.length();
                int endOfThatLine = lineEnd(text, after);
                if (!occurrences(text, suffix, after, nextPrefix(text, after, endOfThatLine, prefix, otherPrefix)).isEmpty()) {
                    throw unclearEnd(where, prefix, suffix);
                }
            }
            return end;
        }
        if (candidates.size() == 1) {
            return candidates.get(0);
        }

        char quote = start > 0 ? text.charAt(start - 1) : 0;
        if (quote == '"' || quote == '\'') {
            List<Integer> closingTheQuotes = new ArrayList<>();
            for (int candidate : candidates) {
                int after = candidate + suffix.length();
                if (after < text.length() && text.charAt(after) == quote) {
                    closingTheQuotes.add(candidate);
                }
            }
            if (closingTheQuotes.size() == 1) {
                return closingTheQuotes.get(0);
            }
            throw unclearEnd(where, prefix, suffix);
        }

        int last = candidates.get(candidates.size() - 1);
        boolean closesTheLine = segmentEnd == lineEnd && isBlank(text, last + suffix.length(), lineEnd);
        int comment = commentStart(text, candidates.get(0) + suffix.length(), segmentEnd);
        if (comment < 0) {
            if (closesTheLine) {
                return last;
            }
            throw unclearEnd(where, prefix, suffix);
        }
        int lastBeforeComment = candidates.get(0);
        int beforeComment = 0;
        for (int candidate : candidates) {
            if (candidate < comment) {
                lastBeforeComment = candidate;
                beforeComment++;
            }
        }
        boolean closesBeforeTheComment = beforeComment == 1 || isBlank(text, lastBeforeComment + suffix.length(), comment);
        if (format == FileFormat.YAML) {
            // outside quotes a '#' after a blank is a comment, whatever the comment contains
            if (closesBeforeTheComment) {
                return lastBeforeComment;
            }
        } else if (closesBeforeTheComment != closesTheLine) {
            return closesTheLine ? last : lastBeforeComment;
        }
        throw unclearEnd(where, prefix, suffix);
    }

    private static IllegalStateException unclearEnd(final String where, final String prefix, final String suffix) {
        return new IllegalStateException("cannot tell where " + where + " ends: '" + suffix + "' occurs more than once after '"
                + prefix + "' and it is not clear which one closes the placeholder. Put the placeholder at the end of its line,"
                + " with nothing after it but a closing quote or (in YAML) a comment, or use a prefix and a suffix that do not"
                + " occur in the value (jasypt.plugin.decrypt.prefix, jasypt.plugin.decrypt.suffix)");
    }

    private static int lineEnd(final String text, final int from) {
        for (int i = from; i < text.length(); i++) {
            if (text.charAt(i) == '\n' || text.charAt(i) == '\r') {
                return i;
            }
        }
        return text.length();
    }

    /** Where the next placeholder starts, encrypted or not, if that is before <code>to</code>; else <code>to</code>. */
    private static int nextPrefix(final String text, final int from, final int to, final String prefix, final String otherPrefix) {
        int next = to;
        int index = indexOf(text, prefix, from, next);
        if (index >= 0) {
            next = index;
        }
        if (!otherPrefix.isEmpty()) {
            index = indexOf(text, otherPrefix, from, next);
            if (index >= 0) {
                next = index;
            }
        }
        return next;
    }

    private static List<Integer> occurrences(final String text, final String what, final int from, final int to) {
        List<Integer> found = new ArrayList<>();
        int index = indexOf(text, what, from, to);
        while (index >= 0) {
            found.add(index);
            index = indexOf(text, what, index + what.length(), to);
        }
        return found;
    }

    /** Like {@link String#indexOf(String, int)}, but looks no further than <code>to</code>, to stay linear on large files. */
    private static int indexOf(final String text, final String what, final int from, final int to) {
        for (int i = from; i + what.length() <= to; i++) {
            if (text.startsWith(what, i)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isBlank(final String text, final int from, final int to) {
        for (int i = from; i < to; i++) {
            if (text.charAt(i) != ' ' && text.charAt(i) != '\t') {
                return false;
            }
        }
        return true;
    }

    /** The first <code>#</code> that follows a blank. */
    private static int commentStart(final String text, final int from, final int to) {
        for (int i = Math.max(from, 1); i < to; i++) {
            if (text.charAt(i) == '#' && (text.charAt(i - 1) == ' ' || text.charAt(i - 1) == '\t')) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Encrypt a value
     *
     * @param value the value
     * @return encrypted value
     */
    public String encryptValue(String value) {
        return encryptor.encrypt(value);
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
        return replaceAll(input, firstSuffixPattern(encryptPrefix, encryptSuffix), encryptPrefix, encryptSuffix,
                value -> encryptor.encrypt(oldService.decryptValue(value)));
    }

    /**
     * <p>getEncryptableProperties.</p>
     *
     * @return a {@link org.jasypt.properties.EncryptableProperties} object
     */
    public EncryptableProperties getEncryptableProperties() {
        return new EncryptableProperties(encryptor);
    }
}
