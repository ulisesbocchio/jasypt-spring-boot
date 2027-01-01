package com.ulisesbocchio.jasyptspringboot.crypto.jsb3;

import java.util.Locale;

/**
 * Cryptographic suite registry for the unified {@code JSB\x03} agile envelope.
 *
 * @since 7.2.0
 */
public enum Jsb3Suite {

    /** {@code 0x01}: Raw 256-bit AES key with C2SP {@code XAES-256-GCM} (192-bit nonce, pure JDK 17). */
    XAES_256_GCM(0x01, "xaes-256-gcm", "XAES-256-GCM", Xaes256Gcm.NONCE_BYTES, 256, 5, false),

    /** {@code 0x02}: Password-based RFC 9106 {@code Argon2id} + {@code XAES-256-GCM} (pure JDK 17). */
    ARGON2ID_XAES_256_GCM(0x02, "argon2id-xaes-256-gcm", "Argon2id+XAES-256-GCM", Xaes256Gcm.NONCE_BYTES, 256, 5, false),

    /** {@code 0x03}: Password-based {@code PBKDF2-HMAC-SHA256/512} + {@code XAES-256-GCM} (pure JDK 17). */
    PBKDF2_XAES_256_GCM(0x03, "pbkdf2-xaes-256-gcm", "PBKDF2+XAES-256-GCM", Xaes256Gcm.NONCE_BYTES, 256, 5, false),

    /** {@code 0x10}: Pure Post-Quantum CNSA 2.0 {@code ML-KEM-1024} + {@code HKDF-SHA-384} + {@code AES-256-GCM}. */
    ML_KEM_1024_AES_256_GCM(0x10, "ml-kem-1024", "ML-KEM-1024+AES-256-GCM", 12, 256, 5, true),

    /** {@code 0x11}: PQ/T Hybrid {@code X25519 + ML-KEM-768} + {@code HKDF-SHA-256} + {@code AES-256-GCM}. */
    X25519_ML_KEM_768_AES_256_GCM(0x11, "x25519-ml-kem-768", "X25519+ML-KEM-768+AES-256-GCM", 12, 256, 3, true),

    /** {@code 0x12}: CNSA 2.0 PQ/T Hybrid {@code P-384 + ML-KEM-1024} + {@code HKDF-SHA-384} + {@code AES-256-GCM}. */
    P384_ML_KEM_1024_AES_256_GCM(0x12, "p384-ml-kem-1024", "P-384+ML-KEM-1024+AES-256-GCM", 12, 256, 5, true),

    /**
     * {@code 0x20}: Cloud KMS / Vault Transit envelope ({@code AWS KMS}, {@code GCP KMS}, {@code Azure Key Vault},
     * {@code Vault Transit}) wrapping a 256-bit DEK with C2SP {@code XAES-256-GCM}.
     *
     * @since 7.3.0
     */
    KMS_ENVELOPE_XAES_256_GCM(0x20, "kms-envelope", "KMS-Envelope+XAES-256-GCM", Xaes256Gcm.NONCE_BYTES, 256, 0, false);

    private final int id;
    private final String cliName;
    private final String displayName;
    private final int nonceBytes;
    private final int symmetricKeyBits;
    private final int nistQuantumLevel;
    private final boolean asymmetricKem;

    Jsb3Suite(int id, String cliName, String displayName, int nonceBytes,
              int symmetricKeyBits, int nistQuantumLevel, boolean asymmetricKem) {
        this.id = id;
        this.cliName = cliName;
        this.displayName = displayName;
        this.nonceBytes = nonceBytes;
        this.symmetricKeyBits = symmetricKeyBits;
        this.nistQuantumLevel = nistQuantumLevel;
        this.asymmetricKem = asymmetricKem;
    }

    /** Wire-format byte identifier. */
    public int id() {
        return id;
    }

    /** Canonical CLI / config name (for example {@code "xaes-256-gcm"} or {@code "p384-ml-kem-1024"}). */
    public String cliName() {
        return cliName;
    }

    /** Human-readable algorithm suite label for inspection and CBOM reports. */
    public String displayName() {
        return displayName;
    }

    /** Nonce length in bytes (24 for {@code XAES-256-GCM}, 12 for KEM {@code AES-256-GCM}). */
    public int nonceBytes() {
        return nonceBytes;
    }

    /** Symmetric AEAD key size in bits (always 256). */
    public int symmetricKeyBits() {
        return symmetricKeyBits;
    }

    /** NIST Post-Quantum security level (3 or 5). */
    public int nistQuantumLevel() {
        return nistQuantumLevel;
    }

    /** Whether this suite uses an asymmetric post-quantum or PQ/T hybrid KEM. */
    public boolean isAsymmetricKem() {
        return asymmetricKem;
    }

    /** Looks up a suite by wire byte ID, or returns {@code null} if unknown. */
    public static Jsb3Suite fromId(int id) {
        for (Jsb3Suite s : values()) {
            if (s.id == id) {
                return s;
            }
        }
        return null;
    }

    /** Parses a suite name (case-insensitive, accepts common aliases such as {@code xwing}). */
    public static Jsb3Suite parse(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("JSB3 suite name must not be blank");
        }
        String norm = name.trim().toLowerCase(Locale.ROOT).replace('_', '-').replace('+', '-');
        return switch (norm) {
            case "xaes-256-gcm", "xaes256gcm", "xaes" -> XAES_256_GCM;
            case "argon2id-xaes-256-gcm", "argon2id" -> ARGON2ID_XAES_256_GCM;
            case "pbkdf2-xaes-256-gcm", "pbkdf2-xaes" -> PBKDF2_XAES_256_GCM;
            case "ml-kem-1024", "mlkem1024", "ml-kem-1024-aes-256-gcm" -> ML_KEM_1024_AES_256_GCM;
            case "x25519-ml-kem-768", "ml-kem-768-x25519", "xwing", "x-wing", "x25519-ml-kem-768-aes-256-gcm" -> X25519_ML_KEM_768_AES_256_GCM;
            case "p384-ml-kem-1024", "p-384-ml-kem-1024", "ml-kem-1024-p384", "p384-ml-kem-1024-aes-256-gcm" -> P384_ML_KEM_1024_AES_256_GCM;
            case "kms-envelope", "kms-envelope-xaes-256-gcm", "kms" -> KMS_ENVELOPE_XAES_256_GCM;
            default -> throw new IllegalArgumentException("Unknown JSB3 suite: '" + name
                    + "' (expected xaes-256-gcm, argon2id-xaes-256-gcm, pbkdf2-xaes-256-gcm, ml-kem-1024, x25519-ml-kem-768, p384-ml-kem-1024, or kms-envelope)");
        };
    }
}
