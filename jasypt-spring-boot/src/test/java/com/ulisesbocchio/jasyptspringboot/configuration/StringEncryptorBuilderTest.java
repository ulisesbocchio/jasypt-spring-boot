package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEConfig;
import com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.RandomIvGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.RandomSaltGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.KeyDerivationDefaults;
import com.ulisesbocchio.jasyptspringboot.encryptor.LegacyValues;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.nio.ByteBuffer;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key derivation defaults of the encryptors built from {@code jasypt.encryptor.*} properties, and the ways to read and
 * migrate values encrypted with the defaults of versions before 6.0.
 */
public class StringEncryptorBuilderTest {

    private static final String MESSAGE = "This is the secret message... BOOHOOO!";

    private static StringEncryptor build(Consumer<JasyptEncryptorConfigurationProperties> settings) {
        return build(settings, false);
    }

    private static StringEncryptor build(Consumer<JasyptEncryptorConfigurationProperties> settings, boolean asBeforeVersion5) {
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        settings.accept(properties);
        if (asBeforeVersion5) {
            properties.applyDefaultsBeforeVersion6();
        }
        return new StringEncryptorBuilder(properties, "jasypt.encryptor").build();
    }

    private static StringEncryptor pbe(String algorithm, int iterations) {
        JasyptCompatiblePBEConfig config = new JasyptCompatiblePBEConfig();
        config.setPassword(LegacyValues.PASSWORD);
        config.setAlgorithm(algorithm);
        config.setKeyObtentionIterations(iterations);
        config.setSaltGenerator(new RandomSaltGenerator());
        config.setIvGenerator(new RandomIvGenerator());
        config.setStringOutputType("base64");
        return new JasyptCompatiblePBEStringEncryptor(config);
    }

    private static int gcmIterations(String encrypted) {
        return ByteBuffer.wrap(Base64.getDecoder().decode(encrypted), 4, 4).getInt();
    }

    private static String message(Throwable e) {
        return e.getMessage() == null ? "" : e.getMessage();
    }

    @Test
    public void defaultIterationsFollowTheHashOfTheAlgorithm() {
        assertEquals(210_000, KeyDerivationDefaults.iterationsFor("PBEWITHHMACSHA512ANDAES_256"));
        assertEquals(210_000, KeyDerivationDefaults.iterationsFor("PBEWithHmacSHA512AndAES_128"));
        assertEquals(210_000, KeyDerivationDefaults.iterationsFor("PBKDF2WithHmacSHA512"));
        assertEquals(600_000, KeyDerivationDefaults.iterationsFor("PBKDF2WithHmacSHA256"));
        assertEquals(600_000, KeyDerivationDefaults.iterationsFor("PBEWITHHMACSHA256ANDAES_256"));
        assertEquals(600_000, KeyDerivationDefaults.iterationsFor("PBEWithMD5AndDES"));
        assertEquals(600_000, KeyDerivationDefaults.iterationsFor(null));
    }

    @Test
    public void iterationsAreNotSetByDefault() {
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();

        assertNull(properties.getKeyObtentionIterations());
        assertNull(properties.getKeyObtentionIterationsInt());
        assertFalse(properties.getGcmLegacyDecryption());
    }

