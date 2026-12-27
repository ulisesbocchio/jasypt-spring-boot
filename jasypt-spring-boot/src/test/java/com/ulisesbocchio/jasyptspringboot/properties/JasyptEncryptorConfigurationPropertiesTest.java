package com.ulisesbocchio.jasyptspringboot.properties;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class JasyptEncryptorConfigurationPropertiesTest {

    @Test
    public void resetLoggingSystemDefaultsToTrue() {
        assertTrue(new JasyptEncryptorConfigurationProperties().isResetLoggingSystem());
        assertTrue(JasyptEncryptorConfigurationProperties.bindConfigProps(new MockEnvironment()).isResetLoggingSystem());
    }

    @Test
    public void randomGeneratorsUsePlatformSecureRandomByDefault() {
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();

        assertEquals("com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator",
                properties.getSaltGeneratorClassname());
        assertEquals("com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator",
                properties.getIvGeneratorClassname());
    }

    @Test
    public void resetLoggingSystemIsBoundAsBoolean() {
        assertFalse(bindResetLoggingSystem("jasypt.encryptor.reset-logging-system", "false"));
        assertFalse(bindResetLoggingSystem("jasypt.encryptor.reset-logging-system", "FALSE"));
        assertFalse(bindResetLoggingSystem("jasypt.encryptor.reset-logging-system", "off"));
        assertTrue(bindResetLoggingSystem("jasypt.encryptor.reset-logging-system", "true"));
    }

    @Test
    public void resetLoggingSystemAcceptsRelaxedNames() {
        assertFalse(bindResetLoggingSystem("jasypt.encryptor.resetLoggingSystem", "false"));
        assertFalse(bindResetLoggingSystem("jasypt.encryptor.reset_logging_system", "false"));
    }

    @Test
    public void resetLoggingSystemKeepsItsDefaultWhenTheValueIsNotABoolean() {
        assertTrue(bindResetLoggingSystem("jasypt.encryptor.reset-logging-system", "sometimes"));
    }

    @Test
    public void decryptEmbeddedDefaultsToFalse() {
        assertFalse(new JasyptEncryptorConfigurationProperties().getProperty().isDecryptEmbedded());
        assertFalse(JasyptEncryptorConfigurationProperties.bindConfigProps(new MockEnvironment()).getProperty().isDecryptEmbedded());
    }

    @Test
    public void decryptEmbeddedBindsBooleanAndRelaxedNames() {
        assertTrue(bindDecryptEmbedded("jasypt.encryptor.property.decrypt-embedded", "true"));
        assertTrue(bindDecryptEmbedded("jasypt.encryptor.property.decryptEmbedded", "true"));
        assertTrue(bindDecryptEmbedded("jasypt.encryptor.property.decrypt_embedded", "true"));
        assertFalse(bindDecryptEmbedded("jasypt.encryptor.property.decrypt-embedded", "false"));
    }

    private static boolean bindResetLoggingSystem(String name, String value) {
        MockEnvironment environment = new MockEnvironment().withProperty(name, value);
        return JasyptEncryptorConfigurationProperties.bindConfigProps(environment).isResetLoggingSystem();
    }

    private static boolean bindDecryptEmbedded(String name, String value) {
        MockEnvironment environment = new MockEnvironment().withProperty(name, value);
        return JasyptEncryptorConfigurationProperties.bindConfigProps(environment).getProperty().isDecryptEmbedded();
    }
}
