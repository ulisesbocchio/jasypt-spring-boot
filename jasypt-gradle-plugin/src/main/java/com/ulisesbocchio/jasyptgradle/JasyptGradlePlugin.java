package com.ulisesbocchio.jasyptgradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.tasks.TaskProvider;

/**
 * Adds Gradle tasks equivalent to the standalone Jasypt CLI and Maven plugin operations.
 * @since 6.1.1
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
        register(project, extension, "jasyptInspect", "inspect");
        register(project, extension, "jasyptKeygen", "keygen");
    }

    private static void register(Project project, JasyptExtension extension, String name, String command) {
        boolean inspectCommand = "inspect".equals(command);
        boolean keygenCommand = "keygen".equals(command);
        boolean fileCommand = !inspectCommand && !keygenCommand && !"encrypt-value".equals(command) && !"decrypt-value".equals(command);
        TaskProvider<JasyptTask> task = project.getTasks().register(name, JasyptTask.class);
        task.configure(configured -> {
            configured.setGroup("jasypt");
            configured.setDescription("Run Jasypt " + command + ".");
            configured.getCommand().set(command);
            if (fileCommand) {
                configured.getFile().set(extension.getFile());
            } else if (inspectCommand) {
                configured.getFile().set(project.provider(() ->
                        (extension.getInspectDir().isPresent()
                                || extension.getValue().isPresent()
                                || extension.getValueEnv().isPresent())
                                ? null
                                : extension.getFile().getOrNull()));
                configured.getInspectDir().set(extension.getInspectDir());
                configured.getInspectFormat().set(extension.getInspectFormat());
                configured.getInspectFailOn().set(extension.getInspectFailOn());
            }
            configured.getValue().set(extension.getValue());
            configured.getValueEnv().set(extension.getValueEnv());
            configured.getPassword().set(extension.getPassword());
            configured.getPasswordEnv().set(extension.getPasswordEnv());
            configured.getPasswordFile().set(extension.getPasswordFile());
            configured.getGcmSecretKeyPasswordEnv().set(extension.getGcmSecretKeyPasswordEnv());
            configured.getGcmSecretKeyPasswordFile().set(extension.getGcmSecretKeyPasswordFile());
            configured.getGcmMinKeyBits().set(extension.getGcmMinKeyBits());
            configured.getGcmPerEncryptionSalt().set(extension.getGcmPerEncryptionSalt());
            configured.getAsymmetricRejectV1Hybrid().set(extension.getAsymmetricRejectV1Hybrid());
            configured.getQuantumSafeOnly().set(extension.getQuantumSafeOnly());
            configured.getSuite().set(extension.getSuite());
            configured.getKeyId().set(extension.getKeyId());
            configured.getActiveKeyId().set(extension.getActiveKeyId());
            configured.getPqPublicKeyLocation().set(extension.getPqPublicKeyLocation());
            configured.getPqPrivateKeyLocation().set(extension.getPqPrivateKeyLocation());
            configured.getWrappedDek().set(extension.getWrappedDek());
            configured.getKeyOut().set(extension.getKeyOut());
            configured.getPublicOut().set(extension.getPublicOut());
            configured.getPrivateOut().set(extension.getPrivateOut());
            configured.getAlgorithm().set(extension.getAlgorithm());
            configured.getConfig().set(extension.getConfig());
            configured.getProfile().set(extension.getProfile());
            configured.getEncoding().set(extension.getEncoding());
            configured.getEncryptPrefix().set(extension.getEncryptPrefix());
            configured.getEncryptSuffix().set(extension.getEncryptSuffix());
            configured.getDecryptPrefix().set(extension.getDecryptPrefix());
            configured.getDecryptSuffix().set(extension.getDecryptSuffix());
            configured.getOldPassword().set(extension.getOldPassword());
            configured.getOldPasswordEnv().set(extension.getOldPasswordEnv());
            configured.getOldPasswordFile().set(extension.getOldPasswordFile());
            configured.getOldAlgorithm().set(extension.getOldAlgorithm());
            configured.getOldPrivateKeyString().set(extension.getOldPrivateKeyString());
            configured.getOldPrivateKeyLocation().set(extension.getOldPrivateKeyLocation());
            configured.getOldPrivateKeyFormat().set(extension.getOldPrivateKeyFormat());
            configured.getOldAsymmetricAlgorithm().set(extension.getOldAsymmetricAlgorithm());
            configured.getOldAsymmetricHybrid().set(extension.getOldAsymmetricHybrid());
            configured.getOldAsymmetricStrictHybrid().set(extension.getOldAsymmetricStrictHybrid());
            configured.getOldAsymmetricHybridAuthenticated().set(extension.getOldAsymmetricHybridAuthenticated());
            configured.getOldAsymmetricMinKeyBits().set(extension.getOldAsymmetricMinKeyBits());
            configured.getOldGcmSecretKeyString().set(extension.getOldGcmSecretKeyString());
            configured.getOldGcmSecretKeyLocation().set(extension.getOldGcmSecretKeyLocation());
            configured.getOldGcmSecretKeyPassword().set(extension.getOldGcmSecretKeyPassword());
            configured.getOldGcmSecretKeyPasswordEnv().set(extension.getOldGcmSecretKeyPasswordEnv());
            configured.getOldGcmSecretKeySalt().set(extension.getOldGcmSecretKeySalt());
            configured.getOldGcmSecretKeyAlgorithm().set(extension.getOldGcmSecretKeyAlgorithm());
            configured.getOldGcmLegacyDecryption().set(extension.getOldGcmLegacyDecryption());
            configured.getOldMajorVersion().set(extension.getOldMajorVersion());
        });
    }
}
