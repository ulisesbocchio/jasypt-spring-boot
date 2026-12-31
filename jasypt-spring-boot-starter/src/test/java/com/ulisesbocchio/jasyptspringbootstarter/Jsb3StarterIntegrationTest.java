package com.ulisesbocchio.jasyptspringbootstarter;

import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.PostQuantumKeys;
import com.ulisesbocchio.jasyptspringboot.encryptor.WrappedDekStringEncryptor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class Jsb3StarterIntegrationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JasyptSpringBootAutoConfiguration.class));

    @Test
    void starterBindsLiveKeyRingWithArgon2idAndXaes256GcmAndDecryptsMixedKids() {
        String keyA = PostQuantumKeys.generateRawAes256KeyBase64();
        String ctA = new Jsb3Encryptor(Jsb3Encryptor.Config.builder(Jsb3Suite.XAES_256_GCM)
                .keyId("k1")
                .rawKeyBase64(keyA)
                .build()).encrypt("from-xaes-key-1");
        String ctB = new Jsb3Encryptor(Jsb3Encryptor.Config.builder(Jsb3Suite.ARGON2ID_XAES_256_GCM)
                .keyId("k2")
                .password("argon-pass")
                .argon2MemoryKiB(1024)
                .argon2Iterations(2)
                .argon2Parallelism(1)
                .build()).encrypt("from-argon2-key-2");

        contextRunner
                .withPropertyValues(
                        "jasypt.encryptor.quantum-safe-only=true",
                        "jasypt.encryptor.active-key-id=k2",
                        "jasypt.encryptor.keys.k1.suite=xaes-256-gcm",
                        "jasypt.encryptor.keys.k1.gcm-secret-key-string=" + keyA,
                        "jasypt.encryptor.keys.k2.suite=argon2id-xaes-256-gcm",
                        "jasypt.encryptor.keys.k2.password=argon-pass",
                        "jasypt.encryptor.keys.k2.argon2.memory-kib=1024",
                        "jasypt.encryptor.keys.k2.argon2.iterations=2",
                        "app.secret.a=ENC(" + ctA + ")",
                        "app.secret.b=ENC(" + ctB + ")"
                )
                .run(context -> {
                    assertThat(context.getEnvironment().getProperty("app.secret.a")).isEqualTo("from-xaes-key-1");
                    assertThat(context.getEnvironment().getProperty("app.secret.b")).isEqualTo("from-argon2-key-2");
                });
    }

    @Test
    void starterBindsPostQuantumHybridWithTwoTierWrappedDek() {
        PostQuantumKeys.GeneratedKeyPair kp = PostQuantumKeys.generateKeyPair(
                Jsb3Suite.X25519_ML_KEM_768_AES_256_GCM, null);
        Jsb3Encryptor pubMaster = new Jsb3Encryptor(Jsb3Encryptor.Config.builder(Jsb3Suite.X25519_ML_KEM_768_AES_256_GCM)
                .pqPublicKey(kp.publicKeyPem())
                .build());
        String wrappedDek = WrappedDekStringEncryptor.wrapNewDek(pubMaster);

        // Encrypt a property using the same DEK (unwrapped via private key)
        Jsb3Encryptor privMaster = new Jsb3Encryptor(Jsb3Encryptor.Config.builder(Jsb3Suite.X25519_ML_KEM_768_AES_256_GCM)
                .pqPrivateKey(kp.privateKeyPem())
                .build());
        String propCipher = new WrappedDekStringEncryptor(privMaster, wrappedDek, "pq-dek", null)
                .encrypt("compact-pq-secret");

        contextRunner
                .withPropertyValues(
                        "jasypt.encryptor.quantum-safe-only=true",
                        "jasypt.encryptor.pq-private-key-string=" + kp.privateKeyPem(),
                        "jasypt.encryptor.wrapped-dek=" + wrappedDek,
                        "app.db.password=ENC(" + propCipher + ")"
                )
                .run(context -> assertThat(context.getEnvironment().getProperty("app.db.password"))
                        .isEqualTo("compact-pq-secret"));
    }
}
