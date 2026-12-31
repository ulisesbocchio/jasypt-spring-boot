package com.ulisesbocchio.jasyptcli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JasyptCli72Test {

    @TempDir
    Path tempDir;

    @Test
    void keygenWrapDekAndEndToEndJsb3XaesArgon2AndPostQuantumRoundTrip() throws Exception {
        // 1. Keygen symmetric XAES-256-GCM key to file
        Path xaesKey = tempDir.resolve("xaes.key");
        RunResult kgSym = runCli(Map.of(), "", "keygen", "--suite", "xaes-256-gcm", "--out", xaesKey.toString());
        assertThat(kgSym.code).isZero();
        assertThat(Base64.getDecoder().decode(Files.readString(xaesKey).trim())).hasSize(32);

        // Encrypt & decrypt with XAES-256-GCM + key-id
        RunResult encXaes = runCli(Map.of(), "",
                "encrypt-value",
                "--suite", "xaes-256-gcm",
                "--key-id", "k2027q1",
                "--gcm-secret-key-location", "file:" + xaesKey,
                "--value", "xaes-cli-secret");
        assertThat(encXaes.code).isZero();
        String xaesEnc = encXaes.stdout.trim();
        assertThat(xaesEnc).startsWith("ENC(").endsWith(")");

        RunResult decXaes = runCli(Map.of(), "",
                "decrypt-value",
                "--suite", "xaes-256-gcm",
                "--gcm-secret-key-location", "file:" + xaesKey,
                "--value", xaesEnc);
        assertThat(decXaes.code).isZero();
        assertThat(decXaes.stdout.trim()).isEqualTo("xaes-cli-secret");

        // 2. Argon2id + XAES-256-GCM via stdin
        RunResult encArgon = runCli(Map.of("PW", "argon-cli-pw"), "argon-cli-secret",
                "encrypt-value",
                "--suite", "argon2id-xaes-256-gcm",
                "--key-id", "pw-v1",
                "--argon2-memory-kib", "1024",
                "--argon2-iterations", "2",
                "--password-env", "PW",
                "--value-stdin");
        assertThat(encArgon.code).isZero();
        String argonEnc = encArgon.stdout.trim();

        RunResult decArgon = runCli(Map.of("PW", "argon-cli-pw"), "",
                "decrypt-value",
                "--suite", "argon2id-xaes-256-gcm",
                "--password-env", "PW",
                "--value", argonEnc);
        assertThat(decArgon.code).isZero();
        assertThat(decArgon.stdout.trim()).isEqualTo("argon-cli-secret");

        // 3. Keygen PQ/T Hybrid (P-384 + ML-KEM-1024) + wrap-dek + compact property encryption + CBOM inspect!
        Path pubPem = tempDir.resolve("pq.pub.pem");
        Path privPem = tempDir.resolve("pq.priv.pem");
        RunResult kgPq = runCli(Map.of(), "",
                "keygen", "--suite", "p384-ml-kem-1024",
                "--public-out", pubPem.toString(),
                "--private-out", privPem.toString());
        assertThat(kgPq.code).isZero();
        assertThat(Files.readString(pubPem)).contains("BEGIN JASYPT PQ PUBLIC KEY");
        assertThat(Files.readString(privPem)).contains("BEGIN JASYPT PQ PRIVATE KEY");

        RunResult wrapDek = runCli(Map.of(), "",
                "wrap-dek",
                "--pq-public-key-location", "file:" + pubPem);
        assertThat(wrapDek.code).isZero();
        String wrappedDek = wrapDek.stdout.trim();
        assertThat(wrappedDek).startsWith("ENC(").endsWith(")");

        RunResult encWrapped = runCli(Map.of(), "",
                "encrypt-value",
                "--pq-private-key-location", "file:" + privPem,
                "--wrapped-dek", wrappedDek,
                "--key-id", "pq-dek-1",
                "--value", "compact-pq-cli-secret");
        assertThat(encWrapped.code).isZero();
        String compactCt = encWrapped.stdout.trim();
        assertThat(compactCt.length()).isLessThan(170);

        RunResult decWrapped = runCli(Map.of(), "",
                "decrypt-value",
                "--pq-private-key-location", "file:" + privPem,
                "--wrapped-dek", wrappedDek,
                "--value", compactCt);
        assertThat(decWrapped.code).isZero();
        assertThat(decWrapped.stdout.trim()).isEqualTo("compact-pq-cli-secret");

        // 4. Inspect wrapped DEK (P-384 + ML-KEM-1024) as CycloneDX 1.6 CBOM -> zero findings!
        RunResult inspectPq = runCli(Map.of(), "",
                "inspect", "--value", wrappedDek, "--format", "cbom", "--fail-on", "any");
        assertThat(inspectPq.code).isZero();
        assertThat(inspectPq.stdout)
                .contains("\"primitive\": \"kem\"")
                .contains("\"nistQuantumSecurityLevel\": 5")
                .contains("JSB_V3_P384_ML_KEM_1024");

        // 5. File decrypt preserves jasypt.encryptor.wrapped-dek metadata while decrypting real secrets
        Path ymlFile = tempDir.resolve("application.yml");
        Files.writeString(ymlFile, "jasypt:\n  encryptor:\n    wrapped-dek: " + wrappedDek
                + "\napp:\n  secret: " + compactCt + "\n", StandardCharsets.UTF_8);
        RunResult decFile = runCli(Map.of(), "",
                "decrypt",
                "--file", ymlFile.toString(),
                "--pq-private-key-location", "file:" + privPem,
                "--wrapped-dek", wrappedDek);
        assertThat(decFile.code).isZero();
        assertThat(decFile.stdout)
                .contains("wrapped-dek: " + wrappedDek)
                .contains("secret: DEC(compact-pq-cli-secret)");

        // 6. wrap-dek with an existing wrapped-dek in config still wraps with the master encryptor, not the old DEK
        RunResult rotatedDek = runCli(Map.of(), "",
                "wrap-dek",
                "--pq-public-key-location", "file:" + pubPem,
                "--pq-private-key-location", "file:" + privPem,
                "--wrapped-dek", wrappedDek);
        assertThat(rotatedDek.code).isZero();
        RunResult inspectRotated = runCli(Map.of(), "",
                "inspect", "--value", rotatedDek.stdout.trim(), "--format", "json");
        assertThat(inspectRotated.code).isZero();
        assertThat(inspectRotated.stdout).contains("JSB_V3_P384_ML_KEM_1024");

        // 7. Upgrade 6.x PBE file directly into JSB3 Argon2id
        Path v6Props = tempDir.resolve("v6.properties");
        var v6Cfg = new com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties();
        v6Cfg.setPassword("upgrade-pw");
        v6Cfg.applyDefaultsBeforeVersion7();
        String v6Ct = new com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder(v6Cfg, "jasypt.encryptor")
                .build().encrypt("migrated-v6-secret");
        Files.writeString(v6Props, "db.secret=ENC(" + v6Ct + ")\n", StandardCharsets.UTF_8);
        RunResult upgraded = runCli(Map.of("UPW", "upgrade-pw"), "",
                "upgrade",
                "--file", v6Props.toString(),
                "--password-env", "UPW",
                "--suite", "argon2id-xaes-256-gcm",
                "--argon2-memory-kib", "1024",
                "--argon2-iterations", "1");
        assertThat(upgraded.code).isZero();
        RunResult decUpgraded = runCli(Map.of("UPW", "upgrade-pw"), "",
                "decrypt",
                "--file", v6Props.toString(),
                "--password-env", "UPW",
                "--suite", "argon2id-xaes-256-gcm");
        assertThat(decUpgraded.code).isZero();
        assertThat(decUpgraded.stdout).contains("db.secret=DEC(migrated-v6-secret)");

        // 8. keygen rejects equal --public-out/--private-out and rejects partial public-only output before writing
        Path samePath = tempDir.resolve("same.pem");
        RunResult badKg = runCli(Map.of(), "",
                "keygen", "--suite", "p384-ml-kem-1024",
                "--public-out", samePath.toString(),
                "--private-out", tempDir.resolve("./same.pem").toString());
        assertThat(badKg.code).isNotZero();
        assertThat(samePath).doesNotExist();

        Path pubOnlyPath = tempDir.resolve("pub-only.pem");
        RunResult partialKg = runCli(Map.of(), "",
                "keygen", "--suite", "p384-ml-kem-1024",
                "--public-out", pubOnlyPath.toString());
        assertThat(partialKg.code).isNotZero();
        assertThat(pubOnlyPath).doesNotExist();

        // 9. reencrypt into wrapped-dek with same master preserves destination wrapped-dek metadata
        Path migrateFile = tempDir.resolve("migrate-wrapped.yml");
        RunResult oldGcmEnc = runCli(Map.of(), "",
                "encrypt-value",
                "--gcm-secret-key-location", "file:" + xaesKey,
                "--value", "migrated-gcm-to-wrapped-dek");
        assertThat(oldGcmEnc.code).isZero();
        RunResult gcmWrappedDek = runCli(Map.of(), "",
                "wrap-dek",
                "--gcm-secret-key-location", "file:" + xaesKey);
        assertThat(gcmWrappedDek.code).isZero();
        String gcmDestDek = gcmWrappedDek.stdout.trim();
        Files.writeString(migrateFile,
                "jasypt:\n  encryptor:\n    wrapped-dek: " + gcmDestDek + "\napp:\n  secret: " + oldGcmEnc.stdout.trim() + "\n",
                StandardCharsets.UTF_8);
        RunResult reencSameMaster = runCli(Map.of(), "",
                "reencrypt",
                "--file", migrateFile.toString(),
                "--gcm-secret-key-location", "file:" + xaesKey,
                "--wrapped-dek", gcmDestDek,
                "--old-gcm-secret-key-location", "file:" + xaesKey);
        assertThat(reencSameMaster.code).isZero();
        assertThat(Files.readString(migrateFile)).contains("wrapped-dek: " + gcmDestDek);
        RunResult decMigrated = runCli(Map.of(), "",
                "decrypt",
                "--file", migrateFile.toString(),
                "--gcm-secret-key-location", "file:" + xaesKey,
                "--wrapped-dek", gcmDestDek);
        assertThat(decMigrated.code).isZero();
        assertThat(decMigrated.stdout)
                .contains("wrapped-dek: " + gcmDestDek)
                .contains("secret: DEC(migrated-gcm-to-wrapped-dek)");

        // 10. reencrypt rotates JSB3 wrapped-dek file to a new wrapped-dek using --old-suite/--old-wrapped-dek
        RunResult newXaesDek = runCli(Map.of(), "",
                "wrap-dek", "--suite", "xaes-256-gcm", "--gcm-secret-key-location", "file:" + xaesKey);
        assertThat(newXaesDek.code).isZero();
        String newDekStr = newXaesDek.stdout.trim();
        Path rotateDekFile = tempDir.resolve("rotate-dek.yml");
        Files.writeString(rotateDekFile,
                "jasypt:\n  encryptor:\n    wrapped-dek: " + wrappedDek + "\napp:\n  secret: " + compactCt + "\n",
                StandardCharsets.UTF_8);
        RunResult rotatedFile = runCli(Map.of(), "",
                "reencrypt",
                "--file", rotateDekFile.toString(),
                "--suite", "xaes-256-gcm",
                "--gcm-secret-key-location", "file:" + xaesKey,
                "--wrapped-dek", newDekStr,
                "--old-pq-private-key-location", "file:" + privPem,
                "--old-wrapped-dek", wrappedDek);
        assertThat(rotatedFile.code).isZero();
        assertThat(Files.readString(rotateDekFile))
                .contains("wrapped-dek: " + newDekStr)
                .doesNotContain(wrappedDek);
        RunResult decRotatedDek = runCli(Map.of(), "",
                "decrypt",
                "--file", rotateDekFile.toString(),
                "--suite", "xaes-256-gcm",
                "--gcm-secret-key-location", "file:" + xaesKey,
                "--wrapped-dek", newDekStr);
        assertThat(decRotatedDek.code).isZero();
        assertThat(decRotatedDek.stdout)
                .contains("wrapped-dek: " + newDekStr)
                .contains("secret: DEC(compact-pq-cli-secret)");

        // 11. reencrypt rotates raw (non-ENC) wrapped-dek tokens AND rejects wrapped-dek -> direct transition
        String rawOldDek = wrappedDek.substring(4, wrappedDek.length() - 1);
        String rawNewDek = newDekStr.substring(4, newDekStr.length() - 1);
        Path rawDekFile = tempDir.resolve("raw-dek.yml");
        Files.writeString(rawDekFile,
                "jasypt:\n  encryptor:\n    wrapped-dek: " + rawOldDek + "\napp:\n  secret: " + compactCt + "\n",
                StandardCharsets.UTF_8);
        RunResult directFail = runCli(Map.of(), "",
                "reencrypt",
                "--file", rawDekFile.toString(),
                "--suite", "xaes-256-gcm",
                "--gcm-secret-key-location", "file:" + xaesKey,
                "--old-pq-private-key-location", "file:" + privPem,
                "--old-wrapped-dek", rawOldDek);
        assertThat(directFail.code).isNotZero();
        assertThat(directFail.stderr).contains("wrapped-dek");

        RunResult rotatedRawDek = runCli(Map.of(), "",
                "reencrypt",
                "--file", rawDekFile.toString(),
                "--suite", "xaes-256-gcm",
                "--gcm-secret-key-location", "file:" + xaesKey,
                "--wrapped-dek", newDekStr,
                "--old-pq-private-key-location", "file:" + privPem,
                "--old-wrapped-dek", rawOldDek);
        assertThat(rotatedRawDek.code).isZero();
        assertThat(Files.readString(rawDekFile))
                .contains("wrapped-dek: " + rawNewDek)
                .doesNotContain(rawOldDek);

        // 11b. Folded (.properties backslash-continuation) raw wrapped-dek is refused for direct target AND rotated when dest DEK is supplied
        String foldedOldDek = rawOldDek.substring(0, 20) + "\\\n    " + rawOldDek.substring(20).replace("=", "\\=");
        Path foldedDekFile = tempDir.resolve("folded-dek.properties");
        Files.writeString(foldedDekFile,
                "jasypt.encryptor.wrapped-dek=" + foldedOldDek + "\napp.secret=" + compactCt + "\n",
                StandardCharsets.UTF_8);
        RunResult foldedDirectFail = runCli(Map.of(), "",
                "reencrypt",
                "--file", foldedDekFile.toString(),
                "--suite", "xaes-256-gcm",
                "--gcm-secret-key-location", "file:" + xaesKey,
                "--old-pq-private-key-location", "file:" + privPem,
                "--old-wrapped-dek", rawOldDek);
        assertThat(foldedDirectFail.code).isNotZero();
        assertThat(foldedDirectFail.stderr).contains("wrapped-dek");

        RunResult foldedRotateOk = runCli(Map.of(), "",
                "reencrypt",
                "--file", foldedDekFile.toString(),
                "--suite", "xaes-256-gcm",
                "--gcm-secret-key-location", "file:" + xaesKey,
                "--wrapped-dek", newDekStr,
                "--old-pq-private-key-location", "file:" + privPem,
                "--old-wrapped-dek", rawOldDek);
        assertThat(foldedRotateOk.code).isZero();
        assertThat(Files.readString(foldedDekFile))
                .contains("jasypt.encryptor.wrapped-dek=" + rawNewDek)
                .doesNotContain(rawOldDek.substring(0, 20));

        // 11c. keygen preserves existing public key when private-key output is a symlink
        Path existingPub = tempDir.resolve("existing-pub.pem");
        Path privTarget = tempDir.resolve("priv-target.pem");
        Path privLink = tempDir.resolve("priv-link.pem");
        Files.writeString(existingPub, "ORIGINAL-PUB-KEY", StandardCharsets.UTF_8);
        Files.writeString(privTarget, "ORIGINAL-PRIV-TARGET", StandardCharsets.UTF_8);
        try {
            Files.createSymbolicLink(privLink, privTarget);
            RunResult symlinkFail = runCli(Map.of(), "",
                    "keygen", "--suite", "p384-ml-kem-1024",
                    "--public-out", existingPub.toString(),
                    "--private-out", privLink.toString());
            assertThat(symlinkFail.code).isNotZero();
            assertThat(Files.readString(existingPub)).isEqualTo("ORIGINAL-PUB-KEY");
        } catch (UnsupportedOperationException | java.io.IOException ignored) {
            // Symlinks unavailable
        }

        // 12. reencrypt honors --old-argon2-max-iterations override for high-cost source files
        RunResult highIterEnc = runCli(Map.of("PW", "argon-high-pw"), "",
                "encrypt-value",
                "--suite", "argon2id-xaes-256-gcm",
                "--argon2-memory-kib", "128",
                "--argon2-iterations", "11",
                "--argon2-max-iterations", "12",
                "--password-env", "PW",
                "--value", "high-iter-secret");
        assertThat(highIterEnc.code).isZero();
        Path highIterFile = tempDir.resolve("high-iter.properties");
        Files.writeString(highIterFile, "app.secret=" + highIterEnc.stdout.trim() + "\n", StandardCharsets.UTF_8);
        RunResult reencHighIter = runCli(Map.of("PW", "argon-high-pw"), "",
                "reencrypt",
                "--file", highIterFile.toString(),
                "--suite", "xaes-256-gcm",
                "--gcm-secret-key-location", "file:" + xaesKey,
                "--old-suite", "argon2id-xaes-256-gcm",
                "--old-password-env", "PW",
                "--old-argon2-max-iterations", "12");
        assertThat(reencHighIter.code).isZero();
        RunResult decHighIter = runCli(Map.of(), "",
                "decrypt",
                "--file", highIterFile.toString(),
                "--suite", "xaes-256-gcm",
                "--gcm-secret-key-location", "file:" + xaesKey);
        assertThat(decHighIter.code).isZero();
        assertThat(decHighIter.stdout).contains("app.secret=DEC(high-iter-secret)");
    }

    private record RunResult(int code, String stdout, String stderr) {
    }

    private static RunResult runCli(Map<String, String> env, String stdinText, String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = JasyptCli.run(args,
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8),
                env,
                new ByteArrayInputStream(stdinText.getBytes(StandardCharsets.UTF_8)));
        return new RunResult(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }
}
