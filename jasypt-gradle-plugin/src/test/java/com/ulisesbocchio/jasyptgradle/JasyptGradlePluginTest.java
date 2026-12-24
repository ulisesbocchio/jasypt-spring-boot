package com.ulisesbocchio.jasyptgradle;

import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class JasyptGradlePluginTest {
    @TempDir
    Path projectDir;

    @Test
    void encryptsAndDecryptsAConfiguredFile() throws Exception {
        Assumptions.assumeTrue(Runtime.version().feature() < 25,
                "Gradle 8.10 TestKit does not support running on Java 25");
        Files.writeString(projectDir.resolve("settings.gradle"), "rootProject.name = 'jasypt-fixture'\n");
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'com.github.ulisesbocchio.jasypt'
                }

                jasypt {
                    password = 'test-password'
                }
                """);
        Path file = projectDir.resolve("src/main/resources/application.properties");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "secret=DEC(plain)\n");

        BuildResult encryptResult = runner()
                .withArguments("jasyptEncrypt")
                .build();

        assertThat(encryptResult.getOutput()).contains("BUILD SUCCESSFUL");
        assertThat(Files.readString(file)).startsWith("secret=ENC(");

        BuildResult decryptResult = runner()
                .withArguments("jasyptDecrypt")
                .build();

        assertThat(decryptResult.getOutput()).contains("secret=DEC(plain)");
    }

    private GradleRunner runner() {
        List<File> pluginClasspath = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                .map(File::new)
                .toList();
        return GradleRunner.create()
                .withGradleVersion("8.10")
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath(pluginClasspath);
    }
}
