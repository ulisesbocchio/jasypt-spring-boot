package com.ulisesbocchio.jasyptmavenplugin;

import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Encryptors for the tests, built the way the plugin builds them, so a test can check independently what a goal
 * wrote.
 */
public final class TestEncryptors {

    private TestEncryptors() {
    }

    /** The encryptor a goal gets when only <code>jasypt.encryptor.password</code> is set. */
    public static StringEncryptor withPassword(String password) {
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        properties.setPassword(password);
        return new StringEncryptorBuilder(properties, "jasypt.encryptor").build();
    }

    /** The encryptor jasypt-spring-boot 2.x built by default, which is what the upgrade goal reads. */
    public static StringEncryptor withVersion2Defaults(String password) {
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        properties.setPassword(password);
        properties.setAlgorithm("PBEWithMD5AndDES");
        properties.setKeyObtentionIterations("1000");
        properties.setPoolSize("1");
        properties.setSaltGeneratorClassname("org.jasypt.salt.RandomSaltGenerator");
        properties.setIvGeneratorClassname("org.jasypt.iv.NoIvGenerator");
        properties.setStringOutputType("base64");
        return new StringEncryptorBuilder(properties, "jasypt.encryptor").build();
    }

    /**
     * <code>plain</code> encrypted by <code>writer</code>, in a form that <code>reader</code>, which has another
     * password or other settings, is sure to reject.
     * <p>
     * <code>writer.encrypt(plain)</code> alone is not enough for a test that expects a failure. The default algorithm
     * is AES in CBC mode with PKCS#5 padding and has no integrity check, so with the wrong key about one value in 256
     * happens to end in valid padding and decrypts to garbage without an error. Such a test would fail once in a few
     * hundred runs. Decrypting a given value is deterministic, so a value that was rejected once is rejected always.
     */
    public static String rejectedBy(StringEncryptor reader, StringEncryptor writer, String plain) {
        for (int attempt = 0; attempt < 100; attempt++) {
            String encrypted = writer.encrypt(plain);
            try {
                reader.decrypt(encrypted);
            } catch (EncryptionOperationNotPossibleException rejected) {
                return encrypted;
            }
        }
        throw new IllegalStateException("the reader decrypts what the writer encrypts; do they have the same settings?");
    }

    /**
     * Not encryption at all: Base64 with a key marker, so that tests of the text handling can state the exact
     * expected output.
     */
    public static StringEncryptor reversible(String key) {
        return new StringEncryptor() {
            @Override
            public String encrypt(String message) {
                return Base64.getEncoder().encodeToString((key + ":" + message).getBytes(StandardCharsets.UTF_8));
            }

            @Override
            public String decrypt(String encryptedMessage) {
                String decoded = new String(Base64.getDecoder().decode(encryptedMessage), StandardCharsets.UTF_8);
                if (!decoded.startsWith(key + ":")) {
                    throw new EncryptionOperationNotPossibleException();
                }
                return decoded.substring(key.length() + 1);
            }
        };
    }

    /** The values of all <code>ENC(...)</code> placeholders in the text, in order. */
    public static List<String> encryptedValues(String text) {
        List<String> values = new ArrayList<>();
        Matcher matcher = Pattern.compile("ENC\\(([^)]*)\\)").matcher(text);
        while (matcher.find()) {
            values.add(matcher.group(1));
        }
        return values;
    }
}
