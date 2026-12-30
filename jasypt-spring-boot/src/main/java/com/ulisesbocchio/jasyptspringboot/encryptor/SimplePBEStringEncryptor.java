package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.crypto.ByteEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import lombok.SneakyThrows;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * <p>SimplePBEStringEncryptor class.</p>
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
public class SimplePBEStringEncryptor implements StringEncryptor {

    private final ByteEncryptor delegate;

    /**
     * <p>Constructor for SimplePBEStringEncryptor.</p>
     *
     * @param delegate a {@link ByteEncryptor} object
     */
    public SimplePBEStringEncryptor(ByteEncryptor delegate) {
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
            throw new EncryptionException("Encrypted value cannot be null");
        }
        final byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(encryptedMessage);
        } catch (IllegalArgumentException e) {
            throw new EncryptionException("Invalid Base64 ciphertext", e);
        }
        return new String(delegate.decrypt(decoded), StandardCharsets.UTF_8);
    }

    @SneakyThrows
    public void setPassword(String password) {
        throw new IllegalAccessException("Not Implemented, use delegate");
    }
}
