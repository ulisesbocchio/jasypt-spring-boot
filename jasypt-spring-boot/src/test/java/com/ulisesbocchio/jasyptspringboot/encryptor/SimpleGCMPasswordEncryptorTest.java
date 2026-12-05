package com.ulisesbocchio.jasyptspringboot.encryptor;

import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.jasypt.salt.ZeroSaltGenerator;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AES-GCM with a password: the format written since 5.0 and the reading of values written before it.
 */
public class SimpleGCMPasswordEncryptorTest {

    private static final String MESSAGE = "This is the secret message... BOOHOOO!";
    private static final byte[] MAGIC = {'J', 'S', 'B', 2};
    private static final int HEADER_LENGTH = 4 + 4 + 16;

    private static SimpleGCMConfig passwordConfig() {
        SimpleGCMConfig config = new SimpleGCMConfig();
        config.setSecretKeyPassword(LegacyValues.PASSWORD);
        return config;
    }

    private static SimpleGCMConfig legacyConfig() {
        SimpleGCMConfig config = passwordConfig();
        config.setLegacyDecryption(true);
        return config;
    }

    private static byte[] bytes(String encrypted) {
        return Base64.getDecoder().decode(encrypted);
    }

    private static int iterations(String encrypted) {
        return ByteBuffer.wrap(bytes(encrypted), 4, 4).getInt();
    }

    private static byte[] salt(String encrypted) {
        return Arrays.copyOfRange(bytes(encrypted), 8, HEADER_LENGTH);
    }

    private static String message(Throwable e) {
        return e.getMessage() == null ? "" : e.getMessage();
    }

    @Test
    public void defaultsAreARandomSaltAndSixHundredThousandIterations() {
        SimpleGCMConfig config = passwordConfig();

        assertEquals(600_000, config.getSecretKeyIterations());
        assertFalse(config.getSecretKeySaltGenerator() instanceof ZeroSaltGenerator);
        assertFalse(Arrays.equals(config.getSecretKeySaltGenerator().generateSalt(16), config.getSecretKeySaltGenerator().generateSalt(16)));
        assertFalse(config.isLegacyDecryption());
    }

    @Test
    public void encryptedValueCarriesItsSaltAndIterations() {
        String encrypted = new SimpleGCMStringEncryptor(passwordConfig()).encrypt(MESSAGE);

        byte[] raw = bytes(encrypted);
        assertArrayEquals(MAGIC, Arrays.copyOf(raw, 4));
        assertEquals(600_000, iterations(encrypted));
        assertFalse(Arrays.equals(new byte[16], salt(encrypted)), "salt must not be all zeros");
        assertEquals(HEADER_LENGTH + 12 + MESSAGE.getBytes(StandardCharsets.UTF_8).length + 16, raw.length);
    }

    @Test
    public void samePasswordGivesADifferentSaltPerEncryptor() {
        String first = new SimpleGCMStringEncryptor(passwordConfig()).encrypt(MESSAGE);
        String second = new SimpleGCMStringEncryptor(passwordConfig()).encrypt(MESSAGE);

        assertFalse(Arrays.equals(salt(first), salt(second)));
    }

    @Test
    public void oneEncryptorReusesItsSaltSoItsValuesShareOneKeyDerivation() {
        SimpleGCMStringEncryptor encryptor = new SimpleGCMStringEncryptor(passwordConfig());
        String first = encryptor.encrypt(MESSAGE);
        String second = encryptor.encrypt(MESSAGE);

        assertArrayEquals(salt(first), salt(second));
        assertNotEquals(first, second);
    }

    @Test
    public void anotherEncryptorWithOnlyThePasswordDecrypts() {
        String encrypted = new SimpleGCMStringEncryptor(passwordConfig()).encrypt(MESSAGE);

        assertEquals(MESSAGE, new SimpleGCMStringEncryptor(passwordConfig()).decrypt(encrypted));
    }

