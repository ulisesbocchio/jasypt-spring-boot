package com.ulisesbocchio.jasyptgradle;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JasyptGradlePluginTest {
    private static final String LEGACY_VALUE =
            "C6tC9vpXqcuvX04bGNTE1qQK2FjAyCmFqPabbd1ZIAROoRDTR36MO0D+Te/Vw1FkpqV4vFB1+Ew9aLRDgISl9g==";

    private static final Path TEST_KIT_DIR = Path.of("target", "gradle-test-kit").toAbsolutePath();

    @TempDir
    Path projectDir;

    @BeforeAll
    static void createTestKitDirectory() throws Exception {
        Files.createDirectories(TEST_KIT_DIR);
    }

    @BeforeEach
    void setUp() throws Exception {
        Files.writeString(projectDir.resolve("settings.gradle"), "rootProject.name = 'jasypt-fixture'\n");
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'com.github.ulisesbocchio.jasypt'
                }

                jasypt {
                    password = providers.gradleProperty('fixturePassword').orElse('test-password')
                    oldPassword = providers.gradleProperty('fixtureOldPassword')
                    value = providers.gradleProperty('fixtureValue')
                }

                tasks.register('verifyTestRuntime') {
                    doLast { println "FIXTURE_JAVA=${JavaVersion.current().majorVersion}" }
                }
                """);
        Path file = projectDir.resolve("src/main/resources/application.properties");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "secret=DEC(plain)\n");
    }

    @Test
    void encryptsAndDecryptsAConfiguredFile() throws Exception {
        Path file = file();

        BuildResult encryptResult = runner()
                .withArguments("verifyTestRuntime", "jasyptEncrypt")
                .build();

        assertThat(encryptResult.getOutput()).contains("BUILD SUCCESSFUL");
        assertThat(encryptResult.getOutput()).contains("FIXTURE_JAVA=" + Runtime.version().feature());
        assertThat(Files.readString(file)).startsWith("secret=ENC(");

        BuildResult decryptResult = runner()
                .withArguments("jasyptDecrypt")
                .build();

        assertThat(decryptResult.getOutput()).contains("secret=DEC(plain)");
        assertThat(Files.readString(file)).startsWith("secret=ENC(");
    }

    @Test
    void encryptsAndDecryptsAValue() {
        String output = runner().withArguments("jasyptEncryptValue", "-PfixtureValue=plain-value").build().getOutput();
        int start = output.indexOf("ENC(");
        assertThat(start).isNotNegative();
        int end = output.indexOf(')', start);
        assertThat(end).isGreaterThan(start);
        String encrypted = output.substring(start, end + 1);

        assertThat(runner().withArguments("jasyptDecryptValue", "-PfixtureValue=" + encrypted).build().getOutput())
                .contains("plain-value");
    }

    @Test
    void encryptAndDecryptValueSucceedWithoutPropertiesFileAndWithDoubleDashValueAndEnvPassword() throws Exception {
        Files.delete(file());
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'com.github.ulisesbocchio.jasypt'
                }

                jasypt {
                    passwordEnv = 'GRADLE_JASYPT_PASS'
                    value = providers.gradleProperty('fixtureValue')
                }
                """);

        Map<String, String> env = new java.util.HashMap<>(System.getenv());
        env.put("GRADLE_JASYPT_PASS", "env-test-password");

        String output = runner()
                .withEnvironment(env)
                .withArguments("jasyptEncryptValue", "-PfixtureValue=--dash-secret")
                .build()
                .getOutput();
        int start = output.indexOf("ENC(");
        assertThat(start).isNotNegative();
        int end = output.indexOf(')', start);
        String encrypted = output.substring(start, end + 1);

        String decrypted = runner()
                .withEnvironment(env)
                .withArguments("jasyptDecryptValue", "-PfixtureValue=" + encrypted)
                .build()
                .getOutput();
        assertThat(decrypted).contains("--dash-secret");
    }

    @Test
    void subprojectUsesOwnResourcesDirectoryForDefaultConfig() throws Exception {
        Files.writeString(projectDir.resolve("settings.gradle"), """
                rootProject.name = 'multi-fixture'
                include 'sub'
                """);
        Files.writeString(projectDir.resolve("build.gradle"), "");
        Path subDir = projectDir.resolve("sub");
        Files.createDirectories(subDir.resolve("src/main/resources"));
        Files.writeString(subDir.resolve("build.gradle"), """
                plugins {
                    id 'com.github.ulisesbocchio.jasypt'
                }

                jasypt {
                    value = providers.gradleProperty('fixtureValue')
                }
                """);
        Files.writeString(subDir.resolve("src/main/resources/application.properties"),
                "jasypt.encryptor.password=subproject-password\n");

        String output = runner()
                .withArguments(":sub:jasyptEncryptValue", "-PfixtureValue=sub-secret")
                .build()
                .getOutput();
        int start = output.indexOf("ENC(");
        assertThat(start).isNotNegative();
        int end = output.indexOf(')', start);
        String encrypted = output.substring(start, end + 1);

        String decrypted = runner()
                .withArguments(":sub:jasyptDecryptValue", "-PfixtureValue=" + encrypted)
                .build()
                .getOutput();
        assertThat(decrypted).contains("sub-secret");
    }

    @Test
    void reencryptsWithAChangedPassword() throws Exception {
        runner().withArguments("jasyptEncrypt", "-PfixturePassword=old-password").build();
        String before = Files.readString(file());

        runner().withArguments("jasyptReencrypt", "-PfixtureOldPassword=old-password",
                "-PfixturePassword=new-password").build();

        assertThat(Files.readString(file())).isNotEqualTo(before);
        assertThat(runner().withArguments("jasyptDecrypt", "-PfixturePassword=new-password").build().getOutput())
                .contains("secret=DEC(plain)");
    }

    @Test
    void upgradesLegacyCiphertext() throws Exception {
        Files.writeString(file(), "secret=ENC(" + LEGACY_VALUE + ")\n");
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'com.github.ulisesbocchio.jasypt'
                }

                jasypt {
                    password = providers.gradleProperty('fixturePassword').orElse('test-password')
                    oldMajorVersion = 5
                }
                """);

        runner().withArguments("jasyptUpgrade", "-PfixturePassword=legacy-password").build();

        assertThat(Files.readString(file())).doesNotContain(LEGACY_VALUE).startsWith("secret=ENC(");
        assertThat(runner().withArguments("jasyptDecrypt", "-PfixturePassword=legacy-password").build().getOutput())
                .contains("secret=DEC(legacy secret value)");
    }

    @Test
    void upgradesVersion6PbeToVersion7DefaultGcm() throws Exception {
        com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties v6Props =
                new com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties();
        v6Props.setPassword("v6-password");
        v6Props.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
        String v6Ciphertext = new com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder(v6Props, "jasypt.encryptor")
                .build()
                .encrypt("gradle-v6-pbe-secret");

        Files.writeString(file(), "secret=ENC(" + v6Ciphertext + ")\n");

        // Default oldMajorVersion is 6 in 7.0+
        runner().withArguments("jasyptUpgrade", "-PfixturePassword=v6-password").build();

        String upgraded = Files.readString(file());
        assertThat(upgraded).doesNotContain(v6Ciphertext).startsWith("secret=ENC(");
        String b64 = upgraded.replace("secret=ENC(", "").replace(")", "").trim();
        assertThat(java.util.Base64.getDecoder().decode(b64))
                .startsWith(new byte[]{'J', 'S', 'B', 2});
        assertThat(runner().withArguments("jasyptDecrypt", "-PfixturePassword=v6-password").build().getOutput())
                .contains("secret=DEC(gradle-v6-pbe-secret)");
    }

    @Test
    void upgradesVersion6RawRsaToHardenedOaepHybrid() throws Exception {
        java.security.KeyPairGenerator generator = java.security.KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        java.security.KeyPair keyPair = generator.generateKeyPair();
        String pubB64 = java.util.Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());
        String privB64 = java.util.Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());

        com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig v6 =
                new com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig();
        v6.setPublicKey(pubB64);
        v6.setPrivateKey(privB64);
        v6.setAlgorithm("RSA");
        v6.setHybrid(false);
        v6.setStrictHybrid(false);
        v6.setHybridAuthenticatedEnvelope(false);
        v6.setMinKeyBits(0);
        String v6Ciphertext = new com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor(v6)
                .encrypt("gradle-rsa-secret");

        Path configFile = projectDir.resolve("hardened.properties");
        Files.writeString(configFile,
                "jasypt.encryptor.public-key-string=" + pubB64 + "\n"
                        + "jasypt.encryptor.private-key-string=" + privB64 + "\n");
        Files.writeString(file(), "secret=ENC(" + v6Ciphertext + ")\n");
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'com.github.ulisesbocchio.jasypt'
                }
                jasypt {
                    config = '%s'
                }
                """.formatted(configFile.toUri().toString()));

        runner().withArguments("jasyptUpgrade").build();

        String upgradedContent = Files.readString(file());
        assertThat(upgradedContent).doesNotContain(v6Ciphertext).startsWith("secret=ENC(");
        String upgradedValue = upgradedContent.replace("secret=ENC(", "").replace(")", "").trim();
        assertThat(java.util.Base64.getDecoder().decode(upgradedValue))
                .startsWith("JASYPT-HYBRID-GCM2\0".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(runner().withArguments("jasyptDecrypt").build().getOutput())
                .contains("secret=DEC(gradle-rsa-secret)");
    }

    @Test
    void reencryptsRawRsaToHardenedOaepHybrid() throws Exception {
        java.security.KeyPairGenerator generator = java.security.KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        java.security.KeyPair keyPair = generator.generateKeyPair();
        String pubB64 = java.util.Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());
        String privB64 = java.util.Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());

        com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig oldConfig =
                new com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig();
        oldConfig.setPublicKey(pubB64);
        oldConfig.setPrivateKey(privB64);
        oldConfig.setAlgorithm("RSA/ECB/PKCS1Padding");
        oldConfig.setHybrid(false);
        oldConfig.setStrictHybrid(false);
        oldConfig.setHybridAuthenticatedEnvelope(false);
        String oldCiphertext = new com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor(oldConfig)
                .encrypt("gradle-reencrypt-rsa-secret");

        Path configFile = projectDir.resolve("hardened-reencrypt.properties");
        Files.writeString(configFile,
                "jasypt.encryptor.public-key-string=" + pubB64 + "\n"
                        + "jasypt.encryptor.private-key-string=" + privB64 + "\n"
                        + "jasypt.encryptor.asymmetric-algorithm=RSA/ECB/OAEPWithSHA-256AndMGF1Padding\n"
                        + "jasypt.encryptor.asymmetric-hybrid=true\n"
                        + "jasypt.encryptor.asymmetric-strict-hybrid=true\n"
                        + "jasypt.encryptor.asymmetric-hybrid-authenticated=true\n"
                        + "jasypt.encryptor.asymmetric-min-key-bits=2048\n");
        Files.writeString(file(), "secret=ENC(" + oldCiphertext + ")\n");
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'com.github.ulisesbocchio.jasypt'
                }
                jasypt {
                    config = '%s'
                    oldPrivateKeyString = '%s'
                    oldAsymmetricAlgorithm = 'RSA/ECB/PKCS1Padding'
                    oldAsymmetricHybrid = false
                    oldAsymmetricStrictHybrid = false
                    oldAsymmetricMinKeyBits = 2048
                }
                """.formatted(configFile.toUri().toString(), privB64));

        runner().withArguments("jasyptReencrypt").build();

        String reencryptedContent = Files.readString(file());
        assertThat(reencryptedContent).doesNotContain(oldCiphertext).startsWith("secret=ENC(");
        String reencryptedValue = reencryptedContent.replace("secret=ENC(", "").replace(")", "").trim();
        assertThat(java.util.Base64.getDecoder().decode(reencryptedValue))
                .startsWith("JASYPT-HYBRID-GCM2\0".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(runner().withArguments("jasyptDecrypt").build().getOutput())
                .contains("secret=DEC(gradle-reencrypt-rsa-secret)");
    }

    @Test
    void inspectsEncryptedFileAndEmitsCycloneDxCbomWithoutKeys() throws Exception {
        runner().withArguments("jasyptEncrypt").build();
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'com.github.ulisesbocchio.jasypt'
                }

                jasypt {
                    inspectFormat = 'cbom'
                }
                """);

        String output = runner().withArguments("jasyptInspect").build().getOutput();
        assertThat(output)
                .contains("\"bomFormat\": \"CycloneDX\"")
                .contains("\"specVersion\": \"1.6\"")
                .contains("JSB_V2_AES_256_GCM");

        // When inspectFailOn matches, Gradle must still emit the report before failing
        Files.writeString(file(), "legacy.secret=ENC(MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=)\n");
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'com.github.ulisesbocchio.jasypt'
                }

                jasypt {
                    inspectFormat = 'text'
                    inspectFailOn = 'legacy'
                }
                """);
        String failedOutput = runner().withArguments("jasyptInspect").buildAndFail().getOutput();
        assertThat(failedOutput)
                .contains("legacy.secret")
                .contains("OPAQUE_UNVERSIONED");
    }

    @Test
    void keygenAndArgon2idXaes256GcmRoundTripInGradle() throws Exception {
        Path keyFile = projectDir.resolve("xaes.key");
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'com.github.ulisesbocchio.jasypt'
                }

                jasypt {
                    suite = 'xaes-256-gcm'
                    keyOut = layout.projectDirectory.file('xaes.key')
                }
                """);

        runner().withArguments("jasyptKeygen").build();
        assertThat(keyFile).isRegularFile();
        String b64Key = Files.readString(keyFile).trim();
        assertThat(java.util.Base64.getDecoder().decode(b64Key)).hasSize(32);

        // Encrypt & inspect with Argon2id + XAES-256-GCM JSB3
        Path cfg = projectDir.resolve("argon2.properties");
        Files.writeString(cfg,
                "jasypt.encryptor.suite=argon2id-xaes-256-gcm\n"
                        + "jasypt.encryptor.key-id=k2027\n"
                        + "jasypt.encryptor.argon2.memory-kib=1024\n"
                        + "jasypt.encryptor.argon2.iterations=2\n");
        Files.writeString(file(), "db.password=DEC(gradle-argon2-secret)\n");
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'com.github.ulisesbocchio.jasypt'
                }

                jasypt {
                    config = '%s'
                    password = 'gradle-argon-password'
                    inspectFormat = 'text'
                }
                """.formatted(cfg.toUri().toString()));

        runner().withArguments("jasyptEncrypt").build();
        assertThat(runner().withArguments("jasyptDecrypt").build().getOutput())
                .contains("db.password=DEC(gradle-argon2-secret)");
        assertThat(runner().withArguments("jasyptInspect").build().getOutput())
                .contains("JSB_V3_ARGON2ID_XAES_256_GCM");
    }

    @Test
    void pluginMarkerPomMatchesGradlePluginCoordinates() throws Exception {
        Path markerPom = Path.of("..", "jasypt-gradle-plugin-marker", "pom.xml").normalize();
        assertThat(markerPom).isRegularFile();
        javax.xml.parsers.DocumentBuilderFactory dbf = javax.xml.parsers.DocumentBuilderFactory.newInstance();
        dbf.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        org.w3c.dom.Document doc = dbf.newDocumentBuilder().parse(markerPom.toFile());
        doc.getDocumentElement().normalize();

        javax.xml.xpath.XPath xpath = javax.xml.xpath.XPathFactory.newInstance().newXPath();
        assertThat(xpath.evaluate("/project/groupId", doc).trim())
                .isEqualTo("com.github.ulisesbocchio.jasypt");
        assertThat(xpath.evaluate("/project/artifactId", doc).trim())
                .isEqualTo("com.github.ulisesbocchio.jasypt.gradle.plugin");
        assertThat(xpath.evaluate("/project/dependencies/dependency[1]/groupId", doc).trim())
                .isEqualTo("com.github.ulisesbocchio");
        assertThat(xpath.evaluate("/project/dependencies/dependency[1]/artifactId", doc).trim())
                .isEqualTo("jasypt-gradle-plugin");
        assertThat(xpath.evaluate("/project/dependencies/dependency[1]/version", doc).trim())
                .isEqualTo("${project.version}");
    }

    private Path file() {
        return projectDir.resolve("src/main/resources/application.properties");
    }

    private GradleRunner runner() {
        // Gradle provides its own API and Groovy; injecting Maven's copies breaks newer distributions.
        List<File> pluginClasspath = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                .map(File::new)
                .filter(file -> !file.getName().startsWith("gradle-api-"))
                .filter(file -> !file.getName().startsWith("gradle-test-kit-"))
                .filter(file -> !file.getName().startsWith("groovy-"))
                .toList();
        return publishedRunner().withPluginClasspath(pluginClasspath);
    }

    private GradleRunner publishedRunner() {
        return GradleRunner.create()
                .withGradleVersion(Runtime.version().feature() >= 24 ? "9.1.0" : "8.11.1")
                .withTestKitDir(TEST_KIT_DIR.toFile())
                .withProjectDir(projectDir.toFile());
    }
}
