package com.ulisesbocchio.jasyptspringboot.crypto.jsb3;

import com.ulisesbocchio.jasyptspringboot.crypto.ByteEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Provider;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pure-JDK 17 encryptor implementing all six unified {@code JSB\x03} suites ({@link Jsb3Suite}):
 * <ul>
 *   <li>{@code 0x01} Raw 256-bit key {@code XAES-256-GCM}</li>
 *   <li>{@code 0x02} Password {@code Argon2id} + {@code XAES-256-GCM}</li>
 *   <li>{@code 0x03} Password {@code PBKDF2-HMAC-SHA256/512} + {@code XAES-256-GCM}</li>
 *   <li>{@code 0x10} Pure Post-Quantum {@code ML-KEM-1024} + {@code HKDF-SHA-384} + {@code AES-256-GCM}</li>
 *   <li>{@code 0x11} PQ/T Hybrid {@code X25519 + ML-KEM-768} + {@code HKDF-SHA-256} + {@code AES-256-GCM}</li>
 *   <li>{@code 0x12} CNSA 2.0 PQ/T Hybrid {@code P-384 + ML-KEM-1024} + {@code HKDF-SHA-384} + {@code AES-256-GCM}</li>
 * </ul>
 * Supports {@code keyId} ({@code kid}) header tagging, optional property-name AAD context binding, strict KDF DoS
 * ceilings on untrusted ciphertext headers, and bounded LRU key caching for password-mode decryption.
 *
 * @since 7.2.0
 */
public final class Jsb3Encryptor implements ByteEncryptor, StringEncryptor {

    /** PBKDF2 PRF ID for {@code PBKDF2WithHmacSHA256}. */
    public static final int PBKDF2_PRF_SHA256 = 1;
    /** PBKDF2 PRF ID for {@code PBKDF2WithHmacSHA512}. */
    public static final int PBKDF2_PRF_SHA512 = 2;

    /** Default PBKDF2 iterations for {@code PBKDF2-HMAC-SHA256}. */
    public static final int DEFAULT_PBKDF2_ITERATIONS = 600_000;
    /** Default maximum PBKDF2 iterations accepted from ciphertext headers. */
    public static final int DEFAULT_MAX_PBKDF2_ITERATIONS = 1_000_000;

    private static final int SALT_BYTES = 16;
    private static final int GCM_TAG_BITS = 128;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final Config config;
    private final Map<DerivedKeyId, byte[]> derivedKeyCache;

    /** Immutable configuration for {@link Jsb3Encryptor}. */
    public static final class Config {
        private final Jsb3Suite suite;
        private final String keyId;
        private final byte[] rawKey;
        private final char[] password;
        private final String pqPublicKey;
        private final String pqPrivateKey;
        private final int argon2MemoryKiB;
        private final int argon2Iterations;
        private final int argon2Parallelism;
        private final int argon2MaxMemoryKiB;
        private final int argon2MaxIterations;
        private final int argon2MaxParallelism;
        private final int pbkdf2Prf;
        private final int pbkdf2Iterations;
        private final int pbkdf2MaxIterations;
        private final int derivedKeyCacheSize;
        private final Provider provider;

        private Config(Builder b) {
            this.suite = b.suite;
            this.keyId = b.keyId == null ? "" : b.keyId;
            this.rawKey = b.rawKey == null ? null : b.rawKey.clone();
            this.password = b.password == null ? null : b.password.clone();
            this.pqPublicKey = b.pqPublicKey;
            this.pqPrivateKey = b.pqPrivateKey;
            this.argon2MemoryKiB = b.argon2MemoryKiB;
            this.argon2Iterations = b.argon2Iterations;
            this.argon2Parallelism = b.argon2Parallelism;
            this.argon2MaxMemoryKiB = b.argon2MaxMemoryKiB;
            this.argon2MaxIterations = b.argon2MaxIterations;
            this.argon2MaxParallelism = b.argon2MaxParallelism;
            this.pbkdf2Prf = b.pbkdf2Prf;
            this.pbkdf2Iterations = b.pbkdf2Iterations;
            this.pbkdf2MaxIterations = b.pbkdf2MaxIterations;
            this.derivedKeyCacheSize = b.derivedKeyCacheSize;
            this.provider = b.provider;
        }

