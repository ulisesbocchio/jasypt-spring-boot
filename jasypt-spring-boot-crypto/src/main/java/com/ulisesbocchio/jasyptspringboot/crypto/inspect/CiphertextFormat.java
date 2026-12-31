package com.ulisesbocchio.jasyptspringboot.crypto.inspect;

/**
 * Classification of an encrypted {@code ENC(...)} payload's binary wire format obtained purely from its
 * unencrypted header bytes — without any decryption key or plaintext exposure.
 *
 * @since 7.1.0
 */
public enum CiphertextFormat {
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
