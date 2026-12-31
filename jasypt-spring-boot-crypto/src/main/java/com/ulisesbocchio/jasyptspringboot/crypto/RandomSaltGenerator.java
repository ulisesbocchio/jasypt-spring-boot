package com.ulisesbocchio.jasyptspringboot.crypto;

import java.security.SecureRandom;

/**
 * {@link SaltGenerator} backed by a lazily initialized {@link SecureRandom} instance.
 * Lazy initialization avoids capturing entropy state during GraalVM native-image build time.
 * @since 6.2.0
 */
public final class RandomSaltGenerator implements SaltGenerator {

    private static final class SecureRandomHolder {
        private static final SecureRandom INSTANCE = new SecureRandom();
    }

    @Override
    public byte[] generateSalt(int lengthBytes) {
        if (lengthBytes < 0) {
            throw new IllegalArgumentException("Salt length must be non-negative");
        }
        byte[] salt = new byte[lengthBytes];
        SecureRandomHolder.INSTANCE.nextBytes(salt);
        return salt;
    }

    @Override
    public boolean includePlainSaltInEncryptionResults() {
        return true;
    }
}
