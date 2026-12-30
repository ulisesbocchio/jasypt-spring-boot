package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator;

import java.security.SecureRandom;

/**
 * IV generator that uses the platform's default {@link SecureRandom} implementation.
 */
public class SecureRandomIvGenerator implements IvGenerator {

    private static final class SecureRandomHolder {
        private static final SecureRandom INSTANCE = new SecureRandom();
    }

    /** {@inheritDoc} */
    @Override
    public byte[] generateIv(int lengthBytes) {
        byte[] iv = new byte[lengthBytes];
        SecureRandomHolder.INSTANCE.nextBytes(iv);
        return iv;
    }

    /** {@inheritDoc} */
    @Override
    public boolean includePlainIvInEncryptionResults() {
        return true;
    }
}
