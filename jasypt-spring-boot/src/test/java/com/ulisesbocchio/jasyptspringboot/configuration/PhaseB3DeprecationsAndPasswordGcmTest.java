package com.ulisesbocchio.jasyptspringboot.configuration;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.ulisesbocchio.jasyptspringboot.annotation.ConditionalOnMissingBean;
import com.ulisesbocchio.jasyptspringboot.condition.OnMissingBeanCondition;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricByteEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.ConfigurableEnvironment;

import java.lang.reflect.AnnotatedElement;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhaseB3DeprecationsAndPasswordGcmTest {

    @Test
    void scheduledForRemovalDeprecationsAreAnnotatedFor62() throws Exception {
        assertDeprecatedForRemoval(EncryptablePropertyResolverConfiguration.class
                .getMethod("envCopy", ConfigurableEnvironment.class));
        assertDeprecatedForRemoval(EncryptablePropertyResolverConfiguration.class
                .getMethod("configProps", ConfigurableEnvironment.class));
        assertDeprecatedForRemoval(ConditionalOnMissingBean.class);
        assertDeprecatedForRemoval(OnMissingBeanCondition.class);
        assertDeprecatedForRemoval(BootstrapSpringApplicationListener.class
                .getMethod("getApplicationEnvironmentPreparedEvent"));
        assertDeprecatedForRemoval(SimpleGCMStringEncryptor.class
                .getConstructor(SimpleAsymmetricByteEncryptor.class));
        assertDeprecatedForRemoval(JasyptEncryptorConfigurationProperties.class
                .getMethod("applyDefaultsBeforeVersion5"));
    }

    @Test
    void optInPasswordGcmEncryptsWithJsb2AuthenticatedFormatAndInteroperatesWithSimpleGcm() {
        for (String alg : new String[]{"AES-256-GCM", "AES/GCM/NoPadding", "aes-256-gcm"}) {
            JasyptEncryptorConfigurationProperties props = new JasyptEncryptorConfigurationProperties();
            props.setPassword("gcm-optin-pass");
            props.setAlgorithm(alg);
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
        dual.setAlgorithm("AES-256-GCM");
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
        singleRead.setAlgorithm("AES-256-GCM");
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
        legacyProps.setKeyObtentionIterations("1000");
        String legacyPbeCiphertext = new StringEncryptorBuilder(legacyProps, "jasypt.encryptor")
                .build()
                .encrypt("legacy-pbe-secret");

        JasyptEncryptorConfigurationProperties dualProps = new JasyptEncryptorConfigurationProperties();
        dualProps.setPassword("dual-read-pass");
        dualProps.setAlgorithm("AES-256-GCM");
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
                .isInstanceOf(EncryptionOperationNotPossibleException.class)
                .hasMessageContaining("AES-GCM");

        // Reject GCM algorithm as legacy fallback target
        JasyptEncryptorConfigurationProperties badLegacy = new JasyptEncryptorConfigurationProperties();
        badLegacy.setPassword("dual-read-pass");
        badLegacy.setAlgorithm("AES-256-GCM");
        badLegacy.setPasswordGcmDualRead(true);
        badLegacy.setPasswordGcmLegacyAlgorithm("AES-256-GCM");
        assertThatThrownBy(() -> new StringEncryptorBuilder(badLegacy, "jasypt.encryptor").build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("password-gcm-legacy-algorithm");
    }

    @Test
    void startupAdvisoriesLogOncePerCategoryAndStaySilentWhenHardened() throws Exception {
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

            // Hardened settings emit zero 7.0 advisories
            JasyptEncryptorConfigurationProperties hardenedAsym = new JasyptEncryptorConfigurationProperties();
            hardenedAsym.setPublicKeyString(pubB64);
            hardenedAsym.setPrivateKeyString(privB64);
            hardenedAsym.setAsymmetricAlgorithm("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
            hardenedAsym.setAsymmetricHybrid(true);
            hardenedAsym.setAsymmetricStrictHybrid(true);
            hardenedAsym.setAsymmetricHybridAuthenticated(true);
            hardenedAsym.setAsymmetricMinKeyBits(2048);
            new StringEncryptorBuilder(hardenedAsym, "jasypt.encryptor").build();

            JasyptEncryptorConfigurationProperties hardenedPwd = new JasyptEncryptorConfigurationProperties();
            hardenedPwd.setPassword("hardened-pass");
            hardenedPwd.setAlgorithm("AES-256-GCM");
            new StringEncryptorBuilder(hardenedPwd, "jasypt.encryptor").build();

            assertThat(warnings(appender)).isEmpty();

            // Legacy defaults emit each advisory exactly ONCE across repeated builds
            JasyptEncryptorConfigurationProperties legacyAsym = new JasyptEncryptorConfigurationProperties();
            legacyAsym.setPublicKeyString(pubB64);
            legacyAsym.setPrivateKeyString(privB64);
            new StringEncryptorBuilder(legacyAsym, "jasypt.encryptor").build();
            new StringEncryptorBuilder(legacyAsym, "jasypt.encryptor").build();

            JasyptEncryptorConfigurationProperties legacyPbe = new JasyptEncryptorConfigurationProperties();
            legacyPbe.setPassword("legacy-pass");
            new StringEncryptorBuilder(legacyPbe, "jasypt.encryptor").build();
            new StringEncryptorBuilder(legacyPbe, "jasypt.encryptor").build();

            List<String> warns = warnings(appender);
            assertThat(warns.stream().filter(m -> m.contains("Asymmetric encryptor is running with 6.x compatibility defaults"))).hasSize(1);
            assertThat(warns.stream().filter(m -> m.contains("asymmetric-min-key-bits=0 is below 2048 bits"))).hasSize(1);
            assertThat(warns.stream().filter(m -> m.contains("Password-based encryption is using unauthenticated PBE"))).hasSize(1);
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

    private static void assertDeprecatedForRemoval(AnnotatedElement element) {
        Deprecated deprecated = element.getAnnotation(Deprecated.class);
        assertThat(deprecated).as("Expected @Deprecated on %s", element).isNotNull();
        assertThat(deprecated.since()).isEqualTo("6.2.0");
        assertThat(deprecated.forRemoval()).isTrue();
    }
}
