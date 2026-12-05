package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;
import org.jasypt.encryption.StringEncryptor;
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
