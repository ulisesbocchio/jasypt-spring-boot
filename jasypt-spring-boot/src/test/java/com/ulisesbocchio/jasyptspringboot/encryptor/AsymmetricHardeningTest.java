package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography;
import com.ulisesbocchio.jasyptspringboot.util.KeyResourceLocations;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AsymmetricHardeningTest {

    private static KeyPair keys2048;
    private static KeyPair otherKeys2048;
    private static KeyPair keys1024;

    @BeforeAll
    static void generateKeys() throws Exception {
        KeyPairGenerator gen2048 = KeyPairGenerator.getInstance("RSA");
        gen2048.initialize(2048);
        keys2048 = gen2048.generateKeyPair();
        otherKeys2048 = gen2048.generateKeyPair();

        KeyPairGenerator gen1024 = KeyPairGenerator.getInstance("RSA");
        gen1024.initialize(1024);
        keys1024 = gen1024.generateKeyPair();
    }

    @Test
    void normalizesInvalidBase64TamperedAndWrongKeyErrorsToEncryptionOperationNotPossible() {
        SimpleAsymmetricStringEncryptor encryptor = new SimpleAsymmetricStringEncryptor(config(keys2048, true, false, false, 0));
        SimpleAsymmetricStringEncryptor wrongKey = new SimpleAsymmetricStringEncryptor(config(otherKeys2048, true, false, false, 0));

        String ciphertext = encryptor.encrypt("synthetic-secret");
        assertThat(encryptor.decrypt(ciphertext)).isEqualTo("synthetic-secret");

        assertThatThrownBy(() -> encryptor.decrypt("not!valid!base64"))
                .isInstanceOf(EncryptionOperationNotPossibleException.class);
        assertThatThrownBy(() -> encryptor.decrypt(null))
                .isInstanceOf(EncryptionOperationNotPossibleException.class);
        assertThatThrownBy(() -> wrongKey.decrypt(ciphertext))
                .isInstanceOf(EncryptionOperationNotPossibleException.class);
        assertThatThrownBy(() -> encryptor.decrypt(Base64.getEncoder().encodeToString(new byte[]{1, 2, 3})))
                .isInstanceOf(EncryptionOperationNotPossibleException.class);
    }

    @Test
    void optInStrictHybridRejectsFormatDowngradeAndUpgrade() {
        SimpleAsymmetricStringEncryptor rawWriter = new SimpleAsymmetricStringEncryptor(config(keys2048, false, false, false, 0));
        SimpleAsymmetricStringEncryptor hybridWriter = new SimpleAsymmetricStringEncryptor(config(keys2048, true, false, false, 0));

        String rawCiphertext = rawWriter.encrypt("raw-secret");
        String hybridCiphertext = hybridWriter.encrypt("hybrid-secret");

        // Default (strictHybrid=false) preserves 6.x compatibility.
        assertThat(hybridWriter.decrypt(rawCiphertext)).isEqualTo("raw-secret");

        // Opt-in strictHybrid=true enforces matching mode.
        SimpleAsymmetricStringEncryptor strictHybrid = new SimpleAsymmetricStringEncryptor(config(keys2048, true, true, false, 0));
        assertThat(strictHybrid.decrypt(hybridCiphertext)).isEqualTo("hybrid-secret");
        assertThatThrownBy(() -> strictHybrid.decrypt(rawCiphertext))
                .isInstanceOf(EncryptionOperationNotPossibleException.class);

        SimpleAsymmetricStringEncryptor strictRaw = new SimpleAsymmetricStringEncryptor(config(keys2048, false, true, false, 0));
        assertThat(strictRaw.decrypt(rawCiphertext)).isEqualTo("raw-secret");
        assertThatThrownBy(() -> strictRaw.decrypt(hybridCiphertext))
                .isInstanceOf(EncryptionOperationNotPossibleException.class);
    }

    @Test
    void optInAuthenticatedHybridV2UsesAadAndDetectsHeaderTampering() {
        SimpleAsymmetricConfig v2Config = config(keys2048, true, true, true, 2048);
        v2Config.setAlgorithm("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        SimpleAsymmetricStringEncryptor encryptor = new SimpleAsymmetricStringEncryptor(v2Config);

        String longMessage = "secret-fragment-".repeat(40);
        String ciphertext = encryptor.encrypt(longMessage);
        assertThat(encryptor.decrypt(ciphertext)).isEqualTo(longMessage);

        // Tampering with the envelope header (covered by AAD) must fail decryption.
        byte[] bytes = Base64.getDecoder().decode(ciphertext);
        assertThat(new String(bytes, 0, 18, StandardCharsets.US_ASCII)).isEqualTo("JASYPT-HYBRID-GCM2");
        byte[] tampered = bytes.clone();
        tampered[tampered.length - 1] ^= 0x01;
        assertThatThrownBy(() -> encryptor.decrypt(Base64.getEncoder().encodeToString(tampered)))
                .isInstanceOf(EncryptionOperationNotPossibleException.class);
    }

    @Test
    void optInMinKeyBitsRejectsSmallRsaKeys() {
        SimpleAsymmetricStringEncryptor encryptor = new SimpleAsymmetricStringEncryptor(config(keys1024, true, false, false, 2048));
        assertThatThrownBy(() -> encryptor.encrypt("secret"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("below the configured minimum of 2048 bits");
    }

    @Test
    void stringEncryptorBuilderWiresOptInAsymmetricHardeningProperties() {
        JasyptEncryptorConfigurationProperties props = new JasyptEncryptorConfigurationProperties();
        props.setPublicKeyString(Base64.getEncoder().encodeToString(keys2048.getPublic().getEncoded()));
        props.setPrivateKeyString(Base64.getEncoder().encodeToString(keys2048.getPrivate().getEncoded()));
        props.setPublicKeyFormat(AsymmetricCryptography.KeyFormat.DER);
        props.setPrivateKeyFormat(AsymmetricCryptography.KeyFormat.DER);
        props.setAsymmetricAlgorithm("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        props.setAsymmetricHybrid(true);
        props.setAsymmetricStrictHybrid(true);
        props.setAsymmetricHybridAuthenticated(true);
        props.setAsymmetricMinKeyBits(2048);

        StringEncryptor encryptor = new StringEncryptorBuilder(props, "jasypt.encryptor").build();
        String ciphertext = encryptor.encrypt("builder-secret");
        assertThat(encryptor.decrypt(ciphertext)).isEqualTo("builder-secret");
    }

    @Test
    void rejectsRemoteKeyResourceSchemesWhileAllowingLocalLocations() {
        DefaultResourceLoader loader = new DefaultResourceLoader();
        for (String disallowed : new String[]{
                "http://example.com/key.pem",
                "https://example.com/key.pem",
                "ftp://example.com/key.pem",
                "jar:file:/tmp/a.jar!/key.pem",
                "HTTP://EXAMPLE.COM/key.pem",
                "file://example.com/key.pem",
                "FILE://EXAMPLE.COM/key.pem",
                "file://user@localhost/key.pem",
                ":missing-scheme",
                "   "
        }) {
            assertThatThrownBy(() -> KeyResourceLocations.load(loader, disallowed))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        assertThat(KeyResourceLocations.load(loader, "classpath:private_key.pem")).isNotNull();
        assertThat(KeyResourceLocations.load(loader, "file:/tmp/key.pem")).isNotNull();
        assertThat(KeyResourceLocations.load(loader, "file:///tmp/key.pem")).isNotNull();
        assertThat(KeyResourceLocations.load(loader, "file://localhost/tmp/key.pem")).isNotNull();
        assertThat(KeyResourceLocations.load(loader, "private_key.pem")).isNotNull();
        assertThat(KeyResourceLocations.load(loader, "C:/keys/key.pem")).isNotNull();

        SimpleAsymmetricConfig asymmetricConfig = new SimpleAsymmetricConfig();
        asymmetricConfig.setPrivateKeyLocation("http://example.com/private.pem");
        assertThatThrownBy(asymmetricConfig::loadPrivateKeyResource)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported key resource location scheme");

        SimpleGCMConfig gcmConfig = new SimpleGCMConfig();
        gcmConfig.setSecretKeyLocation("https://example.com/secret.b64");
        assertThatThrownBy(gcmConfig::loadSecretKeyResource)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported key resource location scheme");
    }

    private static SimpleAsymmetricConfig config(KeyPair pair, boolean hybrid, boolean strictHybrid, boolean authenticated, int minKeyBits) {
        SimpleAsymmetricConfig config = new SimpleAsymmetricConfig();
        config.setPublicKey(Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        config.setPrivateKey(Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()));
        config.setKeyFormat(AsymmetricCryptography.KeyFormat.DER);
        config.setHybrid(hybrid);
        config.setStrictHybrid(strictHybrid);
        config.setHybridAuthenticatedEnvelope(authenticated);
        config.setMinKeyBits(minKeyBits);
        return config;
    }
}
