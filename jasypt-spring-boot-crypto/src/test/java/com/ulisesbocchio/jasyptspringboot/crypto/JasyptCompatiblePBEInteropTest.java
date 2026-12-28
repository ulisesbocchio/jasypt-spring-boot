package com.ulisesbocchio.jasyptspringboot.crypto;

import org.jasypt.encryption.pbe.StandardPBEStringEncryptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.security.Provider;
import java.security.Security;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JasyptCompatiblePBEInteropTest {

    private static final String PLAINTEXT = "super-secret-value-with-utf8-\u00e9-\u4e2d\u6587-\ud83d\udd10";
    private static final AtomicBoolean BAD_CLASS_CANARY_INITIALIZED = new AtomicBoolean(false);

    @ParameterizedTest
    @ValueSource(strings = {
            "PBEWITHHMACSHA512ANDAES_256",
            "PBEWITHHMACSHA256ANDAES_256",
            "PBEWITHHMACSHA256ANDAES_128"
    })
    void bidirectionalInteropWithJasyptAesAlgorithms(String algorithm) {
        StandardPBEStringEncryptor jasypt = jasyptEncryptor("master-password", algorithm, 1000,
                new org.jasypt.salt.RandomSaltGenerator(), new org.jasypt.iv.RandomIvGenerator(), "base64");

        JasyptCompatiblePBEConfig config = new JasyptCompatiblePBEConfig();
        config.setPassword("master-password");
        config.setAlgorithm(algorithm);
        config.setKeyObtentionIterations(1000);
        JasyptCompatiblePBEStringEncryptor cleanRoom = new JasyptCompatiblePBEStringEncryptor(config);

        String jasyptCt = jasypt.encrypt(PLAINTEXT);
        assertThat(cleanRoom.decrypt(jasyptCt)).isEqualTo(PLAINTEXT);

        String cleanRoomCt = cleanRoom.encrypt(PLAINTEXT);
        assertThat(jasypt.decrypt(cleanRoomCt)).isEqualTo(PLAINTEXT);
        assertThat(cleanRoom.decrypt(cleanRoomCt)).isEqualTo(PLAINTEXT);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "PBEWithMD5AndDES",
            "PBEWithSHA1AndDESede",
            "PBEWithSHA1AndRC4_128"
    })
    void bidirectionalInteropWithJasyptLegacyPbes1AndStreamAlgorithms(String algorithm) {
        StandardPBEStringEncryptor jasypt = jasyptEncryptor("legacy-pass", algorithm, 1000,
                new org.jasypt.salt.RandomSaltGenerator(), new org.jasypt.iv.NoIvGenerator(), "base64");

        JasyptCompatiblePBEConfig config = new JasyptCompatiblePBEConfig();
        config.setPassword("legacy-pass");
        config.setAlgorithm(algorithm);
        config.setKeyObtentionIterations(1000);
        config.setIvGeneratorClassName("org.jasypt.iv.NoIvGenerator");
        JasyptCompatiblePBEStringEncryptor cleanRoom = new JasyptCompatiblePBEStringEncryptor(config);

        String jasyptCt = jasypt.encrypt(PLAINTEXT);
        assertThat(cleanRoom.decrypt(jasyptCt)).isEqualTo(PLAINTEXT);

        String cleanRoomCt = cleanRoom.encrypt(PLAINTEXT);
        assertThat(jasypt.decrypt(cleanRoomCt)).isEqualTo(PLAINTEXT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"hexadecimal", "hex", "hexa", "0x", "HEXADEC"})
    void hexadecimalOutputMatchesJasyptUppercaseAndDecodesCaseInsensitively(String outputType) {
        StandardPBEStringEncryptor jasypt = jasyptEncryptor("hex-pass", "PBEWITHHMACSHA512ANDAES_256", 1000,
                new org.jasypt.salt.RandomSaltGenerator(), new org.jasypt.iv.RandomIvGenerator(), "hexadecimal");

        JasyptCompatiblePBEConfig config = new JasyptCompatiblePBEConfig();
        config.setPassword("hex-pass");
        config.setKeyObtentionIterations(1000);
        config.setStringOutputType(outputType);
        JasyptCompatiblePBEStringEncryptor cleanRoom = new JasyptCompatiblePBEStringEncryptor(config);

        String cleanRoomHex = cleanRoom.encrypt(PLAINTEXT);
        assertThat(cleanRoomHex).matches("^[0-9A-F]+$");
        assertThat(jasypt.decrypt(cleanRoomHex)).isEqualTo(PLAINTEXT);

        String jasyptHex = jasypt.encrypt(PLAINTEXT);
        assertThat(cleanRoom.decrypt(jasyptHex)).isEqualTo(PLAINTEXT);
        assertThat(cleanRoom.decrypt(jasyptHex.toLowerCase())).isEqualTo(PLAINTEXT);
    }

    @Test
    void unicodeNfdAndNfcPasswordsNormalizeIdenticallyToJasypt() {
        String nfcPassword = "caf\u00e9-p\u00e4ss";
        String nfdPassword = "cafe\u0301-pa\u0308ss";
        assertThat(nfcPassword).isNotEqualTo(nfdPassword);

        // SunJCE's PBEKeyFactory enforces ASCII-only passwords; verify Unicode NFC normalization parity against
        // org.jasypt using a custom JCA provider (matching Bouncy Castle / custom JCA providers).
        List<String> captured = new ArrayList<>();
        Provider recordingProvider = new RecordingUnicodePbeProvider(captured);

        StandardPBEStringEncryptor jasyptNfd = new StandardPBEStringEncryptor();
        jasyptNfd.setProvider(recordingProvider);
        jasyptNfd.setAlgorithm("PBEWithTestUnicode");
        jasyptNfd.setPassword(nfdPassword);
        jasyptNfd.setKeyObtentionIterations(10);
        jasyptNfd.setIvGenerator(new org.jasypt.iv.NoIvGenerator());
        assertThatThrownBy(() -> jasyptNfd.encrypt("probe")).isInstanceOf(RuntimeException.class);

        JasyptCompatiblePBEConfig cleanConfig = new JasyptCompatiblePBEConfig();
        cleanConfig.setProvider(recordingProvider);
        cleanConfig.setAlgorithm("PBEWithTestUnicode");
        cleanConfig.setPassword(nfdPassword);
        cleanConfig.setKeyObtentionIterations(10);
        cleanConfig.setIvGenerator(new NoIvGenerator());
        JasyptCompatiblePBEStringEncryptor cleanRoomNfd = new JasyptCompatiblePBEStringEncryptor(cleanConfig);
        assertThatThrownBy(() -> cleanRoomNfd.encrypt("probe")).isInstanceOf(EncryptionException.class);

        assertThat(captured).containsExactly(nfcPassword, nfcPassword);
    }

    private static final class RecordingUnicodePbeProvider extends Provider {
        RecordingUnicodePbeProvider(List<String> capturedPasswords) {
            super("RecordingUnicodePbeProvider", "1.0", "Captures normalized PBEKeySpec passwords");
            putService(new Service(this, "SecretKeyFactory", "PBEWithTestUnicode",
                    RecordingPbeKeyFactorySpi.class.getName(), null, null) {
                @Override
                public Object newInstance(Object constructorParameter) {
                    return new RecordingPbeKeyFactorySpi(capturedPasswords);
                }
            });
        }
    }

    private static final class RecordingPbeKeyFactorySpi extends javax.crypto.SecretKeyFactorySpi {
        private final List<String> capturedPasswords;

        RecordingPbeKeyFactorySpi(List<String> capturedPasswords) {
            this.capturedPasswords = capturedPasswords;
        }

        @Override
        protected javax.crypto.SecretKey engineGenerateSecret(java.security.spec.KeySpec keySpec)
                throws java.security.spec.InvalidKeySpecException {
            javax.crypto.spec.PBEKeySpec pbe = (javax.crypto.spec.PBEKeySpec) keySpec;
            capturedPasswords.add(new String(pbe.getPassword()));
            throw new java.security.spec.InvalidKeySpecException("captured-password");
        }

        @Override
        protected java.security.spec.KeySpec engineGetKeySpec(javax.crypto.SecretKey key, Class<?> keySpec) {
            throw new UnsupportedOperationException();
        }

        @Override
        protected javax.crypto.SecretKey engineTranslateKey(javax.crypto.SecretKey key) {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    void whitespaceWrappedBase64DecodesCleanlyAndRejectsGarbage() {
        StandardPBEStringEncryptor jasypt = jasyptEncryptor("ws-pass", "PBEWITHHMACSHA512ANDAES_256", 1000,
                new org.jasypt.salt.RandomSaltGenerator(), new org.jasypt.iv.RandomIvGenerator(), "base64");

        JasyptCompatiblePBEConfig config = new JasyptCompatiblePBEConfig();
        config.setPassword("ws-pass");
        config.setKeyObtentionIterations(1000);
        JasyptCompatiblePBEStringEncryptor cleanRoom = new JasyptCompatiblePBEStringEncryptor(config);

        String ct = jasypt.encrypt(PLAINTEXT);
        String wrapped = "  " + ct.substring(0, 16) + "\r\n\t" + ct.substring(16) + "\n";
        assertThat(cleanRoom.decrypt(wrapped)).isEqualTo(PLAINTEXT);

        assertThatThrownBy(() -> cleanRoom.decrypt(ct + "!!!not-base64!!!"))
                .isInstanceOf(EncryptionException.class);
    }

    @Test
    void supportsZeroAndFixedSaltAndFixedIvInteropWithJasypt() {
        byte[] fixedSalt = "0123456789abcdef".getBytes(StandardCharsets.UTF_8);
        byte[] fixedIv = "fedcba9876543210".getBytes(StandardCharsets.UTF_8);

        StandardPBEStringEncryptor jasyptZero = jasyptEncryptor("fixed-pass", "PBEWITHHMACSHA512ANDAES_256", 1000,
                new org.jasypt.salt.ZeroSaltGenerator(), new org.jasypt.iv.ByteArrayFixedIvGenerator(fixedIv), "base64");

        JasyptCompatiblePBEConfig zeroConfig = new JasyptCompatiblePBEConfig();
        zeroConfig.setPassword("fixed-pass");
        zeroConfig.setKeyObtentionIterations(1000);
        zeroConfig.setSaltGeneratorClassName("org.jasypt.salt.ZeroSaltGenerator");
        zeroConfig.setIvGenerator(new FixedByteArrayIvGenerator(fixedIv));
        JasyptCompatiblePBEStringEncryptor cleanRoomZero = new JasyptCompatiblePBEStringEncryptor(zeroConfig);

        // Deterministic salt + deterministic IV => identical ciphertext bytes!
        assertThat(cleanRoomZero.encrypt(PLAINTEXT)).isEqualTo(jasyptZero.encrypt(PLAINTEXT));
        assertThat(cleanRoomZero.decrypt(jasyptZero.encrypt(PLAINTEXT))).isEqualTo(PLAINTEXT);

        StandardPBEStringEncryptor jasyptFixed = jasyptEncryptor("fixed-pass", "PBEWITHHMACSHA512ANDAES_256", 1000,
                new org.jasypt.salt.ByteArrayFixedSaltGenerator(fixedSalt), new org.jasypt.iv.ByteArrayFixedIvGenerator(fixedIv), "base64");

        JasyptCompatiblePBEConfig fixedConfig = new JasyptCompatiblePBEConfig();
        fixedConfig.setPassword("fixed-pass");
        fixedConfig.setKeyObtentionIterations(1000);
        fixedConfig.setSaltGenerator(new FixedByteArraySaltGenerator(fixedSalt));
        fixedConfig.setIvGenerator(new FixedByteArrayIvGenerator(fixedIv));
        JasyptCompatiblePBEStringEncryptor cleanRoomFixed = new JasyptCompatiblePBEStringEncryptor(fixedConfig);

        assertThat(cleanRoomFixed.encrypt(PLAINTEXT)).isEqualTo(jasyptFixed.encrypt(PLAINTEXT));
    }

    @Test
    void bidirectionalInteropWithJasyptStreamCipherAndRandomIvGenerator() {
        StandardPBEStringEncryptor jasypt = jasyptEncryptor("stream-pass", "PBEWithSHA1AndRC4_128", 1000,
                new org.jasypt.salt.RandomSaltGenerator(), new org.jasypt.iv.RandomIvGenerator(), "base64");

        JasyptCompatiblePBEConfig config = new JasyptCompatiblePBEConfig();
        config.setPassword("stream-pass");
        config.setAlgorithm("PBEWithSHA1AndRC4_128");
        config.setKeyObtentionIterations(1000);
        config.setIvGenerator(new RandomIvGenerator());
        JasyptCompatiblePBEStringEncryptor cleanRoom = new JasyptCompatiblePBEStringEncryptor(config);

        assertThat(cleanRoom.decrypt(jasypt.encrypt(PLAINTEXT))).isEqualTo(PLAINTEXT);
        assertThat(jasypt.decrypt(cleanRoom.encrypt(PLAINTEXT))).isEqualTo(PLAINTEXT);
    }

    @Test
    void handlesNullAndEmptyInputsAndRejectsTruncatedOrTamperedPayloads() {
        JasyptCompatiblePBEConfig config = new JasyptCompatiblePBEConfig();
        config.setPassword("edge-pass");
        config.setKeyObtentionIterations(1000);
        JasyptCompatiblePBEStringEncryptor encryptor = new JasyptCompatiblePBEStringEncryptor(config);

        assertThat(encryptor.encrypt(null)).isNull();
        assertThat(encryptor.decrypt(null)).isNull();
        assertThat(encryptor.decrypt(encryptor.encrypt(""))).isEmpty();

        assertThatThrownBy(() -> encryptor.decrypt("AAAA"))
                .isInstanceOf(EncryptionException.class);

        // Deterministic ciphertext with fixed salt & IV so wrong-password padding rejection is never flaky
        JasyptCompatiblePBEConfig deterministicConfig = new JasyptCompatiblePBEConfig();
        deterministicConfig.setPassword("edge-pass");
        deterministicConfig.setKeyObtentionIterations(1000);
        deterministicConfig.setSaltGenerator(new FixedByteArraySaltGenerator("0123456789abcdef".getBytes(StandardCharsets.UTF_8)));
        deterministicConfig.setIvGenerator(new FixedByteArrayIvGenerator("fedcba9876543210".getBytes(StandardCharsets.UTF_8)));
        String deterministicValid = new JasyptCompatiblePBEStringEncryptor(deterministicConfig).encrypt("check-auth");

        JasyptCompatiblePBEConfig wrongPassConfig = new JasyptCompatiblePBEConfig();
        wrongPassConfig.setPassword("wrong-pass");
        wrongPassConfig.setKeyObtentionIterations(1000);
        wrongPassConfig.setSaltGenerator(new FixedByteArraySaltGenerator("0123456789abcdef".getBytes(StandardCharsets.UTF_8)));
        wrongPassConfig.setIvGenerator(new FixedByteArrayIvGenerator("fedcba9876543210".getBytes(StandardCharsets.UTF_8)));
        JasyptCompatiblePBEStringEncryptor wrongPass = new JasyptCompatiblePBEStringEncryptor(wrongPassConfig);
        assertThatThrownBy(() -> wrongPass.decrypt(deterministicValid))
                .isInstanceOf(EncryptionException.class);
    }

    @Test
    void routesProviderNameAndRejectsInvalidClassesWithoutStaticInit() {
        Provider sunJce = Security.getProvider("SunJCE");
        assertThat(sunJce).isNotNull();

        JasyptCompatiblePBEConfig config = new JasyptCompatiblePBEConfig();
        config.setPassword("prov-pass");
        config.setKeyObtentionIterations(1000);
        config.setProviderName("SunJCE");
        JasyptCompatiblePBEStringEncryptor encryptor = new JasyptCompatiblePBEStringEncryptor(config);
        assertThat(encryptor.decrypt(encryptor.encrypt("provider-test"))).isEqualTo("provider-test");

        BAD_CLASS_CANARY_INITIALIZED.set(false);
        assertThatThrownBy(() -> GeneratorRegistry.resolveSaltGenerator(BadClassCanary.class.getName()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GeneratorRegistry.resolveIvGenerator(BadClassCanary.class.getName()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GeneratorRegistry.instantiateProvider(BadClassCanary.class.getName()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(BAD_CLASS_CANARY_INITIALIZED.get()).isFalse();
    }

    @Test
    void concurrentEncryptAndDecryptIsThreadSafe() throws Exception {
        JasyptCompatiblePBEConfig config = new JasyptCompatiblePBEConfig();
        config.setPassword("concurrent-pass");
        config.setKeyObtentionIterations(1000);
        JasyptCompatiblePBEStringEncryptor encryptor = new JasyptCompatiblePBEStringEncryptor(config);

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                final String msg = "payload-" + i;
                tasks.add(() -> msg.equals(encryptor.decrypt(encryptor.encrypt(msg))));
            }
            for (Future<Boolean> f : pool.invokeAll(tasks)) {
                assertThat(f.get()).isTrue();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    static final class BadClassCanary {
        static {
            BAD_CLASS_CANARY_INITIALIZED.set(true);
        }
    }

    private static StandardPBEStringEncryptor jasyptEncryptor(
            String password,
            String algorithm,
            int iterations,
            org.jasypt.salt.SaltGenerator saltGenerator,
            org.jasypt.iv.IvGenerator ivGenerator,
            String outputType
    ) {
        StandardPBEStringEncryptor encryptor = new StandardPBEStringEncryptor();
        encryptor.setPassword(password);
        encryptor.setAlgorithm(algorithm);
        encryptor.setKeyObtentionIterations(iterations);
        encryptor.setSaltGenerator(saltGenerator);
        encryptor.setIvGenerator(ivGenerator);
        encryptor.setStringOutputType(outputType);
        return encryptor;
    }
}
