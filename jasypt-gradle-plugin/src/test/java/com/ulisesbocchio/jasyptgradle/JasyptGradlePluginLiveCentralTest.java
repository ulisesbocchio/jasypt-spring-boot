package com.ulisesbocchio.jasyptgradle;

import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "jasypt.test.liveCentral", matches = "true")
class JasyptGradlePluginLiveCentralTest {
    private static final Path TEST_KIT_DIR = Path.of("target", "gradle-test-kit").toAbsolutePath();

    @TempDir
    Path projectDir;

    @BeforeAll
    static void createTestKitDirectory() throws Exception {
        Files.createDirectories(TEST_KIT_DIR);
    }

    @BeforeEach
    void setUp() throws Exception {
        Path resources = projectDir.resolve("src/main/resources");
        Files.createDirectories(resources);
        Files.writeString(resources.resolve("application.properties"), "secret=DEC(plain)\n");
    }

    @Test
    void resolvesPublishedPluginMarkerFromMavenCentral() throws Exception {
        Files.writeString(projectDir.resolve("settings.gradle"), """
                pluginManagement {
                    repositories { mavenCentral() }
                }
                rootProject.name = 'published-jasypt-fixture'
                """);
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'com.github.ulisesbocchio.jasypt' version '6.2.1'
                }
                jasypt { password = 'test-password' }
                """);

        GradleRunner runner = GradleRunner.create()
                .withGradleVersion(Runtime.version().feature() >= 24 ? "9.1.0" : "8.11.1")
                .withTestKitDir(TEST_KIT_DIR.toFile())
                .withProjectDir(projectDir.toFile());

        runner.withArguments("jasyptEncrypt").build();

        Path props = projectDir.resolve("src/main/resources/application.properties");
        assertThat(Files.readString(props)).startsWith("secret=ENC(");
        assertThat(runner.withArguments("jasyptDecrypt").build().getOutput())
                .contains("secret=DEC(plain)");
    }
}
