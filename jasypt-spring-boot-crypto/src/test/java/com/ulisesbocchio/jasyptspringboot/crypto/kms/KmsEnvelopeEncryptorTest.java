package com.ulisesbocchio.jasyptspringboot.crypto.kms;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextFormat;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextInspection;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextInspector;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.InspectedProperty;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Envelope;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KmsEnvelopeEncryptorTest {

    @Test
    void roundTripWithKeyIdContextBindingAndCbomInspection() {
        InMemoryKmsWrapper wrapper = new InMemoryKmsWrapper("aws-kms", (byte) 0x5A);
        try (KmsEnvelopeEncryptor encryptor = new KmsEnvelopeEncryptor(KmsEnvelopeEncryptor.Config.builder(wrapper)
                .keyId("prod-kms-2026")
                .build())) {
            String ct = encryptor.encrypt("super-secret-value");
            assertThat(encryptor.decrypt(ct)).isEqualTo("super-secret-value");

            // Context-bound AAD rejects wrong context
            String ctxCt = encryptor.encryptWithContext("db-secret", "spring.datasource.password");
            assertThat(encryptor.decryptWithContext(ctxCt, "spring.datasource.password")).isEqualTo("db-secret");
            assertThatThrownBy(() -> encryptor.decryptWithContext(ctxCt, "other.property"))
                    .isInstanceOf(EncryptionException.class);

            // Zero-key CiphertextInspector + CycloneDX 1.6 CBOM
            CiphertextInspection info = CiphertextInspector.inspect("ENC(" + ct + ")");
            assertThat(info.format()).isEqualTo(CiphertextFormat.JSB_V3_KMS_ENVELOPE);
            assertThat(info.algorithm()).isEqualTo("KMS-Envelope(aws-kms)+XAES-256-GCM");
            assertThat(info.symmetricKeyBits()).isEqualTo(256);
            assertThat(info.authenticated()).isTrue();
            assertThat(info.quantumSafe()).isNull();
            assertThat(info.keyId()).isEqualTo("prod-kms-2026");

            List<InspectedProperty> items = CiphertextInspector.inspectText(
                    "application.yml", "app:\n  secret: ENC(" + ct + ")\n", "ENC(", ")");
            String cbom = CiphertextInspector.formatCbomJson(items, "7.3.0");
            assertThat(cbom).contains("\"bomFormat\": \"CycloneDX\"");
            assertThat(cbom).contains("KMS-Envelope(aws-kms)+XAES-256-GCM");
            assertThat(cbom).contains("\"jasypt:keyId\", \"value\": \"prod-kms-2026\"");
        }
    }

    @Test
    void rejectsProviderMismatchAndHeaderTampering() {
        InMemoryKmsWrapper aws = new InMemoryKmsWrapper("aws-kms", (byte) 0x33);
        InMemoryKmsWrapper gcp = new InMemoryKmsWrapper("gcp-kms", (byte) 0x33);

        try (KmsEnvelopeEncryptor awsEnc = new KmsEnvelopeEncryptor(aws);
             KmsEnvelopeEncryptor gcpEnc = new KmsEnvelopeEncryptor(gcp)) {
            String ct = awsEnc.encrypt("cloud-secret");

            assertThatThrownBy(() -> gcpEnc.decrypt(ct))
                    .isInstanceOf(EncryptionException.class)
                    .hasMessageContaining("provider mismatch");

            // Tampering with ciphertext tag fails authentication
            byte[] raw = Base64.getDecoder().decode(ct);
            raw[raw.length - 1] ^= 0x01;
            String tampered = Base64.getEncoder().encodeToString(raw);
            assertThatThrownBy(() -> awsEnc.decrypt(tampered))
                    .isInstanceOf(EncryptionException.class);
        }
    }

    @Test
    void cachesUnwrappedDekWhenEnabledAndHonorsDisabledCacheAndClose() {
        InMemoryKmsWrapper wrapper = new InMemoryKmsWrapper("vault-transit", (byte) 0x77);

        try (KmsEnvelopeEncryptor cached = new KmsEnvelopeEncryptor(KmsEnvelopeEncryptor.Config.builder(wrapper)
                .cacheMaxEntries(8)
                .cacheTtl(Duration.ofMinutes(5))
                .build())) {
            String ct = cached.encrypt("cached-secret");
            assertThat(cached.decrypt(ct)).isEqualTo("cached-secret");
            assertThat(cached.decrypt(ct)).isEqualTo("cached-secret");
            assertThat(cached.decrypt(ct)).isEqualTo("cached-secret");
            assertThat(wrapper.unwrapCalls.get()).isEqualTo(1);

            // Closing clears cache; next decrypt hits wrapper again
            cached.close();
            assertThat(cached.decrypt(ct)).isEqualTo("cached-secret");
            assertThat(wrapper.unwrapCalls.get()).isEqualTo(2);
        }

        wrapper.unwrapCalls.set(0);
        try (KmsEnvelopeEncryptor uncached = new KmsEnvelopeEncryptor(KmsEnvelopeEncryptor.Config.builder(wrapper)
                .cacheMaxEntries(0)
                .build())) {
            String ct = uncached.encrypt("uncached-secret");
            assertThat(uncached.decrypt(ct)).isEqualTo("uncached-secret");
            assertThat(uncached.decrypt(ct)).isEqualTo("uncached-secret");
            assertThat(wrapper.unwrapCalls.get()).isEqualTo(2);
        }
    }

    @Test
    void rejectsInvalidDekLengthAndMalformedSuiteParams() {
        KmsKeyWrapper badUnwrap = new KmsKeyWrapper() {
            @Override
            public String providerId() {
                return "test-kms";
            }

            @Override
            public byte[] wrapKey(byte[] plaintextDek) {
                return "wrapped".getBytes(StandardCharsets.UTF_8);
            }

            @Override
            public byte[] unwrapKey(byte[] wrappedDek) {
                return new byte[16]; // invalid 128-bit DEK
            }
        };
        try (KmsEnvelopeEncryptor enc = new KmsEnvelopeEncryptor(badUnwrap)) {
            String ct = enc.encrypt("hello");
            assertThatThrownBy(() -> enc.decrypt(ct))
                    .isInstanceOf(EncryptionException.class)
                    .hasMessageContaining("invalid DEK length");
        }

        assertThatThrownBy(() -> KmsEnvelopeEncryptor.parseSuiteParams(new byte[]{0, 0, 0, 0}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Jsb3Suite.parse("kms-envelope")).isEqualTo(Jsb3Suite.KMS_ENVELOPE_XAES_256_GCM);
        assertThat(Jsb3Envelope.isJsb3(new byte[]{'J', 'S', 'B', 3})).isTrue();
    }

    private static final class InMemoryKmsWrapper implements KmsKeyWrapper {
        private final String providerId;
        private final byte mask;
        private final AtomicInteger unwrapCalls = new AtomicInteger();

        private InMemoryKmsWrapper(String providerId, byte mask) {
            this.providerId = providerId;
            this.mask = mask;
        }

        @Override
        public String providerId() {
            return providerId;
        }

        @Override
        public byte[] wrapKey(byte[] plaintextDek) {
            byte[] out = new byte[plaintextDek.length];
            for (int i = 0; i < plaintextDek.length; i++) {
                out[i] = (byte) (plaintextDek[i] ^ mask);
            }
            return out;
        }

        @Override
        public byte[] unwrapKey(byte[] wrappedDek) {
            unwrapCalls.incrementAndGet();
            return wrapKey(wrappedDek);
        }
    }
}
