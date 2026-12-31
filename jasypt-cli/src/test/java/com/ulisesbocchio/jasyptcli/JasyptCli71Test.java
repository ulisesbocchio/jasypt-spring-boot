package com.ulisesbocchio.jasyptcli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JasyptCli71Test {

    @TempDir
    Path tempDir;

    @Test
    void encryptsAndDecryptsUsingPasswordStdinPasswordFileAndValueEnvAndValueStdin() throws Exception {
        Path pwFile = tempDir.resolve("pw.txt");
        Files.writeString(pwFile, "literal-${not.a.placeholder}\n", StandardCharsets.UTF_8);

        // Encrypt using --password-file + --value-stdin
        Result encRes = run(
                new String[]{"encrypt-value", "--password-file", pwFile.toString(), "--value-stdin"},
                Map.of(),
                "my-stdin-secret\n");
        assertThat(encRes.exitCode).isZero();
        String enc = encRes.stdout.trim();
        assertThat(enc).startsWith("ENC(").endsWith(")");

        // Decrypt using --password-stdin + --value-env
        Result decRes = run(
                new String[]{"decrypt-value", "--password-stdin", "--value-env", "SECRET_ENC"},
                Map.of("SECRET_ENC", enc),
                "literal-${not.a.placeholder}\n");
        assertThat(decRes.exitCode).isZero();
        assertThat(decRes.stdout.trim()).isEqualTo("my-stdin-secret");
    }

    @Test
    void rejectsConflictingSecretSourcesAndMultipleStdinFlags() {
        Result bothStdin = run(
                new String[]{"encrypt-value", "--password-stdin", "--value-stdin"},
                Map.of(),
                "x");
        assertThat(bothStdin.exitCode).isEqualTo(2);
        assertThat(bothStdin.stderr).contains("only one stdin option");

        Result bothValue = run(
                new String[]{"encrypt-value", "--password-env", "PW", "--value", "a", "--value-env", "V"},
                Map.of("PW", "p", "V", "v"),
                "");
        assertThat(bothValue.exitCode).isEqualTo(2);
        assertThat(bothValue.stderr).contains("--value, --value-env, or --value-stdin");
    }

    @Test
    void inspectReportsMetadataCbomAndEnforcesFailOnGateWithZeroKeys() throws Exception {
        // Produce one quantum-safe AES-256-GCM ciphertext and one quantum-vulnerable RSA hybrid v2 ciphertext
        Result gcmEnc = run(
                new String[]{"encrypt-value", "--password-env", "PW", "--value", "db-secret", "--key-obtention-iterations", "210000"},
                Map.of("PW", "test-pass"),
                "");
        assertThat(gcmEnc.exitCode).isZero();

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        String pub = Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());
        Result rsaEnc = run(
                new String[]{"encrypt-value", "--public-key-string", pub, "--value", "rsa-secret"},
                Map.of(),
                "");
        assertThat(rsaEnc.exitCode).isZero();

        Path cfgDir = tempDir.resolve("config");
        Files.createDirectories(cfgDir);
        Path appYml = cfgDir.resolve("application.yml");
        Files.writeString(appYml,
                "db:\n  password: " + gcmEnc.stdout.trim() + "\n"
                        + "api:\n  token: " + rsaEnc.stdout.trim() + "\n",
                StandardCharsets.UTF_8);

        // Zero keys provided to inspect!
        Result textRes = run(new String[]{"inspect", "--dir", cfgDir.toString()}, Map.of(), "");
        assertThat(textRes.exitCode).isZero();
        assertThat(textRes.stdout)
                .contains("JSB_V2_AES_256_GCM")
                .contains("ASYMMETRIC_HYBRID_V2")
                .contains("quantum-safe=1")
                .contains("quantum-vulnerable=1")
                .doesNotContain("db-secret")
                .doesNotContain("rsa-secret");

        // CycloneDX 1.6 CBOM format
        Result cbomRes = run(new String[]{"inspect", "--file", appYml.toString(), "--format", "cbom"}, Map.of(), "");
        assertThat(cbomRes.exitCode).isZero();
        assertThat(cbomRes.stdout)
                .contains("\"bomFormat\": \"CycloneDX\"")
                .contains("\"specVersion\": \"1.6\"")
                .contains("\"type\": \"cryptographic-asset\"")
                .doesNotContain("db-secret");

        // --fail-on quantum-vulnerable returns exit code 3
        Result failRes = run(
                new String[]{"inspect", "--file", appYml.toString(), "--format", "json", "--fail-on", "quantum-vulnerable"},
                Map.of(),
                "");
        assertThat(failRes.exitCode).isEqualTo(JasyptCli.EXIT_POLICY_VIOLATION);
        assertThat(failRes.stdout).contains("\"quantumVulnerable\": 1");
        assertThat(failRes.stderr).contains("Policy check failed");
    }

    @Test
    void quantumSafeOnlyCliFlagRejectsLegacyPbe() {
        Result res = run(
                new String[]{"encrypt-value", "--password-env", "PW", "--algorithm", "PBEWITHHMACSHA512ANDAES_256",
                        "--quantum-safe-only", "true", "--value", "hello"},
                Map.of("PW", "p"),
                "");
        assertThat(res.exitCode).isNotZero();
        assertThat(res.stderr).contains("quantum-safe-only=true");
    }

    private static Result run(String[] args, Map<String, String> env, String stdinText) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = JasyptCli.run(
                args,
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8),
                env,
                new ByteArrayInputStream(stdinText.getBytes(StandardCharsets.UTF_8)));
        return new Result(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private record Result(int exitCode, String stdout, String stderr) {
    }
}
