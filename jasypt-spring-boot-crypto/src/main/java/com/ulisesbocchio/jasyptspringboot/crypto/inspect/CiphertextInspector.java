package com.ulisesbocchio.jasyptspringboot.crypto.inspect;

import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Argon2id;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Envelope;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite;
import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsEnvelopeEncryptor;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Zero-key, zero-plaintext cryptographic inspector and CycloneDX 1.6 CBOM generator for {@code jasypt-spring-boot}
 * ciphertexts and configuration files.
 * <p>
 * Safe for CI pipelines and AI coding agents: inspects only unencrypted wire headers and never decrypts or emits
 * secret material.
 *
 * @since 7.1.0
 */
public final class CiphertextInspector {

    /** Minimum PBKDF2 iterations considered strong (matches OWASP HMAC-SHA512 floor). */
    public static final int RECOMMENDED_MIN_PBKDF2_ITERATIONS = 210_000;
    /** Minimum RSA modulus size in bits considered acceptable pre-2030. */
    public static final int RECOMMENDED_MIN_RSA_BITS = 2048;

    private static final byte[] JSB_V2_MAGIC = {'J', 'S', 'B', 2};
    private static final int JSB_V2_HEADER_LEN = 4 + 4 + 16; // magic + iterations + salt
    private static final int GCM_MIN_BODY_LEN = 12 + 16;     // 12-byte IV + 16-byte tag

    private static final byte[] HYBRID_V1_HEADER = "JASYPT-HYBRID-GCM\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] HYBRID_V2_HEADER = "JASYPT-HYBRID-GCM2\0".getBytes(StandardCharsets.US_ASCII);

    private static final Pattern LOGGABLE_KEY = Pattern.compile("[A-Za-z0-9_.-]+");

    private CiphertextInspector() {
    }

    /**
     * Inspects a single encoded ciphertext token (automatically unwrapping the default {@code ENC(...)} wrapper when
     * present; callers using custom delimiters should unwrap beforehand) using only its binary wire header.
     *
     * @param encodedToken Base64 or Hex encoded ciphertext string
     * @return metadata-only {@link CiphertextInspection}
     */
    public static CiphertextInspection inspect(String encodedToken) {
        if (encodedToken == null || encodedToken.isBlank()) {
            return invalid("Empty or blank ciphertext token");
        }
        String trimmed = encodedToken.trim();
        if (trimmed.startsWith("ENC(") && trimmed.endsWith(")") && trimmed.length() >= 5) {
            trimmed = trimmed.substring(4, trimmed.length() - 1);
            if (trimmed.isBlank()) {
                return invalid("Empty or blank ciphertext token");
            }
        }
        String stripped = stripAsciiWhitespace(trimmed);
        DecodedPayload decoded = decodePayload(stripped);
        if (decoded == null) {
            return invalid("Token is neither valid Base64 nor valid Hex");
        }
        byte[] bytes = decoded.bytes;
        String encoding = decoded.encoding;

        if (Jsb3Envelope.isJsb3(bytes)) {
            return inspectJsbV3(bytes, encoding);
        }
        if (startsWith(bytes, JSB_V2_MAGIC)) {
            return inspectJsbV2(bytes, encoding);
        }
        if (startsWith(bytes, HYBRID_V2_HEADER)) {
            return inspectHybrid(bytes, encoding, HYBRID_V2_HEADER, true);
        }
        if (startsWith(bytes, HYBRID_V1_HEADER)) {
            return inspectHybrid(bytes, encoding, HYBRID_V1_HEADER, false);
        }
        return inspectOpaqueUnversioned(bytes, encoding);
    }

    /**
     * Scans configuration text ({@code .properties}, {@code .yml}, {@code .yaml}) for tokens enclosed by
     * {@code encryptPrefix} and {@code encryptSuffix} using linear {@code indexOf} scanning and inspects each token
     * without decrypting anything. Supports empty {@code encryptSuffix} (scanning to end of logical value/line) and
     * {@code .properties} backslash-newline continuations.
     *
     * @param sourceName    logical file path or source label
     * @param text          file contents
     * @param encryptPrefix encrypted token prefix (default {@code "ENC("}; must not be null or empty)
     * @param encryptSuffix encrypted token suffix (default {@code ")"}; may be empty)
     * @return list of inspected property metadata records
     */
    public static List<InspectedProperty> inspectText(String sourceName, String text,
                                                      String encryptPrefix, String encryptSuffix) {
        if (encryptPrefix == null || encryptPrefix.isEmpty()) {
            throw new IllegalArgumentException("encryptPrefix must not be null or empty");
        }
        if (text == null || text.isEmpty()) {
            return Collections.emptyList();
        }
        String effectiveSuffix = encryptSuffix == null ? "" : encryptSuffix;
        boolean propertiesFile = isPropertiesSource(sourceName);
        if (propertiesFile) {
            return inspectPropertiesLines(sourceName, parsePropertiesLogicalLines(text), encryptPrefix, effectiveSuffix);
        }
        if (effectiveSuffix.isEmpty()) {
            return inspectLogicalLines(sourceName, splitPhysicalLines(text), encryptPrefix, "");
        }
        List<InspectedProperty> results = new ArrayList<>();
        int prefixLen = encryptPrefix.length();
        int suffixLen = effectiveSuffix.length();
        int start = text.indexOf(encryptPrefix);
        int line = 1;
        int counted = 0;
        int previousEnd = 0;
        while (start >= 0) {
            int contentStart = start + prefixLen;
            int end = text.indexOf(effectiveSuffix, contentStart);
            if (end < 0) {
                break;
            }
            line += countLineBreaks(text, counted, start);
            counted = start;
            String key = extractSafeKey(text, start, previousEnd);
            String token = text.substring(contentStart, end);
            results.add(new InspectedProperty(sourceName, line, key, inspect(token)));
            previousEnd = end + suffixLen;
            start = text.indexOf(encryptPrefix, previousEnd);
        }
        return Collections.unmodifiableList(results);
    }

