package com.ulisesbocchio.jasyptspringboot.kms.aws;

import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextFormat;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextInspector;
import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsEnvelopeEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.WrappedDekStringEncryptor;
import com.ulisesbocchio.jasyptspringbootstarter.JasyptSpringBootAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.kms.model.DecryptRequest;
import software.amazon.awssdk.services.kms.model.DecryptResponse;
import software.amazon.awssdk.services.kms.model.EncryptRequest;
import software.amazon.awssdk.services.kms.model.EncryptResponse;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AwsKmsAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JasyptSpringBootAutoConfiguration.class,
                    AwsKmsAutoConfiguration.class));

    @Test
    void autoConfiguresAwsKmsEncryptorAndDecryptsEnvironmentProperties() {
        KmsClient kmsClient = mockXorKmsClient((byte) 0x42);

        KmsEnvelopeEncryptor writer = new KmsEnvelopeEncryptor(KmsEnvelopeEncryptor.Config
                .builder(new AwsKmsKeyWrapper(kmsClient, "arn:aws:kms:us-east-1:111122223333:key/demo", Map.of("env", "prod")))
                .keyId("aws-prod-1")
                .build());
        String encrypted = writer.encrypt("aws-kms-secret-value");
        assertThat(CiphertextInspector.inspect(encrypted).format()).isEqualTo(CiphertextFormat.JSB_V3_KMS_ENVELOPE);

        runner.withBean(KmsClient.class, () -> kmsClient)
                .withPropertyValues(
                        "jasypt.encryptor.kms.aws.key-id=arn:aws:kms:us-east-1:111122223333:key/demo",
                        "jasypt.encryptor.kms.aws.key-alias-id=aws-prod-1",
                        "jasypt.encryptor.kms.aws.encryption-context.env=prod",
                        "app.secret=ENC(" + encrypted + ")"
                )
                .run(ctx -> {
                    assertThat(ctx).hasBean("jasyptStringEncryptor");
                    assertThat(ctx.getEnvironment().getProperty("app.secret")).isEqualTo("aws-kms-secret-value");

                    ArgumentCaptor<DecryptRequest> captor = ArgumentCaptor.forClass(DecryptRequest.class);
                    verify(kmsClient).decrypt(captor.capture());
                    assertThat(captor.getValue().keyId()).isEqualTo("arn:aws:kms:us-east-1:111122223333:key/demo");
                    assertThat(captor.getValue().encryptionContext()).containsEntry("env", "prod");
                });
    }

    @Test
    void supportsTwoTierWrappedDekMode() {
        KmsClient kmsClient = mockXorKmsClient((byte) 0x24);
        KmsEnvelopeEncryptor masterWriter = new KmsEnvelopeEncryptor(
                new AwsKmsKeyWrapper(kmsClient, "alias/demo", Map.of()));
        String wrappedDek = WrappedDekStringEncryptor.wrapNewDek(masterWriter);
        WrappedDekStringEncryptor dekWriter = new WrappedDekStringEncryptor(masterWriter, wrappedDek, "dek-aws", null);
        String encrypted = dekWriter.encrypt("two-tier-aws-secret");

        runner.withBean(KmsClient.class, () -> kmsClient)
                .withPropertyValues(
                        "jasypt.encryptor.kms.aws.key-id=alias/demo",
                        "jasypt.encryptor.kms.aws.key-alias-id=dek-aws",
                        "jasypt.encryptor.wrapped-dek=" + wrappedDek,
                        "app.secret=ENC(" + encrypted + ")"
                )
                .run(ctx -> {
                    assertThat(ctx.getBean("jasyptStringEncryptor", StringEncryptor.class))
                            .isInstanceOf(WrappedDekStringEncryptor.class);
                    assertThat(ctx.getEnvironment().getProperty("app.secret")).isEqualTo("two-tier-aws-secret");
                });
    }

    @Test
    void backsOffWhenKeyIdNotConfigured() {
        runner.run(ctx -> assertThat(ctx).doesNotHaveBean(AwsKmsAutoConfiguration.class));
    }

    private static KmsClient mockXorKmsClient(byte mask) {
        KmsClient client = mock(KmsClient.class);
        when(client.encrypt(any(EncryptRequest.class))).thenAnswer(inv -> {
            byte[] in = inv.<EncryptRequest>getArgument(0).plaintext().asByteArray();
            return EncryptResponse.builder().ciphertextBlob(SdkBytes.fromByteArray(xor(in, mask))).build();
        });
        when(client.decrypt(any(DecryptRequest.class))).thenAnswer(inv -> {
            byte[] in = inv.<DecryptRequest>getArgument(0).ciphertextBlob().asByteArray();
            return DecryptResponse.builder().plaintext(SdkBytes.fromByteArray(xor(in, mask))).build();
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
