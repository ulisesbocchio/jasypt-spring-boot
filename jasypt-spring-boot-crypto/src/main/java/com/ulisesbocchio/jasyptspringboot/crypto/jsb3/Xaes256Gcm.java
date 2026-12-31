package com.ulisesbocchio.jasyptspringboot.crypto.jsb3;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;
import java.security.Provider;
import java.util.Arrays;

/**
 * Pure-JDK 17 implementation of the C2SP {@code XAES-256-GCM} extended-nonce AEAD specification
 * (256-bit key, 192-bit / 24-byte random nonce, SP 800-108r1 AES-256-CMAC per-message subkey derivation,
 * 128-bit authentication tag).
 * <p>
 * Eliminates the 96-bit random-nonce birthday bound of standard AES-GCM (raising safe random-nonce usage beyond
 * 2<sup>64</sup> messages per key) with zero third-party dependencies.
 *
 * @since 7.2.0
 */
public final class Xaes256Gcm {

    /** Required key length in bytes (256 bits). */
    public static final int KEY_BYTES = 32;
    /** Required nonce length in bytes (192 bits). */
    public static final int NONCE_BYTES = 24;
    /** GCM authentication tag length in bytes (128 bits). */
    public static final int TAG_BYTES = 16;

    private static final int GCM_TAG_BITS = TAG_BYTES * Byte.SIZE;
    private static final int BLOCK_BYTES = 16;

    private Xaes256Gcm() {
    }

    /**
     * Encrypts {@code plaintext} using C2SP {@code XAES-256-GCM}.
     *
     * @param key       32-byte AES-256 key
     * @param nonce     24-byte nonce
     * @param plaintext plaintext bytes
     * @param aad       optional associated data (may be {@code null} or empty)
     * @param provider  optional JCA provider (may be {@code null})
     * @return {@code ciphertext || 16-byte GCM tag}
     */
    public static byte[] encrypt(byte[] key, byte[] nonce, byte[] plaintext, byte[] aad, Provider provider) {
        validateInputs(key, nonce, plaintext);
        byte[] derivedKey = deriveSubkey(key, nonce, provider);
        try {
            Cipher gcm = getCipher("AES/GCM/NoPadding", provider);
            gcm.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(derivedKey, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, nonce, 12, 12));
            if (aad != null && aad.length > 0) {
                gcm.updateAAD(aad);
            }
            return gcm.doFinal(plaintext);
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("XAES-256-GCM encryption failed", e);
        } finally {
            Arrays.fill(derivedKey, (byte) 0);
        }
    }

    /**
     * Decrypts {@code ciphertextWithTag} using C2SP {@code XAES-256-GCM}.
     *
     * @param key               32-byte AES-256 key
     * @param nonce             24-byte nonce
     * @param ciphertextWithTag {@code ciphertext || 16-byte GCM tag}
     * @param aad               optional associated data (must match encryption AAD)
     * @param provider          optional JCA provider (may be {@code null})
     * @return decrypted plaintext bytes
     */
    public static byte[] decrypt(byte[] key, byte[] nonce, byte[] ciphertextWithTag, byte[] aad, Provider provider) {
        validateInputs(key, nonce, ciphertextWithTag);
        if (ciphertextWithTag.length < TAG_BYTES) {
            throw new EncryptionException("XAES-256-GCM ciphertext is shorter than authentication tag");
        }
        byte[] derivedKey = deriveSubkey(key, nonce, provider);
        try {
            Cipher gcm = getCipher("AES/GCM/NoPadding", provider);
            gcm.init(Cipher.DECRYPT_MODE, new SecretKeySpec(derivedKey, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, nonce, 12, 12));
            if (aad != null && aad.length > 0) {
                gcm.updateAAD(aad);
            }
            return gcm.doFinal(ciphertextWithTag);
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("XAES-256-GCM decryption failed", e);
        } finally {
            Arrays.fill(derivedKey, (byte) 0);
        }
    }

    private static byte[] deriveSubkey(byte[] key, byte[] nonce, Provider provider) {
        byte[] zeroBlock = new byte[BLOCK_BYTES];
        byte[] l = null;
        byte[] k1 = new byte[BLOCK_BYTES];
        byte[] m1 = new byte[BLOCK_BYTES];
        byte[] m2 = new byte[BLOCK_BYTES];
        try {
            Cipher ecb = getCipher("AES/ECB/NoPadding", provider);
            ecb.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
            l = ecb.doFinal(zeroBlock);
            int carry = 0;
            for (int i = BLOCK_BYTES - 1; i >= 0; i--) {
                int v = l[i] & 0xFF;
                k1[i] = (byte) ((v << 1) | carry);
                carry = (v >>> 7) & 1;
            }
            if ((l[0] & 0x80) != 0) {
                k1[BLOCK_BYTES - 1] ^= (byte) 0x87;
            }

            // M1 = 0x00 || 0x01 || 'X' || 0x00 || N[0..11]
            // M2 = 0x00 || 0x02 || 'X' || 0x00 || N[0..11]
            m1[0] = 0x00;
            m1[1] = 0x01;
            m1[2] = 'X';
            m1[3] = 0x00;
            System.arraycopy(nonce, 0, m1, 4, 12);

            m2[0] = 0x00;
            m2[1] = 0x02;
            m2[2] = 'X';
            m2[3] = 0x00;
            System.arraycopy(nonce, 0, m2, 4, 12);

            for (int i = 0; i < BLOCK_BYTES; i++) {
                m1[i] ^= k1[i];
                m2[i] ^= k1[i];
            }

            byte[] out = new byte[KEY_BYTES];
            byte[] part1 = ecb.doFinal(m1);
            byte[] part2 = ecb.doFinal(m2);
            try {
                System.arraycopy(part1, 0, out, 0, BLOCK_BYTES);
                System.arraycopy(part2, 0, out, BLOCK_BYTES, BLOCK_BYTES);
            } finally {
                Arrays.fill(part1, (byte) 0);
                Arrays.fill(part2, (byte) 0);
            }
            return out;
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("XAES-256-GCM subkey derivation failed", e);
        } finally {
            if (l != null) {
                Arrays.fill(l, (byte) 0);
            }
            Arrays.fill(k1, (byte) 0);
            Arrays.fill(m1, (byte) 0);
            Arrays.fill(m2, (byte) 0);
        }
    }

    private static Cipher getCipher(String transformation, Provider provider) throws GeneralSecurityException {
        return provider == null ? Cipher.getInstance(transformation) : Cipher.getInstance(transformation, provider);
    }

    private static void validateInputs(byte[] key, byte[] nonce, byte[] data) {
        if (key == null || key.length != KEY_BYTES) {
            throw new IllegalArgumentException("XAES-256-GCM requires a 32-byte (256-bit) key");
        }
        if (nonce == null || nonce.length != NONCE_BYTES) {
            throw new IllegalArgumentException("XAES-256-GCM requires a 24-byte (192-bit) nonce");
        }
        if (data == null) {
            throw new IllegalArgumentException("Input data must not be null");
        }
    }
}
