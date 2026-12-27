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
    password = providers.gradleProperty('jasyptPassword')
        .orElse(providers.environmentVariable('JASYPT_ENCRYPTOR_PASSWORD'))
    file = layout.projectDirectory.file('src/main/resources/application.properties')
}
```

Run the file operations with:

```bash
./gradlew jasyptEncrypt
./gradlew jasyptDecrypt
```

The default file is `src/main/resources/application.properties`. File encryption changes the file in place only when
the content changes; decryption prints the result without modifying the file. Value operations use the `value`
extension property:

`jasyptEncrypt` encrypts `DEC(...)` values without re-encrypting existing `ENC(...)` values. Ensure the selected
password and settings match the existing ciphertext and the receiving application, or the file may require different
passwords for different values. For rotation, back up the file and use `jasyptReencrypt` with the effective old
password and algorithm, then verify the result with the receiving application. The Gradle task does not expose
other old-encryptor settings. For example, when the old key-obtention iteration count is nondefault, use the
standalone CLI's `reencrypt` command with `--old-key-obtention-iterations`.

```groovy
jasypt {
    password = 'the password'
    value = 'plain value'
}
```

All tasks also accept `algorithm`, `config`, `encoding`, delimiter, old-encryptor, and old-major-version properties
through the `jasypt` extension. Do not put real passwords directly in a build script; use Gradle properties or an
environment variable.