    @Test
    public void asymmetricAlgorithmCanSpecifyAFullCipherTransformation() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keys = generator.generateKeyPair();
        StringEncryptor encryptor = build(properties -> {
            properties.setPrivateKeyString(Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded()));
            properties.setPublicKeyString(Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()));
            properties.setAsymmetricAlgorithm("RSA/ECB/PKCS1Padding");
        });

        assertEquals(MESSAGE, encryptor.decrypt(encryptor.encrypt(MESSAGE)));
    }

    @Test
    public void asymmetricHybridEncryptionSupportsValuesLongerThanRsaLimitAndKeepsRawDecryptCompatibilityWhenNonStrict() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keys = generator.generateKeyPair();
        String longMessage = "x".repeat(1024);
        StringEncryptor hybrid = build(properties -> {
            properties.setPrivateKeyString(Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded()));
            properties.setPublicKeyString(Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()));
            properties.setAsymmetricHybrid(true);
            properties.setAsymmetricStrictHybrid(false);
        });
        StringEncryptor raw = build(properties -> {
            properties.setPrivateKeyString(Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded()));
            properties.setPublicKeyString(Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()));
            properties.setAsymmetricHybrid(false);
            properties.setAsymmetricStrictHybrid(false);
        });

        String encrypted = hybrid.encrypt(longMessage);
        String rawEncrypted = raw.encrypt(MESSAGE);

        assertEquals(longMessage, hybrid.decrypt(encrypted));
        assertEquals(MESSAGE, hybrid.decrypt(rawEncrypted));
    }

    @Test
    public void legacySettingsBindFromTheEnvironment() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                "jasypt.encryptor.gcm-legacy-decryption", "true",
                "jasypt.encryptor.key-obtention-iterations", "1000")));

        JasyptEncryptorConfigurationProperties properties = JasyptEncryptorConfigurationProperties.bindConfigProps(environment);

        assertTrue(properties.getGcmLegacyDecryption());
        assertEquals(1000, properties.getKeyObtentionIterationsInt());
    }

    @Test
    public void gcmDecryptionLimitBindsAndControlsTheBuilder() {
        String encrypted = build(p -> {
            p.setGcmSecretKeyPassword(LegacyValues.PASSWORD);
            p.setKeyObtentionIterations("4");
            p.setGcmMaxDecryptionIterations("4");
        }).encrypt(MESSAGE);
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                "jasypt.encryptor.gcm-secret-key-password", LegacyValues.PASSWORD,
                "jasypt.encryptor.key-obtention-iterations", "1",
                "jasypt.encryptor.gcm-max-decryption-iterations", "3")));
        JasyptEncryptorConfigurationProperties properties = JasyptEncryptorConfigurationProperties.bindConfigProps(environment);
        StringEncryptor limited = new StringEncryptorBuilder(properties, "jasypt.encryptor").build();
        assertThrows(EncryptionException.class, () -> limited.decrypt(encrypted));

        properties.setGcmMaxDecryptionIterations("4");
        assertEquals(MESSAGE, new StringEncryptorBuilder(properties, "jasypt.encryptor").build().decrypt(encrypted));
    }

    @Test
    public void passwordDefaultUsesAuthenticatedAes256GcmWith600000Iterations() {
        String encrypted = build(p -> p.setPassword(LegacyValues.PASSWORD)).encrypt(MESSAGE);

        assertEquals(600_000, gcmIterations(encrypted));
        assertEquals(MESSAGE, build(p -> p.setPassword(LegacyValues.PASSWORD)).decrypt(encrypted));
    }

    @Test
    public void pbeUses210000IterationsByDefault() {
        String encrypted = build(p -> {
            p.setPassword(LegacyValues.PASSWORD);
            p.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
        }).encrypt(MESSAGE);

        assertEquals(MESSAGE, pbe("PBEWITHHMACSHA512ANDAES_256", 210_000).decrypt(encrypted));
    }

    @Test
    public void pbeUses600000IterationsByDefaultForAlgorithmsNotBasedOnSha512() {
        String encrypted = build(p -> {
            p.setPassword(LegacyValues.PASSWORD);
            p.setAlgorithm("PBEWITHHMACSHA256ANDAES_256");
        }).encrypt(MESSAGE);

        assertEquals(MESSAGE, pbe("PBEWITHHMACSHA256ANDAES_256", 600_000).decrypt(encrypted));
    }

    @Test
    public void pbeUsesConfiguredIterations() {
        String encrypted = build(p -> {
            p.setPassword(LegacyValues.PASSWORD);
            p.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
            p.setKeyObtentionIterations("2000");
        }).encrypt(MESSAGE);

        assertEquals(MESSAGE, pbe("PBEWITHHMACSHA512ANDAES_256", 2000).decrypt(encrypted));
    }

    @Test
    public void pbeValueWrittenBefore5FailsByDefaultAndSaysHowToReadIt() {
        StringEncryptor encryptor = build(p -> {
            p.setPassword(LegacyValues.PASSWORD);
            p.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
        });

        EncryptionException e = assertThrows(EncryptionException.class,
                () -> encryptor.decrypt(LegacyValues.PBE_DEFAULTS));
        assertTrue(message(e).contains("jasypt.encryptor.key-obtention-iterations=1000"), message(e));
    }

    @Test
    public void pbeValueWrittenBefore5IsReadWith1000Iterations() {
        StringEncryptor encryptor = build(p -> {
            p.setPassword(LegacyValues.PASSWORD);
            p.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
            p.setKeyObtentionIterations("1000");
        });

        assertEquals(LegacyValues.PLAIN_TEXT, encryptor.decrypt(LegacyValues.PBE_DEFAULTS));
    }

    @Test
    public void gcmPasswordUses600000IterationsByDefault() {
        String encrypted = build(p -> p.setGcmSecretKeyPassword(LegacyValues.PASSWORD)).encrypt(MESSAGE);

        assertEquals(600_000, gcmIterations(encrypted));
    }

    @Test
    public void gcmPasswordUsesConfiguredIterations() {
        String encrypted = build(p -> {
            p.setGcmSecretKeyPassword(LegacyValues.PASSWORD);
            p.setKeyObtentionIterations("2000");
        }).encrypt(MESSAGE);

        assertEquals(2000, gcmIterations(encrypted));
    }

    @Test
    public void gcmValueWrittenBefore5FailsByDefault() {
        StringEncryptor encryptor = build(p -> p.setGcmSecretKeyPassword(LegacyValues.PASSWORD));

        EncryptionException e = assertThrows(EncryptionException.class,
                () -> encryptor.decrypt(LegacyValues.GCM_PASSWORD_DEFAULTS));
        assertTrue(message(e).contains("jasypt.encryptor.gcm-legacy-decryption=true"), message(e));
    }

    /**
     * The documented way to keep reading: leave the 4.x settings as they are and add gcm-legacy-decryption.
     */
    @Test
    public void gcmValuesWrittenBefore5AreReadWithTheSameSettingsPlusLegacyDecryption() {
        assertEquals(LegacyValues.PLAIN_TEXT, build(p -> {
            p.setGcmSecretKeyPassword(LegacyValues.PASSWORD);
            p.setGcmLegacyDecryption(true);
        }).decrypt(LegacyValues.GCM_PASSWORD_DEFAULTS));

        assertEquals(LegacyValues.PLAIN_TEXT, build(p -> {
            p.setGcmSecretKeyPassword(LegacyValues.PASSWORD);
            p.setGcmSecretKeySalt(LegacyValues.SALT);
            p.setGcmLegacyDecryption(true);
        }).decrypt(LegacyValues.GCM_PASSWORD_WITH_SALT));

        assertEquals(LegacyValues.PLAIN_TEXT, build(p -> {
            p.setGcmSecretKeyPassword(LegacyValues.PASSWORD);
            p.setGcmSecretKeySalt(LegacyValues.SALT);
            p.setKeyObtentionIterations("5000");
            p.setGcmLegacyDecryption(true);
        }).decrypt(LegacyValues.GCM_PASSWORD_WITH_SALT_AND_5000_ITERATIONS));

        assertEquals(LegacyValues.PLAIN_TEXT, build(p -> {
            p.setGcmSecretKeyPassword(LegacyValues.PASSWORD);
            p.setKeyObtentionIterations("5000");
            p.setGcmLegacyDecryption(true);
        }).decrypt(LegacyValues.GCM_PASSWORD_WITH_5000_ITERATIONS));
    }

    @Test
    public void gcmLegacyDecryptionWritesTheCurrentFormatWithCurrentDefaults() {
        StringEncryptor legacy = build(p -> {
            p.setGcmSecretKeyPassword(LegacyValues.PASSWORD);
            p.setGcmLegacyDecryption(true);
        });

        String encrypted = legacy.encrypt(MESSAGE);

        assertEquals(600_000, gcmIterations(encrypted));
        assertEquals(MESSAGE, build(p -> p.setGcmSecretKeyPassword(LegacyValues.PASSWORD)).decrypt(encrypted));
    }

    /**
     * What the Maven plugin's upgrade goal does with a PBE value: read it with the current settings completed with
     * the defaults before 6.0, write it with the current settings.
     */
    @Test
    public void upgradeReEncryptsAPbeValueWrittenBefore5() {
        Consumer<JasyptEncryptorConfigurationProperties> settings = p -> p.setPassword(LegacyValues.PASSWORD);

        String plain = build(settings, true).decrypt(LegacyValues.PBE_DEFAULTS);
        String upgraded = build(settings).encrypt(plain);

        assertEquals(LegacyValues.PLAIN_TEXT, plain);
        assertEquals(LegacyValues.PLAIN_TEXT, build(settings).decrypt(upgraded));
        assertEquals(600_000, gcmIterations(upgraded));
    }

    /**
     * What the Maven plugin's upgrade goal does with AES-GCM password values, whatever salt and iterations they were
     * written with.
     */
    @Test
    public void upgradeReEncryptsGcmValuesWrittenBefore5() {
        assertGcmUpgrade(p -> p.setGcmSecretKeyPassword(LegacyValues.PASSWORD), LegacyValues.GCM_PASSWORD_DEFAULTS, 600_000);
        assertGcmUpgrade(p -> {
            p.setGcmSecretKeyPassword(LegacyValues.PASSWORD);
            p.setGcmSecretKeySalt(LegacyValues.SALT);
        }, LegacyValues.GCM_PASSWORD_WITH_SALT, 600_000);
        assertGcmUpgrade(p -> {
            p.setGcmSecretKeyPassword(LegacyValues.PASSWORD);
            p.setGcmSecretKeySalt(LegacyValues.SALT);
            p.setKeyObtentionIterations("5000");
        }, LegacyValues.GCM_PASSWORD_WITH_SALT_AND_5000_ITERATIONS, 5000);
    }

    private static void assertGcmUpgrade(Consumer<JasyptEncryptorConfigurationProperties> settings, String legacyValue, int expectedIterations) {
        StringEncryptor old = build(settings, true);

        String plain = old.decrypt(legacyValue);
        String upgraded = build(settings).encrypt(plain);

        assertEquals(LegacyValues.PLAIN_TEXT, plain);
        assertEquals(expectedIterations, gcmIterations(upgraded));
        // readable with the password alone, and a second upgrade run reads it too
        assertEquals(LegacyValues.PLAIN_TEXT, build(p -> p.setGcmSecretKeyPassword(LegacyValues.PASSWORD)).decrypt(upgraded));
        assertEquals(LegacyValues.PLAIN_TEXT, old.decrypt(upgraded));
    }

    @Test
    public void upgradeLeavesKeyAndExplicitSettingsAlone() {
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        properties.setGcmSecretKeyString(LegacyValues.GCM_KEY);
        properties.setKeyObtentionIterations("5000");
        properties.applyDefaultsBeforeVersion6();

        assertEquals("5000", properties.getKeyObtentionIterations());
        assertEquals(LegacyValues.PLAIN_TEXT, new StringEncryptorBuilder(properties, "jasypt.encryptor").build().decrypt(LegacyValues.GCM_KEY_VALUE));
    }
}
