package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;

import java.util.Objects;

/**
 * Bidirectional adapters between the library-owned {@code com.ulisesbocchio.jasyptspringboot.crypto} SPI
 * and legacy {@code org.jasypt} interfaces, including exception translation.
 */
public final class EncryptorAdapters {

    private EncryptorAdapters() {
    }

    /**
     * Adapts a library-owned {@link com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor} to
     * {@link org.jasypt.encryption.StringEncryptor}, translating {@link EncryptionException} into
     * {@link EncryptionOperationNotPossibleException}.
     *
     * @param encryptor library-owned encryptor
     * @return Jasypt-compatible adapter
     */
    public static org.jasypt.encryption.StringEncryptor toJasypt(
            com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor encryptor) {
        Objects.requireNonNull(encryptor, "Encryptor cannot be null");
        if (encryptor instanceof org.jasypt.encryption.StringEncryptor legacy) {
            return legacy;
        }
        return new org.jasypt.encryption.StringEncryptor() {
            @Override
            public String encrypt(String message) {
                try {
                    return encryptor.encrypt(message);
                } catch (EncryptionException e) {
                    throw toJasyptException(e);
                }
            }

            @Override
            public String decrypt(String encryptedMessage) {
                try {
                    return encryptor.decrypt(encryptedMessage);
                } catch (EncryptionException e) {
                    throw toJasyptException(e);
                }
            }
        };
    }

    /**
     * Adapts a legacy {@link org.jasypt.encryption.StringEncryptor} to
     * {@link com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor}, translating
     * {@link EncryptionOperationNotPossibleException} into {@link EncryptionException}.
     *
     * @param encryptor legacy Jasypt encryptor
     * @return library-owned SPI adapter
     */
    public static com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor fromJasypt(
            org.jasypt.encryption.StringEncryptor encryptor) {
        Objects.requireNonNull(encryptor, "Encryptor cannot be null");
        if (encryptor instanceof com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor nativeEncryptor) {
            return nativeEncryptor;
        }
        return new com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor() {
            @Override
            public String encrypt(String message) {
                try {
                    return encryptor.encrypt(message);
                } catch (EncryptionOperationNotPossibleException e) {
                    throw new EncryptionException(e.getMessage(), e);
                }
            }

            @Override
            public String decrypt(String encryptedMessage) {
                try {
                    return encryptor.decrypt(encryptedMessage);
                } catch (EncryptionOperationNotPossibleException e) {
                    throw new EncryptionException(e.getMessage(), e);
                }
            }
        };
    }

    /**
     * Adapts a legacy {@link org.jasypt.salt.SaltGenerator} to
     * {@link com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator}.
     *
     * @param saltGenerator legacy Jasypt salt generator
     * @return library-owned salt generator
     */
    public static com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator toCryptoSaltGenerator(
            org.jasypt.salt.SaltGenerator saltGenerator) {
        Objects.requireNonNull(saltGenerator, "SaltGenerator cannot be null");
        if (saltGenerator instanceof com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator nativeGenerator) {
            return nativeGenerator;
        }
        return new com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator() {
            @Override
            public byte[] generateSalt(int lengthBytes) {
                return saltGenerator.generateSalt(lengthBytes);
            }

            @Override
            public boolean includePlainSaltInEncryptionResults() {
                return saltGenerator.includePlainSaltInEncryptionResults();
            }
        };
    }

    /**
     * Adapts a legacy {@link org.jasypt.iv.IvGenerator} to
     * {@link com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator}.
     *
     * @param ivGenerator legacy Jasypt IV generator
     * @return library-owned IV generator
     */
    public static com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator toCryptoIvGenerator(
            org.jasypt.iv.IvGenerator ivGenerator) {
        Objects.requireNonNull(ivGenerator, "IvGenerator cannot be null");
        if (ivGenerator instanceof com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator nativeGenerator) {
            return nativeGenerator;
        }
        return new com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator() {
            @Override
            public byte[] generateIv(int lengthBytes) {
                return ivGenerator.generateIv(lengthBytes);
            }

            @Override
            public boolean includePlainIvInEncryptionResults() {
                return ivGenerator.includePlainIvInEncryptionResults();
            }
        };
    }

    private static EncryptionOperationNotPossibleException toJasyptException(EncryptionException e) {
        EncryptionOperationNotPossibleException translated = e.getMessage() != null
                ? new EncryptionOperationNotPossibleException(e.getMessage())
                : new EncryptionOperationNotPossibleException();
        translated.initCause(e);
        return translated;
    }
}
