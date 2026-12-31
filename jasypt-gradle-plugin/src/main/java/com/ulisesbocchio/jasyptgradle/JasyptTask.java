package com.ulisesbocchio.jasyptgradle;

import com.ulisesbocchio.jasyptcli.JasyptCli;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Executes one of the standalone CLI operations from a Gradle task.
 * @since 6.1.1
 */
public abstract class JasyptTask extends DefaultTask {

    @Input
    public abstract Property<String> getCommand();

    @Optional
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getFile();

    @Internal
    public abstract Property<String> getValue();

    /** @since 7.1.0 */
    @Optional
    @Input
    public abstract Property<String> getValueEnv();

    @Internal
    public abstract Property<String> getPassword();

    @Optional
    @Input
    public abstract Property<String> getPasswordEnv();

    /** @since 7.1.0 */
    @Internal
    public abstract RegularFileProperty getPasswordFile();

    /** @since 7.1.0 */
    @Optional
    @Input
    public abstract Property<String> getGcmSecretKeyPasswordEnv();

    /** @since 7.1.0 */
    @Internal
    public abstract RegularFileProperty getGcmSecretKeyPasswordFile();

    /** @since 7.1.0 */
    @Optional
    @Input
    public abstract Property<Integer> getGcmMinKeyBits();

    /** @since 7.1.0 */
    @Optional
    @Input
    public abstract Property<Boolean> getGcmPerEncryptionSalt();

    /** @since 7.1.0 */
    @Optional
    @Input
    public abstract Property<Boolean> getAsymmetricRejectV1Hybrid();

    /** @since 7.1.0 */
    @Optional
    @Input
    public abstract Property<Boolean> getQuantumSafeOnly();

    /** @since 7.1.0 */
    @Optional
    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract DirectoryProperty getInspectDir();

    /** @since 7.1.0 */
    @Optional
    @Input
    public abstract Property<String> getInspectFormat();

    /** @since 7.1.0 */
    @Optional
    @Input
    public abstract Property<String> getInspectFailOn();

    @Optional
    @Input
    public abstract Property<String> getAlgorithm();

    @Optional
    @Input
    public abstract Property<String> getConfig();

    @Optional
    @Input
    public abstract Property<String> getProfile();

    @Optional
    @Input
    public abstract Property<String> getEncoding();

    @Optional
    @Input
    public abstract Property<String> getEncryptPrefix();

    @Optional
    @Input
    public abstract Property<String> getEncryptSuffix();

    @Optional
    @Input
    public abstract Property<String> getDecryptPrefix();

    @Optional
    @Input
    public abstract Property<String> getDecryptSuffix();

    @Internal
    public abstract Property<String> getOldPassword();

    @Optional
    @Input
    public abstract Property<String> getOldPasswordEnv();

    /** @since 7.1.0 */
    @Internal
    public abstract RegularFileProperty getOldPasswordFile();

    @Optional
    @Input
    public abstract Property<String> getOldAlgorithm();

    @Internal
    public abstract Property<String> getOldPrivateKeyString();

    @Optional
    @Input
    public abstract Property<String> getOldPrivateKeyLocation();

    @Optional
    @Input
    public abstract Property<String> getOldPrivateKeyFormat();

    @Optional
    @Input
    public abstract Property<String> getOldAsymmetricAlgorithm();

    @Optional
    @Input
    public abstract Property<Boolean> getOldAsymmetricHybrid();

    @Optional
    @Input
    public abstract Property<Boolean> getOldAsymmetricStrictHybrid();

    @Optional
    @Input
    public abstract Property<Boolean> getOldAsymmetricHybridAuthenticated();

    @Optional
    @Input
    public abstract Property<Integer> getOldAsymmetricMinKeyBits();

    @Internal
    public abstract Property<String> getOldGcmSecretKeyString();

    @Optional
    @Input
    public abstract Property<String> getOldGcmSecretKeyLocation();

    @Internal
    public abstract Property<String> getOldGcmSecretKeyPassword();

    @Optional
    @Input
    public abstract Property<String> getOldGcmSecretKeyPasswordEnv();

