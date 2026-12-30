package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoadMojoTest extends MojoTestSupport {

    private final StringEncryptor encryptor = TestEncryptors.withPassword(PASSWORD);
    private final MavenProject project = new MavenProject();

    private LoadMojo mojoFor(Path file) {
        return set(set(new LoadMojo(), "path", location(file)), "project", project);
    }

    @Test
    void loadsDecryptedPropertiesIntoTheProject() throws Exception {
        project.getProperties().setProperty("existing", "kept");
        Path file = file("application.properties", "db.user=demo\ndb.password=ENC(" + encryptor.encrypt("s3cret") + ")\n");

        String log = execute(mojoFor(file));

        assertThat(project.getProperties())
                .containsEntry("db.user", "demo")
                .containsEntry("db.password", "s3cret")
                .containsEntry("existing", "kept")
                .hasSize(3);
        assertThat(log).contains("Loaded 'db.user' property").contains("Loaded 'db.password' property").doesNotContain("s3cret");
    }

    @Test
    void prefixesThePropertyNames() throws Exception {
        Path file = file("application.properties", "db.password=ENC(" + encryptor.encrypt("s3cret") + ")\n");

        execute(set(mojoFor(file), "keyPrefix", "cfg."));

        assertThat(project.getProperties()).containsEntry("cfg.db.password", "s3cret").hasSize(1);
    }

    @Test
    void honorsCustomEncryptPrefixAndSuffixWithoutJasyptEncryptableProperties() throws Exception {
        Path file = file("application.properties",
                "db.password=CUSTOM[" + encryptor.encrypt("custom-s3cret") + "]\n"
                        + "plain=hello\n");

        LoadMojo mojo = set(set(mojoFor(file), "encryptPrefix", "CUSTOM["), "encryptSuffix", "]");
        execute(mojo);

        assertThat(project.getProperties())
                .containsEntry("db.password", "custom-s3cret")
                .containsEntry("plain", "hello")
                .hasSize(2);
    }

    @Test
    void supportsOneSidedAndWhitespaceContainingDelimitersInLoad() throws Exception {
        Path oneSided = file("one-sided.properties", "db.password=ENC(" + encryptor.encrypt("one-sided") + "\n");
        MavenProject oneSidedProject = new MavenProject();
        LoadMojo oneSidedMojo = set(set(set(set(new LoadMojo(), "path", location(oneSided)),
                "project", oneSidedProject), "encryptPrefix", "ENC("), "encryptSuffix", "");
        execute(oneSidedMojo);
        assertThat(oneSidedProject.getProperties()).containsEntry("db.password", "one-sided");

        Path wsSuffix = file("ws-suffix.properties", "db.password=CUSTOM[" + encryptor.encrypt("ws-delim") + "] \n");
        MavenProject wsProject = new MavenProject();
        LoadMojo wsMojo = set(set(set(set(new LoadMojo(), "path", location(wsSuffix)),
                "project", wsProject), "encryptPrefix", "CUSTOM["), "encryptSuffix", "] ");
        execute(wsMojo);
        assertThat(wsProject.getProperties()).containsEntry("db.password", "ws-delim");
    }

    @Test
    void escapesControlCharactersInLoggedKeysWithoutChangingLoadedKeys() throws Exception {
        String key = "line\ninjected\r\t\u001b[31m\u007f\u0085\u2028\u202e\udb40\udc01'\\end";
        Path file = file("application.properties",
                "line\\ninjected\\r\\t\\u001b[31m\\u007f\\u0085\\u2028\\u202e\\udb40\\udc01'\\\\end=synthetic-value\n");

        String log = execute(set(mojoFor(file), "keyPrefix", "cfg."));

        assertThat(project.getProperties()).containsEntry("cfg." + key, "synthetic-value").hasSize(1);
        assertThat(log).contains("Loaded 'line\\ninjected\\r\\t\\u001b[31m\\u007f\\u0085\\u2028\\u202e\\udb40\\udc01\\'\\\\end' property")
                .doesNotContain(key, "\u001b", "\u007f", "\u0085", "\u2028", "\u202e", "\udb40\udc01", "synthetic-value");
    }

    @Test
    void reportsAFileWithoutProperties() throws Exception {
        Path file = file("application.properties", "# nothing here\n");

        assertThat(execute(mojoFor(file))).contains("No properties found");
        assertThat(project.getProperties()).isEmpty();
    }

    @Test
    void failsWhenTheFileDoesNotExist() {
        assertThatThrownBy(() -> execute(mojoFor(dir.resolve("missing.properties"))))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("Unable to load file");
    }
}
