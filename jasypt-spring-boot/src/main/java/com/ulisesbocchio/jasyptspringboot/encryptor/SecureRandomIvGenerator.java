package com.ulisesbocchio.jasyptspringboot.encryptor;

import org.jasypt.iv.IvGenerator;

import java.security.SecureRandom;

/**
 * {@link IvGenerator} that uses the platform's default {@link SecureRandom} implementation.
 */
public class SecureRandomIvGenerator implements IvGenerator {

    private final SecureRandom random = new SecureRandom();

    /** {@inheritDoc} */
    @Override
    public byte[] generateIv(int lengthBytes) {
        byte[] iv = new byte[lengthBytes];
        random.nextBytes(iv);
        return iv;
    }

    /** {@inheritDoc} */
    @Override
    public boolean includePlainIvInEncryptionResults() {
        return true;
    }
}
