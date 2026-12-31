package com.ulisesbocchio.jasyptgradle;

import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.ProjectLayout;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;

import javax.inject.Inject;

/**
 * Configuration shared by the Jasypt Gradle tasks.
 * @since 6.1.1
 */
public class JasyptExtension {
    private final Property<String> password;
    private final Property<String> passwordEnv;
    private final RegularFileProperty passwordFile;
    private final Property<String> gcmSecretKeyPasswordEnv;
    private final RegularFileProperty gcmSecretKeyPasswordFile;
    private final Property<Integer> gcmMinKeyBits;
    private final Property<Boolean> gcmPerEncryptionSalt;
    private final Property<Boolean> asymmetricRejectV1Hybrid;
    private final Property<Boolean> quantumSafeOnly;
    private final Property<String> algorithm;
    private final Property<String> config;
    private final Property<String> profile;
    private final RegularFileProperty file;
    private final Property<String> value;
    private final Property<String> valueEnv;
    private final DirectoryProperty inspectDir;
    private final Property<String> inspectFormat;
    private final Property<String> inspectFailOn;
    private final Property<String> suite;
    private final Property<String> keyId;
    private final Property<String> activeKeyId;
    private final Property<String> pqPublicKeyLocation;
    private final Property<String> pqPrivateKeyLocation;
    private final Property<String> wrappedDek;
    private final RegularFileProperty keyOut;
    private final RegularFileProperty publicOut;
    private final RegularFileProperty privateOut;
    private final Property<String> encoding;
    private final Property<String> encryptPrefix;
    private final Property<String> encryptSuffix;
    private final Property<String> decryptPrefix;
    private final Property<String> decryptSuffix;
    private final Property<String> oldPassword;
    private final Property<String> oldPasswordEnv;
    private final RegularFileProperty oldPasswordFile;
    private final Property<String> oldAlgorithm;
    private final Property<String> oldPrivateKeyString;
    private final Property<String> oldPrivateKeyLocation;
    private final Property<String> oldPrivateKeyFormat;
    private final Property<String> oldAsymmetricAlgorithm;
    private final Property<Boolean> oldAsymmetricHybrid;
    private final Property<Boolean> oldAsymmetricStrictHybrid;
    private final Property<Boolean> oldAsymmetricHybridAuthenticated;
    private final Property<Integer> oldAsymmetricMinKeyBits;
    private final Property<String> oldGcmSecretKeyString;
    private final Property<String> oldGcmSecretKeyLocation;
    private final Property<String> oldGcmSecretKeyPassword;
    private final Property<String> oldGcmSecretKeyPasswordEnv;
    private final Property<String> oldGcmSecretKeySalt;
    private final Property<String> oldGcmSecretKeyAlgorithm;
    private final Property<Boolean> oldGcmLegacyDecryption;
    private final Property<Integer> oldMajorVersion;

    @Inject
    public JasyptExtension(ObjectFactory objects, ProjectLayout layout) {
        password = objects.property(String.class);
        passwordEnv = objects.property(String.class);
        passwordFile = objects.fileProperty();
        gcmSecretKeyPasswordEnv = objects.property(String.class);
        gcmSecretKeyPasswordFile = objects.fileProperty();
        gcmMinKeyBits = objects.property(Integer.class);
        gcmPerEncryptionSalt = objects.property(Boolean.class);
        asymmetricRejectV1Hybrid = objects.property(Boolean.class);
        quantumSafeOnly = objects.property(Boolean.class);
        algorithm = objects.property(String.class);
        config = objects.property(String.class);
        profile = objects.property(String.class);
        file = objects.fileProperty();
        value = objects.property(String.class);
        valueEnv = objects.property(String.class);
        inspectDir = objects.directoryProperty();
        inspectFormat = objects.property(String.class);
        inspectFailOn = objects.property(String.class);
        suite = objects.property(String.class);
        keyId = objects.property(String.class);
        activeKeyId = objects.property(String.class);
        pqPublicKeyLocation = objects.property(String.class);
        pqPrivateKeyLocation = objects.property(String.class);
        wrappedDek = objects.property(String.class);
        keyOut = objects.fileProperty();
        publicOut = objects.fileProperty();
        privateOut = objects.fileProperty();
        encoding = objects.property(String.class);
        encryptPrefix = objects.property(String.class);
        encryptSuffix = objects.property(String.class);
        decryptPrefix = objects.property(String.class);
        decryptSuffix = objects.property(String.class);
        oldPassword = objects.property(String.class);
        oldPasswordEnv = objects.property(String.class);
        oldPasswordFile = objects.fileProperty();
        oldAlgorithm = objects.property(String.class);
        oldPrivateKeyString = objects.property(String.class);
        oldPrivateKeyLocation = objects.property(String.class);
        oldPrivateKeyFormat = objects.property(String.class);
        oldAsymmetricAlgorithm = objects.property(String.class);
        oldAsymmetricHybrid = objects.property(Boolean.class);
        oldAsymmetricStrictHybrid = objects.property(Boolean.class);
        oldAsymmetricHybridAuthenticated = objects.property(Boolean.class);
        oldAsymmetricMinKeyBits = objects.property(Integer.class);
        oldGcmSecretKeyString = objects.property(String.class);
        oldGcmSecretKeyLocation = objects.property(String.class);
        oldGcmSecretKeyPassword = objects.property(String.class);
        oldGcmSecretKeyPasswordEnv = objects.property(String.class);
        oldGcmSecretKeySalt = objects.property(String.class);
        oldGcmSecretKeyAlgorithm = objects.property(String.class);
        oldGcmLegacyDecryption = objects.property(Boolean.class);
        oldMajorVersion = objects.property(Integer.class);

        config.convention(defaultConfigLocation(layout));
        file.convention(layout.getProjectDirectory().file("src/main/resources/application.properties"));
        encoding.convention("UTF-8");
        encryptPrefix.convention("ENC(");
        encryptSuffix.convention(")");
        decryptPrefix.convention("DEC(");
        decryptSuffix.convention(")");
        oldMajorVersion.convention(6);
    }

