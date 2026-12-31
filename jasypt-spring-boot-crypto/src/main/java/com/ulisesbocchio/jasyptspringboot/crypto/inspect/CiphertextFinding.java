package com.ulisesbocchio.jasyptspringboot.crypto.inspect;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * Security and compliance findings reported by {@link CiphertextInspector} and selectable via {@code --fail-on}.
 *
 * @since 7.1.0
 */
public enum CiphertextFinding {
    /** Uses classical asymmetric cryptography (RSA) vulnerable to quantum (Shor) and AI-accelerated cryptanalysis. */
    QUANTUM_VULNERABLE("quantum-vulnerable"),
    /** Uses a legacy or unversioned wire format that should be migrated. */
    LEGACY("legacy"),
    /** Lacks verified AEAD header authentication (for example v1 hybrid or unversioned legacy PBE/raw RSA). */
    UNAUTHENTICATED("unauthenticated"),
    /** Uses a PBKDF2 iteration count below the recommended floor (210,000 iterations). */
    WEAK_KDF("weak-kdf"),
    /** Uses a weak key size (for example RSA &lt; 2048 bits or 128-bit symmetric DEK). */
    WEAK_KEY("weak-key"),
    /** Ciphertext encoding or wire header is invalid or truncated. */
    INVALID("invalid");

    private final String code;

    CiphertextFinding(String code) {
        this.code = code;
    }

    /**
     * Returns the kebab-case CLI/JSON identifier for this finding.
     *
     * @return finding code
     */
    public String code() {
        return code;
    }

    /**
     * Parses a comma-separated {@code --fail-on} specification into a set of {@link CiphertextFinding}s.
     * Recognizes each finding's {@link #code()}, enum name, and the wildcard {@code any}.
     *
     * @param spec comma-separated finding list (for example {@code "legacy,quantum-vulnerable"})
     * @return immutable set of findings
     * @throws IllegalArgumentException if any token is unrecognized
     */
    public static Set<CiphertextFinding> parseFailOn(String spec) {
        if (spec == null || spec.isBlank()) {
            return Collections.emptySet();
        }
        EnumSet<CiphertextFinding> result = EnumSet.noneOf(CiphertextFinding.class);
        for (String raw : spec.split(",")) {
            String token = raw.trim().toLowerCase(Locale.ROOT);
            if (token.isEmpty()) {
                continue;
            }
            if ("any".equals(token)) {
                return Collections.unmodifiableSet(EnumSet.allOf(CiphertextFinding.class));
            }
            CiphertextFinding matched = null;
            for (CiphertextFinding candidate : values()) {
                if (candidate.code.equals(token) || candidate.name().equalsIgnoreCase(token)) {
                    matched = candidate;
                    break;
                }
            }
            if (matched == null) {
                throw new IllegalArgumentException("Unknown --fail-on finding '" + raw.trim()
                        + "'. Supported values: legacy, quantum-vulnerable, unauthenticated, weak-kdf, weak-key, invalid, any");
            }
            result.add(matched);
        }
        return Collections.unmodifiableSet(result);
    }
}
