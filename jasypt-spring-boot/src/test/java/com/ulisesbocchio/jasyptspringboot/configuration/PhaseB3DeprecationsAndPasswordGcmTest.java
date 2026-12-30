package com.ulisesbocchio.jasyptspringboot.configuration;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricByteEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.ConfigurableEnvironment;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhaseB3DeprecationsAndPasswordGcmTest {

    @Test
    void version62DeprecationsAreRemovedInVersion7() {
        assertThatThrownBy(() -> EncryptablePropertyResolverConfiguration.class
                .getMethod("envCopy", ConfigurableEnvironment.class))
                .isInstanceOf(NoSuchMethodException.class);
        assertThatThrownBy(() -> EncryptablePropertyResolverConfiguration.class
                .getMethod("configProps", ConfigurableEnvironment.class))
                .isInstanceOf(NoSuchMethodException.class);
        assertThatThrownBy(() -> Class.forName("com.ulisesbocchio.jasyptspringboot.annotation.ConditionalOnMissingBean"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.ulisesbocchio.jasyptspringboot.condition.OnMissingBeanCondition"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> BootstrapSpringApplicationListener.class
                .getMethod("getApplicationEnvironmentPreparedEvent"))
                .isInstanceOf(NoSuchMethodException.class);
        assertThatThrownBy(() -> SimpleGCMStringEncryptor.class
                .getConstructor(SimpleAsymmetricByteEncryptor.class))
                .isInstanceOf(NoSuchMethodException.class);
        assertThatThrownBy(() -> JasyptEncryptorConfigurationProperties.class
                .getMethod("applyDefaultsBeforeVersion5"))
                .isInstanceOf(NoSuchMethodException.class);
    }

    @Test
    void defaultPasswordModeUsesJsb2AuthenticatedAesGcmAndInteroperatesWithSimpleGcm() {
        for (String alg : new String[]{null, "AES-256-GCM", "AES/GCM/NoPadding", "aes-256-gcm"}) {
            JasyptEncryptorConfigurationProperties props = new JasyptEncryptorConfigurationProperties();
            props.setPassword("gcm-optin-pass");
            if (alg != null) {
                props.setAlgorithm(alg);
            }
            props.setKeyObtentionIterations("1000");

            StringEncryptor encryptor = new StringEncryptorBuilder(props, "jasypt.encryptor").build();
            String encrypted = encryptor.encrypt("authenticated-secret");

            byte[] raw = Base64.getDecoder().decode(encrypted);
            assertThat(raw).startsWith(new byte[]{'J', 'S', 'B', 2});
            assertThat(encryptor.decrypt(encrypted)).isEqualTo("authenticated-secret");

            // Whitespace/newline-wrapped Base64 must decrypt identically even when dual-read is disabled
            String wrapped = "  " + encrypted.substring(0, 12) + "\r\n\t" + encrypted.substring(12) + "\n";
            assertThat(encryptor.decrypt(wrapped)).isEqualTo("authenticated-secret");

            SimpleGCMConfig gcmConfig = new SimpleGCMConfig();
            gcmConfig.setSecretKeyPassword("gcm-optin-pass");
            gcmConfig.setSecretKeyIterations(1000);
            assertThat(new SimpleGCMStringEncryptor(gcmConfig).decrypt(encrypted)).isEqualTo("authenticated-secret");
        }
    }

    @Test
    void dualReadMigratesFromNoIvLegacyPbeWithoutBreakingGcmWrites() {
        JasyptEncryptorConfigurationProperties oldPbe = new JasyptEncryptorConfigurationProperties();
        oldPbe.setPassword("des-migration-pass");
        oldPbe.setAlgorithm("PBEWithMD5AndDES");
        oldPbe.setKeyObtentionIterations("1000");
        oldPbe.setIvGeneratorClassname("org.jasypt.iv.NoIvGenerator");
        String legacyDesCiphertext = new StringEncryptorBuilder(oldPbe, "jasypt.encryptor")
                .build()
                .encrypt("legacy-des-secret");

        JasyptEncryptorConfigurationProperties dual = new JasyptEncryptorConfigurationProperties();
        dual.setPassword("des-migration-pass");
        dual.setKeyObtentionIterations("1000");
        dual.setIvGeneratorClassname("org.jasypt.iv.NoIvGenerator");
        dual.setPasswordGcmDualRead(true);
        dual.setPasswordGcmLegacyAlgorithm("PBEWithMD5AndDES");

        StringEncryptor encryptor = new StringEncryptorBuilder(dual, "jasypt.encryptor").build();
        assertThat(encryptor.decrypt(legacyDesCiphertext)).isEqualTo("legacy-des-secret");
        String gcmOut = encryptor.encrypt("new-authenticated-secret");
        assertThat(Base64.getDecoder().decode(gcmOut)).startsWith(new byte[]{'J', 'S', 'B', 2});
        assertThat(encryptor.decrypt(gcmOut)).isEqualTo("new-authenticated-secret");

        // Single-read password GCM also substitutes SecureRandomIvGenerator if a stale NoIvGenerator remains configured
        JasyptEncryptorConfigurationProperties singleRead = new JasyptEncryptorConfigurationProperties();
        singleRead.setPassword("des-migration-pass");
        singleRead.setKeyObtentionIterations("1000");
        singleRead.setIvGeneratorClassname("org.jasypt.iv.NoIvGenerator");
        singleRead.setPasswordGcmDualRead(false);
        StringEncryptor singleEncryptor = new StringEncryptorBuilder(singleRead, "jasypt.encryptor").build();
        assertThat(singleEncryptor.decrypt(singleEncryptor.encrypt("single-read-secret"))).isEqualTo("single-read-secret");
    }

    @Test
    void dualReadPasswordGcmWritesJsb2ReadsLegacyPbeAndNeverDowngradesTamperedGcm() {
        JasyptEncryptorConfigurationProperties legacyProps = new JasyptEncryptorConfigurationProperties();
        legacyProps.setPassword("dual-read-pass");
        legacyProps.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
        legacyProps.setKeyObtentionIterations("1000");
        String legacyPbeCiphertext = new StringEncryptorBuilder(legacyProps, "jasypt.encryptor")
                .build()
                .encrypt("legacy-pbe-secret");

        JasyptEncryptorConfigurationProperties dualProps = new JasyptEncryptorConfigurationProperties();
        dualProps.setPassword("dual-read-pass");
        dualProps.setKeyObtentionIterations("1000");
        dualProps.setPasswordGcmDualRead(true);
        StringEncryptor dual = new StringEncryptorBuilder(dualProps, "jasypt.encryptor").build();

        // Writes authenticated JSB\x02 AES-256-GCM
        String gcmCiphertext = dual.encrypt("new-gcm-secret");
        assertThat(Base64.getDecoder().decode(gcmCiphertext)).startsWith(new byte[]{'J', 'S', 'B', 2});
        assertThat(dual.decrypt(gcmCiphertext)).isEqualTo("new-gcm-secret");

        // Transparently decrypts legacy PBE-CBC value
        assertThat(dual.decrypt(legacyPbeCiphertext)).isEqualTo("legacy-pbe-secret");

        // Tampered JSB\x02 ciphertext MUST fail authentication and NEVER fall back to PBE
        byte[] tamperedBytes = Base64.getDecoder().decode(gcmCiphertext);
        tamperedBytes[tamperedBytes.length - 1] ^= 0x01;
        String tampered = Base64.getEncoder().encodeToString(tamperedBytes);
        assertThatThrownBy(() -> dual.decrypt(tampered))
                .isInstanceOf(EncryptionException.class)
                .hasMessageContaining("AES-GCM");

        // Reject GCM algorithm as legacy fallback target
        JasyptEncryptorConfigurationProperties badLegacy = new JasyptEncryptorConfigurationProperties();
        badLegacy.setPassword("dual-read-pass");
        badLegacy.setPasswordGcmDualRead(true);
        badLegacy.setPasswordGcmLegacyAlgorithm("AES-256-GCM");
        assertThatThrownBy(() -> new StringEncryptorBuilder(badLegacy, "jasypt.encryptor").build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("password-gcm-legacy-algorithm");
    }

    @Test
    void startupAdvisoriesStaySilentOnVersion7DefaultsAndWarnOnceOnWeakOverrides() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(StringEncryptorBuilder.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            StringEncryptorBuilder.resetAdvisoriesForTesting();

            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            KeyPair keys = gen.generateKeyPair();
            String pubB64 = Base64.getEncoder().encodeToString(keys.getPublic().getEncoded());
            String privB64 = Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded());

            // 7.0 defaults emit ZERO advisories
            JasyptEncryptorConfigurationProperties defaultAsym = new JasyptEncryptorConfigurationProperties();
            defaultAsym.setPublicKeyString(pubB64);
            defaultAsym.setPrivateKeyString(privB64);
            new StringEncryptorBuilder(defaultAsym, "jasypt.encryptor").build();

            JasyptEncryptorConfigurationProperties defaultPwd = new JasyptEncryptorConfigurationProperties();
            defaultPwd.setPassword("hardened-pass");
            new StringEncryptorBuilder(defaultPwd, "jasypt.encryptor").build();

            assertThat(warnings(appender)).isEmpty();

            // Explicit legacy overrides emit each advisory exactly ONCE across repeated builds
            JasyptEncryptorConfigurationProperties legacyAsym = new JasyptEncryptorConfigurationProperties();
            legacyAsym.setPublicKeyString(pubB64);
            legacyAsym.setPrivateKeyString(privB64);
            legacyAsym.applyDefaultsBeforeVersion7();
            new StringEncryptorBuilder(legacyAsym, "jasypt.encryptor").build();
            new StringEncryptorBuilder(legacyAsym, "jasypt.encryptor").build();

            JasyptEncryptorConfigurationProperties legacyPbe = new JasyptEncryptorConfigurationProperties();
            legacyPbe.setPassword("legacy-pass");
            legacyPbe.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
            new StringEncryptorBuilder(legacyPbe, "jasypt.encryptor").build();
            new StringEncryptorBuilder(legacyPbe, "jasypt.encryptor").build();

            List<String> warns = warnings(appender);
            assertThat(warns.stream().filter(m -> m.contains("Asymmetric encryptor is configured with weakened legacy settings"))).hasSize(1);
            assertThat(warns.stream().filter(m -> m.contains("asymmetric-min-key-bits=0 is below the recommended 2048-bit"))).hasSize(1);
            assertThat(warns.stream().filter(m -> m.contains("Password-based encryption is using legacy unauthenticated PBE"))).hasSize(1);
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private static List<String> warnings(ListAppender<ILoggingEvent> appender) {
        return appender.list.stream()
                .filter(e -> e.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }
}
