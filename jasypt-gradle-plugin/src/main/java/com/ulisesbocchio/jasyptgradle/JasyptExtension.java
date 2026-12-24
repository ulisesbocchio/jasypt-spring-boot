package com.ulisesbocchio.jasyptgradle;

import org.gradle.api.file.ProjectLayout;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;

import javax.inject.Inject;

/**
 * Configuration shared by the Jasypt Gradle tasks.
 */
public class JasyptExtension {
    private final Property<String> password;
    private final Property<String> algorithm;
    private final Property<String> config;
    private final RegularFileProperty file;
    private final Property<String> value;
    private final Property<String> encoding;
    private final Property<String> encryptPrefix;
    private final Property<String> encryptSuffix;
    private final Property<String> decryptPrefix;
    private final Property<String> decryptSuffix;
    private final Property<String> oldPassword;
    private final Property<String> oldAlgorithm;
    private final Property<Integer> oldMajorVersion;

    @Inject
    public JasyptExtension(ObjectFactory objects, ProjectLayout layout) {
        password = objects.property(String.class);
        algorithm = objects.property(String.class);
        config = objects.property(String.class);
        file = objects.fileProperty();
        value = objects.property(String.class);
        encoding = objects.property(String.class);
        encryptPrefix = objects.property(String.class);
        encryptSuffix = objects.property(String.class);
        decryptPrefix = objects.property(String.class);
        decryptSuffix = objects.property(String.class);
        oldPassword = objects.property(String.class);
        oldAlgorithm = objects.property(String.class);
        oldMajorVersion = objects.property(Integer.class);

        file.convention(layout.getProjectDirectory().file("src/main/resources/application.properties"));
        encoding.convention("UTF-8");
        encryptPrefix.convention("ENC(");
        encryptSuffix.convention(")");
        decryptPrefix.convention("DEC(");
        decryptSuffix.convention(")");
        oldMajorVersion.convention(5);
    }

    public Property<String> getPassword() {
        return password;
    }

    public Property<String> getAlgorithm() {
        return algorithm;
    }

    public Property<String> getConfig() {
        return config;
    }

    public RegularFileProperty getFile() {
        return file;
    }

    public Property<String> getValue() {
        return value;
    }

    public Property<String> getEncoding() {
        return encoding;
    }

    public Property<String> getEncryptPrefix() {
        return encryptPrefix;
    }

    public Property<String> getEncryptSuffix() {
        return encryptSuffix;
    }

    public Property<String> getDecryptPrefix() {
        return decryptPrefix;
    }

    public Property<String> getDecryptSuffix() {
        return decryptSuffix;
    }

    public Property<String> getOldPassword() {
        return oldPassword;
    }

    public Property<String> getOldAlgorithm() {
        return oldAlgorithm;
    }

    public Property<Integer> getOldMajorVersion() {
        return oldMajorVersion;
    }
}
