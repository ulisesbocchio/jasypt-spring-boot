package com.ulisesbocchio.jasyptspringboot.encryptor;

import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.jasypt.salt.SaltGenerator;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.PBEParameterSpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class SimplePBEByteEncryptorParametersTest {
    private static final String PASSWORD = "synthetic-test-password";
    private static final byte[] SALT = {1, 2, 3, 4, 5, 6, 7, 8};
    private static final byte[] MESSAGE = "synthetic message".getBytes(StandardCharsets.UTF_8);
    private static final String[] ALGORITHMS = {"PBEWithHmacSHA512AndAES_256", "PBEWithMD5AndDES"};

    @Test
    void configuredParametersAreStoredAndInteroperateWithProvider() throws Exception {
        for (String algorithm : ALGORITHMS) {
            SimplePBEByteEncryptor encryptor = encryptor(algorithm, 17);
            byte[] ciphertext = encryptor.encrypt(MESSAGE);
            AlgorithmParameters parameters = readParameters(algorithm, ciphertext);
            PBEParameterSpec spec = parameters.getParameterSpec(PBEParameterSpec.class);
            assertArrayEquals(SALT, spec.getSalt());
            assertEquals(17, spec.getIterationCount());
            if (algorithm.contains("AES")) {
                assertInstanceOf(IvParameterSpec.class, spec.getParameterSpec());
            }
            assertArrayEquals(MESSAGE, encryptor.decrypt(ciphertext));

            Cipher cipher = Cipher.getInstance(algorithm);
            cipher.init(Cipher.DECRYPT_MODE, key(algorithm), parameters);
            assertArrayEquals(MESSAGE, cipher.doFinal(
                    Arrays.copyOfRange(ciphertext, 1 + Byte.toUnsignedInt(ciphertext[0]), ciphertext.length)));
        }
    }

    @Test
    void decryptsLegacyProviderGeneratedParameters() throws Exception {
        for (String algorithm : ALGORITHMS) {
            Cipher legacy = Cipher.getInstance(algorithm);
            SecretKey legacyKey = SecretKeyFactory.getInstance(algorithm)
                    .generateSecret(new PBEKeySpec(PASSWORD.toCharArray(), SALT, 17));
            legacy.init(Cipher.ENCRYPT_MODE, legacyKey);
            byte[] ciphertext = frame(legacy.getParameters().getEncoded(), legacy.doFinal(MESSAGE));
            assertArrayEquals(MESSAGE, encryptor(algorithm, 17).decrypt(ciphertext));
        }
    }

    @Test
    void rejectsCountsAboveConfigurableCeilingBeforeDecrypting() throws Exception {
        SimplePBEByteEncryptor encryptor = encryptor(ALGORITHMS[1], 18);
        byte[] ciphertext = encryptor.encrypt(MESSAGE);
        encryptor.setMaxDecryptionIterations(17);
        assertThrows(EncryptionOperationNotPossibleException.class, () -> encryptor.decrypt(ciphertext));
        encryptor.setMaxDecryptionIterations(18);
        assertArrayEquals(MESSAGE, encryptor.decrypt(ciphertext));
        assertThrows(IllegalArgumentException.class, () -> encryptor.setMaxDecryptionIterations(0));
        assertThrows(IllegalArgumentException.class, () -> encryptor.setMaxDecryptionIterations(-1));

        AlgorithmParameters excessive = AlgorithmParameters.getInstance(ALGORITHMS[1]);
        excessive.init(new PBEParameterSpec(SALT, 1_000_001));
        byte[] untrusted = frame(excessive.getEncoded(), new byte[] {0});
        assertThrows(EncryptionOperationNotPossibleException.class, () -> encryptor(ALGORITHMS[1], 17).decrypt(untrusted));
    }

    @Test
    void encryptionRequiresPositiveIterationsWithinCeilingRegardlessOfSetterOrder() {
        SimplePBEByteEncryptor zero = encryptor(ALGORITHMS[1], 0);
        assertThrows(IllegalStateException.class, () -> zero.encrypt(MESSAGE));

        SimplePBEByteEncryptor unconfigured = new SimplePBEByteEncryptor();
        unconfigured.setIterations(1_000_001);
        assertThrows(IllegalStateException.class, () -> unconfigured.encrypt(MESSAGE));

        SimplePBEByteEncryptor ceilingFirst = encryptor(ALGORITHMS[1], 17);
        ceilingFirst.setMaxDecryptionIterations(17);
        ceilingFirst.setIterations(18);
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> ceilingFirst.encrypt(MESSAGE));
        assertEquals("Encryption iterations exceed the maximum decryption iterations", error.getMessage());
        ceilingFirst.setIterations(17);
        assertArrayEquals(MESSAGE, ceilingFirst.decrypt(ceilingFirst.encrypt(MESSAGE)));

        SimplePBEByteEncryptor iterationsFirst = encryptor(ALGORITHMS[1], 18);
        iterationsFirst.setMaxDecryptionIterations(17);
        assertThrows(IllegalStateException.class, () -> iterationsFirst.encrypt(MESSAGE));
        iterationsFirst.setMaxDecryptionIterations(18);
        assertArrayEquals(MESSAGE, iterationsFirst.decrypt(iterationsFirst.encrypt(MESSAGE)));
    }

    @Test
    void rejectsNonpositiveIterationCountsBeforeKeyCreation() throws Exception {
        SimplePBEByteEncryptor encryptor = new SimplePBEByteEncryptor();
        encryptor.setAlgorithm(ALGORITHMS[1]);
        for (int count : new int[] {0, -1}) {
            AlgorithmParameters parameters = AlgorithmParameters.getInstance(ALGORITHMS[1]);
            parameters.init(new PBEParameterSpec(SALT, count));
            byte[] ciphertext = frame(parameters.getEncoded(), new byte[] {0});
            assertThrows(EncryptionOperationNotPossibleException.class, () -> encryptor.decrypt(ciphertext));
        }
    }

    @Test
    void rejectsUninspectableParametersBeforeKeyCreation() throws Exception {
        AlgorithmParameters aes = AlgorithmParameters.getInstance("AES");
        aes.init(new IvParameterSpec(new byte[16]));
        SimplePBEByteEncryptor encryptor = new SimplePBEByteEncryptor();
        encryptor.setAlgorithm("AES");
        byte[] ciphertext = frame(aes.getEncoded(), new byte[] {0});
        assertThrows(EncryptionOperationNotPossibleException.class, () -> encryptor.decrypt(ciphertext));
    }

    @Test
    void rejectsMalformedFramesWrongPasswordAndInvalidBase64AsEncryptionOperationNotPossible() throws Exception {
        SimplePBEByteEncryptor encryptor = encryptor(ALGORITHMS[0], 17);
        assertThrows(EncryptionOperationNotPossibleException.class, () -> encryptor.decrypt(null));
        assertThrows(EncryptionOperationNotPossibleException.class, () -> encryptor.decrypt(new byte[0]));
        assertThrows(EncryptionOperationNotPossibleException.class, () -> encryptor.decrypt(new byte[] {0, 1}));
        assertThrows(EncryptionOperationNotPossibleException.class, () -> encryptor.decrypt(new byte[] {3, 1, 2}));

        // Reject valid parameters with zero ciphertext body bytes
        AlgorithmParameters validParams = AlgorithmParameters.getInstance(ALGORITHMS[1]);
        validParams.init(new PBEParameterSpec(SALT, 17));
        byte[] emptyBodyFrame = frame(validParams.getEncoded(), new byte[0]);
        assertThrows(EncryptionOperationNotPossibleException.class, () -> encryptor(ALGORITHMS[1], 17).decrypt(emptyBodyFrame));

        // Deterministic PBEWithMD5AndDES fixture (fixed salt/iterations, no random IV) fails padding deterministically
        SimplePBEByteEncryptor deterministicEncryptor = encryptor(ALGORITHMS[1], 17);
        byte[] deterministicCiphertext = deterministicEncryptor.encrypt(MESSAGE);
        SimplePBEByteEncryptor wrongPassword = encryptor(ALGORITHMS[1], 17);
        wrongPassword.setPassword("wrong-password");
        assertThrows(EncryptionOperationNotPossibleException.class, () -> wrongPassword.decrypt(deterministicCiphertext));

        SimplePBEStringEncryptor stringEncryptor = new SimplePBEStringEncryptor(encryptor);
        assertThrows(EncryptionOperationNotPossibleException.class, () -> stringEncryptor.decrypt("not!valid!base64"));
        assertThrows(EncryptionOperationNotPossibleException.class, () -> stringEncryptor.decrypt(null));
    }

    @Test
    void preservesEmptyMessageRoundTripForStreamCiphers() {
        SimplePBEByteEncryptor streamEncryptor = encryptor("PBEWithSHA1AndRC4_128", 17);
        byte[] emptyCiphertext = streamEncryptor.encrypt(new byte[0]);
        assertArrayEquals(new byte[0], streamEncryptor.decrypt(emptyCiphertext));

        byte[] oneByte = new byte[] {42};
        assertArrayEquals(oneByte, streamEncryptor.decrypt(streamEncryptor.encrypt(oneByte)));

        SimplePBEStringEncryptor stringEncryptor = new SimplePBEStringEncryptor(streamEncryptor);
        assertEquals("", stringEncryptor.decrypt(stringEncryptor.encrypt("")));
    }

    private static SimplePBEByteEncryptor encryptor(String algorithm, int iterations) {
        SimplePBEByteEncryptor encryptor = new SimplePBEByteEncryptor();
        encryptor.setAlgorithm(algorithm);
        encryptor.setPassword(PASSWORD);
        encryptor.setIterations(iterations);
        encryptor.setSaltGenerator(new SaltGenerator() {
            @Override
            public byte[] generateSalt(int lengthBytes) {
                assertEquals(SALT.length, lengthBytes);
                return SALT.clone();
            }

            @Override
            public boolean includePlainSaltInEncryptionResults() {
                return true;
            }
        });
        return encryptor;
    }

    private static SecretKey key(String algorithm) throws Exception {
        return SecretKeyFactory.getInstance(algorithm).generateSecret(new PBEKeySpec(PASSWORD.toCharArray()));
    }

    private static AlgorithmParameters readParameters(String algorithm, byte[] ciphertext) throws Exception {
        int length = Byte.toUnsignedInt(ciphertext[0]);
        AlgorithmParameters parameters = AlgorithmParameters.getInstance(algorithm);
        parameters.init(Arrays.copyOfRange(ciphertext, 1, 1 + length));
        return parameters;
    }

    private static byte[] frame(byte[] parameters, byte[] ciphertext) {
        return ByteBuffer.allocate(1 + parameters.length + ciphertext.length)
                .put((byte) parameters.length).put(parameters).put(ciphertext).array();
    }
}
