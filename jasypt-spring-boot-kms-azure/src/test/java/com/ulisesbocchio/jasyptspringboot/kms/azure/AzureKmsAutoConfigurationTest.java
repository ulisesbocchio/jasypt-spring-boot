package com.ulisesbocchio.jasyptspringboot.kms.azure;

import com.azure.security.keyvault.keys.cryptography.CryptographyClient;
import com.azure.security.keyvault.keys.cryptography.models.KeyWrapAlgorithm;
import com.azure.security.keyvault.keys.cryptography.models.UnwrapResult;
import com.azure.security.keyvault.keys.cryptography.models.WrapResult;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextFormat;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextInspector;
import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsEnvelopeEncryptor;
import com.ulisesbocchio.jasyptspringbootstarter.JasyptSpringBootAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AzureKmsAutoConfigurationTest {

    private static final String KEY_ID = "https://demo-vault.vault.azure.net/keys/app-key/0123456789abcdef";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JasyptSpringBootAutoConfiguration.class,
                    AzureKmsAutoConfiguration.class));

    @Test
    void autoConfiguresAzureKmsEncryptorAndDecryptsProperties() {
        CryptographyClient client = mockXorAzureClient((byte) 0x6B);

        KmsEnvelopeEncryptor writer = new KmsEnvelopeEncryptor(KmsEnvelopeEncryptor.Config
                .builder(new AzureKmsKeyWrapper(client, KeyWrapAlgorithm.RSA_OAEP_256))
                .keyId("az-prod-1")
                .build());
        String encrypted = writer.encrypt("azure-kv-secret-value");
        assertThat(CiphertextInspector.inspect(encrypted).format()).isEqualTo(CiphertextFormat.JSB_V3_KMS_ENVELOPE);
        assertThat(CiphertextInspector.inspect(encrypted).algorithm()).isEqualTo("KMS-Envelope(azure-kv)+XAES-256-GCM");

        runner.withBean(CryptographyClient.class, () -> client)
                .withPropertyValues(
                        "jasypt.encryptor.kms.azure.key-identifier=" + KEY_ID,
                        "jasypt.encryptor.kms.azure.wrap-algorithm=RSA-OAEP-256",
                        "jasypt.encryptor.kms.azure.key-alias-id=az-prod-1",
                        "app.secret=ENC(" + encrypted + ")"
                )
                .run(ctx -> {
                    assertThat(ctx).hasBean("jasyptStringEncryptor");
                    assertThat(ctx.getEnvironment().getProperty("app.secret")).isEqualTo("azure-kv-secret-value");
                    verify(client).unwrapKey(eq(KeyWrapAlgorithm.RSA_OAEP_256), any(byte[].class));
                });
    }

    @Test
    void supportsVersionedKeyRotationUnderVersionlessIdentifierAndBlocksCrossVaultRedirect() {
        String versionlessId = "https://demo-vault.vault.azure.net/keys/app-key";
        String v1Id = versionlessId + "/v1";
        String v2Id = versionlessId + "/v2";

        CryptographyClient v1Client = mockXorAzureClient((byte) 0x11, v1Id);
        CryptographyClient v2Client = mockXorAzureClient((byte) 0x22, v2Id);

        // Encrypt using v1 (returns v1Id in WrapResult)
        KmsEnvelopeEncryptor v1Writer = new KmsEnvelopeEncryptor(
                new AzureKmsKeyWrapper(v1Client, KeyWrapAlgorithm.RSA_OAEP_256, versionlessId, null));
        String ctV1 = v1Writer.encrypt("rotated-azure-secret");

        // After key rotation to v2, reader configured with versionlessId routes v1 unwrap to v1Client!
        KmsEnvelopeEncryptor rotatedReader = new KmsEnvelopeEncryptor(
                new AzureKmsKeyWrapper(v2Client, KeyWrapAlgorithm.RSA_OAEP_256, versionlessId,
                        id -> v1Id.equals(id) ? v1Client : v2Client));
        assertThat(rotatedReader.decrypt(ctV1)).isEqualTo("rotated-azure-secret");

        // Cross-vault or cross-key embedded IDs must be rejected
        assertThatThrownBy(() -> AzureKmsKeyWrapper.validateSameVaultAndKey(
                versionlessId, "https://attacker-vault.vault.azure.net/keys/app-key/v1"))
                .isInstanceOf(EncryptionException.class)
                .hasMessageContaining("origin mismatch");
        assertThatThrownBy(() -> AzureKmsKeyWrapper.validateSameVaultAndKey(
                versionlessId, "https://demo-vault.vault.azure.net/keys/other-key/v1"))
                .isInstanceOf(EncryptionException.class)
                .hasMessageContaining("key name mismatch");

        // Auto-configuration honors custom AzureVersionedClientResolver without creating DefaultAzureCredential
        runner.withBean(CryptographyClient.class, () -> v2Client)
                .withBean(AzureVersionedClientResolver.class, () -> id -> v1Id.equals(id) ? v1Client : v2Client)
                .withPropertyValues(
                        "jasypt.encryptor.kms.azure.key-identifier=" + versionlessId,
                        "app.secret=ENC(" + ctV1 + ")"
                )
                .run(ctx -> {
                    assertThat(ctx).doesNotHaveBean(com.azure.core.credential.TokenCredential.class);
                    assertThat(ctx.getEnvironment().getProperty("app.secret")).isEqualTo("rotated-azure-secret");
                });

        // Custom resolver also succeeds when multiple non-primary TokenCredential beans exist in the context
        runner.withBean(CryptographyClient.class, () -> v2Client)
                .withBean(AzureVersionedClientResolver.class, () -> id -> v1Id.equals(id) ? v1Client : v2Client)
                .withBean("credOne", com.azure.core.credential.TokenCredential.class,
                        () -> mock(com.azure.core.credential.TokenCredential.class))
                .withBean("credTwo", com.azure.core.credential.TokenCredential.class,
                        () -> mock(com.azure.core.credential.TokenCredential.class))
                .withPropertyValues(
                        "jasypt.encryptor.kms.azure.key-identifier=" + versionlessId,
                        "app.secret=ENC(" + ctV1 + ")"
                )
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx.getEnvironment().getProperty("app.secret")).isEqualTo("rotated-azure-secret");
                });
    }

    @Test
    void backsOffWhenKeyIdentifierNotConfigured() {
        runner.run(ctx -> assertThat(ctx).doesNotHaveBean(AzureKmsAutoConfiguration.class));
    }

    private static CryptographyClient mockXorAzureClient(byte mask) {
        return mockXorAzureClient(mask, KEY_ID);
    }

    private static CryptographyClient mockXorAzureClient(byte mask, String returnedKeyId) {
        CryptographyClient client = mock(CryptographyClient.class);
        when(client.wrapKey(any(KeyWrapAlgorithm.class), any(byte[].class))).thenAnswer(inv -> {
            KeyWrapAlgorithm alg = inv.getArgument(0);
            byte[] in = inv.getArgument(1);
            return new WrapResult(xor(in, mask), alg, returnedKeyId);
        });
        when(client.unwrapKey(any(KeyWrapAlgorithm.class), any(byte[].class))).thenAnswer(inv -> {
            KeyWrapAlgorithm alg = inv.getArgument(0);
            byte[] in = inv.getArgument(1);
            return new UnwrapResult(xor(in, mask), alg, returnedKeyId);
        });
        return client;
    }

    private static byte[] xor(byte[] data, byte mask) {
        byte[] out = new byte[data.length];
        for (int i = 0; i < data.length; i++) {
            out[i] = (byte) (data[i] ^ mask);
        }
        return out;
    }
}
