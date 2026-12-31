package com.ulisesbocchio.jasyptspringboot.crypto;

import java.security.SecureRandom;

/**
 * {@link IvGenerator} backed by a lazily initialized {@link SecureRandom} instance.
 * Lazy initialization avoids capturing entropy state during GraalVM native-image build time.
 * @since 6.2.0
 */
public final class RandomIvGenerator implements IvGenerator {

    private static final class SecureRandomHolder {
        private static final SecureRandom INSTANCE = new SecureRandom();
    }

    @Override
    public byte[] generateIv(int lengthBytes) {
        if (lengthBytes < 0) {
            throw new IllegalArgumentException("IV length must be non-negative");
        }
        byte[] iv = new byte[lengthBytes];
        SecureRandomHolder.INSTANCE.nextBytes(iv);
        return iv;
    }

    @Override
    public boolean includePlainIvInEncryptionResults() {
        return true;
    }
}