    @Test
    public void configuredSaltAndIterationsAreUsedAndStored() {
        SimpleGCMConfig config = passwordConfig();
        config.setSecretKeySalt(LegacyValues.SALT);
        config.setSecretKeyIterations(2000);

        String encrypted = new SimpleGCMStringEncryptor(config).encrypt(MESSAGE);

        assertArrayEquals(Base64.getDecoder().decode(LegacyValues.SALT), salt(encrypted));
        assertEquals(2000, iterations(encrypted));
    }

    @Test
    public void decryptionDoesNotDependOnConfiguredSaltOrIterations() {
        SimpleGCMConfig config = passwordConfig();
        config.setSecretKeySalt(LegacyValues.SALT);
        config.setSecretKeyIterations(2000);
        String encrypted = new SimpleGCMStringEncryptor(config).encrypt(MESSAGE);

        assertEquals(MESSAGE, new SimpleGCMStringEncryptor(passwordConfig()).decrypt(encrypted));
    }

    @Test
    public void wrongPasswordIsRejected() {
        String encrypted = new SimpleGCMStringEncryptor(passwordConfig()).encrypt(MESSAGE);
        SimpleGCMConfig other = new SimpleGCMConfig();
        other.setSecretKeyPassword("another-password");

        assertThrows(EncryptionOperationNotPossibleException.class, () -> new SimpleGCMStringEncryptor(other).decrypt(encrypted));
    }

    @Test
    public void alteredHeaderOrCipherTextIsRejected() {
        SimpleGCMConfig config = passwordConfig();
        config.setSecretKeyIterations(2000);
        SimpleGCMByteEncryptor encryptor = new SimpleGCMByteEncryptor(config);
        byte[] encrypted = encryptor.encrypt(MESSAGE.getBytes(StandardCharsets.UTF_8));

        // one position each in the iterations, the salt, the IV, the ciphertext and the tag
        for (int position : new int[]{7, 8, HEADER_LENGTH, HEADER_LENGTH + 12, encrypted.length - 1}) {
            byte[] altered = encrypted.clone();
            altered[position] ^= 1;
            assertThrows(EncryptionOperationNotPossibleException.class, () -> encryptor.decrypt(altered), "position " + position);
        }
    }

    @Test
    public void iterationsMustBePositive() {
        SimpleGCMConfig config = passwordConfig();
        config.setSecretKeyIterations(0);

        assertThrows(IllegalArgumentException.class, () -> new SimpleGCMStringEncryptor(config).encrypt(MESSAGE));
    }

    @Test
    public void valuesWrittenBefore5AreRejectedByDefault() {
        SimpleGCMStringEncryptor encryptor = new SimpleGCMStringEncryptor(passwordConfig());

        EncryptionOperationNotPossibleException e = assertThrows(EncryptionOperationNotPossibleException.class,
                () -> encryptor.decrypt(LegacyValues.GCM_PASSWORD_DEFAULTS));
        assertTrue(message(e).contains("jasypt.encryptor.gcm-legacy-decryption=true"), message(e));
    }

    @Test
    public void legacyDecryptionReadsValuesWrittenWithTheOldDefaults() {
        assertEquals(LegacyValues.PLAIN_TEXT, new SimpleGCMStringEncryptor(legacyConfig()).decrypt(LegacyValues.GCM_PASSWORD_DEFAULTS));
    }

    @Test
    public void legacyDecryptionUsesTheConfiguredSalt() {
        SimpleGCMConfig config = legacyConfig();
        config.setSecretKeySalt(LegacyValues.SALT);

        assertEquals(LegacyValues.PLAIN_TEXT, new SimpleGCMStringEncryptor(config).decrypt(LegacyValues.GCM_PASSWORD_WITH_SALT));
        assertThrows(EncryptionOperationNotPossibleException.class,
                () -> new SimpleGCMStringEncryptor(legacyConfig()).decrypt(LegacyValues.GCM_PASSWORD_WITH_SALT));
    }

