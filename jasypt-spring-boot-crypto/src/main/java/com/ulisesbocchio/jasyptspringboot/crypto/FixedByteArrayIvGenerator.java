package com.ulisesbocchio.jasyptspringboot.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

/**
 * {@link IvGenerator} backed by a fixed byte array that is not embedded in ciphertext output.
 * @since 6.2.0
 */
public final class FixedByteArrayIvGenerator implements IvGenerator {

    private final byte[] iv;

    /**
     * Creates a generator from raw IV bytes.
     *
     * @param iv fixed IV bytes (defensively copied)
     */
    public FixedByteArrayIvGenerator(byte[] iv) {
        Objects.requireNonNull(iv, "IV bytes cannot be null");
        this.iv = iv.clone();
    }

    /**
     * Creates a generator from a UTF-8 string.
     *
     * @param iv fixed IV string
     * @return fixed IV generator
     */
    public static FixedByteArrayIvGenerator fromUtf8(String iv) {
        Objects.requireNonNull(iv, "IV string cannot be null");
        return new FixedByteArrayIvGenerator(iv.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Creates a generator from a Base64-encoded IV string.
     *
     * @param base64Iv Base64-encoded fixed IV
     * @return fixed IV generator
     */
    public static FixedByteArrayIvGenerator fromBase64(String base64Iv) {
        Objects.requireNonNull(base64Iv, "Base64 IV cannot be null");
        return new FixedByteArrayIvGenerator(Base64.getDecoder().decode(base64Iv));
    }

    @Override
    public byte[] generateIv(int lengthBytes) {
        if (lengthBytes < 0) {
            throw new IllegalArgumentException("IV length must be non-negative");
        }
        if (iv.length < lengthBytes) {
            throw new EncryptionException("Fixed IV length (" + iv.length
                    + " bytes) is shorter than required (" + lengthBytes + " bytes)");
        }
        return Arrays.copyOf(iv, lengthBytes);
    }

    @Override
    public boolean includePlainIvInEncryptionResults() {
        return false;
    }
}
