package com.ulisesbocchio.jasyptspringboot.kms.gcp;

import com.google.cloud.kms.v1.DecryptRequest;
import com.google.cloud.kms.v1.DecryptResponse;
import com.google.cloud.kms.v1.EncryptRequest;
import com.google.cloud.kms.v1.EncryptResponse;
import com.google.cloud.kms.v1.KeyManagementServiceClient;
import com.google.protobuf.ByteString;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsKeyWrapper;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * {@link KmsKeyWrapper} backed by Google Cloud KMS ({@link KeyManagementServiceClient}).
 *
 * @since 7.3.0
 */
public final class GcpKmsKeyWrapper implements KmsKeyWrapper {

    /** Canonical provider identifier stamped into {@code JSB\x03} {@code 0x20} headers. */
    public static final String PROVIDER_ID = "gcp-kms";

    private final KeyManagementServiceClient kmsClient;
    private final String keyResourceName;
    private final ByteString aad;

    public GcpKmsKeyWrapper(KeyManagementServiceClient kmsClient,
                            String keyResourceName,
                            String additionalAuthenticatedData) {
        this.kmsClient = Objects.requireNonNull(kmsClient, "kmsClient must not be null");
        if (keyResourceName == null || keyResourceName.isBlank()) {
            throw new IllegalArgumentException("GCP KMS keyResourceName must not be blank");
        }
        this.keyResourceName = keyResourceName.trim();
        this.aad = (additionalAuthenticatedData == null || additionalAuthenticatedData.isEmpty())
                ? ByteString.EMPTY
                : ByteString.copyFrom(additionalAuthenticatedData.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public byte[] wrapKey(byte[] plaintextDek) {
        try {
            EncryptRequest.Builder req = EncryptRequest.newBuilder()
                    .setName(keyResourceName)
                    .setPlaintext(ByteString.copyFrom(plaintextDek));
            if (!aad.isEmpty()) {
                req.setAdditionalAuthenticatedData(aad);
            }
            EncryptResponse response = kmsClient.encrypt(req.build());
            return response.getCiphertext().toByteArray();
        } catch (RuntimeException e) {
            throw new EncryptionException("GCP KMS wrapKey failed for key '" + keyResourceName + "'", e);
        }
    }

    @Override
    public byte[] unwrapKey(byte[] wrappedDek) {
        try {
            DecryptRequest.Builder req = DecryptRequest.newBuilder()
                    .setName(keyResourceName)
                    .setCiphertext(ByteString.copyFrom(wrappedDek));
            if (!aad.isEmpty()) {
                req.setAdditionalAuthenticatedData(aad);
            }
            DecryptResponse response = kmsClient.decrypt(req.build());
            return response.getPlaintext().toByteArray();
        } catch (RuntimeException e) {
            throw new EncryptionException("GCP KMS unwrapKey failed for key '" + keyResourceName + "'", e);
        }
    }
}
