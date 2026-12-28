package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.apache.maven.plugin.MojoExecutionException;
import org.jasypt.encryption.StringEncryptor;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UpgradeMojoTest extends MojoTestSupport {

    private final StringEncryptor version2Encryptor = TestEncryptors.withVersion2Defaults(PASSWORD);
    private final StringEncryptor currentEncryptor = TestEncryptors.withPassword(PASSWORD);

    /**
     * Values written by the released version 4.0.4 with its defaults and the password {@link #OLD_PASSWORD}. They are
     * fixed rather than encrypted by the test, so that what the current defaults make of them is the same in every
     * run: without authentication, a wrong key can by chance decrypt a freshly encrypted value to garbage.
     */
    private static final String OLD_PASSWORD = "legacy-password";
    private static final String OLD_PLAIN_TEXT = "legacy secret value";
    /** <code>jasypt.encryptor.password</code> only: PBEWITHHMACSHA512ANDAES_256 with 1000 iterations. */
    private static final String PBE_VALUE_BEFORE_VERSION_5 = "C6tC9vpXqcuvX04bGNTE1qQK2FjAyCmFqPabbd1ZIAROoRDTR36MO0D+Te/Vw1FkpqV4vFB1+Ew9aLRDgISl9g==";
    /** <code>jasypt.encryptor.gcm-secret-key-password</code> only: 1000 iterations and an all-zero salt, neither stored in the value. */
    private static final String GCM_VALUE_BEFORE_VERSION_5 = "V26nDXH0fKdc5JSeQB1PTEHjiwrwFZZwFr/35mDjjaGTzH1LODRejLxw0UMPBZg=";

    private static StringEncryptor currentGcmEncryptor() {
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        properties.setGcmSecretKeyPassword(OLD_PASSWORD);
        return new StringEncryptorBuilder(properties, "jasypt.encryptor").build();
    }

    @Test
    void reencryptsVersion2DefaultsWithTheCurrentDefaults() throws Exception {
        String oldValue = version2Encryptor.encrypt("s3cret");
        Path file = file("application.properties", "user=demo\npassword=ENC(" + oldValue + ")\n");
        assertThatThrownBy(() -> currentEncryptor.decrypt(oldValue)).isNotNull();

        execute(set(set(new UpgradeMojo(), "path", location(file)), "oldMajorVersion", 2));

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(contents(file)).isEqualTo("user=demo\npassword=ENC(" + encrypted.get(0) + ")\n");
        assertThat(currentEncryptor.decrypt(encrypted.get(0))).isEqualTo("s3cret");
    }

    @Test
    void reencryptsValuesOfTheDefaultsBeforeVersion5WithoutNamingAVersion() throws Exception {
        systemProperty("jasypt.encryptor.password", OLD_PASSWORD);
        Path file = file("application.properties", "user=demo\npassword=ENC(" + PBE_VALUE_BEFORE_VERSION_5 + ")\n");
        StringEncryptor current = TestEncryptors.withPassword(OLD_PASSWORD);
        assertThatThrownBy(() -> current.decrypt(PBE_VALUE_BEFORE_VERSION_5)).isNotNull();

        execute(set(new UpgradeMojo(), "path", location(file)));

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(contents(file)).isEqualTo("user=demo\npassword=ENC(" + encrypted.get(0) + ")\n");
        assertThat(encrypted.get(0)).isNotEqualTo(PBE_VALUE_BEFORE_VERSION_5);
        assertThat(current.decrypt(encrypted.get(0))).isEqualTo(OLD_PLAIN_TEXT);
    }

    @Test
    void reencryptsValuesOfVersion3TheSameWay() throws Exception {
        systemProperty("jasypt.encryptor.password", OLD_PASSWORD);
        Path file = file("application.properties", "password=ENC(" + PBE_VALUE_BEFORE_VERSION_5 + ")\n");

        execute(set(set(new UpgradeMojo(), "path", location(file)), "oldMajorVersion", 3));

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(encrypted.get(0)).isNotEqualTo(PBE_VALUE_BEFORE_VERSION_5);
        assertThat(TestEncryptors.withPassword(OLD_PASSWORD).decrypt(encrypted.get(0))).isEqualTo(OLD_PLAIN_TEXT);
    }

    @Test
    void reencryptsValuesOfVersion5TheSameWay() throws Exception {
        systemProperty("jasypt.encryptor.password", OLD_PASSWORD);
        Path file = file("application.properties", "password=ENC(" + PBE_VALUE_BEFORE_VERSION_5 + ")\n");

        execute(set(set(new UpgradeMojo(), "path", location(file)), "oldMajorVersion", 5));

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(encrypted.get(0)).isNotEqualTo(PBE_VALUE_BEFORE_VERSION_5);
        assertThat(TestEncryptors.withPassword(OLD_PASSWORD).decrypt(encrypted.get(0))).isEqualTo(OLD_PLAIN_TEXT);
    }

    @Test
    void reencryptsAesGcmPasswordValuesWrittenBeforeVersion5() throws Exception {
        systemProperty("jasypt.encryptor.password", null);
        systemProperty("jasypt.encryptor.gcm-secret-key-password", OLD_PASSWORD);
        Path file = file("application.properties", "password=ENC(" + GCM_VALUE_BEFORE_VERSION_5 + ")\n");
        StringEncryptor current = currentGcmEncryptor();
        assertThatThrownBy(() -> current.decrypt(GCM_VALUE_BEFORE_VERSION_5)).isNotNull();

        execute(set(new UpgradeMojo(), "path", location(file)));

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(encrypted.get(0)).startsWith("SlNCA");
        assertThat(current.decrypt(encrypted.get(0))).isEqualTo(OLD_PLAIN_TEXT);
    }

    @Test
    void upgradesVersion6RawRsaToHardenedOaepAuthenticatedHybrid() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        String pubB64 = Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());
        String privB64 = Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());

        SimpleAsymmetricConfig v6Config = new SimpleAsymmetricConfig();
        v6Config.setPublicKey(pubB64);
        v6Config.setPrivateKey(privB64);
        String v6Ciphertext = new SimpleAsymmetricStringEncryptor(v6Config).encrypt("v6-rsa-secret");

        systemProperty("jasypt.encryptor.password", null);
        systemProperty("jasypt.encryptor.public-key-string", pubB64);
        systemProperty("jasypt.encryptor.private-key-string", privB64);
        systemProperty("jasypt.encryptor.asymmetric-algorithm", "RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        systemProperty("jasypt.encryptor.asymmetric-hybrid", "true");
        systemProperty("jasypt.encryptor.asymmetric-strict-hybrid", "true");
        systemProperty("jasypt.encryptor.asymmetric-hybrid-authenticated", "true");
        systemProperty("jasypt.encryptor.asymmetric-min-key-bits", "2048");

        Path file = file("application.properties", "password=ENC(" + v6Ciphertext + ")\n");
        execute(set(set(new UpgradeMojo(), "path", location(file)), "oldMajorVersion", 6));

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(encrypted).hasSize(1);
        byte[] decoded = Base64.getDecoder().decode(encrypted.get(0));
        assertThat(decoded).startsWith("JASYPT-HYBRID-GCM2\0".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        SimpleAsymmetricConfig hardened = new SimpleAsymmetricConfig();
        hardened.setPrivateKey(privB64);
        hardened.setAlgorithm("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        hardened.setHybrid(true);
        hardened.setStrictHybrid(true);
        hardened.setHybridAuthenticatedEnvelope(true);
        hardened.setMinKeyBits(2048);
        assertThat(new SimpleAsymmetricStringEncryptor(hardened).decrypt(encrypted.get(0)))
                .isEqualTo("v6-rsa-secret");
    }

    @Test
    void upgradesVersion6PbeToOptInPasswordAesGcmAndPreservesExplicitLegacyPbe() throws Exception {
        // 1) Upgrading v6 PBE-CBC to target algorithm=AES-256-GCM reads old PBE and writes JSB\x02 GCM
        com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties v6Pbe =
                new com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties();
        v6Pbe.setPassword(PASSWORD);
        v6Pbe.setKeyObtentionIterations("1000");
        String oldPbeCiphertext = new com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder(v6Pbe, "jasypt.test")
                .build()
                .encrypt("pbe-to-gcm-secret");

        systemProperty("jasypt.encryptor.password", PASSWORD);
        systemProperty("jasypt.encryptor.algorithm", "AES-256-GCM");
        systemProperty("jasypt.encryptor.key-obtention-iterations", "1000");

        Path file = file("pbe-to-gcm.properties", "password=ENC(" + oldPbeCiphertext + ")\n");
        execute(set(set(new UpgradeMojo(), "path", location(file)), "oldMajorVersion", 6));

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(encrypted).hasSize(1);
        assertThat(Base64.getDecoder().decode(encrypted.get(0))).startsWith(new byte[]{'J', 'S', 'B', 2});
        com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties targetGcm =
                new com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties();
        targetGcm.setPassword(PASSWORD);
        targetGcm.setAlgorithm("AES-256-GCM");
        targetGcm.setKeyObtentionIterations("1000");
        assertThat(new com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder(targetGcm, "jasypt.test")
                .build()
                .decrypt(encrypted.get(0))).isEqualTo("pbe-to-gcm-secret");

        // 2) Explicit historical PBE algorithm (e.g. PBEWITHHMACSHA256ANDAES_256) is preserved by configureFrom6
        org.springframework.core.env.StandardEnvironment env = new org.springframework.core.env.StandardEnvironment();
        env.getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("explicitPbe",
                java.util.Map.of(
                        "jasypt.encryptor.password", PASSWORD,
                        "jasypt.encryptor.algorithm", "PBEWITHHMACSHA256ANDAES_256")));
        com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties resolved =
                com.ulisesbocchio.jasyptmavenplugin.encrypt.UpgradePresets.forMajorVersion(6, env);
        assertThat(resolved.getAlgorithm()).isEqualTo("PBEWITHHMACSHA256ANDAES_256");
    }

    @Test
    void failsForAnUnknownMajorVersion() throws Exception {
        Path file = file("application.properties", "password=ENC(" + version2Encryptor.encrypt("s3cret") + ")\n");
        String before = contents(file);

        assertThatThrownBy(() -> execute(set(set(new UpgradeMojo(), "path", location(file)), "oldMajorVersion", 1)))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("Unrecognised major version 1");
        assertThat(contents(file)).isEqualTo(before);
    }
}
