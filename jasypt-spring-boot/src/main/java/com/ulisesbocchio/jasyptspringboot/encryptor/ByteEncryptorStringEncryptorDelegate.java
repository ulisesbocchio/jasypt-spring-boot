package com.ulisesbocchio.jasyptspringboot.encryptor;

import lombok.SneakyThrows;
import org.jasypt.encryption.ByteEncryptor;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * String Encryptor that delegates always to a {@link org.jasypt.encryption.ByteEncryptor} and converts results to/from Base64 for string
 * representation.
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
public class ByteEncryptorStringEncryptorDelegate implements StringEncryptor {
    private final ByteEncryptor delegate;

    /**
     * <p>Constructor for ByteEncryptorStringEncryptorDelegate.</p>
     *
     * @param delegate a {@link org.jasypt.encryption.ByteEncryptor} object
     */
    public ByteEncryptorStringEncryptorDelegate(ByteEncryptor delegate) {
        this.delegate = delegate;
    }

    /** {@inheritDoc} */
    @Override
    @SneakyThrows
    public String encrypt(String message) {
        return Base64.getEncoder().encodeToString(delegate.encrypt(message.getBytes(StandardCharsets.UTF_8)));
    }

    /** {@inheritDoc} */
    @Override
    public String decrypt(String encryptedMessage) {
        if (encryptedMessage == null) {
            throw new EncryptionOperationNotPossibleException("Encrypted value cannot be null");
        }
        final byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(stripAsciiWhitespace(encryptedMessage));
        } catch (IllegalArgumentException e) {
            EncryptionOperationNotPossibleException failure = new EncryptionOperationNotPossibleException("Invalid Base64 ciphertext");
            failure.initCause(e);
            throw failure;
        }
        return new String(delegate.decrypt(decoded), StandardCharsets.UTF_8);
    }

    private static String stripAsciiWhitespace(String input) {
        int len = input.length();
        StringBuilder sb = null;
        for (int i = 0; i < len; i++) {
            char c = input.charAt(i);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                if (sb == null) {
                    sb = new StringBuilder(len);
                    sb.append(input, 0, i);
                }
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb == null ? input : sb.toString();
    }
}
