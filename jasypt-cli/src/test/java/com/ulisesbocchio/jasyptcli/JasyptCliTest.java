package com.ulisesbocchio.jasyptcli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class JasyptCliTest {
    @TempDir
    Path tempDir;

    @Test
    void encryptsAndDecryptsValues() {
        ByteArrayOutputStream encryptedOutput = new ByteArrayOutputStream();
        int encryptExit = JasyptCli.run(new String[]{"encrypt-value", "--password", "test-password", "--value", "plain"},
                new PrintStream(encryptedOutput), System.err);

        String encrypted = encryptedOutput.toString(StandardCharsets.UTF_8).trim();
        assertThat(encryptExit).isZero();
        assertThat(encrypted).startsWith("ENC(").endsWith(")");

        ByteArrayOutputStream decryptedOutput = new ByteArrayOutputStream();
        int decryptExit = JasyptCli.run(new String[]{"decrypt-value", "--password", "test-password", "--value", encrypted},
                new PrintStream(decryptedOutput), System.err);

        assertThat(decryptExit).isZero();
        assertThat(decryptedOutput.toString(StandardCharsets.UTF_8).trim()).isEqualTo("plain");
    }

    @Test
    void encryptsFileInPlaceAndPrintsDecryptedFile() throws Exception {
        Path file = tempDir.resolve("application.properties");
        Files.writeString(file, "secret=DEC(plain)\n", StandardCharsets.UTF_8);

        int encryptExit = JasyptCli.run(new String[]{"encrypt", "--password", "test-password", "--file", file.toString()},
                System.out, System.err);

        assertThat(encryptExit).isZero();
        String encrypted = Files.readString(file);
        assertThat(encrypted).startsWith("secret=ENC(").endsWith(")\n");

        ByteArrayOutputStream decryptedOutput = new ByteArrayOutputStream();
        int decryptExit = JasyptCli.run(new String[]{"decrypt", "--password", "test-password", "--file", file.toString()},
                new PrintStream(decryptedOutput), System.err);

        assertThat(decryptExit).isZero();
        assertThat(decryptedOutput.toString(StandardCharsets.UTF_8)).isEqualTo("secret=DEC(plain)\n");
    }

    @Test
    void reencryptsFileWithNewPassword() throws Exception {
        Path file = tempDir.resolve("application.properties");
        Files.writeString(file, "secret=DEC(plain)\n", StandardCharsets.UTF_8);

        JasyptCli.run(new String[]{"encrypt", "--password", "old-password", "--file", file.toString()},
                System.out, System.err);
        String before = Files.readString(file);

        int exitCode = JasyptCli.run(new String[]{
                        "reencrypt", "--password", "new-password", "--old-password", "old-password",
                        "--file", file.toString()
                },
                System.out, System.err);

        assertThat(exitCode).isZero();
        assertThat(Files.readString(file)).isNotEqualTo(before);

        ByteArrayOutputStream decryptedOutput = new ByteArrayOutputStream();
        JasyptCli.run(new String[]{"decrypt", "--password", "new-password", "--file", file.toString()},
                new PrintStream(decryptedOutput), System.err);
        assertThat(decryptedOutput.toString(StandardCharsets.UTF_8)).isEqualTo("secret=DEC(plain)\n");
    }

    @Test
    void printsUsageWhenHelpIsTheFirstArgument() {
        for (String helpOption : new String[]{"-h", "--help"}) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();

            int exitCode = JasyptCli.run(new String[]{helpOption},
                    new PrintStream(output), System.err);

            assertThat(exitCode).isZero();
            assertThat(output.toString(StandardCharsets.UTF_8))
                    .startsWith("Usage: java -jar jasypt-cli.jar");
        }
    }
}
