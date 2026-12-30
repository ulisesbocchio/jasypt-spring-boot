package com.ulisesbocchio.jasyptcli;

import com.ulisesbocchio.jasyptmavenplugin.mojo.Application;
import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.SystemEnvironmentPropertySource;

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
    void environmentPasswordIsLiteralAndInteroperatesWithDirectEncryptor() {
        String password = "  before\\${missing:fallback}-${unresolved}-after  ";
        ByteArrayOutputStream encryptedOutput = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exit = run(new String[]{"encrypt-value", "--password-env", "CURRENT_SECRET", "--value", "plain"},
                encryptedOutput, error, Map.of("CURRENT_SECRET", password));

        assertThat(exit).isZero();
        assertThat(decryptWithPassword(encryptedOutput, password)).isEqualTo("plain");
        assertThat(error.toString(StandardCharsets.UTF_8)).doesNotContain(password);

        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        properties.setPassword(password);
        String ciphertext = new StringEncryptorBuilder(properties, "jasypt.cli.test").build().encrypt("plain");
        ByteArrayOutputStream decryptedOutput = new ByteArrayOutputStream();
        int decryptExit = run(new String[]{"decrypt-value", "--password-env", "CURRENT_SECRET", "--value", ciphertext},
                decryptedOutput, error, Map.of("CURRENT_SECRET", password));
        assertThat(decryptExit).isZero();
        assertThat(decryptedOutput.toString(StandardCharsets.UTF_8).trim()).isEqualTo("plain");
    }

    @Test
    void springApplicationExpandsEnvironmentPasswordButCliUsesItLiterally() {
        String password = "test-${cli.test.absent:fallback}";
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int exit = run(new String[]{"encrypt-value", "--password-env", "CURRENT_SECRET", "--value", "plain"},
                output, new ByteArrayOutputStream(), Map.of("CURRENT_SECRET", password));
        assertThat(exit).isZero();
        assertThat(decryptWithPassword(output, password)).isEqualTo("plain");

        try (ConfigurableApplicationContext context = ordinaryApplication(password)) {
            assertThat(JasyptEncryptorConfigurationProperties.bindConfigProps(context.getEnvironment()).getPassword())
                    .isEqualTo("test-fallback");
            String encrypted = output.toString(StandardCharsets.UTF_8).trim();
            try {
                String result = context.getBean(StringEncryptor.class).decrypt(encrypted.substring(4, encrypted.length() - 1));
                assertThat(result).isNotEqualTo("plain");
            } catch (EncryptionException expected) {
                // Wrong-password decryption can either fail or return a different value.
            }
        }
    }

    @Test
    void springApplicationDecryptsCliCiphertextWithMatchingEnvironmentPassword() {
        String password = "ordinary-test-password";
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int exit = run(new String[]{"encrypt-value", "--password-env", "CURRENT_SECRET", "--value", "plain"},
                output, new ByteArrayOutputStream(), Map.of("CURRENT_SECRET", password));
        assertThat(exit).isZero();

        try (ConfigurableApplicationContext context = ordinaryApplication(password)) {
            assertThat(JasyptEncryptorConfigurationProperties.bindConfigProps(context.getEnvironment()).getPassword())
                    .isEqualTo(password);
            String encrypted = output.toString(StandardCharsets.UTF_8).trim();
            assertThat(context.getBean(StringEncryptor.class).decrypt(encrypted.substring(4, encrypted.length() - 1)))
                    .isEqualTo("plain");
        }
    }

    @Test
    void reencryptsLiteralEnvironmentPasswordsInteroperably() throws Exception {
        String oldPassword = "old-${missing:old-fallback}";
        String newPassword = "new-${missing:new-fallback}";
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        properties.setPassword(oldPassword);
        String ciphertext = new StringEncryptorBuilder(properties, "jasypt.cli.test").build().encrypt("plain");
        Path file = tempDir.resolve("literal-reencrypt.properties");
        Files.writeString(file, "secret=ENC(" + ciphertext + ")\n", StandardCharsets.UTF_8);
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exit = run(new String[]{"reencrypt", "--password-env", "CURRENT_SECRET",
                        "--old-password-env", "OLD_SECRET", "--file", file.toString()},
                new ByteArrayOutputStream(), error, Map.of("CURRENT_SECRET", newPassword, "OLD_SECRET", oldPassword));

        assertThat(exit).isZero();
        ByteArrayOutputStream encrypted = new ByteArrayOutputStream();
        encrypted.writeBytes(Files.readString(file).substring("secret=".length()).trim().getBytes(StandardCharsets.UTF_8));
        assertThat(decryptWithPassword(encrypted, newPassword)).isEqualTo("plain");
        assertThat(error.toString(StandardCharsets.UTF_8)).doesNotContain(oldPassword, newPassword);
    }

    @Test
    void upgradesWithLiteralEnvironmentPassword() throws Exception {
        String password = "upgrade-${missing:fallback}";
        JasyptEncryptorConfigurationProperties oldProperties = new JasyptEncryptorConfigurationProperties();
        oldProperties.setPassword(password);
        oldProperties.applyDefaultsBeforeVersion6();
        String ciphertext = new StringEncryptorBuilder(oldProperties, "jasypt.cli.test").build().encrypt("plain");
        Path file = tempDir.resolve("literal-upgrade.properties");
        Files.writeString(file, "secret=ENC(" + ciphertext + ")\n", StandardCharsets.UTF_8);

        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exit = run(new String[]{"upgrade", "--old-major-version", "5", "--password-env", "CURRENT_SECRET", "--file", file.toString()},
                new ByteArrayOutputStream(), error, Map.of("CURRENT_SECRET", password));

        assertThat(exit).isZero();
        ByteArrayOutputStream encrypted = new ByteArrayOutputStream();
        encrypted.writeBytes(Files.readString(file).substring("secret=".length()).trim().getBytes(StandardCharsets.UTF_8));
        assertThat(decryptWithPassword(encrypted, password)).isEqualTo("plain");
        assertThat(error.toString(StandardCharsets.UTF_8)).doesNotContain(password);
    }

    @Test
    void upgradesVersionSixWithLiteralEnvironmentPassword() throws Exception {
        String password = "upgrade-six-${missing:fallback}";
        JasyptEncryptorConfigurationProperties oldProperties = new JasyptEncryptorConfigurationProperties();
        oldProperties.setPassword(password);
        oldProperties.applyDefaultsBeforeVersion7();
        String ciphertext = new StringEncryptorBuilder(oldProperties, "jasypt.cli.test").build().encrypt("plain");
        Path file = tempDir.resolve("literal-upgrade-six.properties");
        Files.writeString(file, "secret=ENC(" + ciphertext + ")\n", StandardCharsets.UTF_8);

        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exit = run(new String[]{"upgrade", "--password-env", "CURRENT_SECRET",
                        "--file", file.toString()}, new ByteArrayOutputStream(), error,
                Map.of("CURRENT_SECRET", password));

        assertThat(exit).isZero();
        ByteArrayOutputStream encrypted = new ByteArrayOutputStream();
        encrypted.writeBytes(Files.readString(file).substring("secret=".length()).trim().getBytes(StandardCharsets.UTF_8));
        assertThat(decryptWithPassword(encrypted, password)).isEqualTo("plain");
        assertThat(error.toString(StandardCharsets.UTF_8)).doesNotContain(password);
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
    void environmentPasswordPreservesOtherSpringConfiguration() throws Exception {
        Path config = tempDir.resolve("profile.properties");
        Files.writeString(config, "jasypt.encryptor.password=config-password\n"
                + "configured.iterations=2000\njasypt.encryptor.key-obtention-iterations=${configured.iterations}\n"
                + "#---\nspring.config.activate.on-profile=selected\nconfigured.iterations=1000\n",
                StandardCharsets.UTF_8);
        ByteArrayOutputStream encryptedOutput = new ByteArrayOutputStream();
        int exit = run(new String[]{"encrypt-value", "--config", config.toUri().toString(), "--profile", "selected",
                        "--password-env", "CURRENT_SECRET", "--value", "plain"},
                encryptedOutput, new ByteArrayOutputStream(), Map.of("CURRENT_SECRET", "pass-${missing:fallback}"));

        assertThat(exit).isZero();
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        properties.setPassword("pass-${missing:fallback}");
        properties.setKeyObtentionIterations("1000");
        String encrypted = encryptedOutput.toString(StandardCharsets.UTF_8).trim();
        assertThat(new StringEncryptorBuilder(properties, "jasypt.cli.test").build()
                .decrypt(encrypted.substring(4, encrypted.length() - 1))).isEqualTo("plain");
    }

    @Test
    void environmentPasswordRemainsAvailableToCustomEncryptor() throws Exception {
        Path config = tempDir.resolve("custom.properties");
        Files.writeString(config, "cli.test.custom-encryptor=true\n", StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int exit = run(new String[]{"encrypt-value", "--config", config.toUri().toString(),
                        "--password-env", "CURRENT_SECRET", "--value", "plain"},
                output, new ByteArrayOutputStream(), Map.of("CURRENT_SECRET", "custom-${missing:fallback}"));
        assertThat(exit).isZero();
        assertThat(output.toString(StandardCharsets.UTF_8).trim()).isEqualTo("ENC(custom-literal)");
    }

    @Test
    void legacyPasswordContinuesResolvingPlaceholders() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int exit = run(new String[]{"encrypt-value", "--password", "${cli.missing:legacy-fallback}",
                        "--value", "plain"}, output, new ByteArrayOutputStream(), Map.of());
        assertThat(exit).isZero();
        assertThat(decryptWithPassword(output, "legacy-fallback")).isEqualTo("plain");
    }

    @Test
    void legacyPasswordOverridesConfigurationAndResolvesItsPlaceholders() throws Exception {
        Path config = tempDir.resolve("legacy-password.properties");
        Files.writeString(config, "jasypt.encryptor.password=config-password\n"
                + "cli.test.selected-password=selected-password\n", StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int exit = run(new String[]{"encrypt-value", "--config", config.toUri().toString(),
                        "--password=${cli.test.selected-password}", "--value", "plain"},
                output, new ByteArrayOutputStream(), Map.of());

        assertThat(exit).isZero();
        assertThat(decryptWithPassword(output, "selected-password")).isEqualTo("plain");
    }

    @Test
    void legacyPasswordCanResolveTheConfiguredPasswordBeforeEarlyWrapping() throws Exception {
        Path config = tempDir.resolve("self-referencing-legacy-password.properties");
        Files.writeString(config, "jasypt.encryptor.password=config-password\n"
                + "jasypt.encryptor.early=true\n", StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int exit = run(new String[]{"encrypt-value", "--config", config.toUri().toString(),
                        "--password=${jasypt.encryptor.password}", "--value", "plain"},
                output, new ByteArrayOutputStream(), Map.of());

        assertThat(exit).isZero();
        assertThat(decryptWithPassword(output, "config-password")).isEqualTo("plain");
    }

    @Test
    void legacyPasswordRejectsUnresolvedPlaceholdersWithoutEchoingThem() {
        String unresolved = "${missing.cli.password}";
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exit = run(new String[]{"encrypt-value", "--password", unresolved, "--value", "plain"},
                new ByteArrayOutputStream(), error, Map.of());

        assertThat(exit).isNotZero();
        assertThat(error.toString(StandardCharsets.UTF_8))
                .contains("Unable to resolve --password placeholder")
                .doesNotContain(unresolved);
    }

    @Test
    void configurationPasswordIsUsedWhenNoPasswordOptionIsProvided() throws Exception {
        Path config = tempDir.resolve("configured-password.properties");
        Files.writeString(config, "jasypt.encryptor.password=config-password\n", StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int exit = run(new String[]{"encrypt-value", "--config", config.toUri().toString(), "--value", "plain"},
                output, new ByteArrayOutputStream(), Map.of());

        assertThat(exit).isZero();
        assertThat(decryptWithPassword(output, "config-password")).isEqualTo("plain");
    }

    @Test
    void legacyPasswordStillUsesCustomEncryptor() throws Exception {
        Path config = tempDir.resolve("legacy-custom.properties");
        Files.writeString(config, "cli.test.custom-encryptor=true\njasypt.encryptor.password=config-password\n",
                StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int exit = run(new String[]{"encrypt-value", "--config", config.toUri().toString(),
                        "--password", "custom-\\${missing:fallback}", "--value", "plain"},
                output, new ByteArrayOutputStream(), Map.of());

        assertThat(exit).isZero();
        assertThat(output.toString(StandardCharsets.UTF_8).trim()).isEqualTo("ENC(custom-literal)");
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void explicitPasswordsOverrideSystemPropertyAndAbsentPasswordUsesIt() {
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
            ByteArrayOutputStream configuredOutput = new ByteArrayOutputStream();
            int configuredExit = run(new String[]{"encrypt-value", "--value", "plain"},
                    configuredOutput, new ByteArrayOutputStream(), Map.of());

            assertThat(selectedExit).isZero();
            assertThat(decryptWithPassword(selectedOutput, "selected-password")).isEqualTo("plain");
            assertThat(legacyExit).isZero();
            assertThat(decryptWithPassword(legacyOutput, "legacy-password")).isEqualTo("plain");
            assertThat(configuredExit).isZero();
            assertThat(decryptWithPassword(configuredOutput, "system-password")).isEqualTo("plain");
        } finally {
            if (previous == null) {
                System.clearProperty(key);
            } else {
                System.setProperty(key, previous);
            }
        }
    }

    @Test
    void reencryptUsesLiteralOldPasswordAndResolvedSelectedNewPassword() throws Exception {
        String oldPassword = "old-${cli.missing:old-fallback}";
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        properties.setPassword(oldPassword);
        String ciphertext = new StringEncryptorBuilder(properties, "jasypt.cli.test").build().encrypt("plain");
        Path file = tempDir.resolve("legacy-reencrypt.properties");
        Files.writeString(file, "secret=ENC(" + ciphertext + ")\n", StandardCharsets.UTF_8);
        Path config = tempDir.resolve("legacy-reencrypt-config.properties");
        Files.writeString(config, "jasypt.encryptor.password=config-password\n", StandardCharsets.UTF_8);

        int exit = run(new String[]{"reencrypt", "--config", config.toUri().toString(),
                        "--password", "${cli.missing:new-password}", "--old-password", oldPassword,
                        "--file", file.toString()}, new ByteArrayOutputStream(), new ByteArrayOutputStream(), Map.of());

        assertThat(exit).isZero();
        ByteArrayOutputStream encrypted = new ByteArrayOutputStream();
        encrypted.writeBytes(Files.readString(file).substring("secret=".length()).trim().getBytes(StandardCharsets.UTF_8));
        assertThat(decryptWithPassword(encrypted, "new-password")).isEqualTo("plain");
    }

    @Test
    void upgradesWithSelectedLegacyPasswordDespiteConfiguredPassword() throws Exception {
        Path config = tempDir.resolve("legacy-upgrade-config.properties");
        Files.writeString(config, "jasypt.encryptor.password=config-password\n", StandardCharsets.UTF_8);
        for (int version : new int[]{5, 6}) {
            JasyptEncryptorConfigurationProperties oldProperties = new JasyptEncryptorConfigurationProperties();
            oldProperties.setPassword("selected-password");
            if (version == 5) {
                oldProperties.applyDefaultsBeforeVersion6();
            } else {
                oldProperties.applyDefaultsBeforeVersion7();
            }
            String ciphertext = new StringEncryptorBuilder(oldProperties, "jasypt.cli.test").build().encrypt("plain");
            Path file = tempDir.resolve("legacy-upgrade-" + version + ".properties");
            Files.writeString(file, "secret=ENC(" + ciphertext + ")\n", StandardCharsets.UTF_8);
            int exit = run(new String[]{"upgrade", "--old-major-version", Integer.toString(version),
                            "--config", config.toUri().toString(), "--password", "${cli.missing:selected-password}",
                            "--file", file.toString()},
                    new ByteArrayOutputStream(), new ByteArrayOutputStream(), Map.of());

            assertThat(exit).isZero();
            ByteArrayOutputStream encrypted = new ByteArrayOutputStream();
            encrypted.writeBytes(Files.readString(file).substring("secret=".length()).trim().getBytes(StandardCharsets.UTF_8));
            assertThat(decryptWithPassword(encrypted, "selected-password")).isEqualTo("plain");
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
                    .startsWith("Usage: jasypt <command> [options]");
        }
    }

    @Test
    void printsVersionWhenVersionOptionIsPassed() {
        for (String versionOption : new String[]{"-V", "--version"}) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            int exitCode = JasyptCli.run(new String[]{versionOption}, new PrintStream(output), System.err);

            assertThat(exitCode).isZero();
            assertThat(output.toString(StandardCharsets.UTF_8).trim())
                    .startsWith("jasypt ")
                    .doesNotContain("${");
        }
    }

    @Test
    void encryptsAndDecryptsWithDirectGcmKeyLocationAndStringFlags() throws Exception {
        byte[] rawKey = new byte[32];
        new java.security.SecureRandom().nextBytes(rawKey);
        String keyB64 = java.util.Base64.getEncoder().encodeToString(rawKey);
        Path keyFile = tempDir.resolve("secret_key.b64");
        Files.writeString(keyFile, keyB64, StandardCharsets.UTF_8);

        ByteArrayOutputStream encryptedOut = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int encExit = run(new String[]{
                "encrypt-value",
                "--gcm-secret-key-location", keyFile.toUri().toString(),
                "--value", "gcm-key-secret"
        }, encryptedOut, error, Map.of());
        assertThat(encExit).isZero();
        assertThat(error.toString(StandardCharsets.UTF_8)).isEmpty();
        String encrypted = encryptedOut.toString(StandardCharsets.UTF_8).trim();
        assertThat(encrypted).startsWith("ENC(").endsWith(")");

        ByteArrayOutputStream decryptedOut = new ByteArrayOutputStream();
        int decExit = run(new String[]{
                "decrypt-value",
                "--gcm-secret-key-string", keyB64,
                "--value", encrypted
        }, decryptedOut, error, Map.of());
        assertThat(decExit).isZero();
        assertThat(decryptedOut.toString(StandardCharsets.UTF_8).trim()).isEqualTo("gcm-key-secret");
    }

    @Test
    void encryptsAndDecryptsWithDirectGcmPasswordEnvLiterallyAndRejectsConflicts() {
        String gcmPassword = "gcm-${missing:literal}-pass";
        ByteArrayOutputStream encryptedOut = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int encExit = run(new String[]{
                "encrypt-value",
                "--gcm-secret-key-password-env", "GCM_PASS",
                "--value", "gcm-pass-secret"
        }, encryptedOut, error, Map.of("GCM_PASS", gcmPassword));
        assertThat(encExit).isZero();
        assertThat(error.toString(StandardCharsets.UTF_8)).isEmpty();
        String encrypted = encryptedOut.toString(StandardCharsets.UTF_8).trim();
        assertThat(encrypted).startsWith("ENC(").endsWith(")");

        ByteArrayOutputStream decryptedOut = new ByteArrayOutputStream();
        int decExit = run(new String[]{
                "decrypt-value",
                "--gcm-secret-key-password-env", "GCM_PASS",
                "--value", encrypted
        }, decryptedOut, error, Map.of("GCM_PASS", gcmPassword));
        assertThat(decExit).isZero();
        assertThat(decryptedOut.toString(StandardCharsets.UTF_8).trim()).isEqualTo("gcm-pass-secret");

        ByteArrayOutputStream conflictErr = new ByteArrayOutputStream();
        int conflictExit = run(new String[]{
                "encrypt-value",
                "--gcm-secret-key-password", "inline-gcm-secret",
                "--gcm-secret-key-password-env", "GCM_PASS",
                "--value", "plain"
        }, new ByteArrayOutputStream(), conflictErr, Map.of("GCM_PASS", "env-gcm-secret"));
        assertThat(conflictExit).isEqualTo(2);
        assertThat(conflictErr.toString(StandardCharsets.UTF_8))
                .contains("--gcm-secret-key-password and --gcm-secret-key-password-env cannot be used together")
                .doesNotContain("inline-gcm-secret", "env-gcm-secret");
    }

    @Test
    void encryptsAndDecryptsWithDirectAsymmetricPemAndHardenedHybridFlags() throws Exception {
        java.security.KeyPairGenerator generator = java.security.KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        java.security.KeyPair keyPair = generator.generateKeyPair();
        String pubPem = "-----BEGIN PUBLIC KEY-----\n"
                + java.util.Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8)).encodeToString(keyPair.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";
        String privPem = "-----BEGIN PRIVATE KEY-----\n"
                + java.util.Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8)).encodeToString(keyPair.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        Path pubFile = tempDir.resolve("public_key.pem");
        Path privFile = tempDir.resolve("private_key.pem");
        Files.writeString(pubFile, pubPem, StandardCharsets.UTF_8);
        Files.writeString(privFile, privPem, StandardCharsets.UTF_8);

        ByteArrayOutputStream encryptedOut = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int encExit = run(new String[]{
                "encrypt-value",
                "--public-key-location", pubFile.toUri().toString(),
                "--public-key-format", "PEM",
                "--asymmetric-algorithm", "RSA/ECB/OAEPWithSHA-256AndMGF1Padding",
                "--asymmetric-hybrid", "true",
                "--asymmetric-hybrid-authenticated", "true",
                "--value", "rsa-hardened-secret"
        }, encryptedOut, error, Map.of());
        assertThat(encExit).isZero();
        assertThat(error.toString(StandardCharsets.UTF_8)).isEmpty();
        String encrypted = encryptedOut.toString(StandardCharsets.UTF_8).trim();
        assertThat(encrypted).startsWith("ENC(").endsWith(")");

        ByteArrayOutputStream decryptedOut = new ByteArrayOutputStream();
        int decExit = run(new String[]{
                "decrypt-value",
                "--private-key-location", privFile.toUri().toString(),
                "--private-key-format", "PEM",
                "--asymmetric-algorithm", "RSA/ECB/OAEPWithSHA-256AndMGF1Padding",
                "--asymmetric-hybrid", "true",
                "--asymmetric-strict-hybrid", "true",
                "--asymmetric-hybrid-authenticated", "true",
                "--asymmetric-min-key-bits", "2048",
                "--value", encrypted
        }, decryptedOut, error, Map.of());
        assertThat(decExit).isZero();
        assertThat(decryptedOut.toString(StandardCharsets.UTF_8).trim()).isEqualTo("rsa-hardened-secret");

        ByteArrayOutputStream badFmtErr = new ByteArrayOutputStream();
        int badFmtExit = run(new String[]{
                "encrypt-value",
                "--public-key-location", pubFile.toUri().toString(),
                "--public-key-format", "BOGUS",
                "--value", "plain"
        }, new ByteArrayOutputStream(), badFmtErr, Map.of());
        assertThat(badFmtExit).isEqualTo(2);
        assertThat(badFmtErr.toString(StandardCharsets.UTF_8)).contains("--public-key-format must be DER or PEM");

        ByteArrayOutputStream badBoolErr = new ByteArrayOutputStream();
        int badBoolExit = run(new String[]{
                "encrypt-value",
                "--public-key-location", pubFile.toUri().toString(),
                "--asymmetric-hybrid", "tru",
                "--value", "plain"
        }, new ByteArrayOutputStream(), badBoolErr, Map.of());
        assertThat(badBoolExit).isEqualTo(2);
        assertThat(badBoolErr.toString(StandardCharsets.UTF_8)).contains("--asymmetric-hybrid must be true or false");

        ByteArrayOutputStream badIntErr = new ByteArrayOutputStream();
        int badIntExit = run(new String[]{
                "encrypt-value",
                "--public-key-location", pubFile.toUri().toString(),
                "--asymmetric-min-key-bits", "2048x",
                "--value", "plain"
        }, new ByteArrayOutputStream(), badIntErr, Map.of());
        assertThat(badIntExit).isEqualTo(2);
        assertThat(badIntErr.toString(StandardCharsets.UTF_8)).contains("--asymmetric-min-key-bits must be an integer");
    }

    @Test
    void encryptsAndDecryptsWithPasswordAes256GcmAlgorithmFlag() {
        ByteArrayOutputStream encryptedOut = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int encExit = run(new String[]{
                "encrypt-value",
                "--password-env", "APP_PASS",
                "--algorithm", "AES-256-GCM",
                "--value", "opt-in-gcm-secret"
        }, encryptedOut, error, Map.of("APP_PASS", "my-app-pass"));
        assertThat(encExit).isZero();
        assertThat(error.toString(StandardCharsets.UTF_8)).isEmpty();
        String encrypted = encryptedOut.toString(StandardCharsets.UTF_8).trim();
        assertThat(encrypted).startsWith("ENC(SlNCA").endsWith(")");

        ByteArrayOutputStream decryptedOut = new ByteArrayOutputStream();
        int decExit = run(new String[]{
                "decrypt-value",
                "--password-env", "APP_PASS",
                "--algorithm", "AES-256-GCM",
                "--value", encrypted
        }, decryptedOut, error, Map.of("APP_PASS", "my-app-pass"));
        assertThat(decExit).isZero();
        assertThat(decryptedOut.toString(StandardCharsets.UTF_8).trim()).isEqualTo("opt-in-gcm-secret");
    }

    @Test
    void algorithmAndProfileOptionsOverrideConfigurationFile() throws Exception {
        Path config = tempDir.resolve("override.properties");
        Files.writeString(config,
                "jasypt.encryptor.password=default-pass\n"
                        + "jasypt.encryptor.algorithm=PBEWITHHMACSHA256ANDAES_256\n"
                        + "spring.profiles.active=base\n"
                        + "#---\n"
                        + "spring.config.activate.on-profile=selected\n"
                        + "jasypt.encryptor.password=selected-profile-pass\n",
                StandardCharsets.UTF_8);

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exit = run(new String[]{
                "encrypt-value",
                "--config", config.toUri().toString(),
                "--profile", "selected",
                "--algorithm", "AES-256-GCM",
                "--value", "plain"
        }, output, error, Map.of());

        assertThat(exit).isZero();
        assertThat(decryptWithPassword(output, "selected-profile-pass")).isEqualTo("plain");
    }

    @Test
    void supportsDoubleDashPrefixedValuesWithEqualsSyntax() {
        ByteArrayOutputStream encryptedOutput = new ByteArrayOutputStream();
        int encryptExit = run(new String[]{
                "encrypt-value",
                "--password=--dash-password",
                "--value=--dash-secret"
        }, encryptedOutput, new ByteArrayOutputStream(), Map.of());

        assertThat(encryptExit).isZero();
        String encrypted = encryptedOutput.toString(StandardCharsets.UTF_8).trim();
        ByteArrayOutputStream decryptedOutput = new ByteArrayOutputStream();
        int decryptExit = run(new String[]{
                "decrypt-value",
                "--password=--dash-password",
                "--value=" + encrypted
        }, decryptedOutput, new ByteArrayOutputStream(), Map.of());

        assertThat(decryptExit).isZero();
        assertThat(decryptedOutput.toString(StandardCharsets.UTF_8).trim()).isEqualTo("--dash-secret");
    }

    @Test
    void reencryptsFromOldGcmConfigurationUsingEnvironmentPassword() throws Exception {
        SimpleGCMConfig gcmConfig = new SimpleGCMConfig();
        gcmConfig.setSecretKeyPassword("old-gcm-secret");
        gcmConfig.setSecretKeyIterations(1000);
        String gcmCiphertext = new SimpleGCMStringEncryptor(gcmConfig).encrypt("migrated-value");

        Path file = tempDir.resolve("gcm-reencrypt.properties");
        Files.writeString(file, "secret=ENC(" + gcmCiphertext + ")\n", StandardCharsets.UTF_8);

        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exit = run(new String[]{
                "reencrypt",
                "--password-env", "NEW_PASS",
                "--old-gcm-secret-key-password-env", "OLD_GCM_PASS",
                "--old-key-obtention-iterations", "1000",
                "--file", file.toString()
        }, new ByteArrayOutputStream(), error, Map.of(
                "NEW_PASS", "new-pbe-password",
                "OLD_GCM_PASS", "old-gcm-secret"));

        assertThat(exit).isZero();
        assertThat(error.toString(StandardCharsets.UTF_8)).isEmpty();
        ByteArrayOutputStream encrypted = new ByteArrayOutputStream();
        encrypted.writeBytes(Files.readString(file).substring("secret=".length()).trim().getBytes(StandardCharsets.UTF_8));
        assertThat(decryptWithPassword(encrypted, "new-pbe-password")).isEqualTo("migrated-value");
    }

    @Test
    void reencryptsAndUpgradesVersion6RawRsaToHardenedOaepHybrid() throws Exception {
        java.security.KeyPairGenerator generator = java.security.KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        java.security.KeyPair keyPair = generator.generateKeyPair();
        String pubB64 = java.util.Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());
        String privB64 = java.util.Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());

        SimpleAsymmetricConfig v6Config = new SimpleAsymmetricConfig();
        v6Config.setPublicKey(pubB64);
        v6Config.setPrivateKey(privB64);
        v6Config.setAlgorithm("RSA");
        v6Config.setHybrid(false);
        v6Config.setStrictHybrid(false);
        v6Config.setHybridAuthenticatedEnvelope(false);
        v6Config.setMinKeyBits(0);
        String v6Ciphertext = new SimpleAsymmetricStringEncryptor(v6Config).encrypt("cli-rsa-secret");

        Path config = tempDir.resolve("asymmetric-hardened.properties");
        Files.writeString(config,
                "jasypt.encryptor.public-key-string=" + pubB64 + "\n"
                        + "jasypt.encryptor.private-key-string=" + privB64 + "\n"
                        + "jasypt.encryptor.asymmetric-algorithm=RSA/ECB/OAEPWithSHA-256AndMGF1Padding\n"
                        + "jasypt.encryptor.asymmetric-hybrid=true\n"
                        + "jasypt.encryptor.asymmetric-strict-hybrid=true\n"
                        + "jasypt.encryptor.asymmetric-hybrid-authenticated=true\n"
                        + "jasypt.encryptor.asymmetric-min-key-bits=2048\n",
                StandardCharsets.UTF_8);

        Path reencryptFile = tempDir.resolve("rsa-reencrypt.properties");
        Files.writeString(reencryptFile, "secret=ENC(" + v6Ciphertext + ")\n", StandardCharsets.UTF_8);
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int reencryptExit = run(new String[]{
                "reencrypt",
                "--config", config.toUri().toString(),
                "--old-private-key-string", privB64,
                "--old-asymmetric-algorithm", "RSA",
                "--old-asymmetric-hybrid", "false",
                "--old-asymmetric-strict-hybrid", "false",
                "--old-asymmetric-min-key-bits", "2048",
                "--file", reencryptFile.toString()
        }, new ByteArrayOutputStream(), error, Map.of());
        assertThat(reencryptExit).isZero();
        assertThat(error.toString(StandardCharsets.UTF_8)).isEmpty();

        Path upgradeFile = tempDir.resolve("rsa-upgrade.properties");
        Files.writeString(upgradeFile, "secret=ENC(" + v6Ciphertext + ")\n", StandardCharsets.UTF_8);
        int upgradeExit = run(new String[]{
                "upgrade",
                "--old-major-version", "6",
                "--config", config.toUri().toString(),
                "--file", upgradeFile.toString()
        }, new ByteArrayOutputStream(), error, Map.of());
        assertThat(upgradeExit).isZero();
        assertThat(error.toString(StandardCharsets.UTF_8)).isEmpty();

        SimpleAsymmetricConfig hardened = new SimpleAsymmetricConfig();
        hardened.setPrivateKey(privB64);
        hardened.setAlgorithm("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        hardened.setHybrid(true);
        hardened.setStrictHybrid(true);
        hardened.setHybridAuthenticatedEnvelope(true);
        hardened.setMinKeyBits(2048);
        SimpleAsymmetricStringEncryptor reader = new SimpleAsymmetricStringEncryptor(hardened);

        for (Path out : new Path[]{reencryptFile, upgradeFile}) {
            String value = Files.readString(out).replace("secret=ENC(", "").replace(")", "").trim();
            assertThat(java.util.Base64.getDecoder().decode(value))
                    .startsWith("JASYPT-HYBRID-GCM2\0".getBytes(StandardCharsets.UTF_8));
            assertThat(reader.decrypt(value)).isEqualTo("cli-rsa-secret");
        }
    }

    @Test
    void upgradeRejectsRemovedVersion2WhileReencryptMigratesV2ToVersion7Gcm() throws Exception {
        com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEConfig v2Cfg =
                new com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEConfig();
        v2Cfg.setPassword("v2-pbe-pass");
        v2Cfg.setAlgorithm("PBEWithMD5AndDES");
        v2Cfg.setKeyObtentionIterations(1000);
        v2Cfg.setSaltGenerator(new com.ulisesbocchio.jasyptspringboot.crypto.RandomSaltGenerator());
        v2Cfg.setIvGenerator(new com.ulisesbocchio.jasyptspringboot.crypto.NoIvGenerator());
        v2Cfg.setStringOutputType("base64");
        String v2Ciphertext = new com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEStringEncryptor(v2Cfg)
                .encrypt("v2-secret");

        Path target = tempDir.resolve("v2-pbe.properties");
        Files.writeString(target, "secret=ENC(" + v2Ciphertext + ")\n", StandardCharsets.UTF_8);

        ByteArrayOutputStream v2Error = new ByteArrayOutputStream();
        int v2Exit = run(new String[]{
                "upgrade",
                "--old-major-version", "2",
                "--password", "v2-pbe-pass",
                "--file", target.toString()
        }, new ByteArrayOutputStream(), v2Error, Map.of());
        assertThat(v2Exit).isNotZero();
        assertThat(v2Error.toString(StandardCharsets.UTF_8)).contains("removed in 7.0").contains("reencrypt");

        ByteArrayOutputStream reencryptError = new ByteArrayOutputStream();
        int reencryptExit = run(new String[]{
                "reencrypt",
                "--password", "v2-pbe-pass",
                "--old-password", "v2-pbe-pass",
                "--old-algorithm", "PBEWithMD5AndDES",
                "--old-key-obtention-iterations", "1000",
                "--old-iv-generator-classname", "com.ulisesbocchio.jasyptspringboot.crypto.NoIvGenerator",
                "--file", target.toString()
        }, new ByteArrayOutputStream(), reencryptError, Map.of());
        assertThat(reencryptExit).isZero();
        assertThat(reencryptError.toString(StandardCharsets.UTF_8)).isEmpty();
        String migrated = Files.readString(target).replace("secret=ENC(", "").replace(")", "").trim();
        assertThat(java.util.Base64.getDecoder().decode(migrated)).startsWith(new byte[]{'J', 'S', 'B', 2});
        JasyptEncryptorConfigurationProperties current = new JasyptEncryptorConfigurationProperties();
        current.setPassword("v2-pbe-pass");
        assertThat(new StringEncryptorBuilder(current, "jasypt.cli.test").build().decrypt(migrated))
                .isEqualTo("v2-secret");
    }

    private static int run(String[] args, ByteArrayOutputStream output, ByteArrayOutputStream error,
                           Map<String, String> environment) {
        return JasyptCli.run(args, new PrintStream(output), new PrintStream(error), environment);
    }

    private static ConfigurableApplicationContext ordinaryApplication(String password) {
        return new SpringApplicationBuilder(Application.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .registerShutdownHook(false)
                .initializers(context -> context.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("cliTest-systemEnvironment",
                                Map.of("JASYPT_ENCRYPTOR_PASSWORD", password))))
                .run();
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
