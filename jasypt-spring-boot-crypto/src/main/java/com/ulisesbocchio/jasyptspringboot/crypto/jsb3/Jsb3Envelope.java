package com.ulisesbocchio.jasyptspringboot.crypto.jsb3;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Binary encoder and parser for the unified, self-describing, crypto-agile {@code JSB\x03} envelope:
 * <pre>
 * Magic (4B: "JSB\x03") | SuiteID (1B) | Flags (1B) | KidLen (1B) | KeyID (0..64B)
 * | ParamsLen (2B u16 BE) | SuiteParams (0..4096B) | Nonce (12/24B) | Ciphertext || Tag (16B)
 * </pre>
 * The entire header from {@code Magic} through the end of {@code SuiteParams} is authenticated as AEAD Associated
 * Data (AAD), optionally extended with a domain-separated property-name context when {@link #FLAG_CONTEXT_BOUND} is set.
 *
 * @since 7.2.0
 */
public final class Jsb3Envelope {

    /** 4-byte wire magic prefix {@code "JSB\x03"}. */
    public static final byte[] MAGIC = {'J', 'S', 'B', 3};
    /** Flags bit 0: AEAD AAD includes domain-separated property context bytes. */
    public static final int FLAG_CONTEXT_BOUND = 0x01;
    /** Maximum KeyID length in UTF-8 bytes. */
    public static final int MAX_KEY_ID_BYTES = 64;
    /** Maximum SuiteParams length in bytes. */
    public static final int MAX_SUITE_PARAMS_BYTES = 4096;
    /** Fixed header prefix before KeyID: magic(4) + suite(1) + flags(1) + kidLen(1) + paramsLen(2) = 9 bytes. */
    public static final int FIXED_HEADER_OVERHEAD = 9;

    private final int suiteId;
    private final int flags;
    private final String keyId;
    private final byte[] suiteParams;
    private final byte[] headerBytes;
    private final byte[] nonce;
    private final byte[] ciphertextWithTag;

    private Jsb3Envelope(int suiteId, int flags, String keyId, byte[] suiteParams,
                         byte[] headerBytes, byte[] nonce, byte[] ciphertextWithTag) {
        this.suiteId = suiteId;
        this.flags = flags;
        this.keyId = keyId;
        this.suiteParams = suiteParams;
        this.headerBytes = headerBytes;
        this.nonce = nonce;
        this.ciphertextWithTag = ciphertextWithTag;
    }

    /** Returns {@code true} if {@code payload} starts with {@code "JSB\x03"}. */
    public static boolean isJsb3(byte[] payload) {
        return payload != null && payload.length >= 4
                && payload[0] == MAGIC[0]
                && payload[1] == MAGIC[1]
                && payload[2] == MAGIC[2]
                && payload[3] == MAGIC[3];
    }

    /** Builds the authenticated header bytes ({@code Magic .. SuiteParams}) for AEAD AAD binding. */
    public static byte[] encodeHeader(Jsb3Suite suite, int flags, String keyId, byte[] suiteParams) {
        if (suite == null) {
            throw new IllegalArgumentException("suite must not be null");
        }
        if ((flags & ~0xFF) != 0) {
            throw new IllegalArgumentException("flags out of byte range: " + flags);
        }
        byte[] kidBytes = (keyId == null || keyId.isEmpty())
                ? new byte[0]
                : keyId.getBytes(StandardCharsets.UTF_8);
        if (kidBytes.length > MAX_KEY_ID_BYTES) {
            throw new IllegalArgumentException("keyId exceeds " + MAX_KEY_ID_BYTES + " UTF-8 bytes");
        }
        byte[] params = suiteParams == null ? new byte[0] : suiteParams;
        if (params.length > MAX_SUITE_PARAMS_BYTES) {
            throw new IllegalArgumentException("suiteParams exceeds " + MAX_SUITE_PARAMS_BYTES + " bytes");
        }
        ByteBuffer buf = ByteBuffer.allocate(FIXED_HEADER_OVERHEAD + kidBytes.length + params.length);
        buf.put(MAGIC);
        buf.put((byte) suite.id());
        buf.put((byte) flags);
        buf.put((byte) kidBytes.length);
        buf.put(kidBytes);
        buf.putShort((short) params.length);
        buf.put(params);
        return buf.array();
    }

    /**
     * Computes effective AEAD AAD from {@code headerBytes} and optional {@code context} (when {@code FLAG_CONTEXT_BOUND}
     * is set).
     */
    public static byte[] computeAad(byte[] headerBytes, int flags, String context) {
        if ((flags & FLAG_CONTEXT_BOUND) == 0) {
            return headerBytes;
        }
        if (context == null || context.isEmpty()) {
            throw new IllegalArgumentException("Context-bound JSB3 ciphertext requires a non-empty context");
        }
        byte[] ctxBytes = context.getBytes(StandardCharsets.UTF_8);
        byte[] aad = new byte[headerBytes.length + 1 + ctxBytes.length];
        System.arraycopy(headerBytes, 0, aad, 0, headerBytes.length);
        aad[headerBytes.length] = 0x00;
        System.arraycopy(ctxBytes, 0, aad, headerBytes.length + 1, ctxBytes.length);
        return aad;
    }

    /** Assembles full wire payload {@code header || nonce || ciphertextWithTag}. */
    public static byte[] pack(byte[] headerBytes, byte[] nonce, byte[] ciphertextWithTag) {
        byte[] out = new byte[headerBytes.length + nonce.length + ciphertextWithTag.length];
        System.arraycopy(headerBytes, 0, out, 0, headerBytes.length);
        System.arraycopy(nonce, 0, out, headerBytes.length, nonce.length);
        System.arraycopy(ciphertextWithTag, 0, out, headerBytes.length + nonce.length, ciphertextWithTag.length);
        return out;
    }

    /**
     * Parses a {@code JSB\x03} wire payload without decrypting it.
     *
     * @param payload raw decoded bytes
     * @return parsed envelope
     * @throws IllegalArgumentException if the payload is malformed or truncated
     */
    public static Jsb3Envelope parse(byte[] payload) {
        if (!isJsb3(payload)) {
            throw new IllegalArgumentException("Payload does not start with JSB\\x03 magic header");
        }
        if (payload.length < FIXED_HEADER_OVERHEAD) {
            throw new IllegalArgumentException("Truncated JSB3 header (" + payload.length + " bytes)");
        }
        int suiteId = payload[4] & 0xFF;
        int flags = payload[5] & 0xFF;
        int kidLen = payload[6] & 0xFF;
        if (kidLen > MAX_KEY_ID_BYTES) {
            throw new IllegalArgumentException("JSB3 keyId length " + kidLen + " exceeds maximum " + MAX_KEY_ID_BYTES);
        }
        int paramsLenOffset = 7 + kidLen;
        if (payload.length < paramsLenOffset + 2) {
            throw new IllegalArgumentException("Truncated JSB3 keyId or params length");
        }
        String keyId = kidLen == 0 ? "" : new String(payload, 7, kidLen, StandardCharsets.UTF_8);
        int paramsLen = ((payload[paramsLenOffset] & 0xFF) << 8) | (payload[paramsLenOffset + 1] & 0xFF);
        if (paramsLen > MAX_SUITE_PARAMS_BYTES) {
            throw new IllegalArgumentException("JSB3 suiteParams length " + paramsLen + " exceeds maximum " + MAX_SUITE_PARAMS_BYTES);
        }
        int headerLen = paramsLenOffset + 2 + paramsLen;
        if (payload.length < headerLen) {
            throw new IllegalArgumentException("Truncated JSB3 suiteParams");
        }
        byte[] suiteParams = Arrays.copyOfRange(payload, paramsLenOffset + 2, headerLen);
        byte[] headerBytes = Arrays.copyOfRange(payload, 0, headerLen);

        Jsb3Suite knownSuite = Jsb3Suite.fromId(suiteId);
        int nonceLen = knownSuite != null ? knownSuite.nonceBytes() : 0;
        if (knownSuite != null && payload.length < headerLen + nonceLen + Xaes256Gcm.TAG_BYTES) {
            throw new IllegalArgumentException("Truncated JSB3 nonce or AEAD ciphertext/tag for suite " + knownSuite.cliName());
        }
        byte[] nonce = nonceLen > 0 ? Arrays.copyOfRange(payload, headerLen, headerLen + nonceLen) : new byte[0];
        byte[] ct = Arrays.copyOfRange(payload, headerLen + nonceLen, payload.length);
        return new Jsb3Envelope(suiteId, flags, keyId, suiteParams, headerBytes, nonce, ct);
    }

    /** Extracts only the {@code keyId} from a {@code JSB\x03} payload in O(1), or {@code null} if not {@code JSB\x03}. */
    public static String peekKeyId(byte[] payload) {
        if (!isJsb3(payload) || payload.length < FIXED_HEADER_OVERHEAD) {
            return null;
        }
        int kidLen = payload[6] & 0xFF;
        if (kidLen > MAX_KEY_ID_BYTES || payload.length < 7 + kidLen) {
            return null;
        }
        return kidLen == 0 ? "" : new String(payload, 7, kidLen, StandardCharsets.UTF_8);
    }

    public int suiteId() {
        return suiteId;
    }

    public Jsb3Suite suite() {
        return Jsb3Suite.fromId(suiteId);
    }

    public int flags() {
        return flags;
    }

    public boolean isContextBound() {
        return (flags & FLAG_CONTEXT_BOUND) != 0;
    }

    public String keyId() {
        return keyId;
    }

    public byte[] suiteParams() {
        return suiteParams.clone();
    }

    public byte[] headerBytes() {
        return headerBytes.clone();
    }

    public byte[] nonce() {
        return nonce.clone();
    }

    public byte[] ciphertextWithTag() {
        return ciphertextWithTag.clone();
    }
}