    private static boolean isPropertiesSource(String sourceName) {
        return sourceName != null && sourceName.toLowerCase(Locale.ROOT).endsWith(".properties");
    }

    private record LogicalLine(int physicalLine, String content) {
    }

    private static List<LogicalLine> splitPhysicalLines(String text) {
        List<LogicalLine> lines = new ArrayList<>();
        int len = text.length();
        int lineNo = 1;
        int pos = 0;
        while (pos < len) {
            int nl = findLineEnd(text, pos);
            lines.add(new LogicalLine(lineNo++, text.substring(pos, nl)));
            pos = advancePastLineBreak(text, nl);
        }
        return lines;
    }

    private static List<LogicalLine> parsePropertiesLogicalLines(String text) {
        List<LogicalLine> lines = new ArrayList<>();
        int len = text.length();
        int lineNo = 1;
        int pos = 0;
        while (pos < len) {
            int startLineNo = lineNo;
            int nl = findLineEnd(text, pos);
            String rawLine = text.substring(pos, nl);
            pos = advancePastLineBreak(text, nl);
            lineNo++;

            int firstNonWs = 0;
            while (firstNonWs < rawLine.length() && isPropertiesWhitespace(rawLine.charAt(firstNonWs))) {
                firstNonWs++;
            }
            boolean comment = firstNonWs < rawLine.length()
                    && (rawLine.charAt(firstNonWs) == '#' || rawLine.charAt(firstNonWs) == '!');
            if (comment || !endsWithContinuationBackslash(rawLine)) {
                lines.add(new LogicalLine(startLineNo, rawLine));
                continue;
            }
            StringBuilder logical = new StringBuilder(rawLine.substring(0, rawLine.length() - 1));
            while (pos < len) {
                int contNl = findLineEnd(text, pos);
                String cont = text.substring(pos, contNl);
                pos = advancePastLineBreak(text, contNl);
                lineNo++;
                int ws = 0;
                while (ws < cont.length() && isPropertiesWhitespace(cont.charAt(ws))) {
                    ws++;
                }
                String trimmedCont = cont.substring(ws);
                if (endsWithContinuationBackslash(trimmedCont)) {
                    logical.append(trimmedCont, 0, trimmedCont.length() - 1);
                } else {
                    logical.append(trimmedCont);
                    break;
                }
            }
            lines.add(new LogicalLine(startLineNo, logical.toString()));
        }
        return lines;
    }

    private static boolean endsWithContinuationBackslash(String line) {
        int backslashes = 0;
        for (int i = line.length() - 1; i >= 0 && line.charAt(i) == '\\'; i--) {
            backslashes++;
        }
        return (backslashes & 1) == 1;
    }

    private static boolean isPropertiesWhitespace(char c) {
        return c == ' ' || c == '\t' || c == '\f';
    }

