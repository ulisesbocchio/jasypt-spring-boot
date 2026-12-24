package com.ulisesbocchio.jasyptgradle;

import com.ulisesbocchio.jasyptcli.JasyptCli;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Executes one of the standalone CLI operations from a Gradle task.
 */
public abstract class JasyptTask extends DefaultTask {

    @Input
    public abstract Property<String> getCommand();

    @Optional
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getFile();

    @Optional
    @Input
    public abstract Property<String> getValue();

    @Optional
    @Input
    public abstract Property<String> getPassword();

    @Optional
    @Input
    public abstract Property<String> getAlgorithm();

    @Optional
    @Input
    public abstract Property<String> getConfig();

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

    @Optional
    @Input
    public abstract Property<String> getOldPassword();

    @Optional
    @Input
    public abstract Property<String> getOldAlgorithm();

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
        add(arguments, "algorithm", getAlgorithm().getOrNull());
        add(arguments, "config", getConfig().getOrNull());
        add(arguments, "encoding", getEncoding().getOrNull());
        add(arguments, "encrypt-prefix", getEncryptPrefix().getOrNull());
        add(arguments, "encrypt-suffix", getEncryptSuffix().getOrNull());
        add(arguments, "decrypt-prefix", getDecryptPrefix().getOrNull());
        add(arguments, "decrypt-suffix", getDecryptSuffix().getOrNull());
        add(arguments, "old-password", getOldPassword().getOrNull());
        add(arguments, "old-algorithm", getOldAlgorithm().getOrNull());
        if (getOldMajorVersion().isPresent()) {
            add(arguments, "old-major-version", getOldMajorVersion().get().toString());
        }

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int exitCode = JasyptCli.run(arguments.toArray(String[]::new),
                new PrintStream(output), new PrintStream(errors));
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
            arguments.add("--" + name);
            arguments.add(value);
        }
    }
}
