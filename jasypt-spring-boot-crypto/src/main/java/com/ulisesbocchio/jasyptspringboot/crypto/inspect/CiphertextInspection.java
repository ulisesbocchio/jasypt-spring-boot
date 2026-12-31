package com.ulisesbocchio.jasyptspringboot.crypto.inspect;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Metadata-only inspection result for a single encrypted value. Never holds plaintext or raw ciphertext bytes.
 *
 * @param format             detected wire format
 * @param encoding           detected text encoding ({@code base64}, {@code hex}, or {@code invalid})
 * @param algorithm          human- and CBOM-friendly algorithm suite name
 * @param symmetricKeyBits   symmetric cipher key size in bits when known, otherwise {@code null}
 * @param asymmetricKeyBits  inferred RSA modulus size in bits when known, otherwise {@code null}
 * @param kdfAlgorithm       key derivation function name when present in header, otherwise {@code null}
 * @param kdfIterations      key derivation iteration count when present in header, otherwise {@code null}
 * @param saltLengthBytes    header salt length in bytes when present, otherwise {@code null}
 * @param authenticated      whether the wire format provides verified AEAD authentication over header and payload
 * @param quantumSafe        {@code true} for quantum-resistant AES-256 modes, {@code false} for classical RSA, or {@code null} when indeterminate
 * @param payloadBytes       decoded binary payload length in bytes (0 if invalid encoding)
 * @param findings           immutable set of security/compliance findings
 * @param note               concise human-readable summary and remediation hint
 * @param keyId              structured {@code JSB\x03} header key identifier when present, otherwise {@code null} (since 7.2.0)
 * @since 7.1.0
 */
public record CiphertextInspection(
        CiphertextFormat format,
        String encoding,
        String algorithm,
        Integer symmetricKeyBits,
        Integer asymmetricKeyBits,
        String kdfAlgorithm,
        Integer kdfIterations,
        Integer saltLengthBytes,
        boolean authenticated,
        Boolean quantumSafe,
        int payloadBytes,
        Set<CiphertextFinding> findings,
        String note,
        String keyId
) {
    public CiphertextInspection {
        Objects.requireNonNull(format, "format must not be null");
        Objects.requireNonNull(encoding, "encoding must not be null");
        Objects.requireNonNull(algorithm, "algorithm must not be null");
        findings = findings == null || findings.isEmpty()
                ? Collections.emptySet()
                : Collections.unmodifiableSet(EnumSet.copyOf(findings));
        note = note == null ? "" : note;
        keyId = (keyId == null || keyId.isEmpty()) ? null : keyId;
    }

    /**
     * Backwards-compatible 13-argument constructor for callers compiled against {@code 7.1.x}.
     *
     * @since 7.1.0
     */
    public CiphertextInspection(
            CiphertextFormat format,
            String encoding,
            String algorithm,
            Integer symmetricKeyBits,
            Integer asymmetricKeyBits,
            String kdfAlgorithm,
            Integer kdfIterations,
            Integer saltLengthBytes,
            boolean authenticated,
            Boolean quantumSafe,
            int payloadBytes,
            Set<CiphertextFinding> findings,
            String note
    ) {
        this(format, encoding, algorithm, symmetricKeyBits, asymmetricKeyBits, kdfAlgorithm,
                kdfIterations, saltLengthBytes, authenticated, quantumSafe, payloadBytes, findings, note, null);
    }
}
