package com.ulisesbocchio.jasyptspringboot.encryptor;

import org.jasypt.salt.SaltGenerator;

import java.security.SecureRandom;

/**
 * Salt generator that takes its bytes from the platform's default {@link java.security.SecureRandom},
 * implementing both {@link org.jasypt.salt.SaltGenerator} and
 * {@link com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator}.
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
public class SecureRandomSaltGenerator implements SaltGenerator, com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator {

    private static final class SecureRandomHolder {
        private static final SecureRandom INSTANCE = new SecureRandom();
    }

    /** {@inheritDoc} */
    @Override
    public byte[] generateSalt(int lengthBytes) {
        byte[] salt = new byte[lengthBytes];
        SecureRandomHolder.INSTANCE.nextBytes(salt);
        return salt;
    }

    /** {@inheritDoc} */
    @Override
    public boolean includePlainSaltInEncryptionResults() {
        return true;
    }
}
