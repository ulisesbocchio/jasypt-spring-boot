package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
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
    void failsForAnUnknownMajorVersion() throws Exception {
        Path file = file("application.properties", "password=ENC(" + version2Encryptor.encrypt("s3cret") + ")\n");
        String before = contents(file);

        assertThatThrownBy(() -> execute(set(set(new UpgradeMojo(), "path", location(file)), "oldMajorVersion", 1)))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("Unrecognised major version 1");
        assertThat(contents(file)).isEqualTo(before);
    }
}
