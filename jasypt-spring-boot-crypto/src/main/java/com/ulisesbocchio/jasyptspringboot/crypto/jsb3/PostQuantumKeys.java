package com.ulisesbocchio.jasyptspringboot.crypto.jsb3;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Key generation and PEM/Base64 serialization for {@code JSB\x03} Post-Quantum ({@code ML-KEM-1024}) and PQ/T Hybrid
 * ({@code X25519+ML-KEM-768}, {@code P-384+ML-KEM-1024}) suites, plus raw 256-bit symmetric keys.
 *
 * @since 7.2.0
 */
public final class PostQuantumKeys {

    private static final byte[] COMPOSITE_PUB_MAGIC = "JSBPQPK1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] COMPOSITE_PRIV_MAGIC = "JSBPQSK1".getBytes(StandardCharsets.US_ASCII);

    private static final String PEM_PQ_PUB_BEGIN = "-----BEGIN JASYPT PQ PUBLIC KEY-----";
    private static final String PEM_PQ_PUB_END = "-----END JASYPT PQ PUBLIC KEY-----";
    private static final String PEM_PQ_PRIV_BEGIN = "-----BEGIN JASYPT PQ PRIVATE KEY-----";
    private static final String PEM_PQ_PRIV_END = "-----END JASYPT PQ PRIVATE KEY-----";
    private static final String PEM_PUB_BEGIN = "-----BEGIN PUBLIC KEY-----";
    private static final String PEM_PUB_END = "-----END PUBLIC KEY-----";
    private static final String PEM_PRIV_BEGIN = "-----BEGIN PRIVATE KEY-----";
    private static final String PEM_PRIV_END = "-----END PRIVATE KEY-----";

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private PostQuantumKeys() {
    }

    /** Encoded PEM key pair for CLI/config export. */
    public record GeneratedKeyPair(Jsb3Suite suite, String publicKeyPem, String privateKeyPem) {
    }

    /** Decoded public key material for a PQ or PQ/T hybrid suite. */
    public record DecodedPublicKey(Jsb3Suite suite, PublicKey classicalKey, byte[] classicalEncoded, PublicKey pqKey) {
    }

    /** Decoded private key material for a PQ or PQ/T hybrid suite. */
    public record DecodedPrivateKey(Jsb3Suite suite, PrivateKey classicalKey, PublicKey classicalPublicKeyIfEmbedded,
                                    byte[] classicalPublicEncoded, PrivateKey pqKey) {
    }

