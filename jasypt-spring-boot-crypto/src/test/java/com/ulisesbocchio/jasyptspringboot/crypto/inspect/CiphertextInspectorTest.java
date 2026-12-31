package com.ulisesbocchio.jasyptspringboot.crypto.inspect;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CiphertextInspectorTest {

    private static String makeJsbV2(int iterations) {
        byte[] payload = ByteBuffer.allocate(4 + 4 + 16 + 12 + 24)
                .put(new byte[]{'J', 'S', 'B', 2})
                .putInt(iterations)
                .put(new byte[16]) // salt
                .put(new byte[12]) // iv
                .put(new byte[24]) // ct + tag
                .array();
        return Base64.getEncoder().encodeToString(payload);
    }

    private static String makeHybrid(boolean v2, int wrappedKeyBytes) {
        byte[] header = (v2 ? "JASYPT-HYBRID-GCM2\0" : "JASYPT-HYBRID-GCM\0").getBytes(StandardCharsets.US_ASCII);
        byte[] payload = ByteBuffer.allocate(header.length + 8 + wrappedKeyBytes + 12 + 24)
                .put(header)
                .putInt(wrappedKeyBytes)
                .putInt(12)
                .put(new byte[wrappedKeyBytes])
                .put(new byte[12])
                .put(new byte[24])
                .array();
        return Base64.getEncoder().encodeToString(payload);
    }

    @Test
    void classifiesStrongAndWeakJsbV2PasswordGcm() {
        CiphertextInspection strong = CiphertextInspector.inspect(makeJsbV2(600_000));
        assertEquals(CiphertextFormat.JSB_V2_AES_256_GCM, strong.format());
        assertEquals(600_000, strong.kdfIterations());
        assertEquals(256, strong.symmetricKeyBits());
        assertTrue(strong.authenticated());
        assertEquals(Boolean.TRUE, strong.quantumSafe());
        assertTrue(strong.findings().isEmpty());

        CiphertextInspection weak = CiphertextInspector.inspect(makeJsbV2(1_000));
        assertEquals(CiphertextFormat.JSB_V2_AES_256_GCM, weak.format());
        assertEquals(1_000, weak.kdfIterations());
        assertTrue(weak.findings().contains(CiphertextFinding.WEAK_KDF));
    }

    @Test
    void classifiesHybridV2AndV1EnvelopesWithRsaKeySize() {
        CiphertextInspection v2 = CiphertextInspector.inspect(makeHybrid(true, 256));
        assertEquals(CiphertextFormat.ASYMMETRIC_HYBRID_V2, v2.format());
        assertEquals(2048, v2.asymmetricKeyBits());
        assertEquals(256, v2.symmetricKeyBits());
        assertTrue(v2.authenticated());
        assertEquals(Boolean.FALSE, v2.quantumSafe());
        assertEquals(Set.of(CiphertextFinding.QUANTUM_VULNERABLE), v2.findings());

        CiphertextInspection v2Weak = CiphertextInspector.inspect(makeHybrid(true, 128));
        assertEquals(1024, v2Weak.asymmetricKeyBits());
        assertTrue(v2Weak.findings().contains(CiphertextFinding.WEAK_KEY));
        assertTrue(v2Weak.findings().contains(CiphertextFinding.QUANTUM_VULNERABLE));

        CiphertextInspection v1 = CiphertextInspector.inspect(makeHybrid(false, 256));
        assertEquals(CiphertextFormat.ASYMMETRIC_HYBRID_V1, v1.format());
        assertEquals(128, v1.symmetricKeyBits());
        assertFalse(v1.authenticated());
        assertTrue(v1.findings().contains(CiphertextFinding.LEGACY));
        assertTrue(v1.findings().contains(CiphertextFinding.UNAUTHENTICATED));
        assertTrue(v1.findings().contains(CiphertextFinding.QUANTUM_VULNERABLE));
        assertTrue(v1.findings().contains(CiphertextFinding.WEAK_KEY));
    }

    @Test
    void classifiesOpaqueUnversionedAndInvalidTokens() {
        String rawGcmLike = Base64.getEncoder().encodeToString(new byte[40]);
        CiphertextInspection opaque = CiphertextInspector.inspect(rawGcmLike);
        assertEquals(CiphertextFormat.OPAQUE_UNVERSIONED, opaque.format());
        assertNull(opaque.quantumSafe());
        assertTrue(opaque.findings().contains(CiphertextFinding.LEGACY));

        String hexPbe = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        CiphertextInspection hex = CiphertextInspector.inspect(hexPbe);
        assertEquals(CiphertextFormat.OPAQUE_UNVERSIONED, hex.format());
        assertEquals("hex", hex.encoding());

        CiphertextInspection bad = CiphertextInspector.inspect("!!!not-base64!!!");
        assertEquals(CiphertextFormat.INVALID_ENCODING, bad.format());
        assertTrue(bad.findings().contains(CiphertextFinding.INVALID));
    }

    @Test
    void inspectsPropertiesFileAndGeneratesTextJsonAndCycloneDxCbom() {
        String jsbToken = makeJsbV2(600_000);
        String rsaToken = makeHybrid(true, 384);
        String content = "db.password=ENC(" + jsbToken + ")\n"
                + "api.token: ENC(" + rsaToken + ")\n"
                + "plain.value=hello\n";

        List<InspectedProperty> items = CiphertextInspector.inspectText("application.yml", content, "ENC(", ")");
        assertEquals(2, items.size());
        assertEquals("db.password", items.get(0).propertyKey());
        assertEquals(1, items.get(0).line());
        assertEquals("api.token", items.get(1).propertyKey());
        assertEquals(2, items.get(1).line());
        assertEquals(3072, items.get(1).inspection().asymmetricKeyBits());

        // Outputs must NEVER contain raw ciphertext tokens
        String text = CiphertextInspector.formatText(items);
        assertTrue(text.contains("JSB_V2_AES_256_GCM"));
        assertTrue(text.contains("ASYMMETRIC_HYBRID_V2"));
        assertFalse(text.contains(jsbToken));
        assertFalse(text.contains(rsaToken));

        String json = CiphertextInspector.formatJson(items);
        assertTrue(json.contains("\"quantumSafe\": 1"));
        assertTrue(json.contains("\"quantumVulnerable\": 1"));
        assertFalse(json.contains(jsbToken));

        String cbom = CiphertextInspector.formatCbomJson(items, "7.1.0");
        assertTrue(cbom.contains("\"bomFormat\": \"CycloneDX\""));
        assertTrue(cbom.contains("\"specVersion\": \"1.6\""));
        assertTrue(cbom.contains("\"type\": \"cryptographic-asset\""));
        assertTrue(cbom.contains("\"nistQuantumSecurityLevel\": 5"));
        assertTrue(cbom.contains("\"nistQuantumSecurityLevel\": 0"));
        assertTrue(cbom.contains("application.yml:1#db.password"));
        assertFalse(cbom.contains(jsbToken));

        // Fail-on policy checks
        assertTrue(CiphertextInspector.matchesFailOn(items, CiphertextFinding.parseFailOn("quantum-vulnerable")));
        assertFalse(CiphertextInspector.matchesFailOn(items, CiphertextFinding.parseFailOn("weak-kdf")));
        assertTrue(CiphertextInspector.matchesFailOn(items, CiphertextFinding.parseFailOn("any")));
    }

    @Test
    void unwrapsDefaultEncWrapperSupportsEmptySuffixPropertiesContinuationsAndShortLegacyPbe() {
        String jsbToken = makeJsbV2(600_000);
        // Default ENC(...) wrapper auto-unwrapped in inspect()
        CiphertextInspection wrapped = CiphertextInspector.inspect("ENC(" + jsbToken + ")");
        assertEquals(CiphertextFormat.JSB_V2_AES_256_GCM, wrapped.format());
        assertTrue(wrapped.findings().isEmpty());

        // Empty suffix supported (e.g., prefix=ENC://, suffix="")
        String emptySuffixDoc = "app.secret=ENC://" + jsbToken + "\n";
        List<InspectedProperty> emptySuffixItems = CiphertextInspector.inspectText("app.properties", emptySuffixDoc, "ENC://", "");
        assertEquals(1, emptySuffixItems.size());
        assertEquals("app.secret", emptySuffixItems.get(0).propertyKey());
        assertEquals(CiphertextFormat.JSB_V2_AES_256_GCM, emptySuffixItems.get(0).inspection().format());

        // Empty prefix explicitly rejected
        assertThrows(IllegalArgumentException.class,
                () -> CiphertextInspector.inspectText("app.properties", emptySuffixDoc, "", ")"));

        // .properties backslash-newline continuation preserves physical start line and decodes properly
        String splitToken = jsbToken.substring(0, 12) + "\\\n    " + jsbToken.substring(12);
        String propsDoc = "# comment\ncontinued.secret=ENC(" + splitToken + ")\nother.secret=ENC(" + jsbToken + ")\n";
        List<InspectedProperty> contItems = CiphertextInspector.inspectText("application.properties", propsDoc, "ENC(", ")");
        assertEquals(2, contItems.size());
        assertEquals(2, contItems.get(0).line());
        assertEquals("continued.secret", contItems.get(0).propertyKey());
        assertEquals(CiphertextFormat.JSB_V2_AES_256_GCM, contItems.get(0).inspection().format());
        assertEquals(4, contItems.get(1).line());

        // .properties escapes (\= padding from Properties.store() and \u0045 unicode escape)
        byte[] paddedPayload = ByteBuffer.allocate(4 + 4 + 16 + 12 + 25) // 61 bytes -> Base64 ends with "=="
                .put(new byte[]{'J', 'S', 'B', 2})
                .putInt(600_000)
                .put(new byte[16 + 12 + 25])
                .array();
        String paddedToken = Base64.getEncoder().encodeToString(paddedPayload);
        String escapedToken = paddedToken.replace("=", "\\=");
        assertTrue(escapedToken.contains("\\="));
        String escapedProps = "stored.secret=ENC(" + escapedToken + ")\nunicode.secret=\\u0045NC(" + escapedToken + ")\n";
        List<InspectedProperty> escapedItems = CiphertextInspector.inspectText("stored.properties", escapedProps, "ENC(", ")");
        assertEquals(2, escapedItems.size());
        assertEquals("stored.secret", escapedItems.get(0).propertyKey());
        assertEquals(1, escapedItems.get(0).line());
        assertEquals(CiphertextFormat.JSB_V2_AES_256_GCM, escapedItems.get(0).inspection().format());
        assertEquals("unicode.secret", escapedItems.get(1).propertyKey());
        assertEquals(2, escapedItems.get(1).line());
        assertEquals(CiphertextFormat.JSB_V2_AES_256_GCM, escapedItems.get(1).inspection().format());

        // 16-byte opaque legacy PBEWithMD5AndDES payload (8-byte salt + 8-byte block) is LEGACY, NOT INVALID
        byte[] legacy16 = new byte[16];
        for (int i = 0; i < legacy16.length; i++) {
            legacy16[i] = (byte) (i + 1);
        }
        CiphertextInspection b64Short = CiphertextInspector.inspect(Base64.getEncoder().encodeToString(legacy16));
        assertEquals(CiphertextFormat.OPAQUE_UNVERSIONED, b64Short.format());
        assertTrue(b64Short.findings().contains(CiphertextFinding.LEGACY));
        assertFalse(b64Short.findings().contains(CiphertextFinding.INVALID));
    }

    @Test
    void inspectsAllJsb3SuitesAndEmitsPostQuantumCycloneDxCbom() {
        var rawEnc = new com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor(
                com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor.Config
                        .builder(com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite.XAES_256_GCM)
                        .keyId("k2027")
                        .rawKeyBase64(com.ulisesbocchio.jasyptspringboot.crypto.jsb3.PostQuantumKeys.generateRawAes256KeyBase64())
                        .build());
        var xaesInfo = CiphertextInspector.inspect(rawEnc.encrypt("hello"));
        assertEquals(CiphertextFormat.JSB_V3_XAES_256_GCM, xaesInfo.format());
        assertEquals(Boolean.TRUE, xaesInfo.quantumSafe());
        assertTrue(xaesInfo.findings().isEmpty());
        assertTrue(xaesInfo.note().contains("kid=k2027"));

        var kp = com.ulisesbocchio.jasyptspringboot.crypto.jsb3.PostQuantumKeys.generateKeyPair(
                com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite.P384_ML_KEM_1024_AES_256_GCM, null);
        var pqEnc = new com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor(
                com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor.Config
                        .builder(com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite.P384_ML_KEM_1024_AES_256_GCM)
                        .keyId("pq-prod")
                        .pqPublicKey(kp.publicKeyPem())
                        .build());
        String pqCt = pqEnc.encrypt("top-secret");
        var pqInfo = CiphertextInspector.inspect(pqCt);
        assertEquals(CiphertextFormat.JSB_V3_P384_ML_KEM_1024, pqInfo.format());
        assertEquals(Boolean.TRUE, pqInfo.quantumSafe());
        assertTrue(pqInfo.findings().isEmpty());

        String cbom = CiphertextInspector.formatCbomJson(
                List.of(new InspectedProperty("application.yml", 1, "pq.secret", pqInfo)), "7.2.0");
        assertTrue(cbom.contains("\"primitive\": \"kem\""));
        assertTrue(cbom.contains("\"nistQuantumSecurityLevel\": 5"));
        assertTrue(cbom.contains("JSB_V3_P384_ML_KEM_1024"));
        assertEquals("pq-prod", pqInfo.keyId());
        assertTrue(cbom.contains("\"name\": \"jasypt:keyId\", \"value\": \"pq-prod\""));

        // Reject Argon2id JSB3 headers where m < 8 * p as INVALID_ENCODING
        byte[] badArgon2Params = ByteBuffer.allocate(9 + 16)
                .putInt(1) // m = 1 KiB < 8 * p (8)
                .putInt(2)
                .put((byte) 1)
                .put(new byte[16])
                .array();
        byte[] badHeader = com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Envelope.encodeHeader(
                com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite.ARGON2ID_XAES_256_GCM, 0, "bad-a2", badArgon2Params);
        byte[] badPayload = com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Envelope.pack(
                badHeader, new byte[24], new byte[24]);
        CiphertextInspection badA2 = CiphertextInspector.inspect(Base64.getEncoder().encodeToString(badPayload));
        assertEquals(CiphertextFormat.INVALID_ENCODING, badA2.format());
        assertTrue(badA2.findings().contains(CiphertextFinding.INVALID));

        // Structured keyId preserves delimiter characters like "prod]; retired" and distinguishes absent vs literal "null"
        String rawKeyB64 = com.ulisesbocchio.jasyptspringboot.crypto.jsb3.PostQuantumKeys.generateRawAes256KeyBase64();
        var trickyKidEnc = new com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor(
                com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor.Config
                        .builder(com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite.XAES_256_GCM)
                        .keyId("prod]; retired")
                        .rawKeyBase64(rawKeyB64).build());
        var trickyInfo = CiphertextInspector.inspect(trickyKidEnc.encrypt("v"));
        assertEquals("prod]; retired", trickyInfo.keyId());

        var noKidEnc = new com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor(
                com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor.Config
                        .builder(com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite.XAES_256_GCM)
                        .rawKeyBase64(rawKeyB64).build());
        var literalNullKidEnc = new com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor(
                com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor.Config
                        .builder(com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite.XAES_256_GCM)
                        .keyId("null")
                        .rawKeyBase64(rawKeyB64).build());
        var noKidInfo = CiphertextInspector.inspect(noKidEnc.encrypt("a"));
        var literalNullInfo = CiphertextInspector.inspect(literalNullKidEnc.encrypt("b"));
        assertNull(noKidInfo.keyId());
        assertEquals("null", literalNullInfo.keyId());
        String distinctCbom = CiphertextInspector.formatCbomJson(List.of(
                new InspectedProperty("app.yml", 1, "unkeyed", noKidInfo),
                new InspectedProperty("app.yml", 2, "litnull", literalNullInfo)), "7.2.0");
        assertTrue(distinctCbom.contains("\"bom-ref\": \"crypto-asset-1\""));
        assertTrue(distinctCbom.contains("\"bom-ref\": \"crypto-asset-2\""));
        assertTrue(distinctCbom.contains("\"name\": \"jasypt:keyId\", \"value\": \"null\""));
    }
}
