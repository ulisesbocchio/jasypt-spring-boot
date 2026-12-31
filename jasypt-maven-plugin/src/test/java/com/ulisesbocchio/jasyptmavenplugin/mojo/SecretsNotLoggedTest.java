package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
import org.apache.maven.project.MavenProject;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The goals run here with DEBUG on (see <code>simplelogger.properties</code>), as with <code>mvn -X</code>. A plain or
 * decrypted value may only appear where printing it is the purpose of the goal: the output of <code>decrypt</code>
 * and <code>decrypt-value</code>. It must never appear in the plugin's debug messages or conversion logs.
 * These unit tests invoke the mojos directly; Maven's own diagnostics can expose command-line parameters.
 */
class SecretsNotLoggedTest extends MojoTestSupport {

    private static final String SECRET = "s3cret-never-logged";
    private static final String SECRET_WITH_SUFFIX = "0ther)secret";
    private static final String OLD_PASSWORD = "old-password";
    private static final Pattern RECORD_START = Pattern.compile("^\\[[^]]*] (TRACE|DEBUG|INFO|WARN|ERROR) ", Pattern.MULTILINE);

    private final StringEncryptor encryptor = TestEncryptors.withPassword(PASSWORD);

    /** The DEBUG and TRACE records of the log, each with the lines that belong to it. */
    private static List<String> debugRecords(String log) {
        List<String> records = new ArrayList<>();
        Matcher matcher = RECORD_START.matcher(log);
        int start = -1;
        boolean debug = false;
        while (matcher.find()) {
            if (debug) {
                records.add(log.substring(start, matcher.start()));
            }
            start = matcher.start();
            debug = matcher.group(1).equals("DEBUG") || matcher.group(1).equals("TRACE");
        }
        if (debug) {
            records.add(log.substring(start));
        }
        return records;
    }

    private static List<String> conversions(String log) {
        List<String> conversions = new ArrayList<>();
        for (String record : debugRecords(log)) {
            int at = record.indexOf("Converting ");
            if (at >= 0) {
                conversions.add(record.substring(at).trim());
            }
        }
        return conversions;
    }

    @Test
    void encryptLogsWhereAValueIsButNotTheValue() throws Exception {
        Path file = file("application.yml", "user: demo\n"
                + "password: \"DEC[[" + SECRET + "]]\"\n"
                + "other=DEC[[" + SECRET_WITH_SUFFIX + "]]\n"
                + "tokens: [DEC[[first-token]], DEC[[second-token]]]\n"
                + "- DEC[[list-item]]\n");

        EncryptMojo mojo = set(new EncryptMojo(), "path", location(file));
        set(mojo, "decryptPrefix", "DEC[[");
        set(mojo, "decryptSuffix", "]]");
        String log = execute(mojo);

        assertThat(conversions(log)).containsExactly(
                "Converting the value of 'password' on line 2",
                "Converting the value of 'other' on line 3",
                "Converting the value of 'tokens' on line 4",
                "Converting a value on line 4",
                "Converting a value on line 5");
        assertThat(log).doesNotContain(SECRET, SECRET_WITH_SUFFIX, "first-token", "second-token", "list-item");
        assertThat(TestEncryptors.encryptedValues(contents(file))).extracting(encryptor::decrypt)
                .containsExactly(SECRET, SECRET_WITH_SUFFIX, "first-token", "second-token", "list-item");
    }

    @Test
    void theKeyIsLeftOutWhenTheLineStartsInsideAnEarlierValue() throws Exception {
        Path file = file("notes.txt", "note=DEC(first line\nsecond: line) and DEC(" + SECRET + ")\n");

        String log = execute(set(new EncryptMojo(), "path", location(file)));

        assertThat(conversions(log)).containsExactly(
                "Converting the value of 'note' on line 1",
                "Converting a value on line 2");
        assertThat(log).doesNotContain("first line", "second: line", SECRET);
    }

    @Test
    void arbitraryTextBeforeAPlaceholderIsNotLoggedAsAKey() throws Exception {
        Path file = file("notes.txt", "sensitive prefix: DEC(" + SECRET + ")\n");

        String log = execute(set(new EncryptMojo(), "path", location(file)));

        assertThat(conversions(log)).containsExactly("Converting a value on line 1");
        assertThat(log).doesNotContain("sensitive prefix", SECRET);
        assertThat(TestEncryptors.encryptedValues(contents(file))).extracting(encryptor::decrypt).containsExactly(SECRET);
    }

