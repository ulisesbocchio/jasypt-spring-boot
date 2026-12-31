package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.encrypt.AtomicFileWriter;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.PostQuantumKeys;
import lombok.extern.slf4j.Slf4j;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Locale;

/**
 * Generates 256-bit symmetric keys ({@code xaes-256-gcm} / {@code aes-256-gcm}) or Post-Quantum / PQ-T Hybrid KEM
 * key pairs ({@code ml-kem-1024}, {@code x25519-ml-kem-768}, {@code p384-ml-kem-1024}).
 *
 * @since 7.2.0
 */
@Mojo(name = "keygen", defaultPhase = LifecyclePhase.NONE, requiresProject = false, threadSafe = true)
@Slf4j
public class KeygenMojo extends AbstractMojo {

    @Parameter(property = "jasypt.plugin.suite", defaultValue = "xaes-256-gcm")
    private String suite = "xaes-256-gcm";

    @Parameter(property = "jasypt.plugin.out")
    private String out;

    @Parameter(property = "jasypt.plugin.publicOut")
    private String publicOut;

    @Parameter(property = "jasypt.plugin.privateOut")
    private String privateOut;

    @Override
    public void execute() throws MojoExecutionException {
        String rawSuite = suite == null ? "xaes-256-gcm" : suite.trim();
        String norm = rawSuite.toLowerCase(Locale.ROOT).replace('_', '-').replace('+', '-');
        if ("aes-256-gcm".equals(norm) || "xaes-256-gcm".equals(norm) || "xaes".equals(norm)) {
            String keyB64 = PostQuantumKeys.generateRawAes256KeyBase64();
            if (out != null && !out.isBlank()) {
                writeKeyFile(Path.of(out), keyB64 + "\n", true);
                log.info("Wrote 256-bit key (0600) to {}", out);
            } else {
                log.info("\n{}", keyB64);
            }
            return;
        }
        Jsb3Suite parsed;
        try {
            parsed = Jsb3Suite.parse(rawSuite);
        } catch (IllegalArgumentException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        }
        if (!parsed.isAsymmetricKem()) {
            throw new MojoExecutionException("jasypt.plugin.suite must be aes-256-gcm, xaes-256-gcm, ml-kem-1024, x25519-ml-kem-768, or p384-ml-kem-1024");
        }
        PostQuantumKeys.GeneratedKeyPair kp = PostQuantumKeys.generateKeyPair(parsed, null);
        if ((publicOut != null && !publicOut.isBlank()) || (privateOut != null && !privateOut.isBlank())) {
            if (publicOut != null && !publicOut.isBlank()) {
                writeKeyFile(Path.of(publicOut), kp.publicKeyPem(), false);
                log.info("Wrote {} public key to {}", parsed.cliName(), publicOut);
            }
            if (privateOut != null && !privateOut.isBlank()) {
                writeKeyFile(Path.of(privateOut), kp.privateKeyPem(), true);
                log.info("Wrote {} private key (0600) to {}", parsed.cliName(), privateOut);
            }
        } else {
            log.info("\n{}{}", kp.publicKeyPem(), kp.privateKeyPem());
        }
    }

    private static void writeKeyFile(Path path, String content, boolean ownerOnly) throws MojoExecutionException {
        try {
            if (Files.exists(path) && Files.isSymbolicLink(path)) {
                throw new MojoExecutionException("Refusing to write key through symbolic link: " + path);
            }
            Path parent = path.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            AtomicFileWriter.write(path, content, StandardCharsets.UTF_8);
            if (ownerOnly) {
                try {
                    Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
                } catch (UnsupportedOperationException ignored) {
                    // Non-POSIX filesystems
                }
            }
        } catch (IOException e) {
            throw new MojoExecutionException("Unable to write key file " + path, e);
        }
    }
}
