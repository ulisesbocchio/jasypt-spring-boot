package com.ulisesbocchio.jasyptspringboot.kms.aws;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsKeyWrapper;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.kms.model.DecryptRequest;
import software.amazon.awssdk.services.kms.model.DecryptResponse;
import software.amazon.awssdk.services.kms.model.EncryptRequest;
import software.amazon.awssdk.services.kms.model.EncryptResponse;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * {@link KmsKeyWrapper} backed by AWS KMS SDK v2 ({@link KmsClient}).
 * <p>
 * Pins {@code keyId} on both {@code Encrypt} and {@code Decrypt} requests (preventing cross-key substitution)
 * and forwards any configured {@code encryptionContext} key-value pairs as authenticated context.
 *
 * @since 7.3.0
 */
public final class AwsKmsKeyWrapper implements KmsKeyWrapper {

    /** Canonical provider identifier stamped into {@code JSB\x03} {@code 0x20} headers. */
    public static final String PROVIDER_ID = "aws-kms";

    private final KmsClient kmsClient;
    private final String keyId;
    private final Map<String, String> encryptionContext;

    public AwsKmsKeyWrapper(KmsClient kmsClient, String keyId, Map<String, String> encryptionContext) {
        this.kmsClient = Objects.requireNonNull(kmsClient, "kmsClient must not be null");
        if (keyId == null || keyId.isBlank()) {
            throw new IllegalArgumentException("AWS KMS keyId must not be blank");
        }
        this.keyId = keyId.trim();
        this.encryptionContext = encryptionContext == null || encryptionContext.isEmpty()
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(encryptionContext));
    }

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public byte[] wrapKey(byte[] plaintextDek) {
        try {
            EncryptRequest.Builder req = EncryptRequest.builder()
                    .keyId(keyId)
                    .plaintext(SdkBytes.fromByteArray(plaintextDek));
            if (!encryptionContext.isEmpty()) {
                req.encryptionContext(encryptionContext);
            }
            EncryptResponse response = kmsClient.encrypt(req.build());
            return response.ciphertextBlob().asByteArray();
        } catch (RuntimeException e) {
            throw new EncryptionException("AWS KMS wrapKey failed for keyId '" + keyId + "'", e);
        }
    }

    @Override
    public byte[] unwrapKey(byte[] wrappedDek) {
        try {
            DecryptRequest.Builder req = DecryptRequest.builder()
                    .keyId(keyId)
                    .ciphertextBlob(SdkBytes.fromByteArray(wrappedDek));
            if (!encryptionContext.isEmpty()) {
                req.encryptionContext(encryptionContext);
            }
            DecryptResponse response = kmsClient.decrypt(req.build());
            return response.plaintext().asByteArray();
        } catch (RuntimeException e) {
            throw new EncryptionException("AWS KMS unwrapKey failed for keyId '" + keyId + "'", e);
        }
    }
}
