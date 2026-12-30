package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
import org.apache.maven.plugin.MojoExecutionException;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DecryptMojoTest extends MojoTestSupport {

    private final StringEncryptor encryptor = TestEncryptors.withPassword(PASSWORD);

    @Test
    void printsTheDecryptedFileAndDoesNotModifyIt() throws Exception {
        Path file = file("application.properties", "user=demo\npassword=ENC(" + encryptor.encrypt("s3cret") + ")\nother=ENC(" + encryptor.encrypt("aaa)bbb") + ")\n");
        String before = contents(file);

        String log = execute(set(new DecryptMojo(), "path", location(file)));

        assertThat(log).contains("Decrypting file " + file).contains("\nuser=demo\npassword=DEC(s3cret)\nother=DEC(aaa)bbb)\n");
        assertThat(contents(file)).isEqualTo(before);
    }

    @Test
    void usesTheConfiguredPrefixesAndSuffixes() throws Exception {
        Path file = file("application.yml", "password: CIPHER{" + encryptor.encrypt("s3cret") + "}\n");
        DecryptMojo mojo = set(new DecryptMojo(), "path", location(file));
        set(mojo, "decryptPrefix", "PLAIN[");
        set(mojo, "decryptSuffix", "]");
        set(mojo, "encryptPrefix", "CIPHER{");
        set(mojo, "encryptSuffix", "}");

        assertThat(execute(mojo)).contains("\npassword: PLAIN[s3cret]\n");
    }

    /**
     * https://github.com/ulisesbocchio/jasypt-spring-boot/issues/348
     */
    @Test
    void failureOmitsCiphertextAndSaysWhatToCheck() throws Exception {
        String foreign = TestEncryptors.rejectedBy(TestEncryptors.withPassword(PASSWORD), TestEncryptors.withPassword("another-password"), "s3cret");
        Path file = file("application.properties", "password=ENC(" + foreign + ")\n");

        assertThatThrownBy(() -> execute(set(new DecryptMojo(), "path", location(file))))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("Error Decrypting: could not decrypt")
                .hasMessageNotContaining(foreign.substring(0, 40))
                .hasMessageContaining("password")
                .hasMessageContaining("algorithm");
    }
}
