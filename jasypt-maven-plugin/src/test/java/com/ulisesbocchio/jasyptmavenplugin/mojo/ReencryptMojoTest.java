package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor;
import org.apache.maven.plugin.MojoExecutionException;
import org.jasypt.encryption.StringEncryptor;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReencryptMojoTest extends MojoTestSupport {

    private static final String OLD_PASSWORD = "old-password";

    private final StringEncryptor oldEncryptor = TestEncryptors.withPassword(OLD_PASSWORD);
    private final StringEncryptor newEncryptor = TestEncryptors.withPassword(PASSWORD);

    private ReencryptMojo mojoFor(Path file) {
        return set(set(new ReencryptMojo(), "path", location(file)), "oldPassword", OLD_PASSWORD);
    }

    @Test
    void reencryptsWithTheNewConfiguration() throws Exception {
        String oldValue = oldEncryptor.encrypt("s3cret");
        Path file = file("application.properties", "user=demo\npassword=ENC(" + oldValue + ")\n");

        String log = execute(mojoFor(file));

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(contents(file)).isEqualTo("user=demo\npassword=ENC(" + encrypted.get(0) + ")\n");
        assertThat(encrypted.get(0)).isNotEqualTo(oldValue);
        assertThat(newEncryptor.decrypt(encrypted.get(0))).isEqualTo("s3cret");
        assertThat(log).contains("Re-encrypting file " + file);
    }

    @Test
    void decryptsWithTheOldAlgorithmSettings() throws Exception {
        systemProperty("jasypt.encryptor.password", OLD_PASSWORD);
        Path file = file("application.properties", "password=ENC(" + TestEncryptors.withVersion2Defaults(OLD_PASSWORD).encrypt("s3cret") + ")\n");
        ReencryptMojo mojo = mojoFor(file);
        set(mojo, "oldAlgorithm", "PBEWithMD5AndDES");
        set(mojo, "oldIvGeneratorClassname", "org.jasypt.iv.NoIvGenerator");
        set(mojo, "oldKeyObtentionIterations", "1000");

        execute(mojo);

        assertThat(oldEncryptor.decrypt(TestEncryptors.encryptedValues(contents(file)).get(0))).isEqualTo("s3cret");
    }

    @Test
    void keepsValuesThatContainTheSuffixIntact() throws Exception {
        Path file = file("application.yml", "password: ENC(" + oldEncryptor.encrypt("aaa)bbb") + ")\n"
                + "tokens: [ENC(" + oldEncryptor.encrypt("a)1") + "), ENC(" + oldEncryptor.encrypt("b)2") + ")]\n");

        execute(mojoFor(file));

        String written = contents(file);
        assertThat(TestEncryptors.encryptedValues(written)).extracting(newEncryptor::decrypt).containsExactly("aaa)bbb", "a)1", "b)2");
        assertThat(written).matches("password: ENC\\([^)]*\\)\ntokens: \\[ENC\\([^)]*\\), ENC\\([^)]*\\)]\n");
    }

    @Test
    void alsoEncryptsValuesThatAreNotEncryptedYet() throws Exception {
        Path file = file("application.properties", "a=ENC(" + oldEncryptor.encrypt("one") + ")\nb=DEC(two)\n");

        execute(mojoFor(file));

        String written = contents(file);
        assertThat(written).doesNotContain("DEC(");
        assertThat(TestEncryptors.encryptedValues(written)).extracting(newEncryptor::decrypt).containsExactly("one", "two");
    }

    @Test
    void failsAndLeavesTheFileAloneWhenTheOldConfigurationDoesNotDecrypt() throws Exception {
        Path file = file("application.properties", "a=ENC(" + TestEncryptors.rejectedBy(oldEncryptor, newEncryptor, "one") + ")\n");
        String before = contents(file);

        assertThatThrownBy(() -> execute(mojoFor(file)))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("Error Re-encrypting: could not decrypt");
        assertThat(contents(file)).isEqualTo(before);
    }

    @Test
    void failsWithoutAnOldConfiguration() throws Exception {
        Path file = file("application.properties", "a=ENC(" + oldEncryptor.encrypt("one") + ")\n");

        assertThatThrownBy(() -> execute(set(new ReencryptMojo(), "path", location(file))))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("jasypt.plugin.old.password");
    }

    @Test
    void doesNotRewriteAFileWithoutPlaceholders() throws Exception {
        Path file = file("application.properties", "user=demo\n");
        FileTime longAgo = FileTime.from(Instant.parse("2020-01-01T00:00:00Z"));
        Files.setLastModifiedTime(file, longAgo);

        String log = execute(mojoFor(file));

        assertThat(Files.getLastModifiedTime(file)).isEqualTo(longAgo);
        assertThat(log).contains("not changed");
    }

    @Test
    void reencryptsFromOldGcmConfigurationToNewConfiguration() throws Exception {
        SimpleGCMConfig gcmConfig = new SimpleGCMConfig();
        gcmConfig.setSecretKeyPassword("old-gcm-password");
        gcmConfig.setSecretKeyIterations(1000);
        StringEncryptor oldGcm = new SimpleGCMStringEncryptor(gcmConfig);
        Path file = file("application.properties", "password=ENC(" + oldGcm.encrypt("gcm-secret") + ")\n");

        ReencryptMojo mojo = set(new ReencryptMojo(), "path", location(file));
        set(mojo, "oldGcmSecretKeyPassword", "old-gcm-password");
        set(mojo, "oldKeyObtentionIterations", "1000");

        execute(mojo);

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(encrypted).hasSize(1);
        assertThat(newEncryptor.decrypt(encrypted.get(0))).isEqualTo("gcm-secret");
    }
}