    /** Generates a random 256-bit (32-byte) raw AES/XAES key encoded as standard Base64. */
    public static String generateRawAes256KeyBase64() {
        byte[] key = new byte[Xaes256Gcm.KEY_BYTES];
        SECURE_RANDOM.nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    /** Generates a PEM-encoded key pair for {@code ML-KEM-1024}, {@code X25519+ML-KEM-768}, or {@code P-384+ML-KEM-1024}. */
    public static GeneratedKeyPair generateKeyPair(Jsb3Suite suite, Provider provider) {
        if (suite == null || !suite.isAsymmetricKem()) {
            throw new IllegalArgumentException("Suite is not an asymmetric PQ/hybrid KEM suite: " + suite);
        }
        return switch (suite) {
            case ML_KEM_1024_AES_256_GCM -> {
                KeyPair pq = KemBridge.generateMlKemKeyPair("ML-KEM-1024", provider);
                yield new GeneratedKeyPair(
                        suite,
                        toPem(PEM_PUB_BEGIN, PEM_PUB_END, pq.getPublic().getEncoded()),
                        toPem(PEM_PRIV_BEGIN, PEM_PRIV_END, pq.getPrivate().getEncoded()));
            }
            case X25519_ML_KEM_768_AES_256_GCM -> generateComposite(suite, "X25519", null, "ML-KEM-768", provider);
            case P384_ML_KEM_1024_AES_256_GCM -> generateComposite(suite, "EC", "secp384r1", "ML-KEM-1024", provider);
            default -> throw new IllegalArgumentException("Unsupported PQ suite: " + suite);
        };
    }

    private static GeneratedKeyPair generateComposite(Jsb3Suite suite, String classicalAlg, String curveName,
                                                      String mlKemVariant, Provider provider) {
        try {
            KeyPairGenerator clGen = KeyPairGenerator.getInstance(classicalAlg);
            if (curveName != null) {
                clGen.initialize(new ECGenParameterSpec(curveName), SECURE_RANDOM);
            }
            KeyPair cl = clGen.generateKeyPair();
            KeyPair pq = KemBridge.generateMlKemKeyPair(mlKemVariant, provider);

            byte[] clPub = cl.getPublic().getEncoded();
            byte[] pqPub = pq.getPublic().getEncoded();
            byte[] clPriv = cl.getPrivate().getEncoded();
            byte[] pqPriv = pq.getPrivate().getEncoded();

            // Composite public key: magic(8) | suite(1) | clPubLen(2) | clPub | pqPubLen(2) | pqPub
            ByteBuffer pubBuf = ByteBuffer.allocate(8 + 1 + 2 + clPub.length + 2 + pqPub.length);
            pubBuf.put(COMPOSITE_PUB_MAGIC)
                    .put((byte) suite.id())
                    .putShort((short) clPub.length).put(clPub)
                    .putShort((short) pqPub.length).put(pqPub);

            // Composite private key: magic(8) | suite(1) | clPubLen(2) | clPub | clPrivLen(2) | clPriv | pqPrivLen(2) | pqPriv
            // Including clPub allows decapsulation to bind pk_cl in HKDF info without requiring the separate public key file!
            ByteBuffer privBuf = ByteBuffer.allocate(8 + 1 + 2 + clPub.length + 2 + clPriv.length + 2 + pqPriv.length);
            privBuf.put(COMPOSITE_PRIV_MAGIC)
                    .put((byte) suite.id())
                    .putShort((short) clPub.length).put(clPub)
                    .putShort((short) clPriv.length).put(clPriv)
                    .putShort((short) pqPriv.length).put(pqPriv);

            return new GeneratedKeyPair(
                    suite,
                    toPem(PEM_PQ_PUB_BEGIN, PEM_PQ_PUB_END, pubBuf.array()),
                    toPem(PEM_PQ_PRIV_BEGIN, PEM_PQ_PRIV_END, privBuf.array()));
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("Unable to generate hybrid key pair for " + suite.cliName(), e);
        }
    }

    /** Decodes a PEM or Base64 PQ/hybrid public key. */
    public static DecodedPublicKey decodePublicKey(String encoded, Provider provider) {
        byte[] raw = decodePemOrBase64(encoded);
        if (startsWith(raw, COMPOSITE_PUB_MAGIC)) {
            ByteBuffer buf = ByteBuffer.wrap(raw);
            buf.position(COMPOSITE_PUB_MAGIC.length);
            int suiteId = buf.get() & 0xFF;
            Jsb3Suite suite = Jsb3Suite.fromId(suiteId);
            if (suite == null || !suite.isAsymmetricKem() || suite == Jsb3Suite.ML_KEM_1024_AES_256_GCM) {
                throw new IllegalArgumentException("Unsupported composite PQ public key suite ID: " + suiteId);
            }
            byte[] clPub = readLengthPrefixed(buf);
            byte[] pqPub = readLengthPrefixed(buf);
            PublicKey clKey = decodeClassicalPublicKey(suite, clPub);
            PublicKey pqKey = KemBridge.decodeMlKemPublicKey(pqPub, mlKemVariant(suite), provider);
            return new DecodedPublicKey(suite, clKey, clPub, pqKey);
        }
        // Standard X.509 ML-KEM-1024 public key
        PublicKey pqKey = KemBridge.decodeMlKemPublicKey(raw, "ML-KEM-1024", provider);
        return new DecodedPublicKey(Jsb3Suite.ML_KEM_1024_AES_256_GCM, null, null, pqKey);
    }

    /** Decodes a PEM or Base64 PQ/hybrid private key. */
    public static DecodedPrivateKey decodePrivateKey(String encoded, Provider provider) {
        byte[] raw = decodePemOrBase64(encoded);
        if (startsWith(raw, COMPOSITE_PRIV_MAGIC)) {
            ByteBuffer buf = ByteBuffer.wrap(raw);
            buf.position(COMPOSITE_PRIV_MAGIC.length);
            int suiteId = buf.get() & 0xFF;
            Jsb3Suite suite = Jsb3Suite.fromId(suiteId);
            if (suite == null || !suite.isAsymmetricKem() || suite == Jsb3Suite.ML_KEM_1024_AES_256_GCM) {
                throw new IllegalArgumentException("Unsupported composite PQ private key suite ID: " + suiteId);
            }
            byte[] clPub = readLengthPrefixed(buf);
            byte[] clPriv = readLengthPrefixed(buf);
            byte[] pqPriv = readLengthPrefixed(buf);
            PublicKey clPubKey = decodeClassicalPublicKey(suite, clPub);
            PrivateKey clPrivKey = decodeClassicalPrivateKey(suite, clPriv);
            PrivateKey pqPrivKey = KemBridge.decodeMlKemPrivateKey(pqPriv, mlKemVariant(suite), provider);
            return new DecodedPrivateKey(suite, clPrivKey, clPubKey, clPub, pqPrivKey);
        }
        PrivateKey pqKey = KemBridge.decodeMlKemPrivateKey(raw, "ML-KEM-1024", provider);
        return new DecodedPrivateKey(Jsb3Suite.ML_KEM_1024_AES_256_GCM, null, null, null, pqKey);
    }

    static String mlKemVariant(Jsb3Suite suite) {
        return switch (suite) {
            case X25519_ML_KEM_768_AES_256_GCM -> "ML-KEM-768";
            case ML_KEM_1024_AES_256_GCM, P384_ML_KEM_1024_AES_256_GCM -> "ML-KEM-1024";
            default -> throw new IllegalArgumentException("Not an ML-KEM suite: " + suite);
        };
    }

    static PublicKey decodeClassicalPublicKey(Jsb3Suite suite, byte[] x509) {
        try {
            String alg = suite == Jsb3Suite.X25519_ML_KEM_768_AES_256_GCM ? "X25519" : "EC";
            return KeyFactory.getInstance(alg).generatePublic(new X509EncodedKeySpec(x509));
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("Unable to decode classical public key for " + suite.cliName(), e);
        }
    }

    private static PrivateKey decodeClassicalPrivateKey(Jsb3Suite suite, byte[] pkcs8) {
        try {
            String alg = suite == Jsb3Suite.X25519_ML_KEM_768_AES_256_GCM ? "X25519" : "EC";
            return KeyFactory.getInstance(alg).generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("Unable to decode classical private key for " + suite.cliName(), e);
        }
    }

    private static byte[] readLengthPrefixed(ByteBuffer buf) {
        if (buf.remaining() < 2) {
            throw new IllegalArgumentException("Truncated composite PQ key payload");
        }
        int len = buf.getShort() & 0xFFFF;
        if (len == 0 || buf.remaining() < len) {
            throw new IllegalArgumentException("Invalid component length in composite PQ key: " + len);
        }
        byte[] out = new byte[len];
        buf.get(out);
        return out;
    }

    private static byte[] decodePemOrBase64(String input) {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("Key material must not be blank");
        }
        StringBuilder b64 = new StringBuilder(input.length());
        for (String line : input.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("-----")) {
                continue;
            }
            b64.append(trimmed);
        }
        return Base64.getDecoder().decode(b64.toString());
    }

    private static String toPem(String begin, String end, byte[] der) {
        String encoded = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(der);
        return begin + "\n" + encoded + "\n" + end + "\n";
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