    @Optional
    @Input
    public abstract Property<String> getOldGcmSecretKeySalt();

    @Optional
    @Input
    public abstract Property<String> getOldGcmSecretKeyAlgorithm();

    @Optional
    @Input
    public abstract Property<Boolean> getOldGcmLegacyDecryption();

    @Optional
    @Input
    public abstract Property<Integer> getOldMajorVersion();

    /** @since 7.2.0 */
    @Optional
    @Input
    public abstract Property<String> getSuite();

    /** @since 7.2.0 */
    @Optional
    @Input
    public abstract Property<String> getKeyId();

    /** @since 7.2.0 */
    @Optional
    @Input
    public abstract Property<String> getActiveKeyId();

    /** @since 7.2.0 */
    @Optional
    @Input
    public abstract Property<String> getPqPublicKeyLocation();

    /** @since 7.2.0 */
    @Optional
    @Input
    public abstract Property<String> getPqPrivateKeyLocation();

    /** @since 7.2.0 */
    @Internal
    public abstract Property<String> getWrappedDek();

    /** @since 7.2.0 */
    @Internal
    public abstract RegularFileProperty getKeyOut();

    /** @since 7.2.0 */
    @Internal
    public abstract RegularFileProperty getPublicOut();

    /** @since 7.2.0 */
    @Internal
    public abstract RegularFileProperty getPrivateOut();

