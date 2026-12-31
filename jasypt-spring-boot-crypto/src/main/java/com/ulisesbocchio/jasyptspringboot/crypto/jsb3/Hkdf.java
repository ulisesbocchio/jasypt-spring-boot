package com.ulisesbocchio.jasyptspringboot.crypto.jsb3;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;
import java.security.Provider;
import java.util.Arrays;

/**
 * Pure-JDK 17 RFC 5869 HKDF implementation supporting {@code HmacSHA256} and {@code HmacSHA384} with zero external
 * dependencies (identical output to JEP 510 {@code HKDF-SHA256} / {@code HKDF-SHA384}).
 *
 * @since 7.2.0
 */
public final class Hkdf {

    public static final String HMAC_SHA256 = "HmacSHA256";
    public static final String HMAC_SHA384 = "HmacSHA384";

    private Hkdf() {
    }

    /**
     * RFC 5869 {@code HKDF-Extract(salt, IKM)}.
     *
     * @param hmacAlgorithm {@code HmacSHA256} or {@code HmacSHA384}
     * @param salt          optional salt (when {@code null} or empty, defaults to {@code HashLen} zero bytes)
     * @param ikm           input keying material
     * @param provider      optional JCA provider (may be {@code null})
     * @return pseudorandom key (PRK)
     */
    public static byte[] extract(String hmacAlgorithm, byte[] salt, byte[] ikm, Provider provider) {
        if (ikm == null || ikm.length == 0) {
            throw new IllegalArgumentException("HKDF IKM must not be null or empty");
        }
        try {
            Mac mac = getMac(hmacAlgorithm, provider);
            byte[] effectiveSalt = (salt == null || salt.length == 0) ? new byte[mac.getMacLength()] : salt;
            mac.init(new SecretKeySpec(effectiveSalt, hmacAlgorithm));
            return mac.doFinal(ikm);
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("HKDF-Extract failed for " + hmacAlgorithm, e);
        }
    }

    /**
     * RFC 5869 {@code HKDF-Expand(PRK, info, L)}.
     *
     * @param hmacAlgorithm {@code HmacSHA256} or {@code HmacSHA384}
     * @param prk           pseudorandom key from {@link #extract}
     * @param info          optional context / domain-separation info
     * @param length        desired output keying material length in bytes
     * @param provider      optional JCA provider (may be {@code null})
     * @return output keying material of {@code length} bytes
     */
    public static byte[] expand(String hmacAlgorithm, byte[] prk, byte[] info, int length, Provider provider) {
        if (prk == null || prk.length == 0) {
            throw new IllegalArgumentException("HKDF PRK must not be null or empty");
        }
        if (length <= 0) {
            throw new IllegalArgumentException("HKDF output length must be positive: " + length);
        }
        try {
            Mac mac = getMac(hmacAlgorithm, provider);
            int hashLen = mac.getMacLength();
            if (length > 255 * hashLen) {
                throw new IllegalArgumentException("HKDF output length exceeds 255 * HashLen: " + length);
            }
            mac.init(new SecretKeySpec(prk, hmacAlgorithm));
            byte[] okm = new byte[length];
            byte[] t = new byte[0];
            int offset = 0;
            int counter = 1;
            try {
                while (offset < length) {
                    mac.reset();
                    mac.update(t);
                    if (info != null && info.length > 0) {
                        mac.update(info);
                    }
                    mac.update((byte) counter);
                    byte[] nextT = mac.doFinal();
                    Arrays.fill(t, (byte) 0);
                    t = nextT;
                    int toCopy = Math.min(hashLen, length - offset);
                    System.arraycopy(t, 0, okm, offset, toCopy);
                    offset += toCopy;
                    counter++;
                }
            } finally {
                Arrays.fill(t, (byte) 0);
            }
            return okm;
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("HKDF-Expand failed for " + hmacAlgorithm, e);
        }
    }

    /**
     * Convenience one-shot {@code HKDF-Extract} + {@code HKDF-Expand}, zeroizing the intermediate PRK.
     *
     * @param hmacAlgorithm {@code HmacSHA256} or {@code HmacSHA384}
     * @param salt          optional salt
     * @param ikm           input keying material
     * @param info          optional context / domain-separation info
     * @param length        desired output keying material length in bytes
     * @param provider      optional JCA provider (may be {@code null})
     * @return output keying material of {@code length} bytes
     */
    public static byte[] deriveKey(String hmacAlgorithm, byte[] salt, byte[] ikm, byte[] info, int length, Provider provider) {
        byte[] prk = extract(hmacAlgorithm, salt, ikm, provider);
        try {
            return expand(hmacAlgorithm, prk, info, length, provider);
        } finally {
            Arrays.fill(prk, (byte) 0);
        }
    }

    private static Mac getMac(String algorithm, Provider provider) throws GeneralSecurityException {
        return provider == null ? Mac.getInstance(algorithm) : Mac.getInstance(algorithm, provider);
    }
}