        public static Builder builder(Jsb3Suite suite) {
            return new Builder(suite);
        }

        public Jsb3Suite suite() {
            return suite;
        }

        public String keyId() {
            return keyId;
        }

        public static final class Builder {
            private final Jsb3Suite suite;
            private String keyId = "";
            private byte[] rawKey;
            private char[] password;
            private String pqPublicKey;
            private String pqPrivateKey;
            private int argon2MemoryKiB = Argon2id.DEFAULT_MEMORY_KIB;
            private int argon2Iterations = Argon2id.DEFAULT_ITERATIONS;
            private int argon2Parallelism = Argon2id.DEFAULT_PARALLELISM;
            private int argon2MaxMemoryKiB = Argon2id.DEFAULT_MAX_MEMORY_KIB;
            private int argon2MaxIterations = Argon2id.DEFAULT_MAX_ITERATIONS;
            private int argon2MaxParallelism = Argon2id.DEFAULT_MAX_PARALLELISM;
            private int pbkdf2Prf = PBKDF2_PRF_SHA256;
            private int pbkdf2Iterations = DEFAULT_PBKDF2_ITERATIONS;
            private int pbkdf2MaxIterations = DEFAULT_MAX_PBKDF2_ITERATIONS;
            private int derivedKeyCacheSize = 128;
            private Provider provider;

            private Builder(Jsb3Suite suite) {
                if (suite == null) {
                    throw new IllegalArgumentException("JSB3 suite must not be null");
                }
                this.suite = suite;
            }

            public Builder keyId(String keyId) { this.keyId = keyId; return this; }
            public Builder rawKey(byte[] rawKey) {
                this.rawKey = rawKey == null ? null : rawKey.clone();
                return this;
            }
            public Builder rawKeyBase64(String base64) {
                this.rawKey = base64 == null ? null : Base64.getDecoder().decode(base64.trim());
                return this;
            }
            public Builder password(String password) {
                this.password = password == null ? null : password.toCharArray();
                return this;
            }
            public Builder password(char[] password) {
                this.password = password == null ? null : password.clone();
                return this;
            }
            public Builder pqPublicKey(String pqPublicKey) { this.pqPublicKey = pqPublicKey; return this; }
            public Builder pqPrivateKey(String pqPrivateKey) { this.pqPrivateKey = pqPrivateKey; return this; }
            public Builder argon2MemoryKiB(int m) { this.argon2MemoryKiB = m; return this; }
            public Builder argon2Iterations(int t) { this.argon2Iterations = t; return this; }
            public Builder argon2Parallelism(int p) { this.argon2Parallelism = p; return this; }
            public Builder argon2MaxMemoryKiB(int m) { this.argon2MaxMemoryKiB = m; return this; }
            public Builder argon2MaxIterations(int t) { this.argon2MaxIterations = t; return this; }
            public Builder argon2MaxParallelism(int p) { this.argon2MaxParallelism = p; return this; }
            public Builder pbkdf2Prf(int prf) { this.pbkdf2Prf = prf; return this; }
            public Builder pbkdf2Iterations(int iters) { this.pbkdf2Iterations = iters; return this; }
            public Builder pbkdf2MaxIterations(int max) { this.pbkdf2MaxIterations = max; return this; }
            public Builder derivedKeyCacheSize(int size) { this.derivedKeyCacheSize = size; return this; }
            public Builder provider(Provider provider) { this.provider = provider; return this; }

