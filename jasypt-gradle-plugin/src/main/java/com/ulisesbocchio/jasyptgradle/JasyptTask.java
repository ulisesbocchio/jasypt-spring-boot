package com.ulisesbocchio.jasyptgradle;

import com.ulisesbocchio.jasyptcli.JasyptCli;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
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

    @Internal
    public abstract Property<String> getPassword();

    @Optional
    @Input
    public abstract Property<String> getPasswordEnv();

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

    @TaskAction
    public void executeJasypt() {
        List<String> arguments = new ArrayList<>();
        arguments.add(getCommand().get());
        add(arguments, "file", getFile().getOrNull() == null ? null : getFile().get().getAsFile().getPath());
        add(arguments, "value", getValue().getOrNull());
        add(arguments, "password", getPassword().getOrNull());
        add(arguments, "password-env", getPasswordEnv().getOrNull());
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

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int exitCode = JasyptCli.run(arguments.toArray(String[]::new),
                new PrintStream(output, true, StandardCharsets.UTF_8),
                new PrintStream(errors, true, StandardCharsets.UTF_8));
        if (exitCode != 0) {
            throw new GradleException(errors.toString(StandardCharsets.UTF_8));
        }
        String result = output.toString(StandardCharsets.UTF_8);
        if (!result.isBlank()) {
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
