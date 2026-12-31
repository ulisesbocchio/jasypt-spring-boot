package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Envelope;

import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Multi-key rotation ring {@link StringEncryptor} providing zero-downtime live key rotation with O(1) direct
 * {@code keyId} ({@code kid}) dispatch on {@code JSB\x03} headers — eliminating trial-decryption DoS.
 * <p>
 * Encryption always uses {@link #getActiveKeyId()} (stamping the key ID into the {@code JSB\x03} header). Decryption
 * peeks the header's {@code kid} and routes directly to the matching ring entry, optionally falling back to a
 * legacy/default encryptor when reading pre-{@code JSB\x03} ciphertexts ({@code JSB\x02}, RSA hybrid, PBE).
 *
 * @since 7.2.0
 */
public class KeyRingStringEncryptor implements StringEncryptor {

    private final String activeKeyId;
    private final Map<String, StringEncryptor> keyRing;
    private final StringEncryptor activeEncryptor;
    private final StringEncryptor fallbackDecryptor;

    /**
     * Creates a {@link KeyRingStringEncryptor}.
     *
     * @param activeKeyId       key ID used for all {@link #encrypt(String)} operations (must exist in {@code keyRing})
     * @param keyRing           map of key ID to {@link StringEncryptor}
     * @param fallbackDecryptor optional fallback decryptor for non-{@code JSB\x03} legacy ciphertexts (may be {@code null})
     */
    public KeyRingStringEncryptor(String activeKeyId,
                                  Map<String, StringEncryptor> keyRing,
                                  StringEncryptor fallbackDecryptor) {
        if (keyRing == null || keyRing.isEmpty()) {
            throw new IllegalArgumentException("Key ring must contain at least one key entry");
        }
        if (activeKeyId == null || activeKeyId.isBlank()) {
            throw new IllegalArgumentException("activeKeyId must not be blank");
        }
        Map<String, StringEncryptor> copy = new LinkedHashMap<>(keyRing);
        StringEncryptor active = copy.get(activeKeyId);
        if (active == null) {
            throw new IllegalArgumentException("Configured activeKeyId '" + activeKeyId
                    + "' was not found in key ring keys " + copy.keySet());
        }
        this.activeKeyId = activeKeyId;
        this.keyRing = Collections.unmodifiableMap(copy);
        this.activeEncryptor = active;
        this.fallbackDecryptor = fallbackDecryptor;
    }

    public String getActiveKeyId() {
        return activeKeyId;
    }

    public Set<String> getKeyIds() {
        return keyRing.keySet();
    }

    @Override
    public String encrypt(String message) {
        return activeEncryptor.encrypt(message);
    }

    @Override
    public String decrypt(String encryptedMessage) {
        if (encryptedMessage == null) {
            return null;
        }
        byte[] decoded = tryDecodeBase64(encryptedMessage.trim());
        if (decoded != null && Jsb3Envelope.isJsb3(decoded)) {
            String kid = Jsb3Envelope.peekKeyId(decoded);
            if (kid != null && !kid.isEmpty()) {
                StringEncryptor target = keyRing.get(kid);
                if (target == null) {
                    throw new EncryptionException("Unknown JSB3 key ID '" + kid + "' in configured key ring");
                }
                return target.decrypt(encryptedMessage);
            }
            // Unkeyed JSB3 ciphertext: try active key, then fallback if configured
            try {
                return activeEncryptor.decrypt(encryptedMessage);
            } catch (RuntimeException e) {
                if (fallbackDecryptor != null) {
                    return fallbackDecryptor.decrypt(encryptedMessage);
                }
                throw e;
            }
        }
        if (fallbackDecryptor != null) {
            return fallbackDecryptor.decrypt(encryptedMessage);
        }
        throw new EncryptionException("Ciphertext is not a JSB3 envelope and no fallback decryptor is configured in key ring");
    }

    private static byte[] tryDecodeBase64(String token) {
        try {
            return Base64.getDecoder().decode(token);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
