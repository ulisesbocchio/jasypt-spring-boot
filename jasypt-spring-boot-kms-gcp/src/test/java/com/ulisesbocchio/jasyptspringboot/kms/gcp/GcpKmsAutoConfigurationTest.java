package com.ulisesbocchio.jasyptspringboot.kms.gcp;

import com.google.cloud.kms.v1.DecryptRequest;
import com.google.cloud.kms.v1.DecryptResponse;
import com.google.cloud.kms.v1.EncryptRequest;
import com.google.cloud.kms.v1.EncryptResponse;
import com.google.cloud.kms.v1.KeyManagementServiceClient;
import com.google.protobuf.ByteString;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextFormat;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextInspector;
import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsEnvelopeEncryptor;
import com.ulisesbocchio.jasyptspringbootstarter.JasyptSpringBootAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GcpKmsAutoConfigurationTest {

    private static final String KEY_NAME =
            "projects/demo-proj/locations/global/keyRings/app-ring/cryptoKeys/app-key";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JasyptSpringBootAutoConfiguration.class,
                    GcpKmsAutoConfiguration.class));

    @Test
    void autoConfiguresGcpKmsEncryptorWithAadAndDecryptsProperties() {
        KeyManagementServiceClient client = mockXorGcpClient((byte) 0x55);

        KmsEnvelopeEncryptor writer = new KmsEnvelopeEncryptor(KmsEnvelopeEncryptor.Config
                .builder(new GcpKmsKeyWrapper(client, KEY_NAME, "tenant-a"))
                .keyId("gcp-prod-1")
                .build());
        String encrypted = writer.encrypt("gcp-kms-secret-value");
        assertThat(CiphertextInspector.inspect(encrypted).format()).isEqualTo(CiphertextFormat.JSB_V3_KMS_ENVELOPE);
        assertThat(CiphertextInspector.inspect(encrypted).algorithm()).isEqualTo("KMS-Envelope(gcp-kms)+XAES-256-GCM");

        runner.withBean(KeyManagementServiceClient.class, () -> client)
                .withPropertyValues(
                        "jasypt.encryptor.kms.gcp.key-resource-name=" + KEY_NAME,
                        "jasypt.encryptor.kms.gcp.additional-authenticated-data=tenant-a",
                        "jasypt.encryptor.kms.gcp.key-alias-id=gcp-prod-1",
                        "app.secret=ENC(" + encrypted + ")"
                )
                .run(ctx -> {
                    assertThat(ctx).hasBean("jasyptStringEncryptor");
                    assertThat(ctx.getEnvironment().getProperty("app.secret")).isEqualTo("gcp-kms-secret-value");

                    ArgumentCaptor<DecryptRequest> captor = ArgumentCaptor.forClass(DecryptRequest.class);
                    verify(client).decrypt(captor.capture());
                    assertThat(captor.getValue().getName()).isEqualTo(KEY_NAME);
                    assertThat(captor.getValue().getAdditionalAuthenticatedData().toStringUtf8()).isEqualTo("tenant-a");
                });
    }

    @Test
    void backsOffWhenKeyResourceNameNotConfigured() {
        runner.run(ctx -> assertThat(ctx).doesNotHaveBean(GcpKmsAutoConfiguration.class));
    }

    private static KeyManagementServiceClient mockXorGcpClient(byte mask) {
        KeyManagementServiceClient client = mock(KeyManagementServiceClient.class);
        when(client.encrypt(any(EncryptRequest.class))).thenAnswer(inv -> {
            byte[] in = inv.<EncryptRequest>getArgument(0).getPlaintext().toByteArray();
            return EncryptResponse.newBuilder().setCiphertext(ByteString.copyFrom(xor(in, mask))).build();
        });
        when(client.decrypt(any(DecryptRequest.class))).thenAnswer(inv -> {
            byte[] in = inv.<DecryptRequest>getArgument(0).getCiphertext().toByteArray();
            return DecryptResponse.newBuilder().setPlaintext(ByteString.copyFrom(xor(in, mask))).build();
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
