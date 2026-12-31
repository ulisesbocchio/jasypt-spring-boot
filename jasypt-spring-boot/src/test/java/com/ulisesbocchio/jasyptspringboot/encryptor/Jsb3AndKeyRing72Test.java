package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Envelope;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.PostQuantumKeys;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Jsb3AndKeyRing72Test {

    @Test
    void keyRingDispatchesInO1ByKidWithoutTrialDecryptionAndSupportsLegacyFallback() {
        String keyQ1 = PostQuantumKeys.generateRawAes256KeyBase64();
        String keyQ2 = PostQuantumKeys.generateRawAes256KeyBase64();

        // Phase 1: Q1 active
        JasyptEncryptorConfigurationProperties propsQ1 = new JasyptEncryptorConfigurationProperties();
        propsQ1.setActiveKeyId("k2027q1");
        propsQ1.setQuantumSafeOnly(true);
        var entryQ1 = new JasyptEncryptorConfigurationProperties.KeyRingEntry();
        entryQ1.setGcmSecretKeyString(keyQ1);
        propsQ1.setKeys(Map.of("k2027q1", entryQ1));

        StringEncryptor ringQ1 = new StringEncryptorBuilder(propsQ1, "jasypt.encryptor").build();
        String secretFromQ1 = ringQ1.encrypt("db-secret-q1");
        assertThat(Jsb3Envelope.peekKeyId(Base64.getDecoder().decode(secretFromQ1))).isEqualTo("k2027q1");

        // Legacy JSB\x02 secret written before adopting JSB\x03 key ring
        JasyptEncryptorConfigurationProperties legacyProps = new JasyptEncryptorConfigurationProperties();
        legacyProps.setPassword("legacy-master-pw");
        legacyProps.setKeyObtentionIterations("10");
        String legacyJsb2 = new StringEncryptorBuilder(legacyProps, "jasypt.encryptor").build().encrypt("legacy-secret");

        // Phase 2: Rotate to Q2 active while retaining Q1 + legacy JSB\x02 fallback
        JasyptEncryptorConfigurationProperties propsQ2 = new JasyptEncryptorConfigurationProperties();
        propsQ2.setActiveKeyId("k2027q2");
        propsQ2.setQuantumSafeOnly(true);
        propsQ2.setPassword("legacy-master-pw"); // JSB\x02 fallback
        var entryQ2 = new JasyptEncryptorConfigurationProperties.KeyRingEntry();
        entryQ2.setGcmSecretKeyString(keyQ2);
        Map<String, JasyptEncryptorConfigurationProperties.KeyRingEntry> ringMap = new LinkedHashMap<>();
        ringMap.put("k2027q1", entryQ1);
        ringMap.put("k2027q2", entryQ2);
        propsQ2.setKeys(ringMap);

        StringEncryptor ringQ2 = new StringEncryptorBuilder(propsQ2, "jasypt.encryptor").build();
        String secretFromQ2 = ringQ2.encrypt("db-secret-q2");
        assertThat(Jsb3Envelope.peekKeyId(Base64.getDecoder().decode(secretFromQ2))).isEqualTo("k2027q2");

        // All three decrypt cleanly in one live JVM!
        assertThat(ringQ2.decrypt(secretFromQ1)).isEqualTo("db-secret-q1");
        assertThat(ringQ2.decrypt(secretFromQ2)).isEqualTo("db-secret-q2");
        assertThat(ringQ2.decrypt(legacyJsb2)).isEqualTo("legacy-secret");

        // Unknown kid fails fast with ZERO trial decryption
        AtomicInteger calls = new AtomicInteger();
        StringEncryptor spy = new StringEncryptor() {
            @Override public String encrypt(String m) { return m; }
            @Override public String decrypt(String m) { calls.incrementAndGet(); return m; }
        };
        KeyRingStringEncryptor strictRing = new KeyRingStringEncryptor("other", Map.of("other", spy), null);
        assertThatThrownBy(() -> strictRing.decrypt(secretFromQ1))
                .isInstanceOf(EncryptionException.class)
                .hasMessageContaining("k2027q1");
        assertThat(calls.get()).isZero();
    }

    @Test
    void twoTierWrappedDekCombinesPostQuantumKeyWrappingWithCompactXaesPropertyCiphertexts() {
        PostQuantumKeys.GeneratedKeyPair kp = PostQuantumKeys.generateKeyPair(
                Jsb3Suite.P384_ML_KEM_1024_AES_256_GCM, null);

        // Encryptor with public key only wraps a fresh 256-bit DEK
        JasyptEncryptorConfigurationProperties pubProps = new JasyptEncryptorConfigurationProperties();
        pubProps.setPqPublicKeyString(kp.publicKeyPem());
        pubProps.setQuantumSafeOnly(true);
        StringEncryptor pubMaster = new StringEncryptorBuilder(pubProps, "jasypt.encryptor").build();
        String wrappedDek = WrappedDekStringEncryptor.wrapNewDek(pubMaster);
        assertThat(wrappedDek).startsWith("ENC(").endsWith(")");

        // Runtime app configures private key + wrapped-dek -> compact ~116 char XAES-256-GCM per property!
        JasyptEncryptorConfigurationProperties appProps = new JasyptEncryptorConfigurationProperties();
        appProps.setPqPrivateKeyString(kp.privateKeyPem());
        appProps.setWrappedDek(wrappedDek);
        appProps.setKeyId("dek-v1");
        appProps.setQuantumSafeOnly(true);
        StringEncryptor appEncryptor = new StringEncryptorBuilder(appProps, "jasypt.encryptor").build();

        String compactCt = appEncryptor.encrypt("super-secret-database-password!!");
        // ~116 chars vs ~2,320 chars for direct P-384+ML-KEM-1024 per property!
        assertThat(compactCt.length()).isLessThan(160);
        assertThat(Jsb3Envelope.peekKeyId(Base64.getDecoder().decode(compactCt))).isEqualTo("dek-v1");
        assertThat(appEncryptor.decrypt(compactCt)).isEqualTo("super-secret-database-password!!");
    }

    @Test
    void new72SecretFieldsAreExcludedFromToString() {
        JasyptEncryptorConfigurationProperties props = new JasyptEncryptorConfigurationProperties();
        props.setPqPrivateKeyString("SUPER-SECRET-PQ-PRIV");
        props.setWrappedDek("SUPER-SECRET-WRAPPED-DEK");
        var entry = new JasyptEncryptorConfigurationProperties.KeyRingEntry();
        entry.setPassword("RING-SECRET-PW");
        entry.setGcmSecretKeyString("RING-SECRET-GCM");
        entry.setPqPrivateKeyString("RING-SECRET-PQ-PRIV");
        props.setKeys(Map.of("k1", entry));

        assertThat(props.toString())
                .doesNotContain("SUPER-SECRET-PQ-PRIV")
                .doesNotContain("SUPER-SECRET-WRAPPED-DEK")
                .doesNotContain("RING-SECRET-PW")
                .doesNotContain("RING-SECRET-GCM")
                .doesNotContain("RING-SECRET-PQ-PRIV");
    }

    @Test
    void applyDefaultsBeforeVersion7ClearsJsb3AndKeyRingSelectors() {
        JasyptEncryptorConfigurationProperties props = new JasyptEncryptorConfigurationProperties();
        props.setPassword("pw");
        props.setSuite("argon2id-xaes-256-gcm");
        props.setKeyId("k1");
        props.setActiveKeyId("k1");
        props.setWrappedDek("ENC(abc)");
        props.setPqPrivateKeyString("priv");
        var entry = new JasyptEncryptorConfigurationProperties.KeyRingEntry();
        entry.setPassword("pw");
        props.setKeys(new LinkedHashMap<>(Map.of("k1", entry)));

        props.applyDefaultsBeforeVersion7();

        assertThat(props.getSuite()).isNull();
        assertThat(props.getKeyId()).isNull();
        assertThat(props.getActiveKeyId()).isNull();
        assertThat(props.getKeys()).isEmpty();
        assertThat(props.getWrappedDek()).isNull();
        assertThat(props.getPqPrivateKeyString()).isNull();
    }

    @Test
    void partialPerKeyArgon2OverridePreservesGlobalMemoryAndCeilings() {
        JasyptEncryptorConfigurationProperties props = new JasyptEncryptorConfigurationProperties();
        props.getArgon2().setMemoryKib(2048);
        props.getArgon2().setMaxMemoryKib(131072);
        props.getArgon2().setIterations(2);
        props.setActiveKeyId("k1");

        var entry = new JasyptEncryptorConfigurationProperties.KeyRingEntry();
        entry.setSuite("argon2id-xaes-256-gcm");
        entry.setPassword("ring-pw");
        var override = new JasyptEncryptorConfigurationProperties.Argon2OverrideProperties();
        override.setIterations(3); // only override iterations; memoryKib & maxMemoryKib stay global!
        var merged = override.mergeWith(props.getArgon2());
        assertThat(merged.getMemoryKib()).isEqualTo(2048);
        assertThat(merged.getIterations()).isEqualTo(3);
        assertThat(merged.getParallelism()).isEqualTo(props.getArgon2().getParallelism());
        assertThat(merged.getMaxMemoryKib()).isEqualTo(131072);
        assertThat(merged.getMaxIterations()).isEqualTo(props.getArgon2().getMaxIterations());
        assertThat(merged.getMaxParallelism()).isEqualTo(props.getArgon2().getMaxParallelism());
        entry.setArgon2(override);
        props.setKeys(Map.of("k1", entry));

        StringEncryptor ring = new StringEncryptorBuilder(props, "jasypt.encryptor").build();
        String ct = ring.encrypt("merged-argon2-secret");
        assertThat(ring.decrypt(ct)).isEqualTo("merged-argon2-secret");
        // Verify merged params kept global memoryKib=2048 and override iterations=3
        var env = Jsb3Envelope.parse(Base64.getDecoder().decode(ct));
        var buf = java.nio.ByteBuffer.wrap(env.suiteParams());
        assertThat(buf.getInt()).isEqualTo(2048);
        assertThat(buf.getInt()).isEqualTo(3);
    }
}
