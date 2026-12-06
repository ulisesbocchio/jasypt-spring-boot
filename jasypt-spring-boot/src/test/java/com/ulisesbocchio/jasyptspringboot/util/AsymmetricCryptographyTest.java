package com.ulisesbocchio.jasyptspringboot.util;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.DefaultResourceLoader;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AsymmetricCryptographyTest {
    private static final byte[] HEADER = "JASYPT-HYBRID-GCM\0".getBytes(StandardCharsets.US_ASCII);
    private static KeyPair keys;
    private final AsymmetricCryptography crypto = new AsymmetricCryptography(new DefaultResourceLoader());

    @BeforeAll
    static void generateKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keys = generator.generateKeyPair();
    }

    @Test
    void decryptsHybridEmptyAndLongMessagesAndLegacyRsa() {
        for (String value : new String[]{"", "long message ".repeat(100)}) {
            byte[] message = value.getBytes(StandardCharsets.UTF_8);
            assertThat(crypto.decrypt(crypto.encryptHybrid(message, keys.getPublic()), keys.getPrivate()))
                    .isEqualTo(message);
        }
        byte[] message = "legacy".getBytes(StandardCharsets.UTF_8);
        assertThat(crypto.decrypt(crypto.encrypt(message, keys.getPublic()), keys.getPrivate()))
                .isEqualTo(message);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 1, 2147483636, Integer.MAX_VALUE})
    void rejectsInvalidLengthsBeforeAllocating(int keyLength) {
        byte[] malformed = ByteBuffer.allocate(HEADER.length + 8 + 12)
                .put(HEADER).putInt(keyLength).putInt(12).put(new byte[12]).array();

        assertThatThrownBy(() -> crypto.decrypt(malformed, keys.getPrivate()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid hybrid asymmetric ciphertext");
    }

    @Test
    void rejectsTruncatedAuthenticationTag() {
        byte[] malformed = ByteBuffer.allocate(HEADER.length + 8 + 256 + 12 + 15)
                .put(HEADER).putInt(256).putInt(12).put(new byte[256 + 12 + 15]).array();

        assertThatThrownBy(() -> crypto.decrypt(malformed, keys.getPrivate()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid hybrid asymmetric ciphertext");
    }

    @Test
    void wrappedKeyIsNotTreatedAsAnotherHybridEnvelope() throws Exception {
        byte[] aesKey = new byte[16];
        byte[] iv = new byte[12];
        byte[] nested = crypto.encryptHybrid(aesKey, keys.getPublic());
        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new GCMParameterSpec(128, iv));
        byte[] encrypted = aes.doFinal("nested message".getBytes(StandardCharsets.UTF_8));
        byte[] malformed = ByteBuffer.allocate(HEADER.length + 8 + nested.length + iv.length + encrypted.length)
                .put(HEADER).putInt(nested.length).putInt(iv.length).put(nested).put(iv).put(encrypted).array();

        assertThatThrownBy(() -> crypto.decrypt(malformed, keys.getPrivate()))
                .isInstanceOf(java.security.GeneralSecurityException.class);
    }
}
