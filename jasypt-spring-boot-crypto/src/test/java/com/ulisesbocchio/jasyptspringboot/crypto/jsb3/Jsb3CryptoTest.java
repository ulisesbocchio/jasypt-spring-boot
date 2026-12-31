package com.ulisesbocchio.jasyptspringboot.crypto.jsb3;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Jsb3CryptoTest {

    private static final HexFormat HEX = HexFormat.of();

    @Test
    void xaes256GcmMatchesOfficialC2spTestVectors() {
        // C2SP XAES-256-GCM Vector 1 (empty AAD)
        byte[] key1 = new byte[32];
        Arrays.fill(key1, (byte) 0x01);
        byte[] nonce = "ABCDEFGHIJKLMNOPQRSTUVWX".getBytes(StandardCharsets.US_ASCII);
        byte[] pt = "XAES-256-GCM".getBytes(StandardCharsets.US_ASCII);

        byte[] ct1 = Xaes256Gcm.encrypt(key1, nonce, pt, null, null);
        assertThat(HEX.formatHex(ct1))
                .isEqualTo("ce546ef63c9cc60765923609b33a9a1974e96e52daf2fcf7075e2271");
        assertThat(Xaes256Gcm.decrypt(key1, nonce, ct1, null, null)).isEqualTo(pt);

        // C2SP XAES-256-GCM Vector 2 (with AAD)
        byte[] key2 = new byte[32];
        Arrays.fill(key2, (byte) 0x03);
        byte[] aad = "c2sp.org/XAES-256-GCM".getBytes(StandardCharsets.US_ASCII);
        byte[] ct2 = Xaes256Gcm.encrypt(key2, nonce, pt, aad, null);
        assertThat(HEX.formatHex(ct2))
                .isEqualTo("986ec1832593df5443a179437fd083bf3fdb41abd740a21f71eb769d");
        assertThat(Xaes256Gcm.decrypt(key2, nonce, ct2, aad, null)).isEqualTo(pt);

        // Wrong AAD rejected
        assertThatThrownBy(() -> Xaes256Gcm.decrypt(key2, nonce, ct2, "wrong-aad".getBytes(StandardCharsets.UTF_8), null))
                .isInstanceOf(EncryptionException.class);
    }

    @Test
    void hkdfSha256MatchesRfc5869TestVector1() {
        byte[] ikm = HEX.parseHex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b");
        byte[] salt = HEX.parseHex("000102030405060708090a0b0c");
        byte[] info = HEX.parseHex("f0f1f2f3f4f5f6f7f8f9");
        byte[] okm = Hkdf.deriveKey(Hkdf.HMAC_SHA256, salt, ikm, info, 42, null);
        assertThat(HEX.formatHex(okm))
                .isEqualTo("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865");
    }

    @Test
    void blake2bMatchesRfc7693AbcVector() {
        byte[] digest = Blake2b.digest("abc".getBytes(StandardCharsets.US_ASCII), 64);
        assertThat(HEX.formatHex(digest))
                .isEqualTo("ba80a53f981c4d0d6a2797b69f12f6e94c212f14685ac4b74b12bb6fdbffa2d1"
                        + "7d87c5392aab792dc252d5de4533cc9518d38aa8dbf1925ab92386edd4009923");
    }

    @Test
    void argon2idMatchesRfc9106OfficialVectorAndBouncyCastleOracle() {
        // RFC 9106 Section 5.3 Argon2id official test vector
        byte[] pwd = filled(32, 0x01);
        byte[] salt = filled(16, 0x02);
        byte[] secret = filled(8, 0x03);
        byte[] ad = filled(12, 0x04);
        byte[] tag = Argon2id.deriveKey(pwd, salt, secret, ad, 32, 3, 4, 32);
        assertThat(HEX.formatHex(tag))
                .isEqualTo("0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659");

        // Cross-verify against Bouncy Castle Argon2BytesGenerator across multiple (m, t, p) combos
        int[][] cases = {
                {64, 3, 2},
                {128, 2, 4},
                {Argon2id.DEFAULT_MEMORY_KIB, Argon2id.DEFAULT_ITERATIONS, Argon2id.DEFAULT_PARALLELISM}
        };
        byte[] testPwd = "correct-horse-battery-staple".getBytes(StandardCharsets.UTF_8);
        byte[] testSalt = "0123456789abcdef".getBytes(StandardCharsets.US_ASCII);
        for (int[] c : cases) {
            byte[] ours = Argon2id.deriveKey(testPwd, testSalt, c[0], c[1], c[2], 32);
            Argon2BytesGenerator bc = new Argon2BytesGenerator();
            bc.init(new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withMemoryAsKB(c[0])
                    .withIterations(c[1])
                    .withParallelism(c[2])
                    .withSalt(testSalt)
                    .build());
            byte[] expected = new byte[32];
            bc.generateBytes(testPwd, expected);
            assertThat(ours)
                    .as("Argon2id mismatch for m=%d, t=%d, p=%d", c[0], c[1], c[2])
                    .isEqualTo(expected);
        }
    }

    @Test
    void allSixJsb3SuitesRoundTripWithKeyIdContextBindingAndTamperDetection() {
        // 1. Raw XAES-256-GCM (0x01)
        String rawKey = PostQuantumKeys.generateRawAes256KeyBase64();
        Jsb3Encryptor xaes = new Jsb3Encryptor(Jsb3Encryptor.Config.builder(Jsb3Suite.XAES_256_GCM)
                .keyId("k2027q1")
                .rawKeyBase64(rawKey)
                .build());
        verifyRoundTripAndSecurity(xaes, "k2027q1", "xaes-secret-value");

        // 2. Argon2id + XAES-256-GCM (0x02)
        Jsb3Encryptor argon2 = new Jsb3Encryptor(Jsb3Encryptor.Config.builder(Jsb3Suite.ARGON2ID_XAES_256_GCM)
                .keyId("pw-argon2")
                .password("super-passphrase")
                .argon2MemoryKiB(1024)
                .argon2Iterations(2)
                .argon2Parallelism(1)
                .build());
        verifyRoundTripAndSecurity(argon2, "pw-argon2", "argon2-secret-value");

        // Argon2id DoS ceiling rejection
        String argonCt = argon2.encrypt("dos-check");
        Jsb3Encryptor strictCap = new Jsb3Encryptor(Jsb3Encryptor.Config.builder(Jsb3Suite.ARGON2ID_XAES_256_GCM)
                .password("super-passphrase")
                .argon2MemoryKiB(512)
                .argon2MaxMemoryKiB(512)
                .build());
        assertThatThrownBy(() -> strictCap.decrypt(argonCt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside allowed bounds");

        // 3. PBKDF2 + XAES-256-GCM (0x03)
        Jsb3Encryptor pbkdf2 = new Jsb3Encryptor(Jsb3Encryptor.Config.builder(Jsb3Suite.PBKDF2_XAES_256_GCM)
                .keyId("pw-pbkdf2")
                .password("super-passphrase")
                .pbkdf2Prf(Jsb3Encryptor.PBKDF2_PRF_SHA512)
                .pbkdf2Iterations(10_000)
                .build());
        verifyRoundTripAndSecurity(pbkdf2, "pw-pbkdf2", "pbkdf2-secret-value");

        // 4-6. All three Post-Quantum & PQ/T Hybrid KEM suites (0x10, 0x11, 0x12)
        assertThat(KemBridge.isMlKemAvailable(null)).isTrue();
        for (Jsb3Suite pqSuite : new Jsb3Suite[]{
                Jsb3Suite.ML_KEM_1024_AES_256_GCM,
                Jsb3Suite.X25519_ML_KEM_768_AES_256_GCM,
                Jsb3Suite.P384_ML_KEM_1024_AES_256_GCM
        }) {
            PostQuantumKeys.GeneratedKeyPair kp = PostQuantumKeys.generateKeyPair(pqSuite, null);
            Jsb3Encryptor pubOnly = new Jsb3Encryptor(Jsb3Encryptor.Config.builder(pqSuite)
                    .keyId("pq-" + pqSuite.cliName())
                    .pqPublicKey(kp.publicKeyPem())
                    .build());
            Jsb3Encryptor privOnly = new Jsb3Encryptor(Jsb3Encryptor.Config.builder(pqSuite)
                    .keyId("pq-" + pqSuite.cliName())
                    .pqPrivateKey(kp.privateKeyPem())
                    .build());

            String ct = pubOnly.encrypt("pq-secret-" + pqSuite.cliName());
            byte[] raw = Base64.getDecoder().decode(ct);
            assertThat(Jsb3Envelope.isJsb3(raw)).isTrue();
            assertThat(Jsb3Envelope.peekKeyId(raw)).isEqualTo("pq-" + pqSuite.cliName());
            assertThat(privOnly.decrypt(ct)).isEqualTo("pq-secret-" + pqSuite.cliName());

            // Context binding prevents ciphertext swap across property names
            String boundCt = pubOnly.encryptWithContext("db-secret", "spring.datasource.password");
            assertThat(privOnly.decryptWithContext(boundCt, "spring.datasource.password")).isEqualTo("db-secret");
            assertThatThrownBy(() -> privOnly.decryptWithContext(boundCt, "other.property"))
                    .isInstanceOf(EncryptionException.class);
        }
    }

    @Test
    void kemBridgeUsesRawSharedSecretAcrossJdkAndBouncyCastleAndRejectsWrongMlKemParameterSet() throws Exception {
        // Verify BC KEMGenerateSpec/KEMExtractSpec use withNoKdf() (raw 32-byte FIPS 203 shared secret matching javax.crypto.KEM)
        java.security.Provider bc = new org.bouncycastle.jce.provider.BouncyCastleProvider();
        java.security.KeyPair kp1024 = KemBridge.generateMlKemKeyPair("ML-KEM-1024", bc);
        KemBridge.EncapsulationResult bcEnc = KemBridge.encapsulateBouncyCastleJdk17(kp1024.getPublic(), bc);
        assertThat(bcEnc.sharedSecret()).hasSize(32);
        byte[] bcDec = KemBridge.decapsulateBouncyCastleJdk17(kp1024.getPrivate(), bcEnc.ciphertext(), bc);
        assertThat(bcDec).isEqualTo(bcEnc.sharedSecret());

        // Cross-check against explicit BC KEMExtractSpec.Builder.withNoKdf() and contrast with default KDF3
        javax.crypto.KeyGenerator kgRaw = javax.crypto.KeyGenerator.getInstance("ML-KEM", bc);
        kgRaw.init(new org.bouncycastle.jcajce.spec.KEMExtractSpec.Builder(kp1024.getPrivate(), bcEnc.ciphertext(), "AES", 256)
                .withNoKdf().build());
        assertThat(kgRaw.generateKey().getEncoded()).isEqualTo(bcEnc.sharedSecret());

        javax.crypto.KeyGenerator kgKdf = javax.crypto.KeyGenerator.getInstance("ML-KEM", bc);
        kgKdf.init(new org.bouncycastle.jcajce.spec.KEMExtractSpec(kp1024.getPrivate(), bcEnc.ciphertext(), "AES"));
        assertThat(kgKdf.generateKey().getEncoded()).isNotEqualTo(bcEnc.sharedSecret());

        // On JDK 21+, verify direct cross-runtime exchange between javax.crypto.KEM and BC JDK 17 fallback
        if (Runtime.version().feature() >= 21) {
            byte[] decViaKem = KemBridge.decapsulate(kp1024.getPrivate(), bcEnc.ciphertext(), "ML-KEM-1024", null);
            assertThat(decViaKem).isEqualTo(bcEnc.sharedSecret());
            KemBridge.EncapsulationResult jdkEnc = KemBridge.encapsulate(kp1024.getPublic(), "ML-KEM-1024", null);
            byte[] decViaBc = KemBridge.decapsulateBouncyCastleJdk17(kp1024.getPrivate(), jdkEnc.ciphertext(), bc);
            assertThat(decViaBc).isEqualTo(jdkEnc.sharedSecret());
        }

        // Reject standalone ML-KEM-768 keys imported as ML-KEM-1024
        java.security.KeyPair kp768 = KemBridge.generateMlKemKeyPair("ML-KEM-768", bc);
        String pub768B64 = Base64.getEncoder().encodeToString(kp768.getPublic().getEncoded());
        String priv768B64 = Base64.getEncoder().encodeToString(kp768.getPrivate().getEncoded());
        assertThatThrownBy(() -> PostQuantumKeys.decodePublicKey(pub768B64, bc))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ML-KEM-1024");
        assertThatThrownBy(() -> PostQuantumKeys.decodePrivateKey(priv768B64, bc))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ML-KEM-1024");
    }

    @Test
    void jsb3BuilderDefensivelyCopiesSecretsValidatesBoundsAndHandlesConcurrentCacheEviction() {
        // 1. Defensive array copies on setter input
        byte[] mutableKey = filled(32, 0x42);
        Jsb3Encryptor.Config.Builder keyBuilder = Jsb3Encryptor.Config.builder(Jsb3Suite.XAES_256_GCM).rawKey(mutableKey);
        Arrays.fill(mutableKey, (byte) 0);
        Jsb3Encryptor rawEnc = new Jsb3Encryptor(keyBuilder.build());
        String ct = rawEnc.encrypt("defensive-copy-ok");
        Jsb3Encryptor verifier = new Jsb3Encryptor(Jsb3Encryptor.Config.builder(Jsb3Suite.XAES_256_GCM)
                .rawKey(filled(32, 0x42)).build());
        assertThat(verifier.decrypt(ct)).isEqualTo("defensive-copy-ok");

        char[] mutablePwd = "secret-pass".toCharArray();
        Jsb3Encryptor.Config.Builder pwdBuilder = Jsb3Encryptor.Config.builder(Jsb3Suite.PBKDF2_XAES_256_GCM)
                .password(mutablePwd).pbkdf2Iterations(10);
        Arrays.fill(mutablePwd, '\0');
        Jsb3Encryptor pwdEnc = new Jsb3Encryptor(pwdBuilder.build());
        assertThat(pwdEnc.decrypt(pwdEnc.encrypt("pwd-copy-ok"))).isEqualTo("pwd-copy-ok");

        // 2. Reject inconsistent writer parameters vs reader ceilings and parallelism > 255
        assertThatThrownBy(() -> Jsb3Encryptor.Config.builder(Jsb3Suite.PBKDF2_XAES_256_GCM)
                .password("pw").pbkdf2Iterations(11).pbkdf2MaxIterations(10).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Jsb3Encryptor.Config.builder(Jsb3Suite.ARGON2ID_XAES_256_GCM)
                .password("pw").argon2MemoryKiB(2048).argon2MaxMemoryKiB(1024).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Jsb3Encryptor.Config.builder(Jsb3Suite.ARGON2ID_XAES_256_GCM)
                .password("pw").argon2MemoryKiB(2048).argon2Iterations(1).argon2Parallelism(256).argon2MaxParallelism(256).build())
                .isInstanceOf(IllegalArgumentException.class);

        // 3. Cache eviction returns call-owned copies (never use-after-zero under eviction)
        Jsb3Encryptor tinyCacheEnc = new Jsb3Encryptor(Jsb3Encryptor.Config.builder(Jsb3Suite.PBKDF2_XAES_256_GCM)
                .password("evict-pw").pbkdf2Iterations(5).derivedKeyCacheSize(1).build());
        String ct1 = tinyCacheEnc.encrypt("v1");
        String ct2 = tinyCacheEnc.encrypt("v2");
        assertThat(tinyCacheEnc.decrypt(ct1)).isEqualTo("v1");
        assertThat(tinyCacheEnc.decrypt(ct2)).isEqualTo("v2");
        assertThat(tinyCacheEnc.decrypt(ct1)).isEqualTo("v1");
    }

    private static void verifyRoundTripAndSecurity(Jsb3Encryptor encryptor, String expectedKid, String secret) {
        String ct = encryptor.encrypt(secret);
        byte[] raw = Base64.getDecoder().decode(ct);
        assertThat(Jsb3Envelope.isJsb3(raw)).isTrue();
        assertThat(Jsb3Envelope.peekKeyId(raw)).isEqualTo(expectedKid);
        assertThat(encryptor.decrypt(ct)).isEqualTo(secret);

        // Tampering with KeyID header breaks AEAD AAD authentication
        byte[] tampered = raw.clone();
        tampered[7] ^= 0x01;
        assertThatThrownBy(() -> encryptor.decrypt(Base64.getEncoder().encodeToString(tampered)))
                .isInstanceOf(EncryptionException.class);

        // Context binding
        String bound = encryptor.encryptWithContext(secret, "app.db.password");
        assertThat(encryptor.decryptWithContext(bound, "app.db.password")).isEqualTo(secret);
        assertThatThrownBy(() -> encryptor.decryptWithContext(bound, "app.other.password"))
                .isInstanceOf(EncryptionException.class);
    }

    private static byte[] filled(int len, int val) {
        byte[] b = new byte[len];
        Arrays.fill(b, (byte) val);
        return b;
    }
}