    @Test
    void decryptPrintsTheValuesButDoesNotLogThemAtDebug() throws Exception {
        Path file = file("application.properties", "password=ENC(" + encryptor.encrypt(SECRET) + ")\n");

        String log = execute(set(new DecryptMojo(), "path", location(file)));

        assertThat(log).contains("password=DEC(" + SECRET + ")");
        assertThat(conversions(log)).containsExactly("Converting the value of 'password' on line 1");
        assertThat(debugRecords(log)).noneMatch(record -> record.contains(SECRET));
    }

    @Test
    void reencryptDoesNotLogTheValues() throws Exception {
        StringEncryptor oldEncryptor = TestEncryptors.withPassword(OLD_PASSWORD);
        Path file = file("application.properties", "password=ENC(" + oldEncryptor.encrypt(SECRET) + ")\n"
                + "other=ENC(" + oldEncryptor.encrypt(SECRET_WITH_SUFFIX) + ")\npending=DEC(" + SECRET + ")\n");

        String log = execute(set(set(new ReencryptMojo(), "path", location(file)), "oldPassword", OLD_PASSWORD));

        assertThat(conversions(log)).containsExactly(
                "Converting the value of 'password' on line 1",
                "Converting the value of 'other' on line 2",
                "Converting the value of 'pending' on line 3");
        assertThat(log).doesNotContain(SECRET, SECRET_WITH_SUFFIX);
        assertThat(TestEncryptors.encryptedValues(contents(file))).extracting(encryptor::decrypt).containsExactly(SECRET, SECRET_WITH_SUFFIX, SECRET);
    }

    @Test
    void upgradeDoesNotLogTheValues() throws Exception {
        com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties v6 =
                new com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties();
        v6.setPassword(PASSWORD);
        v6.applyDefaultsBeforeVersion7();
        String v6Ciphertext = new com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder(v6, "jasypt.test")
                .build()
                .encrypt(SECRET);
        Path file = file("application.properties", "password=ENC(" + v6Ciphertext + ")\n");

        String log = execute(set(new UpgradeMojo(), "path", location(file)));

        assertThat(conversions(log)).containsExactly("Converting the value of 'password' on line 1");
        assertThat(log).doesNotContain(SECRET);
        assertThat(TestEncryptors.encryptedValues(contents(file))).extracting(encryptor::decrypt).containsExactly(SECRET);
    }

    @Test
    void loadDoesNotLogTheValues() throws Exception {
        MavenProject project = new MavenProject();
        Path file = file("application.properties", "password=ENC(" + encryptor.encrypt(SECRET) + ")\n");

        String log = execute(set(set(new LoadMojo(), "path", location(file)), "project", project));

        assertThat(project.getProperties()).containsEntry("password", SECRET);
        assertThat(log).contains("Loaded 'password' property").doesNotContain(SECRET);
    }

    @Test
    void encryptValueDoesNotLogTheValue() throws Exception {
        String log = execute(set(new EncryptValueMojo(), "value", "DEC(" + SECRET + ")"));

        assertThat(log).contains("Encrypting value").doesNotContain(SECRET);
        assertThat(TestEncryptors.encryptedValues(log)).extracting(encryptor::decrypt).containsExactly(SECRET);
    }

    @Test
    void decryptValuePrintsTheValueButDoesNotLogItAtDebug() throws Exception {
        String ciphertext = encryptor.encrypt(SECRET);
        String log = execute(set(new DecryptValueMojo(), "value", ciphertext));

        assertThat(log.trim()).endsWith(SECRET);
        assertThat(log).doesNotContain(ciphertext);
        assertThat(debugRecords(log)).noneMatch(record -> record.contains(SECRET));
    }

    @Test
    void keygenDoesNotLogGeneratedSecretKeyMaterial() throws Exception {
        Path keyFile = dir.resolve("generated.key");
        KeygenMojo mojo = new KeygenMojo();
        set(mojo, "suite", "xaes-256-gcm");
        set(mojo, "out", keyFile.toString());
        String log = execute(mojo);
        String keyMaterial = java.nio.file.Files.readString(keyFile).trim();

        assertThat(log).contains(keyFile.toString()).doesNotContain(keyMaterial);
    }

    @Test
    void aValueThatCannotBeDecryptedIsNotNamedByItsEncryptedForm() throws Exception {
        String encryptedWithAnotherPassword = TestEncryptors.rejectedBy(encryptor, TestEncryptors.withPassword(OLD_PASSWORD), SECRET);
        Path file = file("application.properties", "password=ENC(" + encryptedWithAnotherPassword + ")\n");

        assertThatThrownBy(() -> execute(set(new DecryptMojo(), "path", location(file))))
                .hasMessageContaining("jasypt.encryptor.*")
                .hasMessageNotContaining(encryptedWithAnotherPassword.substring(0, 20))
                .hasMessageNotContaining(SECRET);
    }
}
