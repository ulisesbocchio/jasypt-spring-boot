package com.ulisesbocchio.jasyptspringboot.encryptor;

import lombok.SneakyThrows;
import org.jasypt.encryption.pbe.PBEByteEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.jasypt.salt.SaltGenerator;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.PBEParameterSpec;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.util.Arrays;

/**
 * <p>SimplePBEByteEncryptor class.</p>
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
public class SimplePBEByteEncryptor implements PBEByteEncryptor {

    private String password = null;
    private SaltGenerator saltGenerator = null;
    private int iterations;
    private String algorithm = null;
    private int maxDecryptionIterations = 1_000_000;

    /** {@inheritDoc} */
    @Override
    @SneakyThrows
    public byte[] encrypt(byte[] message) {
        if (iterations <= 0) {
            throw new IllegalStateException("Encryption iterations must be positive");
        }
        if (iterations > maxDecryptionIterations) {
            throw new IllegalStateException("Encryption iterations exceed the maximum decryption iterations");
        }
        // create Key
        final SecretKeyFactory factory = SecretKeyFactory.getInstance(algorithm);
        byte[] salt = saltGenerator.generateSalt(8);
        final PBEKeySpec keySpec = new PBEKeySpec(password.toCharArray(), salt, iterations);
        final SecretKey key;
        try {
            key = factory.generateSecret(keySpec);
        } finally {
            keySpec.clearPassword();
        }

        // Build cipher with explicit configured salt and iterations.
        final Cipher cipherEncrypt = Cipher.getInstance(algorithm);
        cipherEncrypt.init(Cipher.ENCRYPT_MODE, key, new PBEParameterSpec(salt, iterations));

        // Save parameters and verify the provider preserved them.
        AlgorithmParameters algorithmParameters = cipherEncrypt.getParameters();
        if (algorithmParameters == null) {
            throw new IllegalStateException("Provider did not return PBE parameters");
        }
        PBEParameterSpec actual = algorithmParameters.getParameterSpec(PBEParameterSpec.class);
        if (actual.getIterationCount() != iterations || !Arrays.equals(actual.getSalt(), salt)) {
            throw new IllegalStateException("Provider did not preserve the configured PBE parameters");
        }
        byte[] params = algorithmParameters.getEncoded();
        if (params.length == 0 || params.length > 255) {
            throw new IllegalStateException("PBE parameters cannot be represented in the ciphertext");
        }

        // Encrypted message
        byte[] encryptedMessage = cipherEncrypt.doFinal(message);

        return ByteBuffer
                .allocate(1 + params.length + encryptedMessage.length)
                .put((byte) params.length)
                .put(params)
                .put(encryptedMessage)
                .array();
    }

    /** {@inheritDoc} */
    @Override
    public byte[] decrypt(byte[] encryptedMessage) {
        if (encryptedMessage == null || encryptedMessage.length < 2) {
            throw decryptionFailure("Invalid PBE ciphertext", null);
        }
        int paramsLength = Byte.toUnsignedInt(encryptedMessage[0]);
        if (paramsLength == 0 || paramsLength > encryptedMessage.length - 1) {
            throw decryptionFailure("Invalid PBE ciphertext parameters", null);
        }
        byte[] params = Arrays.copyOfRange(encryptedMessage, 1, 1 + paramsLength);

        try {
            // Inspect untrusted parameters before creating keys or initializing the cipher.
            AlgorithmParameters algorithmParameters = AlgorithmParameters.getInstance(algorithm);
            algorithmParameters.init(params);
            PBEParameterSpec parameterSpec = algorithmParameters.getParameterSpec(PBEParameterSpec.class);
            int decryptionIterations = parameterSpec.getIterationCount();
            if (decryptionIterations <= 0 || decryptionIterations > maxDecryptionIterations) {
                throw decryptionFailure("PBE iteration count outside the allowed decryption range", null);
            }

            final SecretKeyFactory factory = SecretKeyFactory.getInstance(algorithm);
            final PBEKeySpec keySpec = new PBEKeySpec(password.toCharArray());
            final SecretKey key;
            try {
                key = factory.generateSecret(keySpec);
            } finally {
                keySpec.clearPassword();
            }

            final Cipher cipherDecrypt = Cipher.getInstance(algorithm);
            cipherDecrypt.init(Cipher.DECRYPT_MODE, key, algorithmParameters);
            int offset = paramsLength + 1;
            int bodyLength = encryptedMessage.length - offset;
            if (bodyLength == 0 && cipherDecrypt.getBlockSize() > 0) {
                throw decryptionFailure("Invalid PBE ciphertext body", null);
            }
            return cipherDecrypt.doFinal(encryptedMessage, offset, bodyLength);
        } catch (EncryptionOperationNotPossibleException e) {
            throw e;
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
            throw decryptionFailure("PBE decryption failed", e);
        }
    }

    private static EncryptionOperationNotPossibleException decryptionFailure(String message, Throwable cause) {
        EncryptionOperationNotPossibleException exception = new EncryptionOperationNotPossibleException(message);
        if (cause != null) {
            exception.initCause(cause);
        }
        return exception;
    }

    /** {@inheritDoc} */
    @Override
    public void setPassword(String password) {
        this.password = password;
    }

    /**
     * <p>Setter for the field <code>saltGenerator</code>.</p>
     *
     * @param saltGenerator a {@link org.jasypt.salt.SaltGenerator} object
     */
    public void setSaltGenerator(SaltGenerator saltGenerator) {
        this.saltGenerator = saltGenerator;
    }

    /**
     * <p>Setter for the field <code>iterations</code>.</p>
     *
     * @param iterations a int
     */
    public void setIterations(int iterations) {
        this.iterations = iterations;
    }

    /**
     * Sets the maximum iteration count accepted from ciphertext. The default is
     * 1,000,000. Encryption also requires its configured iteration count not to
     * exceed this limit.
     *
     * @param maxDecryptionIterations positive maximum accepted iteration count
     */
    public void setMaxDecryptionIterations(int maxDecryptionIterations) {
        if (maxDecryptionIterations <= 0) {
            throw new IllegalArgumentException("Maximum decryption iterations must be positive");
        }
        this.maxDecryptionIterations = maxDecryptionIterations;
    }

    /**
     * Returns the maximum iteration count accepted from ciphertext.
     *
     * @return the maximum accepted decryption iteration count
     */
    public int getMaxDecryptionIterations() {
        return maxDecryptionIterations;
    }

    /**
     * <p>Setter for the field <code>algorithm</code>.</p>
     *
     * @param algorithm a {@link java.lang.String} object
     */
    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }
}
