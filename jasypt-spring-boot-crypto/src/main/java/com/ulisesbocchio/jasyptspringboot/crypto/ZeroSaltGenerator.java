package com.ulisesbocchio.jasyptspringboot.crypto;

/**
 * {@link SaltGenerator} that returns all-zero salt bytes and does not prepend the salt to ciphertexts.
 * Provided strictly for legacy decryption compatibility.
 * @since 6.2.0
 */
public final class ZeroSaltGenerator implements SaltGenerator {

    @Override
    public byte[] generateSalt(int lengthBytes) {
        if (lengthBytes < 0) {
            throw new IllegalArgumentException("Salt length must be non-negative");
        }
        return new byte[lengthBytes];
    }

    @Override
    public boolean includePlainSaltInEncryptionResults() {
        return false;
    }
}
