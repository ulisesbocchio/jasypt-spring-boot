# Jasypt Gradle Plugin

The Jasypt Gradle Plugin adds Gradle tasks backed by the same encryption service and configuration used by the
standalone CLI and Maven plugin.

## Apply the plugin

With the plugin marker published alongside the implementation:

```groovy
pluginManagement {
    repositories {
        mavenCentral()
    }
}

plugins {
    id 'com.github.ulisesbocchio.jasypt' version '6.1.1'
}
```

The legacy `buildscript` form is also supported:

```groovy
buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath 'com.github.ulisesbocchio:jasypt-gradle-plugin:6.1.1'
    }
}

apply plugin: 'com.github.ulisesbocchio.jasypt'
```

## Configure and run

The plugin registers `jasyptEncrypt`, `jasyptDecrypt`, `jasyptEncryptValue`, `jasyptDecryptValue`,
`jasyptReencrypt`, and `jasyptUpgrade` in the `jasypt` task group:

```groovy
jasypt {
    passwordEnv = 'JASYPT_ENCRYPTOR_PASSWORD'
    file = layout.projectDirectory.file('src/main/resources/application.properties')
}
```

You can also supply `password` via a Gradle provider (`providers.gradleProperty('jasyptPassword')`) instead of
`passwordEnv`, or select an active Spring profile with `profile`.

Run the file operations with:

```bash
./gradlew jasyptEncrypt
./gradlew jasyptDecrypt
```

The default file is `src/main/resources/application.properties` and the default `config` location is
`optional:file:<projectDir>/src/main/resources/` (resolved per subproject). File-mutating tasks (`jasyptEncrypt`,
`jasyptReencrypt`, `jasyptUpgrade`) write atomically via a temporary file only when the content changes, enforce strict
charset encoding, refuse symbolic-link targets, and preserve POSIX permissions; `jasyptDecrypt` prints the result
without modifying the file. Value tasks (`jasyptEncryptValue`, `jasyptDecryptValue`) use the `value` extension property
and do not require `application.properties` to exist.

`jasyptEncrypt` encrypts `DEC(...)` values without re-encrypting existing `ENC(...)` values. Ensure the selected
password and settings match the existing ciphertext and the receiving application, or the file may require different
passwords for different values. For rotation, back up the file and use `jasyptReencrypt` with the effective old
encryptor settings, then verify the result with the receiving application. In addition to `oldPassword`,
`oldPasswordEnv`, and `oldAlgorithm`, the extension exposes old asymmetric settings (`oldPrivateKeyString`,
`oldPrivateKeyLocation`, `oldPrivateKeyFormat`, `oldAsymmetricHybrid`) and old AES-GCM settings
(`oldGcmSecretKeyString`, `oldGcmSecretKeyLocation`, `oldGcmSecretKeyPassword`, `oldGcmSecretKeyPasswordEnv`,
`oldGcmSecretKeySalt`, `oldGcmSecretKeyAlgorithm`, `oldGcmLegacyDecryption`). For other PBE-only old settings such as a
nondefault old key-obtention iteration count, use the standalone CLI's `reencrypt` command with
`--old-key-obtention-iterations`.

```groovy
jasypt {
    passwordEnv = 'JASYPT_ENCRYPTOR_PASSWORD'
    value = 'plain value'
}
```

All tasks also accept `algorithm`, `config`, `profile`, `encoding`, delimiter, old-encryptor, and `oldMajorVersion`
properties through the `jasypt` extension. Do not put real passwords directly in a build script; prefer `passwordEnv` /
`oldPasswordEnv` / `oldGcmSecretKeyPasswordEnv` or Gradle providers backed by properties or environment variables.
