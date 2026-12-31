package com.ulisesbocchio.jasyptspringboot.compat;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;

import java.util.Objects;

/**
 * Bidirectional adapters between {@code com.ulisesbocchio.jasyptspringboot.crypto} and legacy
 * {@code org.jasypt} interfaces, with exception translation in both directions.
 * @since 7.0.0
 */
public final class JasyptCompatAdapters {

    private JasyptCompatAdapters() {
    }

    /**
     * Adapts a legacy {@link org.jasypt.encryption.StringEncryptor} to {@link StringEncryptor},
     * translating {@link EncryptionOperationNotPossibleException} into {@link EncryptionException}.
     *
     * @param encryptor legacy Jasypt encryptor
     * @return library-owned SPI adapter
     */
    public static StringEncryptor fromJasypt(org.jasypt.encryption.StringEncryptor encryptor) {
        Objects.requireNonNull(encryptor, "Encryptor cannot be null");
        if (encryptor instanceof StringEncryptor nativeEncryptor) {
            return nativeEncryptor;
        }
        return new StringEncryptor() {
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
     * Adapts a library-owned {@link StringEncryptor} to {@link org.jasypt.encryption.StringEncryptor},
     * translating {@link EncryptionException} into {@link EncryptionOperationNotPossibleException}.
     *
     * @param encryptor library-owned encryptor
     * @return legacy Jasypt adapter
     */
    public static org.jasypt.encryption.StringEncryptor toJasypt(StringEncryptor encryptor) {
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
     * Adapts a legacy {@link org.jasypt.salt.SaltGenerator} to {@link SaltGenerator}.
     *
     * @param saltGenerator legacy Jasypt salt generator
     * @return library-owned salt generator
     */
    public static SaltGenerator toCryptoSaltGenerator(org.jasypt.salt.SaltGenerator saltGenerator) {
        Objects.requireNonNull(saltGenerator, "SaltGenerator cannot be null");
        if (saltGenerator instanceof SaltGenerator nativeGenerator) {
            return nativeGenerator;
        }
        return new SaltGenerator() {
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
     * Adapts a legacy {@link org.jasypt.iv.IvGenerator} to {@link IvGenerator}.
     *
     * @param ivGenerator legacy Jasypt IV generator
     * @return library-owned IV generator
     */
    public static IvGenerator toCryptoIvGenerator(org.jasypt.iv.IvGenerator ivGenerator) {
        Objects.requireNonNull(ivGenerator, "IvGenerator cannot be null");
        if (ivGenerator instanceof IvGenerator nativeGenerator) {
            return nativeGenerator;
        }
        return new IvGenerator() {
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
        EncryptionOperationNotPossibleException translated = new EncryptionOperationNotPossibleException(e.getMessage());
        translated.initCause(e);
        return translated;
    }
}
