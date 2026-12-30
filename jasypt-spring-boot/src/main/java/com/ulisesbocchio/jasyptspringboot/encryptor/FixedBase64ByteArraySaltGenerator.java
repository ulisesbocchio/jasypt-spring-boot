package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator;

import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

/**
 * Fixed-byte {@link SaltGenerator} initialized from a Base64-encoded salt string.
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
public class FixedBase64ByteArraySaltGenerator implements SaltGenerator {

    private final byte[] salt;

    /**
     * <p>Constructor for FixedBase64ByteArraySaltGenerator.</p>
     *
     * @param base64Salt a {@link java.lang.String} object
     */
    public FixedBase64ByteArraySaltGenerator(String base64Salt) {
        Objects.requireNonNull(base64Salt, "Base64 salt cannot be null");
        this.salt = Base64.getDecoder().decode(base64Salt.trim());
        if (this.salt.length == 0) {
            throw new IllegalArgumentException("Decoded salt must not be empty");
        }
    }

    /** {@inheritDoc} */
    @Override
    public byte[] generateSalt(int lengthBytes) {
        if (lengthBytes <= 0) {
            throw new IllegalArgumentException("Salt length must be positive");
        }
        if (this.salt.length < lengthBytes) {
            throw new IllegalArgumentException("Configured fixed salt (" + this.salt.length
                    + " bytes) is shorter than requested length (" + lengthBytes + " bytes)");
        }
        return Arrays.copyOf(this.salt, lengthBytes);
    }

    /** {@inheritDoc} */
    @Override
    public boolean includePlainSaltInEncryptionResults() {
        return false;
    }
}