            public Config build() {
                if (suite == Jsb3Suite.XAES_256_GCM && (rawKey == null || rawKey.length != Xaes256Gcm.KEY_BYTES)) {
                    throw new IllegalArgumentException("XAES-256-GCM requires a 32-byte (256-bit) raw key");
                }
                if ((suite == Jsb3Suite.ARGON2ID_XAES_256_GCM || suite == Jsb3Suite.PBKDF2_XAES_256_GCM)
                        && (password == null || password.length == 0)) {
                    throw new IllegalArgumentException(suite.cliName() + " requires a non-empty password");
                }
                if (suite == Jsb3Suite.ARGON2ID_XAES_256_GCM) {
                    if (argon2Parallelism < 1 || argon2Parallelism > 255) {
                        throw new IllegalArgumentException("Argon2id parallelism must be in [1, 255] to fit JSB3 wire encoding: " + argon2Parallelism);
                    }
                    if (argon2MaxParallelism < 1 || argon2MaxParallelism > 255) {
                        throw new IllegalArgumentException("Argon2id maxParallelism must be in [1, 255]: " + argon2MaxParallelism);
                    }
                    Argon2id.validateBounds(argon2MemoryKiB, argon2Iterations, argon2Parallelism,
                            argon2MaxMemoryKiB, argon2MaxIterations, argon2MaxParallelism);
                }
                if (suite == Jsb3Suite.PBKDF2_XAES_256_GCM) {
                    if (pbkdf2Prf != PBKDF2_PRF_SHA256 && pbkdf2Prf != PBKDF2_PRF_SHA512) {
                        throw new IllegalArgumentException("Unsupported PBKDF2 PRF ID: " + pbkdf2Prf);
                    }
                    if (pbkdf2MaxIterations < 1) {
                        throw new IllegalArgumentException("PBKDF2 maxIterations must be >= 1: " + pbkdf2MaxIterations);
                    }
                    if (pbkdf2Iterations < 1 || pbkdf2Iterations > pbkdf2MaxIterations) {
                        throw new IllegalArgumentException("PBKDF2 iterations " + pbkdf2Iterations
                                + " outside configured decryption ceiling [1, " + pbkdf2MaxIterations + "]");
                    }
                }
                if (suite.isAsymmetricKem() && (pqPublicKey == null || pqPublicKey.isBlank())
                        && (pqPrivateKey == null || pqPrivateKey.isBlank())) {
                    throw new IllegalArgumentException(suite.cliName() + " requires a PQ public key and/or private key");
                }
                return new Config(this);
            }
        }
    }

