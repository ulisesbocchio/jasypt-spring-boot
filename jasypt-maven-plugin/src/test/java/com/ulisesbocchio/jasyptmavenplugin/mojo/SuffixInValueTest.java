package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
import org.apache.maven.plugin.MojoExecutionException;
import org.jasypt.encryption.StringEncryptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A secret that contains the suffix, <code>aaa)bbb</code>, in every form a line can take: unquoted, in double and
 * in single quotes, with and without a comment after it, in a properties and in a YAML file, through each goal
 * that reads placeholders. Either the whole secret is handled or the goal refuses; no goal may handle part of it.
 */
class SuffixInValueTest extends MojoTestSupport {

    private static final String SECRET = "aaa)bbb";
    private static final String NEW_PASSWORD = "new-password";

    private final StringEncryptor encryptor = TestEncryptors.withPassword(PASSWORD);

    static Stream<Arguments> lines() {
        List<Arguments> lines = new ArrayList<>();
        for (String fileName : new String[]{"application.properties", "application.yml"}) {
            boolean yaml = fileName.endsWith(".yml");
            for (String quote : new String[]{"", "\"", "'"}) {
                for (String after : new String[]{"", "  ", " # a comment", "\t# a comment", "   # the secret is aaa)bbb in both files",
                        " # rotate (monthly)", "#a comment"}) {
                    boolean clear = !quote.isEmpty()
                            || !(after.startsWith("#") || (after.endsWith(")") && !yaml));
                    lines.add(Arguments.of(fileName, yaml ? "password: " : "password=", quote, after, clear));
                }
            }
        }
        return lines.stream();
    }

    @ParameterizedTest(name = "{0}: {1}{2}DEC(aaa)bbb){2}{3}")
    @MethodSource("lines")
    void everyGoalHandlesTheWholeValueOrRefuses(String fileName, String key, String quote, String after, boolean clear) throws Exception {
        String head = key.replace("password", "user") + "demo\n";
        String tail = "\n" + key.replace("password", "last") + "(9)\n";
        String plainLine = key + quote + "DEC(" + SECRET + ")" + quote + after;

        Path file = file(fileName, head + plainLine + tail);
        if (clear) {
            execute(set(new EncryptMojo(), "path", location(file)));
            assertThat(contents(file)).isEqualTo(head + encryptedLine(key, quote, after, theOnlyValue(file, encryptor)) + tail);
        } else {
            assertThatThrownBy(() -> execute(set(new EncryptMojo(), "path", location(file))))
                    .isInstanceOf(MojoExecutionException.class)
                    .hasMessageContaining("Error Encrypting: cannot tell where the value of 'password' on line 2 ends")
                    .hasMessageNotContaining("aaa").hasMessageNotContaining("bbb");
            assertThat(contents(file)).isEqualTo(head + plainLine + tail);
        }

        String encrypted = head + encryptedLine(key, quote, after, encryptor.encrypt(SECRET)) + tail;
        file(fileName, encrypted);
        assertThat(execute(set(new DecryptMojo(), "path", location(file)))).contains("\n" + head + plainLine + tail);
        assertThat(contents(file)).isEqualTo(encrypted);

        systemProperty("jasypt.encryptor.password", NEW_PASSWORD);
        execute(set(set(new ReencryptMojo(), "path", location(file)), "oldPassword", PASSWORD));
        assertThat(contents(file)).isEqualTo(
                head + encryptedLine(key, quote, after, theOnlyValue(file, TestEncryptors.withPassword(NEW_PASSWORD))) + tail);

        systemProperty("jasypt.encryptor.password", PASSWORD);
        file(fileName, head + encryptedLine(key, quote, after, TestEncryptors.withVersion2Defaults(PASSWORD).encrypt(SECRET)) + tail);
        execute(set(set(new UpgradeMojo(), "path", location(file)), "oldMajorVersion", 2));
        assertThat(contents(file)).isEqualTo(head + encryptedLine(key, quote, after, theOnlyValue(file, encryptor)) + tail);
    }

    /**
     * The examples in the README are run as they are printed there, so the documentation cannot say one thing and
     * the plugin do another.
     */
    @Test
    void theReadmeExamplesAreEncryptedAsTheReadmeSays() throws Exception {
        String readme = contents(Paths.get("README.md"));
        int start = readme.indexOf("#### Values that contain `)`");
        assertThat(start).as("README section about values that contain the suffix").isPositive();
        String section = readme.substring(start, readme.indexOf("\n### ", start));

        List<String> seen = new ArrayList<>();
        Matcher blocks = Pattern.compile("```(properties|yaml)\\n(.*?)```", Pattern.DOTALL).matcher(section);
        while (blocks.find()) {
            String language = blocks.group(1);
            String example = blocks.group(2);
            assertThat(example).contains("DEC(" + SECRET + ")");
            Path file = file("application." + (language.equals("yaml") ? "yml" : "properties"), example);

            execute(set(new EncryptMojo(), "path", location(file)));

            assertThat(contents(file)).as(language + " example").isEqualTo(
                    example.replace("DEC(" + SECRET + ")", "ENC(" + theOnlyValue(file, encryptor) + ")"));
            seen.add(language);
        }
        assertThat(seen).containsExactly("properties", "yaml");
        assertThat(section).contains("password: \"DEC(aaa)bbb)\"   # the secret is aaa)bbb in both files");
    }

    private static String encryptedLine(String key, String quote, String after, String value) {
        return key + quote + "ENC(" + value + ")" + quote + after;
    }

    /** The one encrypted value of the file, after checking that it is the whole secret. */
    private static String theOnlyValue(Path file, StringEncryptor encryptor) throws Exception {
        List<String> values = TestEncryptors.encryptedValues(contents(file));
        assertThat(values).hasSize(1);
        assertThat(encryptor.decrypt(values.get(0))).isEqualTo(SECRET);
        return values.get(0);
    }
}
