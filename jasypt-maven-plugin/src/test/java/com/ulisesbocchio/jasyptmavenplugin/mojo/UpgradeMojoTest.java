package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.apache.maven.plugin.MojoExecutionException;
import org.jasypt.encryption.StringEncryptor;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UpgradeMojoTest extends MojoTestSupport {

    private final StringEncryptor version2Encryptor = TestEncryptors.withVersion2Defaults(PASSWORD);
    private final StringEncryptor currentEncryptor = TestEncryptors.withPassword(PASSWORD);

    /**
     * Written by version 4.0.4 with only <code>jasypt.encryptor.gcm-secret-key-password</code> set: 1000 iterations
     * and an all-zero salt, neither stored in the value.
     */
    private static final String GCM_PASSWORD = "legacy-password";
    private static final String GCM_PLAIN_TEXT = "legacy secret value";
    private static final String GCM_VALUE_BEFORE_VERSION_5 = "V26nDXH0fKdc5JSeQB1PTEHjiwrwFZZwFr/35mDjjaGTzH1LODRejLxw0UMPBZg=";

    /** What <code>jasypt.encryptor.password</code> alone meant before version 5, when given 1000 iterations. */
    private static StringEncryptor withIterations(String password, int iterations) {
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        properties.setPassword(password);
        properties.setKeyObtentionIterations(String.valueOf(iterations));
        return new StringEncryptorBuilder(properties, "jasypt.encryptor").build();
    }

    private static StringEncryptor currentGcmEncryptor() {
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        properties.setGcmSecretKeyPassword(GCM_PASSWORD);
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
        String oldValue = withIterations(PASSWORD, 1000).encrypt("s3cret");
        Path file = file("application.properties", "user=demo\npassword=ENC(" + oldValue + ")\n");
        assertThatThrownBy(() -> currentEncryptor.decrypt(oldValue)).isNotNull();

        execute(set(new UpgradeMojo(), "path", location(file)));

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(contents(file)).isEqualTo("user=demo\npassword=ENC(" + encrypted.get(0) + ")\n");
        assertThat(encrypted.get(0)).isNotEqualTo(oldValue);
        assertThat(currentEncryptor.decrypt(encrypted.get(0))).isEqualTo("s3cret");
    }

    @Test
    void reencryptsValuesOfVersion3TheSameWay() throws Exception {
        String oldValue = withIterations(PASSWORD, 1000).encrypt("s3cret");
        Path file = file("application.properties", "password=ENC(" + oldValue + ")\n");

        execute(set(set(new UpgradeMojo(), "path", location(file)), "oldMajorVersion", 3));

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(currentEncryptor.decrypt(encrypted.get(0))).isEqualTo("s3cret");
    }

    @Test
    void reencryptsAesGcmPasswordValuesWrittenBeforeVersion5() throws Exception {
        systemProperty("jasypt.encryptor.password", null);
        systemProperty("jasypt.encryptor.gcm-secret-key-password", GCM_PASSWORD);
        Path file = file("application.properties", "password=ENC(" + GCM_VALUE_BEFORE_VERSION_5 + ")\n");
        StringEncryptor current = currentGcmEncryptor();
        assertThatThrownBy(() -> current.decrypt(GCM_VALUE_BEFORE_VERSION_5)).isNotNull();

        execute(set(new UpgradeMojo(), "path", location(file)));

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(encrypted.get(0)).startsWith("SlNCA");
        assertThat(current.decrypt(encrypted.get(0))).isEqualTo(GCM_PLAIN_TEXT);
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