    @Test
    public void legacyDecryptionUsesTheLegacyIterations() {
        SimpleGCMConfig withSalt = legacyConfig();
        withSalt.setSecretKeySalt(LegacyValues.SALT);
        withSalt.setLegacySecretKeyIterations(5000);
        SimpleGCMConfig withoutSalt = legacyConfig();
        withoutSalt.setLegacySecretKeyIterations(5000);

        assertEquals(LegacyValues.PLAIN_TEXT, new SimpleGCMStringEncryptor(withSalt).decrypt(LegacyValues.GCM_PASSWORD_WITH_SALT_AND_5000_ITERATIONS));
        assertEquals(LegacyValues.PLAIN_TEXT, new SimpleGCMStringEncryptor(withoutSalt).decrypt(LegacyValues.GCM_PASSWORD_WITH_5000_ITERATIONS));
        assertThrows(EncryptionOperationNotPossibleException.class,
                () -> new SimpleGCMStringEncryptor(legacyConfig()).decrypt(LegacyValues.GCM_PASSWORD_WITH_5000_ITERATIONS));
    }

    @Test
    public void legacyDecryptionStillWritesAndReadsTheCurrentFormat() {
        SimpleGCMStringEncryptor legacy = new SimpleGCMStringEncryptor(legacyConfig());

        String encrypted = legacy.encrypt(MESSAGE);

        assertArrayEquals(MAGIC, Arrays.copyOf(bytes(encrypted), 4));
        assertEquals(600_000, iterations(encrypted));
        assertEquals(MESSAGE, legacy.decrypt(encrypted));
        assertEquals(MESSAGE, new SimpleGCMStringEncryptor(passwordConfig()).decrypt(encrypted));
    }

    @Test
    public void legacyDecryptionRejectsAWrongPassword() {
        SimpleGCMConfig config = new SimpleGCMConfig();
        config.setSecretKeyPassword("another-password");
        config.setLegacyDecryption(true);

        assertThrows(EncryptionOperationNotPossibleException.class,
                () -> new SimpleGCMStringEncryptor(config).decrypt(LegacyValues.GCM_PASSWORD_DEFAULTS));
        assertThrows(EncryptionOperationNotPossibleException.class,
                () -> new SimpleGCMStringEncryptor(config).decrypt("AAAA"));
    }

    /**
     * A value written before 5.0 starts with a random IV, which can by chance look like the header of the current
     * format. It must still be read as what it is.
     */
    @Test
    public void legacyValueThatLooksLikeTheCurrentFormatIsStillRead() throws Exception {
        byte[] iv = ByteBuffer.allocate(12).put(MAGIC).putInt(1).putInt(42).array();
        SecretKey key = SimpleGCMByteEncryptor.getAESKeyFromPassword(LegacyValues.PASSWORD.toCharArray(), new ZeroSaltGenerator(), 1000, "PBKDF2WithHmacSHA256");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        byte[] cipherText = cipher.doFinal(MESSAGE.getBytes(StandardCharsets.UTF_8));
        byte[] legacyValue = ByteBuffer.allocate(iv.length + cipherText.length).put(iv).put(cipherText).array();

        assertEquals(MESSAGE, new String(new SimpleGCMByteEncryptor(legacyConfig()).decrypt(legacyValue), StandardCharsets.UTF_8));
        assertThrows(EncryptionOperationNotPossibleException.class, () -> new SimpleGCMByteEncryptor(passwordConfig()).decrypt(legacyValue));
    }

    @Test
    public void keyModeIsUnchanged() {
        SimpleGCMConfig config = new SimpleGCMConfig();
        config.setSecretKey(LegacyValues.GCM_KEY);
        SimpleGCMStringEncryptor encryptor = new SimpleGCMStringEncryptor(config);

        assertEquals(LegacyValues.PLAIN_TEXT, encryptor.decrypt(LegacyValues.GCM_KEY_VALUE));
        assertEquals(12 + MESSAGE.getBytes(StandardCharsets.UTF_8).length + 16, bytes(encryptor.encrypt(MESSAGE)).length);
    }
}
