package com.ulisesbocchio.jasyptspringboot.encryptor;

import org.jasypt.salt.SaltGenerator;

import java.security.SecureRandom;

/**
 * {@link org.jasypt.salt.SaltGenerator} that takes its bytes from the platform's default
 * {@link java.security.SecureRandom}, without asking for a specific algorithm.
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
public class SecureRandomSaltGenerator implements SaltGenerator {

    private final SecureRandom random = new SecureRandom();

    /** {@inheritDoc} */
    @Override
    public byte[] generateSalt(int lengthBytes) {
        byte[] salt = new byte[lengthBytes];
        random.nextBytes(salt);
        return salt;
    }

    /** {@inheritDoc} */
    @Override
    public boolean includePlainSaltInEncryptionResults() {
        return true;
    }
}
