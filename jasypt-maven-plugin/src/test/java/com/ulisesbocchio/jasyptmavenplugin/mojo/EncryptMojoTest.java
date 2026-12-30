package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
import org.apache.maven.plugin.MojoExecutionException;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EncryptMojoTest extends MojoTestSupport {

    private final StringEncryptor encryptor = TestEncryptors.withPassword(PASSWORD);

    private EncryptMojo mojoFor(Path file) {
        return set(new EncryptMojo(), "path", location(file));
    }

    @Test
    void encryptsThePlaceholdersInTheFile() throws Exception {
        Path file = file("application.properties", "# settings\nuser=demo\npassword=DEC(s3cret)\napi.key=DEC(key with spaces)\nplain=(value)\n");

        String log = execute(mojoFor(file));

        String written = contents(file);
        List<String> encrypted = TestEncryptors.encryptedValues(written);
        assertThat(encrypted).hasSize(2);
        assertThat(encryptor.decrypt(encrypted.get(0))).isEqualTo("s3cret");
        assertThat(encryptor.decrypt(encrypted.get(1))).isEqualTo("key with spaces");
        assertThat(written).isEqualTo("# settings\nuser=demo\npassword=ENC(" + encrypted.get(0) + ")\napi.key=ENC(" + encrypted.get(1) + ")\nplain=(value)\n");
        assertThat(log).contains("Encrypting file " + file);
    }

    @Test
    void encryptsYaml() throws Exception {
        Path file = file("application.yml", "mail:\n  username: DEC(name@example.org)\n  password: \"DEC(my-password)\"\ntokens: [DEC(alpha), DEC(beta)]\n");

        execute(mojoFor(file));

        String written = contents(file);
        assertThat(TestEncryptors.encryptedValues(written)).extracting(encryptor::decrypt)
                .containsExactly("name@example.org", "my-password", "alpha", "beta");
        assertThat(written).doesNotContain("DEC(").startsWith("mail:\n  username: ENC(").contains("  password: \"ENC(").contains("tokens: [ENC(");
    }

    @Test
    void malformedBase64Utf8LeavesTheEntireFileUntouched() throws Exception {
        String original = "first=DEC(valid)\npassword=DEC(base64:/w==)\n";
        Path file = file("application.properties", original);

        assertThatThrownBy(() -> execute(mojoFor(file)))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("Invalid base64 plaintext marker");
        assertThat(contents(file)).isEqualTo(original);
    }

    /**
     * As in version 4.0.4: a value ends at the first suffix, so what follows the placeholder is not touched, also
     * when it contains the suffix.
     */
    @Test
    void quotesCommentsAndTextAfterAPlaceholderAreKept() throws Exception {
        Path file = file("application.yml", "i: \"DEC(aaa)\" # note (x)\n"
                + "j: DEC(aaa) (see docs)\n"
                + "k: \"DEC(aaa)\"\n"
                + "l: \"DEC(aaa)\" # note\n");

        execute(mojoFor(file));

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(encrypted).hasSize(4).extracting(encryptor::decrypt).containsOnly("aaa");
        assertThat(contents(file)).isEqualTo("i: \"ENC(" + encrypted.get(0) + ")\" # note (x)\n"
                + "j: ENC(" + encrypted.get(1) + ") (see docs)\n"
                + "k: \"ENC(" + encrypted.get(2) + ")\"\n"
                + "l: \"ENC(" + encrypted.get(3) + ")\" # note\n");
    }

    /**
     * Not supported, see https://github.com/ulisesbocchio/jasypt-spring-boot/issues/324: a value that contains the
     * suffix is cut at the first suffix.
     */
    @Test
    void aValueThatContainsTheSuffixIsCutAtTheFirstSuffix() throws Exception {
        Path file = file("application.properties", "password=DEC(aaa)bbb)\n");

        execute(mojoFor(file));

        List<String> encrypted = TestEncryptors.encryptedValues(contents(file));
        assertThat(contents(file)).isEqualTo("password=ENC(" + encrypted.get(0) + ")bbb)\n");
        assertThat(encryptor.decrypt(encrypted.get(0))).isEqualTo("aaa");
    }

    /**
     * https://github.com/ulisesbocchio/jasypt-spring-boot/pull/354
     */
    @Test
    void doesNotRewriteAFileWithNothingToEncrypt() throws Exception {
        Path file = file("application.properties", "user=demo\npassword=ENC(" + encryptor.encrypt("s3cret") + ")\n");
        String before = contents(file);
        FileTime longAgo = FileTime.from(Instant.parse("2020-01-01T00:00:00Z"));
        Files.setLastModifiedTime(file, longAgo);

        String log = execute(mojoFor(file));

        assertThat(contents(file)).isEqualTo(before);
        assertThat(Files.getLastModifiedTime(file)).isEqualTo(longAgo);
        assertThat(log).contains("not changed");
    }

    @Test
    void usesTheConfiguredPrefixesAndSuffixes() throws Exception {
        Path file = file("application.properties", "a=PLAIN[top secret]\nb=DEC(untouched)\n");
        EncryptMojo mojo = mojoFor(file);
        set(mojo, "decryptPrefix", "PLAIN[");
        set(mojo, "decryptSuffix", "]");
        set(mojo, "encryptPrefix", "CIPHER{");
        set(mojo, "encryptSuffix", "}");

        execute(mojo);

        String written = contents(file);
        assertThat(written).startsWith("a=CIPHER{").endsWith("}\nb=DEC(untouched)\n");
        assertThat(encryptor.decrypt(written.substring("a=CIPHER{".length(), written.indexOf('}')))).isEqualTo("top secret");
    }

    @Test
    void failsWhenTheFileDoesNotExist() {
        EncryptMojo mojo = mojoFor(dir.resolve("missing.properties"));

        assertThatThrownBy(() -> execute(mojo))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("Error Encrypting")
                .hasMessageContaining("Unable to read file");
    }

    @Test
    void failsWhenNoEncryptorIsConfigured() throws Exception {
        systemProperty("jasypt.encryptor.password", null);
        Path file = file("application.properties", "password=DEC(s3cret)\n");

        assertThatThrownBy(() -> execute(mojoFor(file))).hasMessageContaining("jasypt.encryptor.password");
        assertThat(contents(file)).isEqualTo("password=DEC(s3cret)\n");
    }

    /**
     * https://github.com/ulisesbocchio/jasypt-spring-boot/pull/355
     */
    @Test
    void readsAndWritesUtf8WhenNoEncodingIsConfigured() throws Exception {
        Path file = file("application.properties", "# contraseña — 密码\ngreeting=DEC(grüß dich)\n");

        execute(mojoFor(file));

        String written = contents(file);
        assertThat(written).startsWith("# contraseña — 密码\ngreeting=ENC(");
        assertThat(encryptor.decrypt(TestEncryptors.encryptedValues(written).get(0))).isEqualTo("grüß dich");
    }

    @Test
    void readsAndWritesTheConfiguredEncoding() throws Exception {
        Path file = dir.resolve("application.properties");
        Files.write(file, "# contraseña\ngreeting=DEC(grüß dich)\n".getBytes(StandardCharsets.ISO_8859_1));

        execute(set(mojoFor(file), "encoding", "ISO-8859-1"));

        String written = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
        assertThat(written).startsWith("# contraseña\ngreeting=ENC(");
        assertThat(encryptor.decrypt(TestEncryptors.encryptedValues(written).get(0))).isEqualTo("grüß dich");
    }

    @Test
    void failsAndLeavesTheFileAloneWhenItIsNotInTheExpectedEncoding() throws Exception {
        Path file = dir.resolve("application.properties");
        byte[] latin1 = "# contraseña\ngreeting=DEC(grüß dich)\n".getBytes(StandardCharsets.ISO_8859_1);
        Files.write(file, latin1);

        assertThatThrownBy(() -> execute(mojoFor(file)))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("UTF-8")
                .hasMessageContaining("jasypt.plugin.encoding");
        assertThat(Files.readAllBytes(file)).isEqualTo(latin1);
    }

    @Test
    void failsForAnUnknownEncoding() throws Exception {
        Path file = file("application.properties", "password=DEC(s3cret)\n");

        assertThatThrownBy(() -> execute(set(mojoFor(file), "encoding", "no-such-encoding")))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("no-such-encoding");
        assertThat(contents(file)).isEqualTo("password=DEC(s3cret)\n");
    }
}
