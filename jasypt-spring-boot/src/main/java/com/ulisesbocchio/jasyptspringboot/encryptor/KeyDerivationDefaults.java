package com.ulisesbocchio.jasyptspringboot.encryptor;

import java.util.Locale;

/**
 * Default iteration counts for password-based key derivation.
 * <p>
 * The values are the OWASP Password Storage Cheat Sheet recommendations for PBKDF2: 210,000 iterations with
 * HMAC-SHA512 and 600,000 with HMAC-SHA256. Both cost an attacker about the same per guess, which is why the
 * default depends on the hash the algorithm uses.
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
public final class KeyDerivationDefaults {

    /** Default for algorithms that derive the key with HMAC-SHA512, such as {@code PBEWITHHMACSHA512ANDAES_256}. */
    public static final int HMAC_SHA512_ITERATIONS = 210_000;

    /** Default for {@code PBKDF2WithHmacSHA256} and for every algorithm that is not based on HMAC-SHA512. */
    public static final int HMAC_SHA256_ITERATIONS = 600_000;

    /** The default of every version before 5.0. Only meant for reading values encrypted by those versions. */
    public static final int LEGACY_ITERATIONS = 1000;

    private KeyDerivationDefaults() {
    }

    /**
     * Default number of iterations for a key derivation or password-based encryption algorithm.
     *
     * @param algorithm a JCA algorithm name, for instance {@code PBEWITHHMACSHA512ANDAES_256} or
     *                  {@code PBKDF2WithHmacSHA256}
     * @return {@link #HMAC_SHA512_ITERATIONS} when the name refers to SHA-512, otherwise {@link #HMAC_SHA256_ITERATIONS}
     */
    public static int iterationsFor(String algorithm) {
        String normalized = algorithm == null ? "" : algorithm.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        return normalized.contains("SHA512") ? HMAC_SHA512_ITERATIONS : HMAC_SHA256_ITERATIONS;
    }
}
