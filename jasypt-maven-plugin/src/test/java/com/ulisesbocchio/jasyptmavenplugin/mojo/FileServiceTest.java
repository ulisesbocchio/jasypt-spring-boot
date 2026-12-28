package com.ulisesbocchio.jasyptmavenplugin.mojo;

import org.apache.maven.plugin.MojoExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileServiceTest {

    private static final String TEXT = "# contraseña — 密码\nkey=grüß dich\n";

    @TempDir
    Path dir;

    @Test
    void readsAndWritesUtf8ByDefault() throws Exception {
        Path file = dir.resolve("a.properties");

        FileService.write(file, TEXT);

        assertThat(Files.readAllBytes(file)).isEqualTo(TEXT.getBytes(StandardCharsets.UTF_8));
        assertThat(FileService.read(file)).isEqualTo(TEXT);
    }

    @Test
    void readsAndWritesTheGivenEncoding() throws Exception {
        Path file = dir.resolve("a.properties");
        String latin1Text = "key=grüß dich\n";

        FileService.write(file, latin1Text, StandardCharsets.ISO_8859_1);

        assertThat(Files.readAllBytes(file)).isEqualTo(latin1Text.getBytes(StandardCharsets.ISO_8859_1));
        assertThat(FileService.read(file, StandardCharsets.ISO_8859_1)).isEqualTo(latin1Text);
    }

    @Test
    void readFailsInsteadOfReplacingBytesThatAreNotValidInTheEncoding() throws Exception {
        Path file = dir.resolve("a.properties");
        Files.write(file, "key=grüß dich\n".getBytes(StandardCharsets.ISO_8859_1));

        assertThatThrownBy(() -> FileService.read(file))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("a.properties")
                .hasMessageContaining("UTF-8")
                .hasMessageContaining("jasypt.plugin.encoding");
    }

    @Test
    void readAndLoadFailForAMissingFile() {
        Path missing = dir.resolve("missing.properties");

        assertThatThrownBy(() -> FileService.read(missing))
                .isInstanceOf(MojoExecutionException.class).hasMessageContaining("Unable to read file");
        assertThatThrownBy(() -> FileService.load(missing, new Properties()))
                .isInstanceOf(MojoExecutionException.class).hasMessageContaining("Unable to load file");
    }

    @Test
    void writeFailsWhenTheDirectoryDoesNotExist() {
        Path file = dir.resolve("missing-dir").resolve("a.properties");

        assertThatThrownBy(() -> FileService.write(file, TEXT))
                .isInstanceOf(MojoExecutionException.class).hasMessageContaining("Unable to write file");
    }

    @Test
    void loadsPropertiesIntoTheGivenObject() throws Exception {
        Path file = dir.resolve("a.properties");
        Files.write(file, "# comment\na=1\nb = two words\n".getBytes(StandardCharsets.ISO_8859_1));
        Properties properties = new Properties();
        properties.setProperty("existing", "kept");

        FileService.load(file, properties);

        assertThat(properties).containsEntry("a", "1").containsEntry("b", "two words").containsEntry("existing", "kept").hasSize(3);
    }

    @Test
    void writeFailsOnUnmappableCharactersAndLeavesExistingFileUntouched() throws Exception {
        Path file = dir.resolve("latin1.properties");
        Files.writeString(file, "original=kept\n", StandardCharsets.ISO_8859_1);

        assertThatThrownBy(() -> FileService.write(file, "key=密码\n", StandardCharsets.ISO_8859_1))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("ISO-8859-1");

        assertThat(Files.readString(file, StandardCharsets.ISO_8859_1)).isEqualTo("original=kept\n");
    }

    @Test
    void writeRefusesSymbolicLinksAndLeavesNoTempFiles() throws Exception {
        Path target = dir.resolve("real.properties");
        Files.writeString(target, "original=kept\n", StandardCharsets.UTF_8);
        Path link = dir.resolve("link.properties");
        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            return; // Symlinks unsupported in this environment
        }

        assertThatThrownBy(() -> FileService.write(link, "mutated=true\n"))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("symbolic link");
        assertThat(Files.readString(target, StandardCharsets.UTF_8)).isEqualTo("original=kept\n");

        FileService.write(target, "updated=true\n");
        assertThat(Files.readString(target, StandardCharsets.UTF_8)).isEqualTo("updated=true\n");
        try (var stream = Files.list(dir)) {
            assertThat(stream.map(p -> p.getFileName().toString()))
                    .noneMatch(name -> name.startsWith(".jasypt-") && name.endsWith(".tmp"));
        }
    }
}
