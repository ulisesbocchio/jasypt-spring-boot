package com.ulisesbocchio.jasyptspringboot.encryptor;

import org.jasypt.iv.IvGenerator;

import java.security.SecureRandom;

/**
 * IV generator that uses the platform's default {@link SecureRandom} implementation,
 * implementing both {@link org.jasypt.iv.IvGenerator} and
 * {@link com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator}.
 */
public class SecureRandomIvGenerator implements IvGenerator, com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator {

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
