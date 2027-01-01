package com.ulisesbocchio.jasyptspringboot.kms.azure;

import com.azure.security.keyvault.keys.cryptography.CryptographyClient;
import com.azure.security.keyvault.keys.cryptography.models.KeyWrapAlgorithm;
import com.azure.security.keyvault.keys.cryptography.models.UnwrapResult;
import com.azure.security.keyvault.keys.cryptography.models.WrapResult;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsKeyWrapper;

import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;

/**
 * {@link KmsKeyWrapper} backed by Azure Key Vault Keys {@link CryptographyClient}.
 * <p>
 * Retains the exact versioned key identifier returned in {@link WrapResult#getKeyId()} inside a compact
 * {@code AZKV1\0} wrapper prefix so ciphertexts encrypted under a versionless Azure Key Vault URL remain
 * decryptable across key rotations. When resolving a versioned key identifier during unwrap, the resolver
 * enforces that the target URL matches the configured vault origin and key name (preventing cross-vault
 * or cross-key redirection).
 *
 * @since 7.3.0
 */
public final class AzureKmsKeyWrapper implements KmsKeyWrapper {

    /** Canonical provider identifier stamped into {@code JSB\x03} {@code 0x20} headers. */
    public static final String PROVIDER_ID = "azure-kv";

    private static final byte[] VERSIONED_MAGIC = {'A', 'Z', 'K', 'V', '1', 0};
    private static final int MAX_KEY_ID_BYTES = 512;

    private final CryptographyClient cryptographyClient;
    private final KeyWrapAlgorithm wrapAlgorithm;
    private final String configuredKeyIdentifier;
    private final Function<String, CryptographyClient> versionedClientResolver;

    public AzureKmsKeyWrapper(CryptographyClient cryptographyClient, KeyWrapAlgorithm wrapAlgorithm) {
        this(cryptographyClient, wrapAlgorithm, null, null);
    }

    public AzureKmsKeyWrapper(
            CryptographyClient cryptographyClient,
            KeyWrapAlgorithm wrapAlgorithm,
            String configuredKeyIdentifier,
            Function<String, CryptographyClient> versionedClientResolver) {
        this.cryptographyClient = Objects.requireNonNull(cryptographyClient, "cryptographyClient must not be null");
        this.wrapAlgorithm = Objects.requireNonNull(wrapAlgorithm, "wrapAlgorithm must not be null");
        this.configuredKeyIdentifier = configuredKeyIdentifier == null ? null : configuredKeyIdentifier.trim();
        this.versionedClientResolver = versionedClientResolver;
    }

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public byte[] wrapKey(byte[] plaintextDek) {
        try {
            WrapResult result = cryptographyClient.wrapKey(wrapAlgorithm, plaintextDek);
            byte[] encryptedKey = result.getEncryptedKey();
            String wrappedKeyId = result.getKeyId();
            if (wrappedKeyId != null && !wrappedKeyId.isBlank()) {
                byte[] keyIdBytes = wrappedKeyId.trim().getBytes(StandardCharsets.UTF_8);
                if (keyIdBytes.length <= MAX_KEY_ID_BYTES) {
                    ByteBuffer buf = ByteBuffer.allocate(
                            VERSIONED_MAGIC.length + 2 + keyIdBytes.length + encryptedKey.length);
                    buf.put(VERSIONED_MAGIC);
                    buf.putShort((short) keyIdBytes.length);
                    buf.put(keyIdBytes);
                    buf.put(encryptedKey);
                    return buf.array();
                }
            }
            return encryptedKey;
        } catch (RuntimeException e) {
            throw new EncryptionException("Azure Key Vault wrapKey failed with algorithm " + wrapAlgorithm, e);
        }
    }

    @Override
    public byte[] unwrapKey(byte[] wrappedDek) {
        try {
            CryptographyClient targetClient = cryptographyClient;
            byte[] encryptedKey = wrappedDek;

            if (hasVersionedHeader(wrappedDek)) {
                if (wrappedDek.length < VERSIONED_MAGIC.length + 2) {
                    throw new EncryptionException("Truncated Azure Key Vault wrapped-key header");
                }
                int keyIdLen = ((wrappedDek[VERSIONED_MAGIC.length] & 0xFF) << 8)
                        | (wrappedDek[VERSIONED_MAGIC.length + 1] & 0xFF);
                int keyStart = VERSIONED_MAGIC.length + 2;
                if (keyIdLen == 0 || keyIdLen > MAX_KEY_ID_BYTES || wrappedDek.length <= keyStart + keyIdLen) {
                    throw new EncryptionException("Malformed Azure Key Vault wrapped-key header");
                }
                String embeddedKeyId = new String(wrappedDek, keyStart, keyIdLen, StandardCharsets.UTF_8);
                encryptedKey = Arrays.copyOfRange(wrappedDek, keyStart + keyIdLen, wrappedDek.length);

                if (configuredKeyIdentifier != null && !configuredKeyIdentifier.isEmpty()) {
                    validateSameVaultAndKey(configuredKeyIdentifier, embeddedKeyId);
                    if (!configuredKeyIdentifier.equals(embeddedKeyId) && versionedClientResolver != null) {
                        CryptographyClient resolved = versionedClientResolver.apply(embeddedKeyId);
                        if (resolved != null) {
                            targetClient = resolved;
                        }
                    }
                }
            }

            UnwrapResult result = targetClient.unwrapKey(wrapAlgorithm, encryptedKey);
            return result.getKey();
        } catch (EncryptionException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new EncryptionException("Azure Key Vault unwrapKey failed with algorithm " + wrapAlgorithm, e);
        }
    }

    private static boolean hasVersionedHeader(byte[] bytes) {
        if (bytes == null || bytes.length < VERSIONED_MAGIC.length) {
            return false;
        }
        for (int i = 0; i < VERSIONED_MAGIC.length; i++) {
            if (bytes[i] != VERSIONED_MAGIC[i]) {
                return false;
            }
        }
        return true;
    }

    static void validateSameVaultAndKey(String configuredKeyIdentifier, String embeddedKeyId) {
        URI configured = URI.create(configuredKeyIdentifier);
        URI embedded = URI.create(embeddedKeyId);
        String cScheme = configured.getScheme() == null ? "" : configured.getScheme().toLowerCase(Locale.ROOT);
        String eScheme = embedded.getScheme() == null ? "" : embedded.getScheme().toLowerCase(Locale.ROOT);
        String cHost = configured.getHost() == null ? "" : configured.getHost().toLowerCase(Locale.ROOT);
        String eHost = embedded.getHost() == null ? "" : embedded.getHost().toLowerCase(Locale.ROOT);
        if (!cScheme.equals(eScheme) || !cHost.equals(eHost) || configured.getPort() != embedded.getPort()) {
            throw new EncryptionException("Azure Key Vault key identifier origin mismatch: refusing unwrap for " + embeddedKeyId);
        }
        String configuredKeyPrefix = extractKeyBasePath(configured.getPath());
        String embeddedKeyPrefix = extractKeyBasePath(embedded.getPath());
        if (configuredKeyPrefix == null || !configuredKeyPrefix.equals(embeddedKeyPrefix)) {
            throw new EncryptionException("Azure Key Vault key name mismatch: refusing unwrap for " + embeddedKeyId);
        }
    }

    private static String extractKeyBasePath(String path) {
        if (path == null) {
            return null;
        }
        String[] parts = path.split("/");
        // Expected: "", "keys", "<keyName>"[, "<version>"]
        if (parts.length < 3 || !"keys".equals(parts[1]) || parts[2].isBlank()) {
            return null;
        }
        return "/keys/" + parts[2];
    }
}
