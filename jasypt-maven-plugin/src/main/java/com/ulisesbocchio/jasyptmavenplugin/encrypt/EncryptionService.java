package com.ulisesbocchio.jasyptmavenplugin.encrypt;

import lombok.extern.slf4j.Slf4j;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.jasypt.properties.EncryptableProperties;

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
     * Like {@link #firstSuffixPattern(String, String)}, except that a placeholder that closes its line may contain
     * the suffix: in <code>password=DEC(aaa)bbb)</code> the value is <code>aaa)bbb</code>. "Closes its line" means the
     * suffix is followed by nothing but an optional closing quote and blanks, or by a <code>#</code> comment. The
     * value found that way never spans lines and never contains a prefix, so several placeholders on one line and
     * multi-line placeholders are still read as before.
     */
    private static Pattern lineClosingPattern(final String prefix, final String suffix, final String otherPrefix) {
        String quotedPrefix = Pattern.quote(prefix);
        String quotedSuffix = Pattern.quote(suffix);
        String anyPrefix = otherPrefix.isEmpty() ? quotedPrefix : quotedPrefix + "|" + Pattern.quote(otherPrefix);
        String valueOnOneLine = "((?:(?!" + anyPrefix + ")[^\\r\\n])*?)";
        String closesTheLine = "(?=[\"']?[ \\t]*(?:[\\r\\n]|\\z)|[ \\t]+#)";
        return Pattern.compile(
                quotedPrefix + "(?:" + valueOnOneLine + quotedSuffix + closesTheLine + "|(.*?)" + quotedSuffix + ")",
                DOTALL);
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
     * Encrypt all placeholders in the input. A placeholder that closes its line may contain the suffix, see the
     * plugin README for the exact rule.
     *
     * @param input the string to scan for placeholders and encrypt
     * @return the input with encrypted placeholders.
     * @param encryptPrefix a {@link java.lang.String} object
     * @param encryptSuffix a {@link java.lang.String} object
     * @param decryptPrefix a {@link java.lang.String} object
     * @param decryptSuffix a {@link java.lang.String} object
     */
    public String encrypt(final String input, String encryptPrefix, String encryptSuffix, String decryptPrefix, String decryptSuffix) {
        return replaceAll(input, lineClosingPattern(decryptPrefix, decryptSuffix, encryptPrefix), encryptPrefix, encryptSuffix, encryptor::encrypt);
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
