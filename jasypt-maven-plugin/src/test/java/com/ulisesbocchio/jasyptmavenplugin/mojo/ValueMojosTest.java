package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
import org.apache.maven.plugin.MojoExecutionException;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValueMojosTest extends MojoTestSupport {

    private final StringEncryptor encryptor = TestEncryptors.withPassword(PASSWORD);

    private static String lastLine(String log) {
        String[] lines = log.trim().split("\\R");
        return lines[lines.length - 1];
    }

    @Test
    void encryptValuePrintsTheEncryptedValue() throws Exception {
        String log = execute(set(new EncryptValueMojo(), "value", "valueToEncrypt"));

        assertThat(lastLine(log)).startsWith("ENC(").endsWith(")");
        List<String> encrypted = TestEncryptors.encryptedValues(lastLine(log));
        assertThat(encryptor.decrypt(encrypted.get(0))).isEqualTo("valueToEncrypt");
    }

    @Test
    void encryptValueAcceptsAValueWrappedInThePlaceholder() throws Exception {
        String log = execute(set(new EncryptValueMojo(), "value", "DEC(aaa)bbb)"));

        assertThat(encryptor.decrypt(TestEncryptors.encryptedValues(lastLine(log)).get(0))).isEqualTo("aaa)bbb");
    }

    @Test
    void encryptValuePreservesAValueWithOnlyThePrefix() throws Exception {
        String log = execute(set(new EncryptValueMojo(), "value", "DEC(abc"));

        assertThat(encryptor.decrypt(TestEncryptors.encryptedValues(lastLine(log)).get(0))).isEqualTo("DEC(abc");
    }

    @Test
    void encryptValueDecodesRawAndWrappedBase64Markers() throws Exception {
        for (String value : List.of("base64:YWFhKWJiYg==", "DEC(base64:YWFhKWJiYg==)")) {
            String log = execute(set(new EncryptValueMojo(), "value", value));
            assertThat(encryptor.decrypt(TestEncryptors.encryptedValues(lastLine(log)).get(0))).isEqualTo("aaa)bbb");
        }
    }

    @Test
    void encryptValueUsesTheConfiguredPrefixesAndSuffixes() throws Exception {
        EncryptValueMojo mojo = set(new EncryptValueMojo(), "value", "PLAIN[top secret]");
        set(mojo, "decryptPrefix", "PLAIN[");
        set(mojo, "decryptSuffix", "]");
        set(mojo, "encryptPrefix", "CIPHER{");
        set(mojo, "encryptSuffix", "}");

        String line = lastLine(execute(mojo));

        assertThat(line).startsWith("CIPHER{").endsWith("}");
        assertThat(encryptor.decrypt(line.substring("CIPHER{".length(), line.length() - 1))).isEqualTo("top secret");
    }

    @Test
    void decryptValuePrintsTheDecryptedValue() throws Exception {
        String wrapped = execute(set(new DecryptValueMojo(), "value", "ENC(" + encryptor.encrypt("s3cret one") + ")"));
        String raw = execute(set(new DecryptValueMojo(), "value", encryptor.encrypt("s3cret two")));

        assertThat(lastLine(wrapped)).isEqualTo("s3cret one");
        assertThat(lastLine(raw)).isEqualTo("s3cret two");
    }

    @Test
    void decryptValueDoesNotStripAnUnclosedPrefix() {
        assertThatThrownBy(() -> execute(set(new DecryptValueMojo(), "value", "ENC(")))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("Error Decrypting: could not decrypt")
                .hasMessageNotContaining("Range");
    }

    @Test
    void valueGoalsRoundTrip() throws Exception {
        String encrypted = lastLine(execute(set(new EncryptValueMojo(), "value", "round trip (value)")));

        assertThat(lastLine(execute(set(new DecryptValueMojo(), "value", encrypted)))).isEqualTo("round trip (value)");
    }

    @Test
    void valueGoalsFailWithoutAValue() {
        assertThatThrownBy(() -> execute(new EncryptValueMojo()))
                .isInstanceOf(MojoExecutionException.class).hasMessage("No jasypt.plugin.value property provided");
        assertThatThrownBy(() -> execute(new DecryptValueMojo()))
                .isInstanceOf(MojoExecutionException.class).hasMessage("No jasypt.plugin.value property provided");
    }

    @Test
    void decryptValueFailureSaysWhatToCheck() {
        String foreign = TestEncryptors.rejectedBy(TestEncryptors.withPassword(PASSWORD), TestEncryptors.withPassword("another-password"), "s3cret");

        assertThatThrownBy(() -> execute(set(new DecryptValueMojo(), "value", foreign)))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("Error Decrypting: could not decrypt")
                .hasMessageContaining("jasypt.encryptor.*");
    }
}
