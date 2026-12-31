package com.ulisesbocchio.jasyptspringboot.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

/**
 * {@link SaltGenerator} backed by a fixed byte array that is not embedded in ciphertext output.
 * @since 6.2.0
 */
public final class FixedByteArraySaltGenerator implements SaltGenerator {

    private final byte[] salt;

    /**
     * Creates a generator from raw salt bytes.
     *
     * @param salt fixed salt bytes (defensively copied)
     */
    public FixedByteArraySaltGenerator(byte[] salt) {
        Objects.requireNonNull(salt, "Salt bytes cannot be null");
        this.salt = salt.clone();
    }

    /**
     * Creates a generator from a UTF-8 string.
     *
     * @param salt fixed salt string
     * @return fixed salt generator
     */
    public static FixedByteArraySaltGenerator fromUtf8(String salt) {
        Objects.requireNonNull(salt, "Salt string cannot be null");
        return new FixedByteArraySaltGenerator(salt.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Creates a generator from a Base64-encoded salt string.
     *
     * @param base64Salt Base64-encoded fixed salt
     * @return fixed salt generator
     */
    public static FixedByteArraySaltGenerator fromBase64(String base64Salt) {
        Objects.requireNonNull(base64Salt, "Base64 salt cannot be null");
        return new FixedByteArraySaltGenerator(Base64.getDecoder().decode(base64Salt));
    }

    @Override
    public byte[] generateSalt(int lengthBytes) {
        if (lengthBytes < 0) {
            throw new IllegalArgumentException("Salt length must be non-negative");
        }
        if (salt.length < lengthBytes) {
            throw new EncryptionException("Fixed salt length (" + salt.length
                    + " bytes) is shorter than required (" + lengthBytes + " bytes)");
        }
        return Arrays.copyOf(salt, lengthBytes);
    }

    @Override
    public boolean includePlainSaltInEncryptionResults() {
        return false;
    }
}
