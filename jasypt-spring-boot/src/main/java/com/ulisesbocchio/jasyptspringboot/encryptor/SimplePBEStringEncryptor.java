package com.ulisesbocchio.jasyptspringboot.encryptor;

import lombok.SneakyThrows;
import org.jasypt.encryption.pbe.PBEByteEncryptor;
import org.jasypt.encryption.pbe.PBEStringEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * <p>SimplePBEStringEncryptor class.</p>
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
public class SimplePBEStringEncryptor implements PBEStringEncryptor {

    private final PBEByteEncryptor delegate;

    /**
     * <p>Constructor for SimplePBEStringEncryptor.</p>
     *
     * @param delegate a {@link org.jasypt.encryption.pbe.PBEByteEncryptor} object
     */
    public SimplePBEStringEncryptor(PBEByteEncryptor delegate) {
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
            decoded = Base64.getDecoder().decode(encryptedMessage);
        } catch (IllegalArgumentException e) {
            EncryptionOperationNotPossibleException failure = new EncryptionOperationNotPossibleException("Invalid Base64 ciphertext");
            failure.initCause(e);
            throw failure;
        }
        return new String(delegate.decrypt(decoded), StandardCharsets.UTF_8);
    }

    /** {@inheritDoc} */
    @Override
    @SneakyThrows
    public void setPassword(String password) {
        throw new IllegalAccessException("Not Implemented, use delegate");
    }
}