    public Jsb3Encryptor(Config config) {
        if (config == null) {
            throw new IllegalArgumentException("config must not be null");
        }
        this.config = config;
        int cap = Math.max(1, config.derivedKeyCacheSize);
        this.derivedKeyCache = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<DerivedKeyId, byte[]> eldest) {
                if (size() > cap) {
                    Arrays.fill(eldest.getValue(), (byte) 0);
                    return true;
                }
                return false;
            }
        });
    }

    public Config config() {
        return config;
    }

    @Override
    public String encrypt(String message) {
        return encryptWithContext(message, null);
    }

    @Override
    public String decrypt(String encryptedMessage) {
        return decryptWithContext(encryptedMessage, null);
    }

    /** Encrypts {@code message} into Base64 {@code JSB\x03}, optionally binding {@code context} into AEAD AAD. */
    public String encryptWithContext(String message, String context) {
        if (message == null) {
            return null;
        }
        byte[] encrypted = encryptBytes(message.getBytes(StandardCharsets.UTF_8), context);
        return Base64.getEncoder().encodeToString(encrypted);
    }

    /** Decrypts a Base64 {@code JSB\x03} ciphertext, supplying {@code context} when {@code FLAG_CONTEXT_BOUND} is set. */
    public String decryptWithContext(String encryptedMessage, String context) {
        if (encryptedMessage == null) {
            return null;
        }
        byte[] decoded = Base64.getDecoder().decode(encryptedMessage.trim());
        byte[] plain = decryptBytes(decoded, context);
        return new String(plain, StandardCharsets.UTF_8);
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
        int flags = (context != null && !context.isEmpty()) ? Jsb3Envelope.FLAG_CONTEXT_BOUND : 0;
        return switch (config.suite) {
            case XAES_256_GCM -> encryptXaesRaw(plaintext, flags, context);
            case ARGON2ID_XAES_256_GCM -> encryptArgon2idXaes(plaintext, flags, context);
            case PBKDF2_XAES_256_GCM -> encryptPbkdf2Xaes(plaintext, flags, context);
            case ML_KEM_1024_AES_256_GCM, X25519_ML_KEM_768_AES_256_GCM, P384_ML_KEM_1024_AES_256_GCM ->
                    encryptKem(plaintext, flags, context);
            case KMS_ENVELOPE_XAES_256_GCM -> throw new IllegalArgumentException(
                    "Suite kms-envelope (0x20) requires KmsEnvelopeEncryptor with a KmsKeyWrapper");
        };
    }

    public byte[] decryptBytes(byte[] payload, String context) {
        if (payload == null) {
            return null;
        }
        Jsb3Envelope env = Jsb3Envelope.parse(payload);
        Jsb3Suite suite = env.suite();
        if (suite == null) {
            throw new EncryptionException("Unknown JSB3 suite ID: 0x" + Integer.toHexString(env.suiteId()));
        }
        if (suite != config.suite) {
            throw new EncryptionException("JSB3 suite mismatch: ciphertext uses " + suite.cliName()
                    + " but encryptor is configured for " + config.suite.cliName());
        }
        byte[] aad = Jsb3Envelope.computeAad(env.headerBytes(), env.flags(), context);
        return switch (suite) {
            case XAES_256_GCM -> Xaes256Gcm.decrypt(config.rawKey, env.nonce(), env.ciphertextWithTag(), aad, config.provider);
            case ARGON2ID_XAES_256_GCM -> decryptArgon2idXaes(env, aad);
            case PBKDF2_XAES_256_GCM -> decryptPbkdf2Xaes(env, aad);
            case ML_KEM_1024_AES_256_GCM, X25519_ML_KEM_768_AES_256_GCM, P384_ML_KEM_1024_AES_256_GCM ->
                    decryptKem(env, aad);
            case KMS_ENVELOPE_XAES_256_GCM -> throw new IllegalArgumentException(
                    "Suite kms-envelope (0x20) requires KmsEnvelopeEncryptor with a KmsKeyWrapper");
        };
    }

    private byte[] encryptXaesRaw(byte[] plaintext, int flags, String context) {
        byte[] header = Jsb3Envelope.encodeHeader(Jsb3Suite.XAES_256_GCM, flags, config.keyId, new byte[0]);
        byte[] aad = Jsb3Envelope.computeAad(header, flags, context);
        byte[] nonce = randomBytes(Xaes256Gcm.NONCE_BYTES);
        byte[] ct = Xaes256Gcm.encrypt(config.rawKey, nonce, plaintext, aad, config.provider);
        return Jsb3Envelope.pack(header, nonce, ct);
    }

    private byte[] encryptArgon2idXaes(byte[] plaintext, int flags, String context) {
        if (config.argon2Parallelism < 1 || config.argon2Parallelism > 255) {
            throw new IllegalArgumentException("Argon2id parallelism must be in [1, 255]: " + config.argon2Parallelism);
        }
        byte[] salt = randomBytes(SALT_BYTES);
        // SuiteParams: memoryKiB (4B BE) | iterations (4B BE) | parallelism (1B) | salt (16B) = 25 bytes
        byte[] params = ByteBuffer.allocate(9 + SALT_BYTES)
                .putInt(config.argon2MemoryKiB)
                .putInt(config.argon2Iterations)
                .put((byte) config.argon2Parallelism)
                .put(salt)
                .array();
        byte[] header = Jsb3Envelope.encodeHeader(Jsb3Suite.ARGON2ID_XAES_256_GCM, flags, config.keyId, params);
        byte[] aad = Jsb3Envelope.computeAad(header, flags, context);
        byte[] nonce = randomBytes(Xaes256Gcm.NONCE_BYTES);
        byte[] pwdBytes = new String(config.password).getBytes(StandardCharsets.UTF_8);
        byte[] derivedKey = null;
        try {
            derivedKey = Argon2id.deriveKey(pwdBytes, salt, config.argon2MemoryKiB,
                    config.argon2Iterations, config.argon2Parallelism, Xaes256Gcm.KEY_BYTES);
            byte[] ct = Xaes256Gcm.encrypt(derivedKey, nonce, plaintext, aad, config.provider);
            return Jsb3Envelope.pack(header, nonce, ct);
        } finally {
            Arrays.fill(pwdBytes, (byte) 0);
            if (derivedKey != null) {
                Arrays.fill(derivedKey, (byte) 0);
            }
        }
    }

    private byte[] decryptArgon2idXaes(Jsb3Envelope env, byte[] aad) {
        byte[] params = env.suiteParams();
        if (params.length != 9 + SALT_BYTES) {
            throw new EncryptionException("Invalid Argon2id JSB3 suiteParams length: " + params.length);
        }
        ByteBuffer buf = ByteBuffer.wrap(params);
        int m = buf.getInt();
        int t = buf.getInt();
        int p = buf.get() & 0xFF;
        byte[] salt = new byte[SALT_BYTES];
        buf.get(salt);
        Argon2id.validateBounds(m, t, p, config.argon2MaxMemoryKiB, config.argon2MaxIterations, config.argon2MaxParallelism);
        byte[] key = getOrDeriveArgon2Key(m, t, p, salt);
        try {
            return Xaes256Gcm.decrypt(key, env.nonce(), env.ciphertextWithTag(), aad, config.provider);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    private byte[] encryptPbkdf2Xaes(byte[] plaintext, int flags, String context) {
        byte[] salt = randomBytes(SALT_BYTES);
        // SuiteParams: prfId (1B) | iterations (4B BE) | salt (16B) = 21 bytes
        byte[] params = ByteBuffer.allocate(5 + SALT_BYTES)
                .put((byte) config.pbkdf2Prf)
                .putInt(config.pbkdf2Iterations)
                .put(salt)
                .array();
        byte[] header = Jsb3Envelope.encodeHeader(Jsb3Suite.PBKDF2_XAES_256_GCM, flags, config.keyId, params);
        byte[] aad = Jsb3Envelope.computeAad(header, flags, context);
        byte[] nonce = randomBytes(Xaes256Gcm.NONCE_BYTES);
        byte[] derivedKey = derivePbkdf2Key(config.pbkdf2Prf, config.pbkdf2Iterations, salt);
        try {
            byte[] ct = Xaes256Gcm.encrypt(derivedKey, nonce, plaintext, aad, config.provider);
            return Jsb3Envelope.pack(header, nonce, ct);
        } finally {
            Arrays.fill(derivedKey, (byte) 0);
        }
    }

    private byte[] decryptPbkdf2Xaes(Jsb3Envelope env, byte[] aad) {
        byte[] params = env.suiteParams();
        if (params.length != 5 + SALT_BYTES) {
            throw new EncryptionException("Invalid PBKDF2 JSB3 suiteParams length: " + params.length);
        }
        ByteBuffer buf = ByteBuffer.wrap(params);
        int prf = buf.get() & 0xFF;
        int iterations = buf.getInt();
        byte[] salt = new byte[SALT_BYTES];
        buf.get(salt);
        if (iterations < 1 || iterations > config.pbkdf2MaxIterations) {
            throw new EncryptionException("PBKDF2 iterations " + iterations + " outside allowed bounds [1, "
                    + config.pbkdf2MaxIterations + "]");
        }
        byte[] key = getOrDerivePbkdf2Key(prf, iterations, salt);
        try {
            return Xaes256Gcm.decrypt(key, env.nonce(), env.ciphertextWithTag(), aad, config.provider);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    private byte[] encryptKem(byte[] plaintext, int flags, String context) {
        if (config.pqPublicKey == null || config.pqPublicKey.isBlank()) {
            throw new IllegalStateException("Public key is required to encrypt with " + config.suite.cliName());
        }
        PostQuantumKeys.DecodedPublicKey pub = PostQuantumKeys.decodePublicKey(config.pqPublicKey, config.provider);
        if (pub.suite() != config.suite) {
            throw new IllegalArgumentException("Public key suite " + pub.suite().cliName()
                    + " does not match configured suite " + config.suite.cliName());
        }

        String variant = PostQuantumKeys.mlKemVariant(config.suite);
        KemBridge.EncapsulationResult pqEnc = KemBridge.encapsulate(pub.pqKey(), variant, config.provider);
        byte[] pqCt = pqEnc.ciphertext();
        byte[] pqSs = pqEnc.sharedSecret();
        byte[] classicalSs = null;
        byte[] aesKey = null;
        try {
            byte[] params;
            byte[] ikm;
            byte[] info;
            String hkdfAlg;
            if (config.suite == Jsb3Suite.ML_KEM_1024_AES_256_GCM) {
                params = pqCt;
                ikm = pqSs;
                hkdfAlg = Hkdf.HMAC_SHA384;
                info = concat(("jasypt-jsb3-" + config.suite.cliName()).getBytes(StandardCharsets.US_ASCII), pqCt);
            } else {
                KeyPair eph = generateClassicalEphemeral(config.suite);
                byte[] ephPubBytes = eph.getPublic().getEncoded();
                classicalSs = performKeyAgreement(config.suite, eph.getPrivate(), pub.classicalKey());
                // SuiteParams: ephPubLen(2B) | ephPub | pqCt
                params = ByteBuffer.allocate(2 + ephPubBytes.length + pqCt.length)
                        .putShort((short) ephPubBytes.length)
                        .put(ephPubBytes)
                        .put(pqCt)
                        .array();
                ikm = concat(pqSs, classicalSs);
                hkdfAlg = config.suite == Jsb3Suite.X25519_ML_KEM_768_AES_256_GCM
                        ? Hkdf.HMAC_SHA256 : Hkdf.HMAC_SHA384;
                info = concat(("jasypt-jsb3-" + config.suite.cliName()).getBytes(StandardCharsets.US_ASCII),
                        pqCt, ephPubBytes, pub.classicalEncoded());
            }
            aesKey = Hkdf.deriveKey(hkdfAlg, null, ikm, info, 32, config.provider);
            byte[] header = Jsb3Envelope.encodeHeader(config.suite, flags, config.keyId, params);
            byte[] aad = Jsb3Envelope.computeAad(header, flags, context);
            byte[] nonce = randomBytes(12);
            byte[] ct = aesGcm(Cipher.ENCRYPT_MODE, aesKey, nonce, plaintext, aad);
            return Jsb3Envelope.pack(header, nonce, ct);
        } finally {
            Arrays.fill(pqSs, (byte) 0);
            if (classicalSs != null) {
                Arrays.fill(classicalSs, (byte) 0);
            }
            if (aesKey != null) {
                Arrays.fill(aesKey, (byte) 0);
            }
        }
    }

    private byte[] decryptKem(Jsb3Envelope env, byte[] aad) {
        if (config.pqPrivateKey == null || config.pqPrivateKey.isBlank()) {
            throw new IllegalStateException("Private key is required to decrypt with " + config.suite.cliName());
        }
        PostQuantumKeys.DecodedPrivateKey priv = PostQuantumKeys.decodePrivateKey(config.pqPrivateKey, config.provider);
        if (priv.suite() != config.suite) {
            throw new IllegalArgumentException("Private key suite " + priv.suite().cliName()
                    + " does not match configured suite " + config.suite.cliName());
        }
        byte[] params = env.suiteParams();
        String variant = PostQuantumKeys.mlKemVariant(config.suite);
        byte[] pqSs = null;
        byte[] classicalSs = null;
        byte[] aesKey = null;
        try {
            byte[] ikm;
            byte[] info;
            String hkdfAlg;
            if (config.suite == Jsb3Suite.ML_KEM_1024_AES_256_GCM) {
                pqSs = KemBridge.decapsulate(priv.pqKey(), params, variant, config.provider);
                ikm = pqSs;
                hkdfAlg = Hkdf.HMAC_SHA384;
                info = concat(("jasypt-jsb3-" + config.suite.cliName()).getBytes(StandardCharsets.US_ASCII), params);
            } else {
                if (params.length < 2) {
                    throw new EncryptionException("Truncated hybrid KEM suiteParams");
                }
                int ephLen = ((params[0] & 0xFF) << 8) | (params[1] & 0xFF);
                if (ephLen == 0 || 2 + ephLen >= params.length) {
                    throw new EncryptionException("Invalid ephemeral public key length in hybrid KEM suiteParams: " + ephLen);
                }
                byte[] ephPubBytes = Arrays.copyOfRange(params, 2, 2 + ephLen);
                byte[] pqCt = Arrays.copyOfRange(params, 2 + ephLen, params.length);
                PublicKey ephPub = PostQuantumKeys.decodeClassicalPublicKey(config.suite, ephPubBytes);
                pqSs = KemBridge.decapsulate(priv.pqKey(), pqCt, variant, config.provider);
                classicalSs = performKeyAgreement(config.suite, priv.classicalKey(), ephPub);
                ikm = concat(pqSs, classicalSs);
                hkdfAlg = config.suite == Jsb3Suite.X25519_ML_KEM_768_AES_256_GCM
                        ? Hkdf.HMAC_SHA256 : Hkdf.HMAC_SHA384;
                info = concat(("jasypt-jsb3-" + config.suite.cliName()).getBytes(StandardCharsets.US_ASCII),
                        pqCt, ephPubBytes, priv.classicalPublicEncoded());
            }
            aesKey = Hkdf.deriveKey(hkdfAlg, null, ikm, info, 32, config.provider);
            return aesGcm(Cipher.DECRYPT_MODE, aesKey, env.nonce(), env.ciphertextWithTag(), aad);
        } finally {
            if (pqSs != null) {
                Arrays.fill(pqSs, (byte) 0);
            }
            if (classicalSs != null) {
                Arrays.fill(classicalSs, (byte) 0);
            }
            if (aesKey != null) {
                Arrays.fill(aesKey, (byte) 0);
            }
        }
    }

    private byte[] aesGcm(int mode, byte[] key, byte[] nonce, byte[] data, byte[] aad) {
        try {
            Cipher cipher = config.provider == null
                    ? Cipher.getInstance("AES/GCM/NoPadding")
                    : Cipher.getInstance("AES/GCM/NoPadding", config.provider);
            cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(GCM_TAG_BITS, nonce));
            if (aad != null && aad.length > 0) {
                cipher.updateAAD(aad);
            }
            return cipher.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("JSB3 AES-256-GCM operation failed", e);
        }
    }

    private static KeyPair generateClassicalEphemeral(Jsb3Suite suite) {
        try {
            if (suite == Jsb3Suite.X25519_ML_KEM_768_AES_256_GCM) {
                return KeyPairGenerator.getInstance("X25519").generateKeyPair();
            }
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
            kpg.initialize(new ECGenParameterSpec("secp384r1"), SECURE_RANDOM);
            return kpg.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("Unable to generate ephemeral classical key pair", e);
        }
    }

    private static byte[] performKeyAgreement(Jsb3Suite suite, java.security.PrivateKey priv, PublicKey pub) {
        try {
            String alg = suite == Jsb3Suite.X25519_ML_KEM_768_AES_256_GCM ? "X25519" : "ECDH";
            KeyAgreement ka = KeyAgreement.getInstance(alg);
            ka.init(priv);
            ka.doPhase(pub, true);
            return ka.generateSecret();
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("Classical key agreement failed for " + suite.cliName(), e);
        }
    }

    private byte[] getOrDeriveArgon2Key(int m, int t, int p, byte[] salt) {
        DerivedKeyId id = new DerivedKeyId(Jsb3Suite.ARGON2ID_XAES_256_GCM.id(), m, t, p, salt);
        synchronized (derivedKeyCache) {
            byte[] cached = derivedKeyCache.get(id);
            if (cached != null) {
                return cached.clone();
            }
        }
        byte[] pwdBytes = new String(config.password).getBytes(StandardCharsets.UTF_8);
        try {
            byte[] derived = Argon2id.deriveKey(pwdBytes, salt, m, t, p, Xaes256Gcm.KEY_BYTES);
            synchronized (derivedKeyCache) {
                byte[] existing = derivedKeyCache.get(id);
                if (existing != null) {
                    Arrays.fill(derived, (byte) 0);
                    return existing.clone();
                }
                derivedKeyCache.put(id, derived.clone());
            }
            return derived;
        } finally {
            Arrays.fill(pwdBytes, (byte) 0);
        }
    }

    private byte[] getOrDerivePbkdf2Key(int prf, int iterations, byte[] salt) {
        DerivedKeyId id = new DerivedKeyId(Jsb3Suite.PBKDF2_XAES_256_GCM.id(), prf, iterations, 0, salt);
        synchronized (derivedKeyCache) {
            byte[] cached = derivedKeyCache.get(id);
            if (cached != null) {
                return cached.clone();
            }
        }
        byte[] derived = derivePbkdf2Key(prf, iterations, salt);
        synchronized (derivedKeyCache) {
            byte[] existing = derivedKeyCache.get(id);
            if (existing != null) {
                Arrays.fill(derived, (byte) 0);
                return existing.clone();
            }
            derivedKeyCache.put(id, derived.clone());
        }
        return derived;
    }

    private byte[] derivePbkdf2Key(int prf, int iterations, byte[] salt) {
        String alg = switch (prf) {
            case PBKDF2_PRF_SHA256 -> "PBKDF2WithHmacSHA256";
            case PBKDF2_PRF_SHA512 -> "PBKDF2WithHmacSHA512";
            default -> throw new EncryptionException("Unknown PBKDF2 PRF ID in JSB3 header: " + prf);
        };
        PBEKeySpec spec = new PBEKeySpec(config.password, salt, iterations, Xaes256Gcm.KEY_BYTES * Byte.SIZE);
        try {
            SecretKeyFactory skf = config.provider == null
                    ? SecretKeyFactory.getInstance(alg)
                    : SecretKeyFactory.getInstance(alg, config.provider);
            SecretKey sk = skf.generateSecret(spec);
            return sk.getEncoded();
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("PBKDF2 key derivation failed", e);
        } finally {
            spec.clearPassword();
        }
    }

    private static byte[] randomBytes(int len) {
        byte[] out = new byte[len];
        SECURE_RANDOM.nextBytes(out);
        return out;
    }

    private static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] p : parts) {
            total += p.length;
        }
        byte[] out = new byte[total];
        int offset = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, offset, p.length);
            offset += p.length;
        }
        return out;
    }

    private static final class DerivedKeyId {
        private final int suiteId;
        private final int p1;
        private final int p2;
        private final int p3;
        private final byte[] salt;
        private final int hash;

        private DerivedKeyId(int suiteId, int p1, int p2, int p3, byte[] salt) {
            this.suiteId = suiteId;
            this.p1 = p1;
            this.p2 = p2;
            this.p3 = p3;
            this.salt = salt.clone();
            int h = 31 * suiteId + p1;
            h = 31 * h + p2;
            h = 31 * h + p3;
            this.hash = 31 * h + Arrays.hashCode(this.salt);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof DerivedKeyId that)) return false;
            return suiteId == that.suiteId && p1 == that.p1 && p2 == that.p2 && p3 == that.p3
                    && Arrays.equals(salt, that.salt);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }
}
