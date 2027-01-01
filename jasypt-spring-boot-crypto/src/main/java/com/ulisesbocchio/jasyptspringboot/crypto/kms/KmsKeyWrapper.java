package com.ulisesbocchio.jasyptspringboot.crypto.kms;

/**
 * Vendor-agnostic Key Management Service (KMS) / Vault Transit key-wrapping SPI used by
 * {@link KmsEnvelopeEncryptor} to wrap and unwrap 256-bit Data Encryption Keys (DEKs) inside
 * unified {@code JSB\x03} ({@code 0x20}) authenticated envelopes.
 * <p>
 * Implementations live in optional, zero-bloat provider starter modules (such as
 * {@code jasypt-spring-boot-kms-aws}, {@code jasypt-spring-boot-kms-gcp},
 * {@code jasypt-spring-boot-kms-azure}, and {@code jasypt-spring-boot-vault-transit}) so core
 * modules retain zero third-party cloud SDK dependencies.
 *
 * @since 7.3.0
 */
public interface KmsKeyWrapper {

    /**
     * Stable, printable ASCII/UTF-8 provider identifier stamped into the authenticated {@code JSB\x03}
     * envelope header (1–64 UTF-8 bytes), for example {@code "aws-kms"}, {@code "gcp-kms"},
     * {@code "azure-kv"}, or {@code "vault-transit"}.
     *
     * @return non-blank provider identifier
     */
    String providerId();

    /**
     * Wraps a freshly generated 32-byte (256-bit) plaintext Data Encryption Key using the backing KMS.
     *
     * @param plaintextDek 32-byte raw DEK (callers zero this buffer after wrapping)
     * @return opaque KMS-wrapped DEK bytes (must be non-empty and at most 4000 bytes)
     */
    byte[] wrapKey(byte[] plaintextDek);

    /**
     * Unwraps a KMS-wrapped DEK back into its raw 32-byte (256-bit) Data Encryption Key.
     *
     * @param wrappedDek opaque KMS-wrapped DEK bytes extracted from a {@code JSB\x03} {@code 0x20} envelope
     * @return 32-byte raw DEK
     */
    byte[] unwrapKey(byte[] wrappedDek);
}
