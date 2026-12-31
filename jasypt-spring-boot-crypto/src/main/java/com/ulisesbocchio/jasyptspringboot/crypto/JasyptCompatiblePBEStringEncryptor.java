package com.ulisesbocchio.jasyptspringboot.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;

/**
 * Clean-room pure JDK JCA password-based string encryptor that is wire-compatible with Jasypt 1.9.x string
 * encryptors, supporting UTF-8 plaintext, whitespace-tolerant Base64 decoding, and uppercase hexadecimal encoding.
 * @since 6.2.0
 */
public final class JasyptCompatiblePBEStringEncryptor implements StringEncryptor {

    private static final HexFormat UPPER_HEX = HexFormat.of().withUpperCase();

    private final JasyptCompatiblePBEByteEncryptor byteEncryptor;
    private final OutputType outputType;

    /**
     * Creates a new string encryptor from the given PBE configuration.
     *
     * @param config PBE configuration
     */
    public JasyptCompatiblePBEStringEncryptor(JasyptCompatiblePBEConfig config) {
        Objects.requireNonNull(config, "PBE config cannot be null");
        this.outputType = OutputType.parse(config.getStringOutputType());
        this.byteEncryptor = new JasyptCompatiblePBEByteEncryptor(config);
    }

    /**
     * Eagerly validates configuration and initializes the underlying JCA key and cipher metadata.
     */
    public void initialize() {
        byteEncryptor.initialize();
    }

    @Override
    public String encrypt(String message) {
        if (message == null) {
            return null;
        }
        byte[] encrypted = byteEncryptor.encrypt(message.getBytes(StandardCharsets.UTF_8));
        return outputType == OutputType.HEXADECIMAL
                ? UPPER_HEX.formatHex(encrypted)
                : Base64.getEncoder().encodeToString(encrypted);
    }

    @Override
    public String decrypt(String encryptedMessage) {
        if (encryptedMessage == null) {
            return null;
        }
        byte[] decoded = decode(encryptedMessage);
        byte[] decrypted = byteEncryptor.decrypt(decoded);
        return new String(decrypted, StandardCharsets.UTF_8);
    }

    private byte[] decode(String encoded) {
        String stripped = stripAsciiWhitespace(encoded);
        try {
            return outputType == OutputType.HEXADECIMAL
                    ? UPPER_HEX.parseHex(stripped)
                    : Base64.getDecoder().decode(stripped);
        } catch (IllegalArgumentException e) {
            throw new EncryptionException("Invalid " + outputType.label + " ciphertext", e);
        }
    }

    private static String stripAsciiWhitespace(String input) {
        int len = input.length();
        StringBuilder sb = null;
        for (int i = 0; i < len; i++) {
            char c = input.charAt(i);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                if (sb == null) {
                    sb = new StringBuilder(len);
                    sb.append(input, 0, i);
                }
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb == null ? input : sb.toString();
    }

    private enum OutputType {
        BASE64("Base64"),
        HEXADECIMAL("hexadecimal");

        private final String label;

        OutputType(String label) {
            this.label = label;
        }

        private static OutputType parse(String value) {
            if (value == null || value.isBlank()) {
                return BASE64;
            }
            switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "base64":
                    return BASE64;
                case "hexadecimal":
                case "hex":
                case "hexa":
                case "0x":
                case "hexadec":
                    return HEXADECIMAL;
                default:
                    throw new IllegalArgumentException("Unsupported string output type: " + value
                            + " (expected 'base64' or 'hexadecimal')");
            }
        }
    }
}
