package com.ulisesbocchio.jasyptgradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.tasks.TaskProvider;

/**
 * Adds Gradle tasks equivalent to the standalone Jasypt CLI and Maven plugin operations.
 */
public final class JasyptGradlePlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        JasyptExtension extension = project.getExtensions().create(
                "jasypt", JasyptExtension.class, project.getObjects(), project.getLayout());
        register(project, extension, "jasyptEncrypt", "encrypt");
        register(project, extension, "jasyptDecrypt", "decrypt");
        register(project, extension, "jasyptEncryptValue", "encrypt-value");
        register(project, extension, "jasyptDecryptValue", "decrypt-value");
        register(project, extension, "jasyptReencrypt", "reencrypt");
        register(project, extension, "jasyptUpgrade", "upgrade");
    }

    private static void register(Project project, JasyptExtension extension, String name, String command) {
        TaskProvider<JasyptTask> task = project.getTasks().register(name, JasyptTask.class);
        task.configure(configured -> {
            configured.setGroup("jasypt");
            configured.setDescription("Run Jasypt " + command + ".");
            configured.getCommand().set(command);
            configured.getFile().set(extension.getFile());
            configured.getValue().set(extension.getValue());
            configured.getPassword().set(extension.getPassword());
            configured.getAlgorithm().set(extension.getAlgorithm());
            configured.getConfig().set(extension.getConfig());
            configured.getEncoding().set(extension.getEncoding());
            configured.getEncryptPrefix().set(extension.getEncryptPrefix());
            configured.getEncryptSuffix().set(extension.getEncryptSuffix());
            configured.getDecryptPrefix().set(extension.getDecryptPrefix());
            configured.getDecryptSuffix().set(extension.getDecryptSuffix());
            configured.getOldPassword().set(extension.getOldPassword());
            configured.getOldAlgorithm().set(extension.getOldAlgorithm());
            configured.getOldMajorVersion().set(extension.getOldMajorVersion());
        });
    }
}