    private static int findLineEnd(String text, int start) {
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                return i;
            }
        }
        return text.length();
    }

    private static int advancePastLineBreak(String text, int nl) {
        if (nl >= text.length()) {
            return nl;
        }
        if (text.charAt(nl) == '\r' && nl + 1 < text.length() && text.charAt(nl + 1) == '\n') {
            return nl + 2;
        }
        return nl + 1;
    }

    private static List<InspectedProperty> inspectPropertiesLines(String sourceName, List<LogicalLine> lines,
                                                                  String encryptPrefix, String encryptSuffix) {
        List<InspectedProperty> results = new ArrayList<>();
        int prefixLen = encryptPrefix.length();
        int suffixLen = encryptSuffix.length();
        for (LogicalLine logicalLine : lines) {
            String raw = logicalLine.content();
            int len = raw.length();
            int idx = 0;
            while (idx < len && isPropertiesWhitespace(raw.charAt(idx))) {
                idx++;
            }
            if (idx >= len || raw.charAt(idx) == '#' || raw.charAt(idx) == '!') {
                continue;
            }
            int keyEnd = idx;
            while (keyEnd < len) {
                char c = raw.charAt(keyEnd);
                if (c == '\\' && keyEnd + 1 < len) {
                    keyEnd += 2;
                    continue;
                }
                if (c == '=' || c == ':' || isPropertiesWhitespace(c)) {
                    break;
                }
                keyEnd++;
            }
            String decodedKey = decodePropertiesEscapes(raw.substring(idx, keyEnd));
            String safeKey = sanitizeKey(decodedKey);
            int valStart = keyEnd;
            while (valStart < len && isPropertiesWhitespace(raw.charAt(valStart))) {
                valStart++;
            }
            if (valStart < len && (raw.charAt(valStart) == '=' || raw.charAt(valStart) == ':')) {
                valStart++;
                while (valStart < len && isPropertiesWhitespace(raw.charAt(valStart))) {
                    valStart++;
                }
            }
            String decodedValue = decodePropertiesEscapes(raw.substring(valStart));
            int start = decodedValue.indexOf(encryptPrefix);
            while (start >= 0) {
                int contentStart = start + prefixLen;
                if (suffixLen == 0) {
                    String rawToken = decodedValue.substring(contentStart).trim();
                    if (start > 0) {
                        char before = decodedValue.charAt(start - 1);
                        if ((before == '"' || before == '\'') && rawToken.endsWith(String.valueOf(before))) {
                            rawToken = rawToken.substring(0, rawToken.length() - 1);
                        }
                    }
                    results.add(new InspectedProperty(sourceName, logicalLine.physicalLine(), safeKey, inspect(rawToken)));
                    break;
                }
                int end = decodedValue.indexOf(encryptSuffix, contentStart);
                if (end < 0) {
                    break;
                }
                String token = decodedValue.substring(contentStart, end);
                results.add(new InspectedProperty(sourceName, logicalLine.physicalLine(), safeKey, inspect(token)));
                start = decodedValue.indexOf(encryptPrefix, end + suffixLen);
            }
        }
        return Collections.unmodifiableList(results);
    }

    private static String decodePropertiesEscapes(String raw) {
        if (raw.indexOf('\\') < 0) {
            return raw;
        }
        StringBuilder out = new StringBuilder(raw.length());
        int len = raw.length();
        for (int i = 0; i < len; i++) {
            char c = raw.charAt(i);
            if (c != '\\' || i + 1 >= len) {
                out.append(c);
                continue;
            }
            char next = raw.charAt(++i);
            switch (next) {
                case 't' -> out.append('\t');
                case 'r' -> out.append('\r');
                case 'n' -> out.append('\n');
                case 'f' -> out.append('\f');
                case 'u' -> {
                    if (i + 4 < len) {
                        String hex = raw.substring(i + 1, i + 5);
                        try {
                            out.append((char) Integer.parseInt(hex, 16));
                            i += 4;
                        } catch (NumberFormatException e) {
                            out.append('\\').append('u');
                        }
                    } else {
                        out.append('\\').append('u');
                    }
                }
                default -> out.append(next);
            }
        }
        return out.toString();
    }

    private static String sanitizeKey(String candidate) {
        if (candidate == null) {
            return "";
        }
        String trimmed = candidate.trim();
        return LOGGABLE_KEY.matcher(trimmed).matches() ? trimmed : "";
    }

    private static List<InspectedProperty> inspectLogicalLines(String sourceName, List<LogicalLine> lines,
                                                               String encryptPrefix, String encryptSuffix) {
        List<InspectedProperty> results = new ArrayList<>();
        int prefixLen = encryptPrefix.length();
        int suffixLen = encryptSuffix.length();
        for (LogicalLine logicalLine : lines) {
            String lineText = logicalLine.content();
            int previousEnd = 0;
            int start = lineText.indexOf(encryptPrefix);
            while (start >= 0) {
                int contentStart = start + prefixLen;
                String key = extractSafeKey(lineText, start, previousEnd);
                if (suffixLen == 0) {
                    String rawToken = lineText.substring(contentStart).trim();
                    if (start > 0) {
                        char before = lineText.charAt(start - 1);
                        if ((before == '"' || before == '\'') && rawToken.endsWith(String.valueOf(before))) {
                            rawToken = rawToken.substring(0, rawToken.length() - 1);
                        }
                    }
                    results.add(new InspectedProperty(sourceName, logicalLine.physicalLine(), key, inspect(rawToken)));
                    break;
                }
                int end = lineText.indexOf(encryptSuffix, contentStart);
                if (end < 0) {
                    break;
                }
                String token = lineText.substring(contentStart, end);
                results.add(new InspectedProperty(sourceName, logicalLine.physicalLine(), key, inspect(token)));
                previousEnd = end + suffixLen;
                start = lineText.indexOf(encryptPrefix, previousEnd);
            }
        }
        return Collections.unmodifiableList(results);
    }

    /**
     * Returns {@code true} if any inspected property has a finding present in {@code failOn}.
     *
     * @param items  inspected properties
     * @param failOn findings that should fail a CI gate
     * @return {@code true} when at least one finding matches
     */
    public static boolean matchesFailOn(List<InspectedProperty> items, Set<CiphertextFinding> failOn) {
        if (items == null || items.isEmpty() || failOn == null || failOn.isEmpty()) {
            return false;
        }
        for (InspectedProperty item : items) {
            for (CiphertextFinding finding : item.inspection().findings()) {
                if (failOn.contains(finding)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Formats inspection results as a human-readable, zero-plaintext summary table.
     *
     * @param items inspected properties
     * @return formatted text report
     */
    public static String formatText(List<InspectedProperty> items) {
        if (items == null || items.isEmpty()) {
            return "No encrypted ENC(...) values found.\n";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("SOURCE\tLINE\tKEY\tFORMAT\tALGORITHM\tQUANTUM_SAFE\tFINDINGS\n");
        int quantumSafeCount = 0;
        int quantumVulnerableCount = 0;
        int findingsTotal = 0;
        for (InspectedProperty item : items) {
            CiphertextInspection info = item.inspection();
            if (Boolean.TRUE.equals(info.quantumSafe())) {
                quantumSafeCount++;
            } else if (Boolean.FALSE.equals(info.quantumSafe())) {
                quantumVulnerableCount++;
            }
            if (!info.findings().isEmpty()) {
                findingsTotal++;
            }
            sb.append(item.source()).append('\t')
                    .append(item.line()).append('\t')
                    .append(item.propertyKey().isEmpty() ? "-" : item.propertyKey()).append('\t')
                    .append(info.format().name()).append('\t')
                    .append(describeAlgorithm(info)).append('\t')
                    .append(info.quantumSafe() == null ? "unknown" : (info.quantumSafe() ? "yes" : "no")).append('\t')
                    .append(formatFindingsList(info.findings()))
                    .append('\n');
        }
        sb.append('\n')
                .append("Summary: total=").append(items.size())
                .append(", quantum-safe=").append(quantumSafeCount)
                .append(", quantum-vulnerable=").append(quantumVulnerableCount)
                .append(", with-findings=").append(findingsTotal)
                .append('\n');
        return sb.toString();
    }

    /**
     * Formats inspection results as structured JSON (zero plaintext/ciphertext material).
     *
     * @param items inspected properties
     * @return JSON report
     */
    public static String formatJson(List<InspectedProperty> items) {
        List<InspectedProperty> list = items == null ? Collections.emptyList() : items;
        int quantumSafeCount = 0;
        int quantumVulnerableCount = 0;
        int withFindings = 0;
        for (InspectedProperty item : list) {
            if (Boolean.TRUE.equals(item.inspection().quantumSafe())) {
                quantumSafeCount++;
            } else if (Boolean.FALSE.equals(item.inspection().quantumSafe())) {
                quantumVulnerableCount++;
            }
            if (!item.inspection().findings().isEmpty()) {
                withFindings++;
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"summary\": {\n");
        sb.append("    \"total\": ").append(list.size()).append(",\n");
        sb.append("    \"quantumSafe\": ").append(quantumSafeCount).append(",\n");
        sb.append("    \"quantumVulnerable\": ").append(quantumVulnerableCount).append(",\n");
        sb.append("    \"withFindings\": ").append(withFindings).append("\n");
        sb.append("  },\n");
        sb.append("  \"items\": [");
        if (!list.isEmpty()) {
            sb.append('\n');
        }
        for (int i = 0; i < list.size(); i++) {
            InspectedProperty item = list.get(i);
            CiphertextInspection info = item.inspection();
            sb.append("    {\n");
            sb.append("      \"source\": ").append(jsonString(item.source())).append(",\n");
            sb.append("      \"line\": ").append(item.line()).append(",\n");
            sb.append("      \"propertyKey\": ").append(item.propertyKey().isEmpty() ? "null" : jsonString(item.propertyKey())).append(",\n");
            sb.append("      \"format\": ").append(jsonString(info.format().name())).append(",\n");
            sb.append("      \"encoding\": ").append(jsonString(info.encoding())).append(",\n");
            sb.append("      \"algorithm\": ").append(jsonString(info.algorithm())).append(",\n");
            sb.append("      \"symmetricKeyBits\": ").append(info.symmetricKeyBits() == null ? "null" : info.symmetricKeyBits()).append(",\n");
            sb.append("      \"asymmetricKeyBits\": ").append(info.asymmetricKeyBits() == null ? "null" : info.asymmetricKeyBits()).append(",\n");
            sb.append("      \"kdfAlgorithm\": ").append(info.kdfAlgorithm() == null ? "null" : jsonString(info.kdfAlgorithm())).append(",\n");
            sb.append("      \"kdfIterations\": ").append(info.kdfIterations() == null ? "null" : info.kdfIterations()).append(",\n");
            sb.append("      \"saltLengthBytes\": ").append(info.saltLengthBytes() == null ? "null" : info.saltLengthBytes()).append(",\n");
            sb.append("      \"authenticated\": ").append(info.authenticated()).append(",\n");
            sb.append("      \"quantumSafe\": ").append(info.quantumSafe() == null ? "null" : info.quantumSafe()).append(",\n");
            sb.append("      \"payloadBytes\": ").append(info.payloadBytes()).append(",\n");
            String kid = info.keyId();
            if (kid != null) {
                sb.append("      \"keyId\": ").append(jsonString(kid)).append(",\n");
            }
            sb.append("      \"findings\": [");
            int fi = 0;
            for (CiphertextFinding f : info.findings()) {
                if (fi++ > 0) {
                    sb.append(", ");
                }
                sb.append(jsonString(f.code()));
            }
            sb.append("],\n");
            sb.append("      \"note\": ").append(jsonString(info.note())).append("\n");
            sb.append("    }").append(i + 1 < list.size() ? ",\n" : "\n");
        }
        sb.append(list.isEmpty() ? "]\n" : "  ]\n");
        sb.append("}\n");
        return sb.toString();
    }

    /**
     * Formats inspection results as a CycloneDX 1.6 Cryptographic Bill of Materials (CBOM) JSON document
     * suitable for OMB M-26-15 / NIST IR 8547 cryptographic inventory automation.
     *
     * @param items       inspected properties
     * @param toolVersion version of {@code jasypt-spring-boot} generating the CBOM
     * @return CycloneDX 1.6 CBOM JSON
     */
    public static String formatCbomJson(List<InspectedProperty> items, String toolVersion) {
        List<InspectedProperty> list = items == null ? Collections.emptyList() : items;
        String version = (toolVersion == null || toolVersion.isBlank()) ? "unknown" : toolVersion.trim();

        // Group inspected properties into deduplicated cryptographic-asset components
        // Typed key preserves nullable keyId so absent keyId (null) never collides with literal "null".
        record CbomGroupKey(CiphertextFormat format, String algorithm, Integer symmetricKeyBits,
                            Integer asymmetricKeyBits, Integer kdfIterations, String keyId) {}
        Map<CbomGroupKey, List<InspectedProperty>> grouped = new LinkedHashMap<>();
        for (InspectedProperty item : list) {
            CiphertextInspection info = item.inspection();
            CbomGroupKey key = new CbomGroupKey(
                    info.format(),
                    info.algorithm(),
                    info.symmetricKeyBits(),
                    info.asymmetricKeyBits(),
                    info.kdfIterations(),
                    info.keyId());
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(item);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"bomFormat\": \"CycloneDX\",\n");
        sb.append("  \"specVersion\": \"1.6\",\n");
        sb.append("  \"serialNumber\": ").append(jsonString("urn:uuid:" + UUID.randomUUID())).append(",\n");
        sb.append("  \"version\": 1,\n");
        sb.append("  \"metadata\": {\n");
        sb.append("    \"timestamp\": ").append(jsonString(Instant.now().toString())).append(",\n");
        sb.append("    \"tools\": {\n");
        sb.append("      \"components\": [\n");
        sb.append("        {\n");
        sb.append("          \"type\": \"application\",\n");
        sb.append("          \"name\": \"jasypt-spring-boot-inspect\",\n");
        sb.append("          \"version\": ").append(jsonString(version)).append("\n");
        sb.append("        }\n");
        sb.append("      ]\n");
        sb.append("    }\n");
        sb.append("  },\n");
        sb.append("  \"components\": [");
        if (!grouped.isEmpty()) {
            sb.append('\n');
        }
        int compIdx = 0;
        for (List<InspectedProperty> group : grouped.values()) {
            compIdx++;
            CiphertextInspection info = group.get(0).inspection();
            String bomRef = "crypto-asset-" + compIdx;
            sb.append("    {\n");
            sb.append("      \"type\": \"cryptographic-asset\",\n");
            sb.append("      \"bom-ref\": ").append(jsonString(bomRef)).append(",\n");
            sb.append("      \"name\": ").append(jsonString(describeAlgorithm(info))).append(",\n");
            sb.append("      \"cryptoProperties\": {\n");
            sb.append("        \"assetType\": \"algorithm\",\n");
            sb.append("        \"algorithmProperties\": {\n");
            sb.append("          \"primitive\": ").append(jsonString(cbomPrimitive(info.format()))).append(",\n");
            String paramSet = cbomParameterSet(info);
            if (paramSet != null) {
                sb.append("          \"parameterSetIdentifier\": ").append(jsonString(paramSet)).append(",\n");
            }
            if (info.format() == CiphertextFormat.JSB_V2_AES_256_GCM
                    || info.format() == CiphertextFormat.JSB_V3_XAES_256_GCM
                    || info.format() == CiphertextFormat.JSB_V3_ARGON2ID_XAES_256_GCM
                    || info.format() == CiphertextFormat.JSB_V3_PBKDF2_XAES_256_GCM
                    || info.format() == CiphertextFormat.JSB_V3_ML_KEM_1024
                    || info.format() == CiphertextFormat.JSB_V3_X25519_ML_KEM_768
                    || info.format() == CiphertextFormat.JSB_V3_P384_ML_KEM_1024
                    || info.format() == CiphertextFormat.JSB_V3_KMS_ENVELOPE
                    || info.format() == CiphertextFormat.ASYMMETRIC_HYBRID_V2
                    || info.format() == CiphertextFormat.ASYMMETRIC_HYBRID_V1) {
                sb.append("          \"mode\": \"gcm\",\n");
            }
            sb.append("          \"classicalSecurityLevel\": ").append(classicalSecurityLevel(info)).append(",\n");
            sb.append("          \"nistQuantumSecurityLevel\": ").append(nistQuantumSecurityLevel(info)).append("\n");
            sb.append("        }\n");
            sb.append("      },\n");
            sb.append("      \"properties\": [\n");
            sb.append("        { \"name\": \"jasypt:format\", \"value\": ").append(jsonString(info.format().name())).append(" },\n");
            sb.append("        { \"name\": \"jasypt:authenticated\", \"value\": ").append(jsonString(String.valueOf(info.authenticated()))).append(" },\n");
            sb.append("        { \"name\": \"jasypt:quantumSafe\", \"value\": ").append(jsonString(info.quantumSafe() == null ? "unknown" : info.quantumSafe().toString())).append(" }");
            if (info.keyId() != null) {
                sb.append(",\n        { \"name\": \"jasypt:keyId\", \"value\": ").append(jsonString(info.keyId())).append(" }");
            }
            if (info.kdfIterations() != null) {
                sb.append(",\n        { \"name\": \"jasypt:kdfIterations\", \"value\": ").append(jsonString(info.kdfIterations().toString())).append(" }");
            }
            if (!info.findings().isEmpty()) {
                sb.append(",\n        { \"name\": \"jasypt:findings\", \"value\": ").append(jsonString(formatFindingsList(info.findings()))).append(" }");
            }
            sb.append("\n      ],\n");
            sb.append("      \"evidence\": {\n");
            sb.append("        \"occurrences\": [\n");
            for (int j = 0; j < group.size(); j++) {
                InspectedProperty occ = group.get(j);
                String loc = occ.source() + ":" + occ.line()
                        + (occ.propertyKey().isEmpty() ? "" : "#" + occ.propertyKey());
                sb.append("          { \"location\": ").append(jsonString(loc)).append(", \"line\": ").append(occ.line()).append(" }")
                        .append(j + 1 < group.size() ? ",\n" : "\n");
            }
            sb.append("        ]\n");
            sb.append("      }\n");
            sb.append("    }").append(compIdx < grouped.size() ? ",\n" : "\n");
        }
        sb.append(grouped.isEmpty() ? "]\n" : "  ]\n");
        sb.append("}\n");
        return sb.toString();
    }

    private static CiphertextInspection inspectJsbV3(byte[] bytes, String encoding) {
        Jsb3Envelope env;
        try {
            env = Jsb3Envelope.parse(bytes);
        } catch (IllegalArgumentException e) {
            return invalid(e.getMessage());
        }
        Jsb3Suite suite = env.suite();
        if (suite == null) {
            return invalid("Unknown JSB\\x03 suite ID: 0x" + Integer.toHexString(env.suiteId()));
        }
        String kidSuffix = env.keyId().isEmpty() ? "" : " [kid=" + env.keyId() + "]";
        String ctxSuffix = env.isContextBound() ? " [context-bound]" : "";
        EnumSet<CiphertextFinding> findings = EnumSet.noneOf(CiphertextFinding.class);
        String kdfAlg = null;
        Integer kdfIters = null;
        Integer saltLen = null;
        String note;

        switch (suite) {
            case XAES_256_GCM -> note = "Authenticated JSB\\x03 XAES-256-GCM (192-bit nonce, key-committing)"
                    + kidSuffix + ctxSuffix + "; quantum-safe symmetric AEAD.";
            case ARGON2ID_XAES_256_GCM -> {
                byte[] params = env.suiteParams();
                if (params.length != 25) {
                    return invalid("Malformed JSB\\x03 Argon2id parameters (" + params.length + " bytes)");
                }
                ByteBuffer buf = ByteBuffer.wrap(params);
                int m = buf.getInt();
                int t = buf.getInt();
                int p = buf.get() & 0xFF;
                if (m <= 0 || t <= 0 || p <= 0 || m < 8L * p) {
                    return invalid("Invalid JSB\\x03 Argon2id parameters (m=" + m + ", t=" + t + ", p=" + p + ")");
                }
                kdfAlg = "Argon2id(m=" + m + "KiB,t=" + t + ",p=" + p + ")";
                kdfIters = t;
                saltLen = 16;
                if (m < Argon2id.DEFAULT_MEMORY_KIB || t < 2) {
                    findings.add(CiphertextFinding.WEAK_KDF);
                }
                note = "Authenticated JSB\\x03 Argon2id + XAES-256-GCM (" + kdfAlg + ")"
                        + kidSuffix + ctxSuffix + "; quantum-safe memory-hard password AEAD.";
            }
            case PBKDF2_XAES_256_GCM -> {
                byte[] params = env.suiteParams();
                if (params.length != 21) {
                    return invalid("Malformed JSB\\x03 PBKDF2 parameters (" + params.length + " bytes)");
                }
                ByteBuffer buf = ByteBuffer.wrap(params);
                int prf = buf.get() & 0xFF;
                int iters = buf.getInt();
                if (iters <= 0 || (prf != Jsb3Encryptor.PBKDF2_PRF_SHA256 && prf != Jsb3Encryptor.PBKDF2_PRF_SHA512)) {
                    return invalid("Invalid JSB\\x03 PBKDF2 parameters (prf=" + prf + ", iterations=" + iters + ")");
                }
                kdfAlg = prf == Jsb3Encryptor.PBKDF2_PRF_SHA512 ? "PBKDF2WithHmacSHA512" : "PBKDF2WithHmacSHA256";
                kdfIters = iters;
                saltLen = 16;
                if (iters < RECOMMENDED_MIN_PBKDF2_ITERATIONS) {
                    findings.add(CiphertextFinding.WEAK_KDF);
                }
                note = "Authenticated JSB\\x03 " + kdfAlg + " (" + iters + " iterations) + XAES-256-GCM"
                        + kidSuffix + ctxSuffix + "; quantum-safe symmetric AEAD.";
            }
            case ML_KEM_1024_AES_256_GCM -> note = "Authenticated JSB\\x03 pure post-quantum ML-KEM-1024 + AES-256-GCM"
                    + kidSuffix + ctxSuffix + "; NIST Level 5 / CNSA 2.0 compliant.";
            case X25519_ML_KEM_768_AES_256_GCM -> note = "Authenticated JSB\\x03 PQ/T hybrid X25519 + ML-KEM-768 + AES-256-GCM"
                    + kidSuffix + ctxSuffix + "; NIST Level 3 post-quantum + classical hybrid.";
            case P384_ML_KEM_1024_AES_256_GCM -> note = "Authenticated JSB\\x03 CNSA 2.0 PQ/T hybrid P-384 + ML-KEM-1024 + AES-256-GCM"
                    + kidSuffix + ctxSuffix + "; NIST Level 5 post-quantum + P-384 hybrid.";
            case KMS_ENVELOPE_XAES_256_GCM -> {
                KmsEnvelopeEncryptor.SuiteParams kmsParams;
                try {
                    kmsParams = KmsEnvelopeEncryptor.parseSuiteParams(env.suiteParams());
                } catch (IllegalArgumentException e) {
                    return invalid("Invalid JSB\\x03 KMS envelope parameters: " + e.getMessage());
                }
                String kmsAlg = "KMS-Envelope(" + kmsParams.providerId() + ")+XAES-256-GCM";
                String kmsNote = "Authenticated JSB\\x03 Cloud KMS envelope (" + kmsParams.providerId()
                        + ", wrappedDEK=" + kmsParams.wrappedDek().length + "B) + XAES-256-GCM"
                        + kidSuffix + ctxSuffix
                        + "; payload uses quantum-resistant AES-256, overall quantum safety depends on backing KMS key.";
                return new CiphertextInspection(
                        CiphertextFormat.JSB_V3_KMS_ENVELOPE,
                        encoding,
                        kmsAlg,
                        suite.symmetricKeyBits(),
                        null,
                        null,
                        null,
                        null,
                        true,
                        null,
                        bytes.length,
                        findings,
                        kmsNote,
                        env.keyId().isEmpty() ? null : env.keyId()
                );
            }
            default -> note = "Authenticated JSB\\x03 " + suite.displayName() + kidSuffix + ctxSuffix;
        }

        CiphertextFormat format = switch (suite) {
            case XAES_256_GCM -> CiphertextFormat.JSB_V3_XAES_256_GCM;
            case ARGON2ID_XAES_256_GCM -> CiphertextFormat.JSB_V3_ARGON2ID_XAES_256_GCM;
            case PBKDF2_XAES_256_GCM -> CiphertextFormat.JSB_V3_PBKDF2_XAES_256_GCM;
            case ML_KEM_1024_AES_256_GCM -> CiphertextFormat.JSB_V3_ML_KEM_1024;
            case X25519_ML_KEM_768_AES_256_GCM -> CiphertextFormat.JSB_V3_X25519_ML_KEM_768;
            case P384_ML_KEM_1024_AES_256_GCM -> CiphertextFormat.JSB_V3_P384_ML_KEM_1024;
            case KMS_ENVELOPE_XAES_256_GCM -> CiphertextFormat.JSB_V3_KMS_ENVELOPE;
        };

        return new CiphertextInspection(
                format,
                encoding,
                suite.displayName(),
                suite.symmetricKeyBits(),
                null,
                kdfAlg,
                kdfIters,
                saltLen,
                true,
                Boolean.TRUE,
                bytes.length,
                findings,
                note,
                env.keyId().isEmpty() ? null : env.keyId()
        );
    }

    private static CiphertextInspection inspectJsbV2(byte[] bytes, String encoding) {
        if (bytes.length < JSB_V2_HEADER_LEN + GCM_MIN_BODY_LEN) {
            return invalid("Truncated JSB\\x02 AES-GCM payload (" + bytes.length + " bytes)");
        }
        int iterations = ByteBuffer.wrap(bytes, 4, 4).getInt();
        if (iterations <= 0) {
            return invalid("Invalid JSB\\x02 iteration count: " + iterations);
        }
        EnumSet<CiphertextFinding> findings = EnumSet.noneOf(CiphertextFinding.class);
        if (iterations < RECOMMENDED_MIN_PBKDF2_ITERATIONS) {
            findings.add(CiphertextFinding.WEAK_KDF);
        }
        String note = findings.contains(CiphertextFinding.WEAK_KDF)
                ? "Authenticated AES-256-GCM (JSB\\x02), but PBKDF2 iterations (" + iterations
                        + ") are below the recommended " + RECOMMENDED_MIN_PBKDF2_ITERATIONS + " floor."
                : "Authenticated AES-256-GCM (JSB\\x02, " + iterations + " PBKDF2 iterations); quantum-resistant symmetric cipher.";
        return new CiphertextInspection(
                CiphertextFormat.JSB_V2_AES_256_GCM,
                encoding,
                "AES-256-GCM",
                256,
                null,
                "PBKDF2",
                iterations,
                16,
                true,
                Boolean.TRUE,
                bytes.length,
                findings,
                note
        );
    }

    private static CiphertextInspection inspectHybrid(byte[] bytes, String encoding, byte[] header, boolean v2) {
        if (bytes.length < header.length + Integer.BYTES * 2) {
            return invalid("Truncated hybrid asymmetric envelope (" + bytes.length + " bytes)");
        }
        ByteBuffer buf = ByteBuffer.wrap(bytes);
        buf.position(header.length);
        int encryptedKeyLen = buf.getInt();
        int ivLen = buf.getInt();
        if (encryptedKeyLen <= 0 || ivLen != 12
                || (long) encryptedKeyLen + ivLen + 16 > buf.remaining()) {
            return invalid("Malformed hybrid asymmetric envelope lengths (wrappedKey=" + encryptedKeyLen + ", iv=" + ivLen + ")");
        }
        int rsaBits = encryptedKeyLen * Byte.SIZE;
        EnumSet<CiphertextFinding> findings = EnumSet.of(CiphertextFinding.QUANTUM_VULNERABLE);
        if (rsaBits < RECOMMENDED_MIN_RSA_BITS) {
            findings.add(CiphertextFinding.WEAK_KEY);
        }
        if (v2) {
            String note = "Authenticated v2 RSA-" + rsaBits + " + AES-256-GCM hybrid envelope (JASYPT-HYBRID-GCM2). "
                    + "Classical RSA key wrapping is quantum-vulnerable (NIST IR 8547 / CNSA 2.0); plan migration to AES-256-GCM or upcoming ML-KEM hybrid.";
            return new CiphertextInspection(
                    CiphertextFormat.ASYMMETRIC_HYBRID_V2,
                    encoding,
                    "RSA-" + rsaBits + "+AES-256-GCM",
                    256,
                    rsaBits,
                    null,
                    null,
                    null,
                    true,
                    Boolean.FALSE,
                    bytes.length,
                    findings,
                    note
            );
        }
        findings.add(CiphertextFinding.LEGACY);
        findings.add(CiphertextFinding.UNAUTHENTICATED);
        findings.add(CiphertextFinding.WEAK_KEY); // 128-bit DEK
        String note = "Legacy v1 RSA-" + rsaBits + " + AES-128-GCM hybrid envelope (JASYPT-HYBRID-GCM): "
                + "128-bit DEK without header AAD and quantum-vulnerable RSA. Re-encrypt with 'jasypt upgrade' or 'jasypt reencrypt'.";
        return new CiphertextInspection(
                CiphertextFormat.ASYMMETRIC_HYBRID_V1,
                encoding,
                "RSA-" + rsaBits + "+AES-128-GCM",
                128,
                rsaBits,
                null,
                null,
                null,
                false,
                Boolean.FALSE,
                bytes.length,
                findings,
                note
        );
    }

    private static CiphertextInspection inspectOpaqueUnversioned(byte[] bytes, String encoding) {
        EnumSet<CiphertextFinding> findings = EnumSet.of(CiphertextFinding.LEGACY, CiphertextFinding.UNAUTHENTICATED);
        String hint;
        if ("hex".equals(encoding)) {
            hint = "Unversioned hex ciphertext (" + bytes.length + " bytes) — typically legacy PBE with string-output-type=hexadecimal. "
                    + "Migrate to authenticated AES-256-GCM with 'jasypt upgrade'.";
        } else if (bytes.length == 128 || bytes.length == 256 || bytes.length == 384 || bytes.length == 512) {
            hint = "Unversioned payload (" + bytes.length + " bytes) — exact RSA-" + (bytes.length * 8)
                    + " block size, or raw AES-GCM / legacy PBE without a self-describing header. Verify encryptor mode and migrate legacy values.";
        } else if (bytes.length >= GCM_MIN_BODY_LEN) {
            hint = "Unversioned payload (" + bytes.length + " bytes) — raw AES-256-GCM key mode (no header) or legacy PBE-CBC. "
                    + "Raw 256-bit AES-GCM keys are quantum-safe; legacy PBE should be upgraded with 'jasypt upgrade'.";
        } else {
            hint = "Unversioned opaque payload (" + bytes.length + " bytes) — likely legacy PBE without an IV "
                    + "(for example PBEWithMD5AndDES) or a short unversioned format. Migrate to authenticated AES-256-GCM with 'jasypt upgrade'.";
        }
        return new CiphertextInspection(
                CiphertextFormat.OPAQUE_UNVERSIONED,
                encoding,
                "UNVERSIONED-OPAQUE",
                null,
                null,
                null,
                null,
                null,
                false,
                null,
                bytes.length,
                findings,
                hint
        );
    }

    private static CiphertextInspection invalid(String reason) {
        return new CiphertextInspection(
                CiphertextFormat.INVALID_ENCODING,
                "invalid",
                "INVALID",
                null,
                null,
                null,
                null,
                null,
                false,
                null,
                0,
                EnumSet.of(CiphertextFinding.INVALID),
                reason
        );
    }

    private static DecodedPayload decodePayload(String candidate) {
        if (candidate.isEmpty()) {
            return null;
        }
        // Try Base64 first if it doesn't look purely like unpadded hex of a known PBE hex output.
        // Note: Valid Base64 length is a multiple of 4 (or valid unpadded Base64); strict Hex is all [0-9a-fA-F] and even length.
        boolean pureHex = isStrictHex(candidate);
        if (pureHex && (candidate.length() % 4 != 0 || !looksLikeKnownHeaderBase64(candidate))) {
            // Check if Base64 decoding produces a known Jasypt magic header first; otherwise treat pure hex as hex.
            byte[] b64 = tryBase64(candidate);
            if (b64 != null && hasKnownHeader(b64)) {
                return new DecodedPayload(b64, "base64");
            }
            return new DecodedPayload(decodeHex(candidate), "hex");
        }
        byte[] b64 = tryBase64(candidate);
        if (b64 != null && b64.length > 0) {
            return new DecodedPayload(b64, "base64");
        }
        if (pureHex) {
            return new DecodedPayload(decodeHex(candidate), "hex");
        }
        return null;
    }

    private static boolean looksLikeKnownHeaderBase64(String s) {
        return s.startsWith("SlNC") || s.startsWith("SkFTWVBULUhZQlJJRC");
    }

    private static boolean hasKnownHeader(byte[] bytes) {
        return Jsb3Envelope.isJsb3(bytes)
                || startsWith(bytes, JSB_V2_MAGIC)
                || startsWith(bytes, HYBRID_V2_HEADER)
                || startsWith(bytes, HYBRID_V1_HEADER);
    }

    private static byte[] tryBase64(String s) {
        try {
            return Base64.getDecoder().decode(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean isStrictHex(String s) {
        if ((s.length() & 1) != 0) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) {
                return false;
            }
        }
        return true;
    }

    private static byte[] decodeHex(String s) {
        int len = s.length();
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            out[i / 2] = (byte) ((Character.digit(s.charAt(i), 16) << 4) + Character.digit(s.charAt(i + 1), 16));
        }
        return out;
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data == null || data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static String stripAsciiWhitespace(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c != ' ' && c != '\t' && c != '\r' && c != '\n') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static int countLineBreaks(String text, int from, int to) {
        int count = 0;
        for (int i = from; i < to; i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        return count;
    }

    private static String extractSafeKey(String text, int start, int previousEnd) {
        int lineStart = text.lastIndexOf('\n', start - 1) + 1;
        if (previousEnd <= lineStart) {
            String before = text.substring(lineStart, start);
            int equals = before.indexOf('=');
            int colon = before.indexOf(':');
            int separator = equals < 0 ? colon : colon < 0 ? equals : Math.min(equals, colon);
            String key = separator < 0 ? "" : before.substring(0, separator).trim();
            if (LOGGABLE_KEY.matcher(key).matches()) {
                return key;
            }
        }
        return "";
    }

    private static String describeAlgorithm(CiphertextInspection info) {
        if (info.format() == CiphertextFormat.JSB_V2_AES_256_GCM && info.kdfIterations() != null) {
            return info.algorithm() + " (PBKDF2/" + info.kdfIterations() + ")";
        }
        return info.algorithm();
    }

    private static String formatFindingsList(Set<CiphertextFinding> findings) {
        if (findings.isEmpty()) {
            return "none";
        }
        StringBuilder sb = new StringBuilder();
        for (CiphertextFinding f : findings) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(f.code());
        }
        return sb.toString();
    }

    private static String cbomPrimitive(CiphertextFormat format) {
        return switch (format) {
            case JSB_V2_AES_256_GCM, JSB_V3_XAES_256_GCM, JSB_V3_ARGON2ID_XAES_256_GCM,
                    JSB_V3_PBKDF2_XAES_256_GCM, JSB_V3_KMS_ENVELOPE -> "ae";
            case JSB_V3_ML_KEM_1024, JSB_V3_X25519_ML_KEM_768, JSB_V3_P384_ML_KEM_1024 -> "kem";
            case ASYMMETRIC_HYBRID_V2, ASYMMETRIC_HYBRID_V1 -> "pke";
            case OPAQUE_UNVERSIONED, INVALID_ENCODING -> "unknown";
        };
    }

    private static String cbomParameterSet(CiphertextInspection info) {
        if (info.format() == CiphertextFormat.JSB_V3_ML_KEM_1024 || info.format() == CiphertextFormat.JSB_V3_P384_ML_KEM_1024) {
            return "1024";
        }
        if (info.format() == CiphertextFormat.JSB_V3_X25519_ML_KEM_768) {
            return "768";
        }
        if (info.asymmetricKeyBits() != null) {
            return info.asymmetricKeyBits().toString();
        }
        if (info.symmetricKeyBits() != null) {
            return info.symmetricKeyBits().toString();
        }
        return null;
    }

    private static int classicalSecurityLevel(CiphertextInspection info) {
        return switch (info.format()) {
            case JSB_V2_AES_256_GCM, JSB_V3_XAES_256_GCM, JSB_V3_ARGON2ID_XAES_256_GCM,
                    JSB_V3_PBKDF2_XAES_256_GCM, JSB_V3_ML_KEM_1024, JSB_V3_P384_ML_KEM_1024,
                    JSB_V3_KMS_ENVELOPE -> 256;
            case JSB_V3_X25519_ML_KEM_768 -> 192;
            case ASYMMETRIC_HYBRID_V2, ASYMMETRIC_HYBRID_V1 -> {
                int bits = info.asymmetricKeyBits() == null ? 0 : info.asymmetricKeyBits();
                if (bits >= 4096) yield 152;
                if (bits >= 3072) yield 128;
                if (bits >= 2048) yield 112;
                yield 80;
            }
            case OPAQUE_UNVERSIONED, INVALID_ENCODING -> 0;
        };
    }

    private static int nistQuantumSecurityLevel(CiphertextInspection info) {
        // CycloneDX 1.6 NIST quantum security level: 0 = broken by quantum, 3 = ML-KEM-768, 5 = AES-256 / ML-KEM-1024
        return switch (info.format()) {
            case JSB_V2_AES_256_GCM, JSB_V3_XAES_256_GCM, JSB_V3_ARGON2ID_XAES_256_GCM,
                    JSB_V3_PBKDF2_XAES_256_GCM, JSB_V3_ML_KEM_1024, JSB_V3_P384_ML_KEM_1024 -> 5;
            case JSB_V3_X25519_ML_KEM_768 -> 3;
            case JSB_V3_KMS_ENVELOPE, ASYMMETRIC_HYBRID_V2, ASYMMETRIC_HYBRID_V1,
                    OPAQUE_UNVERSIONED, INVALID_ENCODING -> 0;
        };
    }

    private static String jsonString(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    private record DecodedPayload(byte[] bytes, String encoding) {
    }
}