    @TaskAction
    public void executeJasypt() {
        String cmd = getCommand().get();
        List<String> arguments = new ArrayList<>();
        arguments.add(cmd);
        add(arguments, "file", getFile().getOrNull() == null ? null : getFile().get().getAsFile().getPath());
        add(arguments, "value", getValue().getOrNull());
        add(arguments, "value-env", getValueEnv().getOrNull());
        if ("keygen".equals(cmd)) {
            add(arguments, "suite", getSuite().getOrNull());
            add(arguments, "out", getKeyOut().getOrNull() == null ? null : getKeyOut().get().getAsFile().getPath());
            add(arguments, "public-out", getPublicOut().getOrNull() == null ? null : getPublicOut().get().getAsFile().getPath());
            add(arguments, "private-out", getPrivateOut().getOrNull() == null ? null : getPrivateOut().get().getAsFile().getPath());
        } else if ("inspect".equals(cmd)) {
            add(arguments, "dir", getInspectDir().getOrNull() == null ? null : getInspectDir().get().getAsFile().getPath());
            add(arguments, "format", getInspectFormat().getOrNull());
            add(arguments, "fail-on", getInspectFailOn().getOrNull());
            add(arguments, "encoding", getEncoding().getOrNull());
            add(arguments, "encrypt-prefix", getEncryptPrefix().getOrNull());
            add(arguments, "encrypt-suffix", getEncryptSuffix().getOrNull());
        } else {
            add(arguments, "suite", getSuite().getOrNull());
            add(arguments, "key-id", getKeyId().getOrNull());
            add(arguments, "active-key-id", getActiveKeyId().getOrNull());
            add(arguments, "pq-public-key-location", getPqPublicKeyLocation().getOrNull());
            add(arguments, "pq-private-key-location", getPqPrivateKeyLocation().getOrNull());
            add(arguments, "wrapped-dek", getWrappedDek().getOrNull());
            add(arguments, "password", getPassword().getOrNull());
            add(arguments, "password-env", getPasswordEnv().getOrNull());
            add(arguments, "password-file", getPasswordFile().getOrNull() == null ? null : getPasswordFile().get().getAsFile().getPath());
            add(arguments, "gcm-secret-key-password-env", getGcmSecretKeyPasswordEnv().getOrNull());
            add(arguments, "gcm-secret-key-password-file", getGcmSecretKeyPasswordFile().getOrNull() == null ? null : getGcmSecretKeyPasswordFile().get().getAsFile().getPath());
            if (getGcmMinKeyBits().isPresent()) {
                add(arguments, "gcm-min-key-bits", getGcmMinKeyBits().get().toString());
            }
            addBoolean(arguments, "gcm-per-encryption-salt", getGcmPerEncryptionSalt().getOrNull());
            addBoolean(arguments, "asymmetric-reject-v1-hybrid", getAsymmetricRejectV1Hybrid().getOrNull());
            addBoolean(arguments, "quantum-safe-only", getQuantumSafeOnly().getOrNull());
            add(arguments, "algorithm", getAlgorithm().getOrNull());
            add(arguments, "config", getConfig().getOrNull());
            add(arguments, "profile", getProfile().getOrNull());
            add(arguments, "encoding", getEncoding().getOrNull());
            add(arguments, "encrypt-prefix", getEncryptPrefix().getOrNull());
            add(arguments, "encrypt-suffix", getEncryptSuffix().getOrNull());
            add(arguments, "decrypt-prefix", getDecryptPrefix().getOrNull());
            add(arguments, "decrypt-suffix", getDecryptSuffix().getOrNull());
            add(arguments, "old-password", getOldPassword().getOrNull());
            add(arguments, "old-password-env", getOldPasswordEnv().getOrNull());
            add(arguments, "old-password-file", getOldPasswordFile().getOrNull() == null ? null : getOldPasswordFile().get().getAsFile().getPath());
            add(arguments, "old-algorithm", getOldAlgorithm().getOrNull());
            add(arguments, "old-private-key-string", getOldPrivateKeyString().getOrNull());
            add(arguments, "old-private-key-location", getOldPrivateKeyLocation().getOrNull());
            add(arguments, "old-private-key-format", getOldPrivateKeyFormat().getOrNull());
            add(arguments, "old-asymmetric-algorithm", getOldAsymmetricAlgorithm().getOrNull());
            addBoolean(arguments, "old-asymmetric-hybrid", getOldAsymmetricHybrid().getOrNull());
            addBoolean(arguments, "old-asymmetric-strict-hybrid", getOldAsymmetricStrictHybrid().getOrNull());
            addBoolean(arguments, "old-asymmetric-hybrid-authenticated", getOldAsymmetricHybridAuthenticated().getOrNull());
            if (getOldAsymmetricMinKeyBits().isPresent()) {
                add(arguments, "old-asymmetric-min-key-bits", getOldAsymmetricMinKeyBits().get().toString());
            }
            add(arguments, "old-gcm-secret-key-string", getOldGcmSecretKeyString().getOrNull());
            add(arguments, "old-gcm-secret-key-location", getOldGcmSecretKeyLocation().getOrNull());
            add(arguments, "old-gcm-secret-key-password", getOldGcmSecretKeyPassword().getOrNull());
            add(arguments, "old-gcm-secret-key-password-env", getOldGcmSecretKeyPasswordEnv().getOrNull());
            add(arguments, "old-gcm-secret-key-salt", getOldGcmSecretKeySalt().getOrNull());
            add(arguments, "old-gcm-secret-key-algorithm", getOldGcmSecretKeyAlgorithm().getOrNull());
            addBoolean(arguments, "old-gcm-legacy-decryption", getOldGcmLegacyDecryption().getOrNull());
            if (getOldMajorVersion().isPresent()) {
                add(arguments, "old-major-version", getOldMajorVersion().get().toString());
            }
        }

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int exitCode = JasyptCli.run(arguments.toArray(String[]::new),
                new PrintStream(output, true, StandardCharsets.UTF_8),
                new PrintStream(errors, true, StandardCharsets.UTF_8));
        String result = output.toString(StandardCharsets.UTF_8);
        if ("inspect".equals(cmd) && !result.isBlank()) {
            getLogger().lifecycle(result.stripTrailing());
        }
        if (exitCode != 0) {
            throw new GradleException(errors.toString(StandardCharsets.UTF_8));
        }
        if (!"inspect".equals(cmd) && !result.isBlank()) {
            getLogger().lifecycle(result.stripTrailing());
        }
    }

    private static void add(List<String> arguments, String name, String value) {
        if (value != null) {
            arguments.add("--" + name + "=" + value);
        }
    }

    private static void addBoolean(List<String> arguments, String name, Boolean value) {
        if (value != null) {
            arguments.add("--" + name + "=" + value);
        }
    }
}