    private static String defaultConfigLocation(ProjectLayout layout) {
        String uri = layout.getProjectDirectory().dir("src/main/resources").getAsFile().toURI().toString();
        if (!uri.endsWith("/")) {
            uri = uri + "/";
        }
        return "optional:" + uri;
    }

    public Property<String> getPassword() {
        return password;
    }

    public Property<String> getPasswordEnv() {
        return passwordEnv;
    }

    public Property<String> getAlgorithm() {
        return algorithm;
    }

    public Property<String> getConfig() {
        return config;
    }

    public Property<String> getProfile() {
        return profile;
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

    public Property<String> getOldPasswordEnv() {
        return oldPasswordEnv;
    }

    public Property<String> getOldAlgorithm() {
        return oldAlgorithm;
    }

    public Property<String> getOldPrivateKeyString() {
        return oldPrivateKeyString;
    }

    public Property<String> getOldPrivateKeyLocation() {
        return oldPrivateKeyLocation;
    }

    public Property<String> getOldPrivateKeyFormat() {
        return oldPrivateKeyFormat;
    }

    public Property<Boolean> getOldAsymmetricHybrid() {
        return oldAsymmetricHybrid;
    }

    public Property<String> getOldAsymmetricAlgorithm() {
        return oldAsymmetricAlgorithm;
    }

    public Property<Boolean> getOldAsymmetricStrictHybrid() {
        return oldAsymmetricStrictHybrid;
    }

    public Property<Boolean> getOldAsymmetricHybridAuthenticated() {
        return oldAsymmetricHybridAuthenticated;
    }

    public Property<Integer> getOldAsymmetricMinKeyBits() {
        return oldAsymmetricMinKeyBits;
    }

    public Property<String> getOldGcmSecretKeyString() {
        return oldGcmSecretKeyString;
    }

    public Property<String> getOldGcmSecretKeyLocation() {
        return oldGcmSecretKeyLocation;
    }

    public Property<String> getOldGcmSecretKeyPassword() {
        return oldGcmSecretKeyPassword;
    }

    public Property<String> getOldGcmSecretKeyPasswordEnv() {
        return oldGcmSecretKeyPasswordEnv;
    }

    public Property<String> getOldGcmSecretKeySalt() {
        return oldGcmSecretKeySalt;
    }

    public Property<String> getOldGcmSecretKeyAlgorithm() {
        return oldGcmSecretKeyAlgorithm;
    }

    public Property<Boolean> getOldGcmLegacyDecryption() {
        return oldGcmLegacyDecryption;
    }

    public Property<Integer> getOldMajorVersion() {
        return oldMajorVersion;
    }

    /** @since 7.1.0 */
    public RegularFileProperty getPasswordFile() {
        return passwordFile;
    }

    /** @since 7.1.0 */
    public Property<String> getGcmSecretKeyPasswordEnv() {
        return gcmSecretKeyPasswordEnv;
    }

    /** @since 7.1.0 */
    public RegularFileProperty getGcmSecretKeyPasswordFile() {
        return gcmSecretKeyPasswordFile;
    }

    /** @since 7.1.0 */
    public Property<Integer> getGcmMinKeyBits() {
        return gcmMinKeyBits;
    }

    /** @since 7.1.0 */
    public Property<Boolean> getGcmPerEncryptionSalt() {
        return gcmPerEncryptionSalt;
    }

    /** @since 7.1.0 */
    public Property<Boolean> getAsymmetricRejectV1Hybrid() {
        return asymmetricRejectV1Hybrid;
    }

    /** @since 7.1.0 */
    public Property<Boolean> getQuantumSafeOnly() {
        return quantumSafeOnly;
    }

    /** @since 7.1.0 */
    public Property<String> getValueEnv() {
        return valueEnv;
    }

    /** @since 7.1.0 */
    public RegularFileProperty getOldPasswordFile() {
        return oldPasswordFile;
    }

    /** @since 7.1.0 */
    public DirectoryProperty getInspectDir() {
        return inspectDir;
    }

    /** @since 7.1.0 */
    public Property<String> getInspectFormat() {
        return inspectFormat;
    }

    /** @since 7.1.0 */
    public Property<String> getInspectFailOn() {
        return inspectFailOn;
    }

    /** @since 7.2.0 */
    public Property<String> getSuite() {
        return suite;
    }

    /** @since 7.2.0 */
    public Property<String> getKeyId() {
        return keyId;
    }

    /** @since 7.2.0 */
    public Property<String> getActiveKeyId() {
        return activeKeyId;
    }

    /** @since 7.2.0 */
    public Property<String> getPqPublicKeyLocation() {
        return pqPublicKeyLocation;
    }

    /** @since 7.2.0 */
    public Property<String> getPqPrivateKeyLocation() {
        return pqPrivateKeyLocation;
    }

    /** @since 7.2.0 */
    public Property<String> getWrappedDek() {
        return wrappedDek;
    }

    /** @since 7.2.0 */
    public RegularFileProperty getKeyOut() {
        return keyOut;
    }

    /** @since 7.2.0 */
    public RegularFileProperty getPublicOut() {
        return publicOut;
    }

    /** @since 7.2.0 */
    public RegularFileProperty getPrivateOut() {
        return privateOut;
    }
}
