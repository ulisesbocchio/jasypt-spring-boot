package com.ulisesbocchio.jasyptspringboot.crypto.inspect;

/**
 * Classification of an encrypted {@code ENC(...)} payload's binary wire format obtained purely from its
 * unencrypted header bytes — without any decryption key or plaintext exposure.
 *
 * @since 7.1.0
 */
public enum CiphertextFormat {
    /**
     * Unified {@code JSB\x03} raw 256-bit key {@code XAES-256-GCM} (192-bit nonce, key-committing, v7.2.0+).
     *
     * @since 7.2.0
     */
    JSB_V3_XAES_256_GCM,

    /**
     * Unified {@code JSB\x03} password {@code Argon2id} + {@code XAES-256-GCM} (v7.2.0+).
     *
     * @since 7.2.0
     */
    JSB_V3_ARGON2ID_XAES_256_GCM,

    /**
     * Unified {@code JSB\x03} password {@code PBKDF2-HMAC-SHA256/512} + {@code XAES-256-GCM} (v7.2.0+).
     *
     * @since 7.2.0
     */
    JSB_V3_PBKDF2_XAES_256_GCM,

    /**
     * Unified {@code JSB\x03} pure post-quantum CNSA 2.0 {@code ML-KEM-1024} + {@code AES-256-GCM} (v7.2.0+).
     *
     * @since 7.2.0
     */
    JSB_V3_ML_KEM_1024,

    /**
     * Unified {@code JSB\x03} PQ/T hybrid {@code X25519 + ML-KEM-768} + {@code AES-256-GCM} (v7.2.0+).
     *
     * @since 7.2.0
     */
    JSB_V3_X25519_ML_KEM_768,

    /**
     * Unified {@code JSB\x03} CNSA 2.0 PQ/T hybrid {@code P-384 + ML-KEM-1024} + {@code AES-256-GCM} (v7.2.0+).
     *
     * @since 7.2.0
     */
    JSB_V3_P384_ML_KEM_1024,

    /**
     * Unified {@code JSB\x03} Cloud KMS / Vault Transit envelope ({@code 0x20}) + {@code XAES-256-GCM} (v7.3.0+).
     *
     * @since 7.3.0
     */
    JSB_V3_KMS_ENVELOPE,

    /**
     * Password-derived authenticated AES-256-GCM with {@code JSB\x02} header (v6.0+ / default in v7.0+).
     */
    JSB_V2_AES_256_GCM,

    /**
     * Authenticated v2 RSA + AES-256-GCM hybrid envelope ({@code JASYPT-HYBRID-GCM2\0}, v6.1.4+ / default RSA in v7.0+).
     */
    ASYMMETRIC_HYBRID_V2,

    /**
     * Legacy v1 RSA + AES-128-GCM hybrid envelope without header AAD ({@code JASYPT-HYBRID-GCM\0}, v6.0+).
     */
    ASYMMETRIC_HYBRID_V1,

    /**
     * Unversioned binary ciphertext without a self-describing header (raw AES-256-GCM, legacy PBE-CBC, or raw RSA).
     */
    OPAQUE_UNVERSIONED,

    /**
     * Malformed Base64/Hex encoding or truncated/corrupt wire header.
     */
    INVALID_ENCODING
}
