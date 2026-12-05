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
     * A placeholder ends at the first suffix that follows its prefix, whatever comes after it. A value can therefore
     * not contain the suffix.
     */
    private static Pattern firstSuffixPattern(final String prefix, final String suffix) {
        return Pattern.compile(Pattern.quote(prefix) + "(.*?)" + Pattern.quote(suffix), DOTALL);
    }

    /**
     * Replace every placeholder found by the pattern in the templateText, according to the replacer.
     *
     * @param templateText the template
     * @param pattern      finds the placeholders; the value is the first capturing group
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
        while (matcher.find()) {
            String matched = matcher.group(1);
            replacement = targetPrefix + mutator.apply(matched) + targetSuffix;
            log.debug("Converting value {} to {}", matched, replacement);
            matcher.appendReplacement(result, "");
            result.append(replacement);
        }
        matcher.appendTail(result);
        return result.toString();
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
        return replaceAll(input, firstSuffixPattern(decryptPrefix, decryptSuffix), encryptPrefix, encryptSuffix, encryptor::encrypt);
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
