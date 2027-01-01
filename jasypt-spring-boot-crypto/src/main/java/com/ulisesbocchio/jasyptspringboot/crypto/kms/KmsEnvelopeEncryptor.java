package com.ulisesbocchio.jasyptspringboot.crypto.kms;

import com.ulisesbocchio.jasyptspringboot.crypto.ByteEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Envelope;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Xaes256Gcm;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Provider;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Unified {@code JSB\x03} ({@code SuiteID = 0x20}) Cloud KMS / Vault Transit envelope encryptor.
 * <p>
 * On each encryption, a fresh 256-bit Data Encryption Key (DEK) is generated locally using {@link SecureRandom},
 * wrapped by the configured {@link KmsKeyWrapper}, stored in the authenticated {@code JSB\x03} header
 * ({@code SuiteParams}), and used to encrypt the payload via pure-JDK C2SP {@link Xaes256Gcm} (192-bit nonce,
 * key-committing AEAD). The entire header — including {@code providerId}, optional {@code keyId}, and
 * {@code wrappedDek} — is authenticated as AEAD Associated Data (AAD), preventing provider confusion,
 * key-ID spoofing, and wrapped-DEK tampering.
 * <p>
 * Includes an optional bounded LRU + TTL cache for unwrapped DEKs (enabled by default: 64 entries / 5 minutes;
 * set {@code cacheMaxEntries = 0} or {@code cacheTtl = Duration.ZERO} to disable) and zeros all working and
 * cached DEK buffers on eviction and {@link #close()}.
 *
 * @since 7.3.0
 */
public final class KmsEnvelopeEncryptor implements ByteEncryptor, StringEncryptor, AutoCloseable {

    /** Maximum UTF-8 byte length of {@link KmsKeyWrapper#providerId()}. */
    public static final int MAX_PROVIDER_ID_BYTES = 64;
    /** Maximum wrapped DEK length in bytes (fits cleanly inside {@link Jsb3Envelope#MAX_SUITE_PARAMS_BYTES}). */
    public static final int MAX_WRAPPED_DEK_BYTES = 4000;
    /** Default maximum number of unwrapped DEKs kept in the bounded LRU cache. */
    public static final int DEFAULT_CACHE_MAX_ENTRIES = 64;
    /** Default TTL for cached unwrapped DEKs. */
    public static final Duration DEFAULT_CACHE_TTL = Duration.ofMinutes(5);

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final KmsKeyWrapper keyWrapper;
    private final String providerId;
    private final String keyId;
    private final Provider provider;
    private final int cacheMaxEntries;
    private final long cacheTtlNanos;
    private final Object cacheLock = new Object();
    private final LinkedHashMap<CacheKey, CachedDek> dekCache;

    /**
     * Parsed {@code SuiteParams} of a {@code JSB\x03} {@code 0x20} KMS envelope.
     *
     * @param providerId KMS provider identifier (e.g. {@code "aws-kms"}, {@code "gcp-kms"}, {@code "azure-kv"}, {@code "vault-transit"})
     * @param wrappedDek opaque KMS-wrapped DEK bytes
     * @since 7.3.0
     */
    public record SuiteParams(String providerId, byte[] wrappedDek) {
        public SuiteParams {
            Objects.requireNonNull(providerId, "providerId must not be null");
            Objects.requireNonNull(wrappedDek, "wrappedDek must not be null");
            wrappedDek = wrappedDek.clone();
        }

        @Override
        public byte[] wrappedDek() {
            return wrappedDek.clone();
        }
    }

    /**
     * Immutable configuration for {@link KmsEnvelopeEncryptor}.
     *
     * @since 7.3.0
     */
    public static final class Config {
        private final KmsKeyWrapper keyWrapper;
        private final String keyId;
        private final Duration cacheTtl;
        private final int cacheMaxEntries;
        private final Provider provider;

        private Config(Builder b) {
            this.keyWrapper = Objects.requireNonNull(b.keyWrapper, "keyWrapper must not be null");
            this.keyId = b.keyId == null ? "" : b.keyId;
            this.cacheTtl = b.cacheTtl == null ? DEFAULT_CACHE_TTL : b.cacheTtl;
            if (this.cacheTtl.isNegative()) {
                throw new IllegalArgumentException("cacheTtl must not be negative");
            }
            if (b.cacheMaxEntries < 0) {
                throw new IllegalArgumentException("cacheMaxEntries must be >= 0");
            }
            this.cacheMaxEntries = b.cacheMaxEntries;
            this.provider = b.provider;
        }

        public static Builder builder(KmsKeyWrapper keyWrapper) {
            return new Builder(keyWrapper);
        }

        public KmsKeyWrapper keyWrapper() {
            return keyWrapper;
        }

        public String keyId() {
            return keyId;
        }

        public Duration cacheTtl() {
            return cacheTtl;
        }

        public int cacheMaxEntries() {
            return cacheMaxEntries;
        }

        public Provider provider() {
            return provider;
        }

        /**
         * Builder for {@link Config}.
         *
         * @since 7.3.0
         */
        public static final class Builder {
            private final KmsKeyWrapper keyWrapper;
            private String keyId = "";
            private Duration cacheTtl = DEFAULT_CACHE_TTL;
            private int cacheMaxEntries = DEFAULT_CACHE_MAX_ENTRIES;
            private Provider provider;

            private Builder(KmsKeyWrapper keyWrapper) {
                this.keyWrapper = Objects.requireNonNull(keyWrapper, "keyWrapper must not be null");
            }

            public Builder keyId(String keyId) {
                this.keyId = keyId;
                return this;
            }

            public Builder cacheTtl(Duration cacheTtl) {
                this.cacheTtl = cacheTtl;
                return this;
            }

            public Builder cacheMaxEntries(int cacheMaxEntries) {
                this.cacheMaxEntries = cacheMaxEntries;
                return this;
            }

            public Builder provider(Provider provider) {
                this.provider = provider;
                return this;
            }

            public Config build() {
                return new Config(this);
            }
        }
    }

    public KmsEnvelopeEncryptor(KmsKeyWrapper keyWrapper) {
        this(Config.builder(keyWrapper).build());
    }

    public KmsEnvelopeEncryptor(Config config) {
        Objects.requireNonNull(config, "config must not be null");
        this.keyWrapper = config.keyWrapper();
        this.providerId = validateProviderId(this.keyWrapper.providerId());
        this.keyId = config.keyId();
        this.provider = config.provider();
        this.cacheMaxEntries = config.cacheMaxEntries();
        this.cacheTtlNanos = config.cacheTtl().toNanos();
        if (this.cacheMaxEntries > 0 && this.cacheTtlNanos > 0L) {
            int max = this.cacheMaxEntries;
            this.dekCache = new LinkedHashMap<>(Math.min(max, 16), 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<CacheKey, CachedDek> eldest) {
                    if (size() > max) {
                        eldest.getValue().zero();
                        return true;
                    }
                    return false;
                }
            };
        } else {
            this.dekCache = null;
        }
    }

    public String providerId() {
        return providerId;
    }

    public String keyId() {
        return keyId;
    }

    @Override
    public String encrypt(String message) {
        return encryptWithContext(message, null);
    }

    @Override
    public String decrypt(String encryptedMessage) {
        return decryptWithContext(encryptedMessage, null);
    }

    public String encryptWithContext(String message, String context) {
        if (message == null) {
            return null;
        }
        byte[] encrypted = encryptBytes(message.getBytes(StandardCharsets.UTF_8), context);
        return Base64.getEncoder().encodeToString(encrypted);
    }

    public String decryptWithContext(String encryptedMessage, String context) {
        if (encryptedMessage == null) {
            return null;
        }
        byte[] payload;
        try {
            payload = Base64.getDecoder().decode(encryptedMessage.trim());
        } catch (IllegalArgumentException e) {
            throw new EncryptionException("Invalid Base64 in JSB3 KMS envelope", e);
        }
        return new String(decryptBytes(payload, context), StandardCharsets.UTF_8);
    }

    @Override
    public byte[] encrypt(byte[] message) {
        return encryptBytes(message, null);
    }

    @Override
    public byte[] decrypt(byte[] encryptedMessage) {
        return decryptBytes(encryptedMessage, null);
    }

    public byte[] encryptBytes(byte[] plaintext, String context) {
        if (plaintext == null) {
            return null;
        }
        byte[] dek = new byte[Xaes256Gcm.KEY_BYTES];
        SECURE_RANDOM.nextBytes(dek);
        try {
            byte[] wrappedDek;
            byte[] dekCopy = dek.clone();
            try {
                wrappedDek = keyWrapper.wrapKey(dekCopy);
            } finally {
                Arrays.fill(dekCopy, (byte) 0);
            }
            validateWrappedDek(wrappedDek);
            byte[] suiteParams = encodeSuiteParams(providerId, wrappedDek);
            int flags = (context != null && !context.isEmpty()) ? Jsb3Envelope.FLAG_CONTEXT_BOUND : 0;
            byte[] header = Jsb3Envelope.encodeHeader(Jsb3Suite.KMS_ENVELOPE_XAES_256_GCM, flags, keyId, suiteParams);
            byte[] aad = Jsb3Envelope.computeAad(header, flags, context);
            byte[] nonce = new byte[Xaes256Gcm.NONCE_BYTES];
            SECURE_RANDOM.nextBytes(nonce);
            byte[] ctAndTag = Xaes256Gcm.encrypt(dek, nonce, plaintext, aad, provider);
            return Jsb3Envelope.pack(header, nonce, ctAndTag);
        } catch (EncryptionException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new EncryptionException("Unable to encrypt with KMS envelope (" + providerId + ")", e);
        } finally {
            Arrays.fill(dek, (byte) 0);
        }
    }

    public byte[] decryptBytes(byte[] payload, String context) {
        if (payload == null) {
            return null;
        }
        Jsb3Envelope env;
        try {
            env = Jsb3Envelope.parse(payload);
        } catch (IllegalArgumentException e) {
            throw new EncryptionException("Malformed JSB3 KMS envelope: " + e.getMessage(), e);
        }
        if (env.suiteId() != Jsb3Suite.KMS_ENVELOPE_XAES_256_GCM.id()) {
            throw new EncryptionException("Expected JSB3 KMS envelope suite (0x20), got 0x"
                    + Integer.toHexString(env.suiteId()));
        }
        SuiteParams params;
        try {
            params = parseSuiteParams(env.suiteParams());
        } catch (IllegalArgumentException e) {
            throw new EncryptionException("Malformed JSB3 KMS envelope parameters: " + e.getMessage(), e);
        }
        if (!providerId.equals(params.providerId())) {
            throw new EncryptionException("KMS provider mismatch: envelope was encrypted by '"
                    + params.providerId() + "', but this encryptor is configured for '" + providerId + "'");
        }
        byte[] aad;
        try {
            aad = Jsb3Envelope.computeAad(env.headerBytes(), env.flags(), context);
        } catch (IllegalArgumentException e) {
            throw new EncryptionException(e.getMessage(), e);
        }
        byte[] dek = unwrapWithCache(params.providerId(), params.wrappedDek());
        try {
            return Xaes256Gcm.decrypt(dek, env.nonce(), env.ciphertextWithTag(), aad, provider);
        } finally {
            Arrays.fill(dek, (byte) 0);
        }
    }

    /**
     * Encodes KMS envelope {@code SuiteParams}:
     * {@code providerIdLen (1B) | providerId (UTF-8) | wrappedDekLen (2B u16 BE) | wrappedDek}.
     *
     * @param providerId non-blank provider identifier (1–64 UTF-8 bytes)
     * @param wrappedDek non-empty wrapped DEK bytes (1–4000 bytes)
     * @return encoded suite parameters
     */
    public static byte[] encodeSuiteParams(String providerId, byte[] wrappedDek) {
        String validProvider = validateProviderId(providerId);
        validateWrappedDek(wrappedDek);
        byte[] providerBytes = validProvider.getBytes(StandardCharsets.UTF_8);
        ByteBuffer buf = ByteBuffer.allocate(1 + providerBytes.length + 2 + wrappedDek.length);
        buf.put((byte) providerBytes.length);
        buf.put(providerBytes);
        buf.putShort((short) wrappedDek.length);
        buf.put(wrappedDek);
        return buf.array();
    }

    /**
     * Parses KMS envelope {@code SuiteParams} without invoking any KMS client.
     *
     * @param suiteParams raw {@code SuiteParams} bytes from a {@code JSB\x03} {@code 0x20} header
     * @return parsed {@link SuiteParams}
     * @throws IllegalArgumentException if malformed or truncated
     */
    public static SuiteParams parseSuiteParams(byte[] suiteParams) {
        if (suiteParams == null || suiteParams.length < 4) {
            throw new IllegalArgumentException("Truncated KMS SuiteParams");
        }
        int providerLen = suiteParams[0] & 0xFF;
        if (providerLen == 0 || providerLen > MAX_PROVIDER_ID_BYTES) {
            throw new IllegalArgumentException("Invalid KMS providerId length: " + providerLen);
        }
        if (suiteParams.length < 1 + providerLen + 2) {
            throw new IllegalArgumentException("Truncated KMS providerId or wrapped DEK length");
        }
        String parsedProvider = validateProviderId(new String(suiteParams, 1, providerLen, StandardCharsets.UTF_8));
        int lenOffset = 1 + providerLen;
        int dekLen = ((suiteParams[lenOffset] & 0xFF) << 8) | (suiteParams[lenOffset + 1] & 0xFF);
        if (dekLen == 0 || dekLen > MAX_WRAPPED_DEK_BYTES) {
            throw new IllegalArgumentException("Invalid KMS wrapped DEK length: " + dekLen);
        }
        int expectedTotal = lenOffset + 2 + dekLen;
        if (suiteParams.length != expectedTotal) {
            throw new IllegalArgumentException("Unexpected KMS SuiteParams length: " + suiteParams.length
                    + " (expected " + expectedTotal + ")");
        }
        byte[] wrappedDek = Arrays.copyOfRange(suiteParams, lenOffset + 2, expectedTotal);
        return new SuiteParams(parsedProvider, wrappedDek);
    }

    /**
     * Zeros and clears any cached unwrapped DEKs.
     */
    @Override
    public void close() {
        if (dekCache != null) {
            synchronized (cacheLock) {
                for (CachedDek entry : dekCache.values()) {
                    entry.zero();
                }
                dekCache.clear();
            }
        }
    }

    private byte[] unwrapWithCache(String envelopeProviderId, byte[] wrappedDek) {
        if (dekCache == null) {
            return unwrapAndValidate(wrappedDek);
        }
        CacheKey key = CacheKey.of(envelopeProviderId, wrappedDek);
        long now = System.nanoTime();
        synchronized (cacheLock) {
            CachedDek cached = dekCache.get(key);
            if (cached != null) {
                if (now - cached.expiresAtNanos < 0L) {
                    return cached.dek.clone();
                }
                cached.zero();
                dekCache.remove(key);
            }
        }
        byte[] unwrapped = unwrapAndValidate(wrappedDek);
        long expiresAt = System.nanoTime() + cacheTtlNanos;
        synchronized (cacheLock) {
            evictExpiredLocked(System.nanoTime());
            CachedDek previous = dekCache.put(key, new CachedDek(unwrapped.clone(), expiresAt));
            if (previous != null) {
                previous.zero();
            }
        }
        return unwrapped;
    }

    private void evictExpiredLocked(long now) {
        Iterator<Map.Entry<CacheKey, CachedDek>> it = dekCache.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<CacheKey, CachedDek> entry = it.next();
            if (now - entry.getValue().expiresAtNanos >= 0L) {
                entry.getValue().zero();
                it.remove();
            }
        }
    }

    private byte[] unwrapAndValidate(byte[] wrappedDek) {
        byte[] dek;
        try {
            dek = keyWrapper.unwrapKey(wrappedDek.clone());
        } catch (EncryptionException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new EncryptionException("Unable to unwrap DEK via KMS (" + providerId + ")", e);
        }
        if (dek == null || dek.length != Xaes256Gcm.KEY_BYTES) {
            if (dek != null) {
                Arrays.fill(dek, (byte) 0);
            }
            throw new EncryptionException("KMS unwrapKey returned invalid DEK length (expected "
                    + Xaes256Gcm.KEY_BYTES + " bytes)");
        }
        return dek;
    }

    private static String validateProviderId(String id) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("KMS providerId must not be blank");
        }
        String trimmed = id.trim();
        byte[] utf8 = trimmed.getBytes(StandardCharsets.UTF_8);
        if (utf8.length > MAX_PROVIDER_ID_BYTES) {
            throw new IllegalArgumentException("KMS providerId exceeds " + MAX_PROVIDER_ID_BYTES + " UTF-8 bytes");
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < 0x21 || c > 0x7E) {
                throw new IllegalArgumentException("KMS providerId must contain printable non-whitespace ASCII characters");
            }
        }
        return trimmed;
    }

    private static void validateWrappedDek(byte[] wrappedDek) {
        if (wrappedDek == null || wrappedDek.length == 0) {
            throw new IllegalArgumentException("KMS wrapKey returned empty wrapped DEK");
        }
        if (wrappedDek.length > MAX_WRAPPED_DEK_BYTES) {
            throw new IllegalArgumentException("KMS wrapped DEK exceeds maximum " + MAX_WRAPPED_DEK_BYTES + " bytes");
        }
    }

    private static final class CachedDek {
        private final byte[] dek;
        private final long expiresAtNanos;

        private CachedDek(byte[] dek, long expiresAtNanos) {
            this.dek = dek;
            this.expiresAtNanos = expiresAtNanos;
        }

        private void zero() {
            Arrays.fill(dek, (byte) 0);
        }
    }

    private static final class CacheKey {
        private final byte[] digest;
        private final int hash;

        private CacheKey(byte[] digest) {
            this.digest = digest;
            this.hash = Arrays.hashCode(digest);
        }

        private static CacheKey of(String providerId, byte[] wrappedDek) {
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                md.update(providerId.getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
                md.update(wrappedDek);
                return new CacheKey(md.digest());
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("SHA-256 not available", e);
            }
        }

        @Override
        public boolean equals(Object o) {
            return this == o || (o instanceof CacheKey other && Arrays.equals(digest, other.digest));
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }
}
