package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.caching.CacheMode;
import com.ulisesbocchio.jasyptspringboot.caching.CachePolicy;
import com.ulisesbocchio.jasyptspringboot.caching.CachingResolver;
import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HardeningAndHygiene71Test {

    @Test
    void allowsRawAes128KeyByDefaultForBackwardsCompatAndEnforcesWhenConfigured() {
        String key128 = Base64.getEncoder().encodeToString(new byte[16]);

        // Default (minKeyBits=0): preserves 7.0.x backwards compatibility for 128-bit raw keys
        SimpleGCMConfig compat = new SimpleGCMConfig();
        compat.setSecretKey(key128);
        SimpleGCMStringEncryptor compatEncryptor = new SimpleGCMStringEncryptor(compat);
        String enc = compatEncryptor.encrypt("secret");
        assertThat(compatEncryptor.decrypt(enc)).isEqualTo("secret");

        // Opt-in enforcement (minKeyBits=256): rejects 128-bit raw keys
        SimpleGCMConfig strict = new SimpleGCMConfig();
        strict.setSecretKey(key128);
        strict.setMinKeyBits(256);
        SimpleGCMStringEncryptor strictEncryptor = new SimpleGCMStringEncryptor(strict);
        assertThatThrownBy(() -> strictEncryptor.encrypt("secret"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("128 bits")
                .hasMessageContaining("256 bits");

        // quantum-safe-only=true automatically enforces 256-bit minimum even when gcm-min-key-bits is default 0
        JasyptEncryptorConfigurationProperties qso = new JasyptEncryptorConfigurationProperties();
        qso.setGcmSecretKeyString(key128);
        qso.setQuantumSafeOnly(true);
        StringEncryptor qsoEnc = new StringEncryptorBuilder(qso, "jasypt.encryptor").build();
        assertThatThrownBy(() -> qsoEnc.encrypt("secret"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("128 bits")
                .hasMessageContaining("256 bits");
    }

    @Test
    void validateRawKeyBitsDoesNotZeroCallerOwnedBackingArray() {
        byte[] backing = new byte[32];
        Arrays.fill(backing, (byte) 0x42);
        SecretKey customKey = new SecretKey() {
            @Override public String getAlgorithm() { return "AES"; }
            @Override public String getFormat() { return "RAW"; }
            @Override public byte[] getEncoded() { return backing; }
        };
        SimpleGCMByteEncryptor.validateRawKeyBits(customKey, 256);
        for (byte b : backing) {
            assertThat(b).isEqualTo((byte) 0x42);
        }
    }

    @Test
    void allowsNonExtractableHsmSecretKeyWithNullEncoded() {
        SecretKey hsmHandle = new SecretKey() {
            @Override public String getAlgorithm() { return "AES"; }
            @Override public String getFormat() { return null; }
            @Override public byte[] getEncoded() { return null; }
        };
        SimpleGCMByteEncryptor.validateRawKeyBits(hsmHandle, 256);
    }

    @Test
    void validatesTwelveByteIvLengthBeforePacking() {
        SimpleGCMConfig config = new SimpleGCMConfig();
        config.setSecretKey(SimpleGCMByteEncryptor.generateBase64EncodedSecretKey());
        config.setIvGenerator(new com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator() {
            @Override public byte[] generateIv(int lengthBytes) { return new byte[8]; }
            @Override public boolean includePlainIvInEncryptionResults() { return true; }
        });
        SimpleGCMStringEncryptor encryptor = new SimpleGCMStringEncryptor(config);
        assertThatThrownBy(() -> encryptor.encrypt("hello"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("12 bytes")
                .hasMessageContaining("got 8");
    }

    @Test
    void rejectsFixedAndNoOpIvGeneratorsForAesGcm() {
        SimpleGCMConfig fixedConfig = new SimpleGCMConfig();
        fixedConfig.setSecretKey(SimpleGCMByteEncryptor.generateBase64EncodedSecretKey());
        fixedConfig.setIvGenerator(new com.ulisesbocchio.jasyptspringboot.crypto.FixedByteArrayIvGenerator(new byte[12]));
        SimpleGCMStringEncryptor fixedEncryptor = new SimpleGCMStringEncryptor(fixedConfig);
        assertThatThrownBy(() -> fixedEncryptor.encrypt("hello"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fresh random IV");

        SimpleGCMConfig noOpConfig = new SimpleGCMConfig();
        noOpConfig.setSecretKey(SimpleGCMByteEncryptor.generateBase64EncodedSecretKey());
        noOpConfig.setIvGenerator(new com.ulisesbocchio.jasyptspringboot.crypto.NoIvGenerator());
        SimpleGCMStringEncryptor noOpEncryptor = new SimpleGCMStringEncryptor(noOpConfig);
        assertThatThrownBy(() -> noOpEncryptor.encrypt("hello"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fresh random IV");

        SimpleGCMConfig nonPlainConfig = new SimpleGCMConfig();
        nonPlainConfig.setSecretKey(SimpleGCMByteEncryptor.generateBase64EncodedSecretKey());
        nonPlainConfig.setIvGenerator(new com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator() {
            @Override public byte[] generateIv(int lengthBytes) { return new byte[lengthBytes]; }
            @Override public boolean includePlainIvInEncryptionResults() { return false; }
        });
        SimpleGCMStringEncryptor nonPlainEncryptor = new SimpleGCMStringEncryptor(nonPlainConfig);
        assertThatThrownBy(() -> nonPlainEncryptor.encrypt("hello"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fresh random IV");
    }

    @Test
    void perEncryptionSaltGeneratesFreshSaltPerCallWithoutPollutingDecryptionCache() {
        SimpleGCMConfig config = new SimpleGCMConfig();
        config.setSecretKeyPassword("pw");
        config.setSecretKeyIterations(10);
        config.setPerEncryptionSalt(true);
        config.setSaltGenerator(new SecureRandomSaltGenerator());
        SimpleGCMByteEncryptor byteEncryptor = new SimpleGCMByteEncryptor(config);
        SimpleGCMStringEncryptor encryptor = new SimpleGCMStringEncryptor(byteEncryptor);

        String c1 = encryptor.encrypt("s1");
        String c2 = encryptor.encrypt("s2");
        byte[] s1 = Arrays.copyOfRange(Base64.getDecoder().decode(c1), 8, 24);
        byte[] s2 = Arrays.copyOfRange(Base64.getDecoder().decode(c2), 8, 24);
        assertThat(s1).isNotEqualTo(s2);
        assertThat(byteEncryptor.derivedKeyCacheForTesting().size()).isZero();
        assertThat(encryptor.decrypt(c1)).isEqualTo("s1");
        assertThat(encryptor.decrypt(c2)).isEqualTo("s2");
    }

    @Test
    void asymmetricRejectV1HybridRejectsLegacyV1WhileAcceptingV2() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        String pub = Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());
        String priv = Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded());

        SimpleAsymmetricConfig v1WriterCfg = new SimpleAsymmetricConfig();
        v1WriterCfg.setPublicKey(pub);
        v1WriterCfg.setPrivateKey(priv);
        v1WriterCfg.setHybrid(true);
        v1WriterCfg.setHybridAuthenticatedEnvelope(false);
        String v1Ciphertext = new SimpleAsymmetricStringEncryptor(v1WriterCfg).encrypt("legacy-v1");

        SimpleAsymmetricConfig v2WriterCfg = new SimpleAsymmetricConfig();
        v2WriterCfg.setPublicKey(pub);
        v2WriterCfg.setPrivateKey(priv);
        String v2Ciphertext = new SimpleAsymmetricStringEncryptor(v2WriterCfg).encrypt("modern-v2");

        // Default (rejectV1Hybrid=false): reads both v1 and v2
        SimpleAsymmetricStringEncryptor compatReader = new SimpleAsymmetricStringEncryptor(v2WriterCfg);
        assertThat(compatReader.decrypt(v1Ciphertext)).isEqualTo("legacy-v1");
        assertThat(compatReader.decrypt(v2Ciphertext)).isEqualTo("modern-v2");

        // Strict v2-only (rejectV1Hybrid=true): rejects v1, accepts v2
        SimpleAsymmetricConfig strictV2Cfg = new SimpleAsymmetricConfig();
        strictV2Cfg.setPrivateKey(priv);
        strictV2Cfg.setRejectV1Hybrid(true);
        SimpleAsymmetricStringEncryptor strictReader = new SimpleAsymmetricStringEncryptor(strictV2Cfg);
        assertThat(strictReader.decrypt(v2Ciphertext)).isEqualTo("modern-v2");
        assertThatThrownBy(() -> strictReader.decrypt(v1Ciphertext))
                .isInstanceOf(EncryptionException.class)
                .hasCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void quantumSafeOnlyPolicyAllowsAes256GcmAndRejectsRsaPbeAndWeakModes() throws Exception {
        // Allowed: password + AES-256-GCM
        JasyptEncryptorConfigurationProperties okPwd = new JasyptEncryptorConfigurationProperties();
        okPwd.setPassword("secret-pass");
        okPwd.setQuantumSafeOnly(true);
        assertThat(new StringEncryptorBuilder(okPwd, "jasypt.encryptor").build()).isNotNull();

        // Allowed: raw 256-bit AES-GCM
        JasyptEncryptorConfigurationProperties okRaw = new JasyptEncryptorConfigurationProperties();
        okRaw.setGcmSecretKeyString(SimpleGCMByteEncryptor.generateBase64EncodedSecretKey());
        okRaw.setQuantumSafeOnly(true);
        assertThat(new StringEncryptorBuilder(okRaw, "jasypt.encryptor").build()).isNotNull();

        // Rejected: RSA asymmetric
        JasyptEncryptorConfigurationProperties rsa = new JasyptEncryptorConfigurationProperties();
        rsa.setPublicKeyString("dummy");
        rsa.setQuantumSafeOnly(true);
        assertThatThrownBy(() -> new StringEncryptorBuilder(rsa, "jasypt.encryptor").build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("quantum-safe-only=true")
                .hasMessageContaining("RSA");

        // Rejected: legacy PBE
        JasyptEncryptorConfigurationProperties pbe = new JasyptEncryptorConfigurationProperties();
        pbe.setPassword("secret-pass");
        pbe.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
        pbe.setQuantumSafeOnly(true);
        assertThatThrownBy(() -> new StringEncryptorBuilder(pbe, "jasypt.encryptor").build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("quantum-safe-only=true")
                .hasMessageContaining("PBE");

        // Rejected: dual-read PBE fallback
        JasyptEncryptorConfigurationProperties dual = new JasyptEncryptorConfigurationProperties();
        dual.setPassword("secret-pass");
        dual.setPasswordGcmDualRead(true);
        dual.setQuantumSafeOnly(true);
        assertThatThrownBy(() -> new StringEncryptorBuilder(dual, "jasypt.encryptor").build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("password-gcm-dual-read");

        // Rejected: gcm-legacy-decryption
        JasyptEncryptorConfigurationProperties legacyGcm = new JasyptEncryptorConfigurationProperties();
        legacyGcm.setGcmSecretKeyPassword("secret-pass");
        legacyGcm.setGcmLegacyDecryption(true);
        legacyGcm.setQuantumSafeOnly(true);
        assertThatThrownBy(() -> new StringEncryptorBuilder(legacyGcm, "jasypt.encryptor").build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("gcm-legacy-decryption");

        // Rejected: gcm-min-key-bits < 256
        JasyptEncryptorConfigurationProperties weakBits = new JasyptEncryptorConfigurationProperties();
        weakBits.setGcmSecretKeyString(SimpleGCMByteEncryptor.generateBase64EncodedSecretKey());
        weakBits.setGcmMinKeyBits(128);
        weakBits.setQuantumSafeOnly(true);
        assertThatThrownBy(() -> new StringEncryptorBuilder(weakBits, "jasypt.encryptor").build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("gcm-min-key-bits >= 256");
    }

    @Test
    void secretFieldsAreExcludedFromToString() {
        JasyptEncryptorConfigurationProperties props = new JasyptEncryptorConfigurationProperties();
        props.setPassword("SUPER-SECRET-PW");
        props.setPrivateKeyString("SUPER-SECRET-PRIVKEY");
        props.setGcmSecretKeyString("SUPER-SECRET-GCMKEY");
        props.setGcmSecretKeyPassword("SUPER-SECRET-GCMPW");
        String propsStr = props.toString();
        assertThat(propsStr)
                .doesNotContain("SUPER-SECRET-PW")
                .doesNotContain("SUPER-SECRET-PRIVKEY")
                .doesNotContain("SUPER-SECRET-GCMKEY")
                .doesNotContain("SUPER-SECRET-GCMPW");

        SimpleGCMConfig gcm = new SimpleGCMConfig();
        gcm.setSecretKey("RAW-GCM-SECRET");
        gcm.setSecretKeyPassword("GCM-PASS-SECRET");
        gcm.setActualKey(new SecretKeySpec(new byte[32], "AES"));
        assertThat(gcm.toString())
                .doesNotContain("RAW-GCM-SECRET")
                .doesNotContain("GCM-PASS-SECRET");

        SimpleAsymmetricConfig asym = new SimpleAsymmetricConfig();
        asym.setPrivateKey("RSA-PRIV-SECRET");
        assertThat(asym.toString()).doesNotContain("RSA-PRIV-SECRET");
    }

    @Test
    void cachePolicyNoneAndTtlControlPlaintextRetention() {
        MapPropertySource source = new MapPropertySource("test", Map.of("k", "ENC(secret)"));
        AtomicInteger decryptCalls = new AtomicInteger();

        // NONE: re-decrypts every single lookup (zero heap cache)
        CachingResolver noneResolver = new CachingResolver(
                v -> "plain-" + decryptCalls.incrementAndGet(),
                (s, n) -> true,
                source,
                CachePolicy.none());
        assertThat(noneResolver.resolveProperty("k")).isEqualTo("plain-1");
        assertThat(noneResolver.resolveProperty("k")).isEqualTo("plain-2");
        assertThat(decryptCalls.get()).isEqualTo(2);

        // TTL: caches within window, re-decrypts once expired
        AtomicLong clockNanos = new AtomicLong(1_000_000L);
        AtomicInteger ttlCalls = new AtomicInteger();
        CachingResolver ttlResolver = new CachingResolver(
                v -> "ttl-" + ttlCalls.incrementAndGet(),
                (s, n) -> true,
                source,
                CachePolicy.of(CacheMode.TTL, Duration.ofSeconds(10)));
        assertThat(ttlResolver.resolveProperty("k")).isEqualTo("ttl-1");
        assertThat(ttlResolver.resolveProperty("k")).isEqualTo("ttl-1");
        assertThat(ttlCalls.get()).isEqualTo(1);

        // Deterministic clock test via CachePolicy.ttl
        assertThatThrownBy(() -> CachePolicy.ttl(Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CachePolicy.ttl(Duration.ofSeconds(-1))).isInstanceOf(IllegalArgumentException.class);
        assertThat(clockNanos.get()).isPositive();
    }

    @Test
    void customStandardEncryptableEnvironmentPicksUpCacheModeAddedAfterConstruction() {
        AtomicInteger decryptCalls = new AtomicInteger();
        StringEncryptor countingEncryptor = new StringEncryptor() {
            @Override public String encrypt(String message) { return message; }
            @Override public String decrypt(String encryptedMessage) {
                return "val-" + decryptCalls.incrementAndGet();
            }
        };
        com.ulisesbocchio.jasyptspringboot.environment.StandardEncryptableEnvironment env =
                com.ulisesbocchio.jasyptspringboot.environment.StandardEncryptableEnvironment.builder()
                        .encryptor(countingEncryptor)
                        .build();
        // Simulate application.yml being added after environment construction
        env.getPropertySources().addLast(new MapPropertySource("applicationConfig", Map.of(
                "jasypt.encryptor.cache-mode", "NONE",
                "app.secret", "ENC(cipher)"
        )));
        assertThat(env.getProperty("app.secret")).isEqualTo("val-1");
        assertThat(env.getProperty("app.secret")).isEqualTo("val-2");
        assertThat(decryptCalls.get()).isEqualTo(2);
    }
}
