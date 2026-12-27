package com.ulisesbocchio.jasyptcli;

import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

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
    void usesEnvironmentVariableForCurrentPassword() {
        ByteArrayOutputStream encryptedOutput = new ByteArrayOutputStream();
        int encryptExit = run(new String[]{"encrypt-value", "--password-env", "CURRENT_SECRET", "--value", "plain"},
                encryptedOutput, new ByteArrayOutputStream(), Map.of("CURRENT_SECRET", "test-password"));

        String encrypted = encryptedOutput.toString(StandardCharsets.UTF_8).trim();
        ByteArrayOutputStream decryptedOutput = new ByteArrayOutputStream();
        int decryptExit = run(new String[]{"decrypt-value", "--password-env", "CURRENT_SECRET", "--value", encrypted},
                decryptedOutput, new ByteArrayOutputStream(), Map.of("CURRENT_SECRET", "test-password"));

        assertThat(encryptExit).isZero();
        assertThat(decryptExit).isZero();
        assertThat(decryptedOutput.toString(StandardCharsets.UTF_8).trim()).isEqualTo("plain");
    }

    @Test
    void environmentPasswordOverridesConfigurationFile() throws Exception {
        Path config = tempDir.resolve("password.properties");
        Files.writeString(config, "jasypt.encryptor.password=config-password\n", StandardCharsets.UTF_8);
        ByteArrayOutputStream encryptedOutput = new ByteArrayOutputStream();
        int encryptExit = run(new String[]{
                        "encrypt-value", "--config", config.toUri().toString(),
                        "--password-env", "CURRENT_SECRET", "--value", "plain"
                }, encryptedOutput, new ByteArrayOutputStream(), Map.of("CURRENT_SECRET", "selected-password"));

        assertThat(encryptExit).isZero();
        assertThat(decryptWithPassword(encryptedOutput, "selected-password")).isEqualTo("plain");
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void environmentPasswordOverridesSystemPropertyAndLegacyPasswordStillUsesDefaultPrecedence() {
        String key = "jasypt.encryptor.password";
        String previous = System.getProperty(key);
        try {
            System.setProperty(key, "system-password");
            ByteArrayOutputStream selectedOutput = new ByteArrayOutputStream();
            int selectedExit = run(new String[]{
                            "encrypt-value", "--password-env", "CURRENT_SECRET", "--value", "plain"
                    }, selectedOutput, new ByteArrayOutputStream(), Map.of("CURRENT_SECRET", "selected-password"));
            ByteArrayOutputStream legacyOutput = new ByteArrayOutputStream();
            int legacyExit = run(new String[]{
                            "encrypt-value", "--password", "legacy-password", "--value", "plain"
                    }, legacyOutput, new ByteArrayOutputStream(), Map.of());

            assertThat(selectedExit).isZero();
            assertThat(decryptWithPassword(selectedOutput, "selected-password")).isEqualTo("plain");
            assertThat(legacyExit).isZero();
            assertThat(decryptWithPassword(legacyOutput, "system-password")).isEqualTo("plain");
        } finally {
            if (previous == null) {
                System.clearProperty(key);
            } else {
                System.setProperty(key, previous);
            }
        }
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
    void reencryptsUsingEnvironmentVariablesForCurrentAndOldPasswords() throws Exception {
        Path file = tempDir.resolve("environment-reencrypt.properties");
        Files.writeString(file, "secret=DEC(plain)\n", StandardCharsets.UTF_8);
        int initialExit = JasyptCli.run(
                new String[]{"encrypt", "--password", "old-password", "--file", file.toString()},
                System.out, System.err);
        assertThat(initialExit).isZero();

        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exitCode = JasyptCli.run(new String[]{
                        "reencrypt", "--password-env", "CURRENT_SECRET", "--old-password-env", "PREVIOUS_SECRET",
                        "--file", file.toString()
                },
                System.out, new PrintStream(error), Map.of(
                        "CURRENT_SECRET", "new-password",
                        "PREVIOUS_SECRET", "old-password"));

        ByteArrayOutputStream decryptedOutput = new ByteArrayOutputStream();
        int decryptExit = run(new String[]{"decrypt-value", "--password", "new-password", "--value",
                        Files.readString(file).replace("secret=", "").trim()},
                decryptedOutput, new ByteArrayOutputStream(), Map.of());
        assertThat(exitCode).isZero();
        assertThat(decryptExit).isZero();
        assertThat(decryptedOutput.toString(StandardCharsets.UTF_8).trim()).isEqualTo("plain");
        assertThat(error.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void rejectsConflictingPasswordSourcesWithoutEchoingPassword() {
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exitCode = JasyptCli.run(new String[]{
                        "encrypt-value", "--password", "command-line-secret", "--password-env", "CURRENT_SECRET",
                        "--value", "plain"
                },
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(error),
                Map.of("CURRENT_SECRET", "environment-secret"));

        assertThat(exitCode).isEqualTo(2);
        assertThat(error.toString(StandardCharsets.UTF_8))
                .contains("--password and --password-env cannot be used together")
                .doesNotContain("command-line-secret", "environment-secret");
    }

    @Test
    void rejectsConflictingOldPasswordSourcesWithoutEchoingPassword() {
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exitCode = JasyptCli.run(new String[]{
                        "reencrypt", "--password", "new-password", "--old-password", "old-command-secret",
                        "--old-password-env", "OLD_SECRET", "--file", tempDir.resolve("missing.properties").toString()
                },
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(error),
                Map.of("OLD_SECRET", "old-environment-secret"));

        assertThat(exitCode).isEqualTo(2);
        assertThat(error.toString(StandardCharsets.UTF_8))
                .contains("--old-password and --old-password-env cannot be used together")
                .doesNotContain("old-command-secret", "old-environment-secret");
    }

    @Test
    void rejectsMissingOrEmptyPasswordEnvironmentValuesWithoutEchoingSecrets() {
        for (Map<String, String> environment : List.<Map<String, String>>of(
                Map.of(),
                Map.of("CURRENT_SECRET", "")
        )) {
            ByteArrayOutputStream error = new ByteArrayOutputStream();
            int exitCode = JasyptCli.run(new String[]{
                            "encrypt-value", "--password-env", "CURRENT_SECRET", "--value", "plain"
                    },
                    new PrintStream(new ByteArrayOutputStream()), new PrintStream(error), environment);

            assertThat(exitCode).isEqualTo(2);
            assertThat(error.toString(StandardCharsets.UTF_8))
                    .contains("environment variable specified by --password-env is not set or is empty")
                    .doesNotContain("plain");
        }
    }

    @Test
    void rejectsMissingOldPasswordEnvironmentValueWithoutEchoingSecrets() {
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exitCode = JasyptCli.run(new String[]{
                        "reencrypt", "--password-env", "CURRENT_SECRET", "--old-password-env", "OLD_SECRET",
                        "--file", tempDir.resolve("missing.properties").toString()
                },
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(error),
                Map.of("CURRENT_SECRET", "current-secret"));

        assertThat(exitCode).isEqualTo(2);
        assertThat(error.toString(StandardCharsets.UTF_8))
                .contains("environment variable specified by --old-password-env is not set or is empty")
                .doesNotContain("current-secret");
    }

    @Test
    void requiresEnvironmentVariableName() {
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exitCode = JasyptCli.run(new String[]{"encrypt-value", "--password-env", " ", "--value", "plain"},
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(error), Map.of());

        assertThat(exitCode).isEqualTo(2);
        assertThat(error.toString(StandardCharsets.UTF_8))
                .contains("--password-env requires an environment variable name")
                .doesNotContain("plain");
    }

    @Test
    void doesNotEchoUnexpectedArgumentValuesInErrors() {
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exitCode = JasyptCli.run(new String[]{"encrypt-value", "argument-secret"},
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(error), Map.of());

        assertThat(exitCode).isEqualTo(2);
        assertThat(error.toString(StandardCharsets.UTF_8))
                .contains("expected an option after the command")
                .doesNotContain("argument-secret");
    }

    @Test
    void doesNotEchoOptionShapedSecretsInParseErrors() {
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exitCode = JasyptCli.run(new String[]{"encrypt-value", "--password", "--option-shaped-secret"},
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(error), Map.of());

        assertThat(exitCode).isEqualTo(2);
        assertThat(error.toString(StandardCharsets.UTF_8))
                .contains("an option requires a value")
                .doesNotContain("option-shaped-secret");

        error.reset();
        exitCode = JasyptCli.run(new String[]{"encrypt-value", "--option-shaped-secret"},
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(error), Map.of());
        assertThat(exitCode).isEqualTo(2);
        assertThat(error.toString(StandardCharsets.UTF_8)).doesNotContain("option-shaped-secret");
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

    private static int run(String[] args, ByteArrayOutputStream output, ByteArrayOutputStream error,
                           Map<String, String> environment) {
        return JasyptCli.run(args, new PrintStream(output), new PrintStream(error), environment);
    }

    private static String decryptWithPassword(ByteArrayOutputStream output, String password) {
        String encrypted = output.toString(StandardCharsets.UTF_8).trim();
        assertThat(encrypted).startsWith("ENC(").endsWith(")");
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        properties.setPassword(password);
        return new StringEncryptorBuilder(properties, "jasypt.cli.test").build()
                .decrypt(encrypted.substring(4, encrypted.length() - 1));
    }
}
