package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.PostQuantumKeys;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Xaes256Gcm;

import java.security.Provider;
import java.util.Arrays;
import java.util.Base64;

/**
 * Two-tier SOPS-style shared-DEK {@link StringEncryptor}.
 * <p>
 * A single master encryptor (for example a Post-Quantum {@code P-384+ML-KEM-1024} or {@code X25519+ML-KEM-768}
 * encryptor, or a multi-key {@link KeyRingStringEncryptor}) wraps a single 256-bit Data Encryption Key (DEK) stored
 * in {@code jasypt.encryptor.wrapped-dek}. Every individual property is encrypted with that DEK using compact
 * {@code JSB\x03} {@code XAES-256-GCM} (~116 chars instead of ~2.3 KB per PQ property), keeping YAML files and
 * AWS Lambda / Kubernetes environment variables compact while retaining post-quantum key wrapping.
 *
 * @since 7.2.0
 */
public class WrappedDekStringEncryptor implements StringEncryptor, AutoCloseable {

    private final StringEncryptor masterEncryptor;
    private final String wrappedDek;
    private final String keyId;
    private final Provider provider;
    private volatile Jsb3Encryptor dekEncryptor;

    /**
     * Creates a {@link WrappedDekStringEncryptor}.
     *
     * @param masterEncryptor master encryptor able to decrypt {@code wrappedDek}
     * @param wrappedDek      encrypted Base64-encoded 256-bit DEK (with or without {@code ENC(...)} wrapper)
     * @param keyId           optional {@code keyId} stamped on per-property {@code XAES-256-GCM} envelopes
     * @param provider        optional JCA provider (may be {@code null})
     */
    public WrappedDekStringEncryptor(StringEncryptor masterEncryptor, String wrappedDek, String keyId, Provider provider) {
        if (masterEncryptor == null) {
            throw new IllegalArgumentException("masterEncryptor must not be null");
        }
        if (wrappedDek == null || wrappedDek.isBlank()) {
            throw new IllegalArgumentException("wrappedDek must not be blank");
        }
        this.masterEncryptor = masterEncryptor;
        this.wrappedDek = unwrapEnc(wrappedDek.trim());
        this.keyId = keyId == null ? "" : keyId;
        this.provider = provider;
    }

    /**
     * Generates a fresh 256-bit DEK and wraps it using {@code masterEncryptor}, returning an {@code ENC(...)} value
     * ready to place in {@code jasypt.encryptor.wrapped-dek}.
     *
     * @param masterEncryptor master encryptor (e.g. PQ-KEM public-key encryptor)
     * @return {@code ENC(...)}-wrapped DEK string
     */
    public static String wrapNewDek(StringEncryptor masterEncryptor) {
        if (masterEncryptor == null) {
            throw new IllegalArgumentException("masterEncryptor must not be null");
        }
        String rawDekBase64 = PostQuantumKeys.generateRawAes256KeyBase64();
        return "ENC(" + masterEncryptor.encrypt(rawDekBase64) + ")";
    }

    /**
     * Returns the underlying master encryptor used to wrap/unwrap the shared 256-bit DEK.
     *
     * @return the master encryptor
     * @since 7.2.0
     */
    public StringEncryptor masterEncryptor() {
        return masterEncryptor;
    }

    /**
     * Returns the unwrapped Base64 wrapped-DEK token managed by this encryptor.
     *
     * @return unwrapped wrapped-DEK ciphertext token
     * @since 7.2.0
     */
    public String wrappedDek() {
        return wrappedDek;
    }

    /**
     * Returns {@code true} if {@code candidate} matches the wrapped-DEK ciphertext managed by this encryptor
     * (with or without {@code ENC(...)} delimiters), allowing file-level tooling to preserve
     * {@code jasypt.encryptor.wrapped-dek} metadata rather than treating it as a DEK-encrypted property.
     *
     * @param candidate raw or {@code ENC(...)}-wrapped ciphertext token
     * @return {@code true} if {@code candidate} is this encryptor's wrapped DEK
     * @since 7.2.0
     */
    public boolean isWrappedDekValue(String candidate) {
        return candidate != null && wrappedDek.equals(unwrapEnc(candidate.trim()));
    }

    @Override
    public String encrypt(String message) {
        return getDekEncryptor().encrypt(message);
    }

    @Override
    public String decrypt(String encryptedMessage) {
        return getDekEncryptor().decrypt(encryptedMessage);
    }

    @Override
    public void close() throws Exception {
        if (masterEncryptor instanceof AutoCloseable closeable) {
            closeable.close();
        }
    }

    private Jsb3Encryptor getDekEncryptor() {
        Jsb3Encryptor existing = dekEncryptor;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (dekEncryptor != null) {
                return dekEncryptor;
            }
            String unwrappedBase64 = masterEncryptor.decrypt(wrappedDek);
            if (unwrappedBase64 == null || unwrappedBase64.isBlank()) {
                throw new EncryptionException("Unwrapped DEK is blank");
            }
            byte[] dekBytes;
            try {
                dekBytes = Base64.getDecoder().decode(unwrappedBase64.trim());
            } catch (IllegalArgumentException e) {
                throw new EncryptionException("Unwrapped DEK is not valid Base64", e);
            }
            try {
                if (dekBytes.length != Xaes256Gcm.KEY_BYTES) {
                    throw new EncryptionException("Unwrapped DEK must be 32 bytes (256 bits), got " + dekBytes.length);
                }
                dekEncryptor = new Jsb3Encryptor(Jsb3Encryptor.Config.builder(Jsb3Suite.XAES_256_GCM)
                        .keyId(keyId)
                        .rawKey(dekBytes)
                        .provider(provider)
                        .build());
                return dekEncryptor;
            } finally {
                Arrays.fill(dekBytes, (byte) 0);
            }
        }
    }

    private static String unwrapEnc(String value) {
        if (value.startsWith("ENC(") && value.endsWith(")") && value.length() >= 5) {
            return value.substring(4, value.length() - 1).trim();
        }
        return value;
    }
}
