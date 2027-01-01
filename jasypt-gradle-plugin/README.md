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
    id 'com.github.ulisesbocchio.jasypt' version '7.3.0'
}
```

The legacy `buildscript` form is also supported:

```groovy
buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath 'com.github.ulisesbocchio:jasypt-gradle-plugin:7.3.0'
    }
}

apply plugin: 'com.github.ulisesbocchio.jasypt'
```

## Configure and run

The plugin registers `jasyptEncrypt`, `jasyptDecrypt`, `jasyptEncryptValue`, `jasyptDecryptValue`,
`jasyptReencrypt`, `jasyptUpgrade`, `jasyptInspect` (`7.1.0+`), and `jasyptKeygen` (`7.2.0+`) in the `jasypt` task group:

```groovy
jasypt {
    password = providers.gradleProperty('jasyptPassword')
        .orElse(providers.environmentVariable('JASYPT_ENCRYPTOR_PASSWORD'))
    file = layout.projectDirectory.file('src/main/resources/application.properties')
}
```

Starting in `6.1.4`, you can also set `passwordEnv = 'JASYPT_ENCRYPTOR_PASSWORD'` instead of passing a `password`
provider, or select an active Spring profile with `profile`.

Run the file operations with:

```bash
./gradlew jasyptEncrypt
./gradlew jasyptDecrypt
```

The default file is `src/main/resources/application.properties` and (starting in `6.1.4`) the default `config` location
is `optional:file:<projectDir>/src/main/resources/` (resolved per subproject). File-mutating tasks (`jasyptEncrypt`,
`jasyptReencrypt`, `jasyptUpgrade`) write only when the content changes; starting in `6.1.4`, they write via a sibling
temporary file, enforce strict charset encoding, refuse symbolic-link targets, and make a best-effort atomic replace
(falling back to a non-atomic move if unsupported by the filesystem) and best-effort POSIX permission preservation.
`jasyptDecrypt` prints the result without modifying the file. Value tasks (`jasyptEncryptValue`, `jasyptDecryptValue`)
use the `value` extension property and (starting in `6.1.4`) do not require `application.properties` to exist.

`jasyptEncrypt` encrypts `DEC(...)` values without re-encrypting existing `ENC(...)` values. Ensure the selected
password and settings match the existing ciphertext and the receiving application, or the file may require different
passwords for different values. For rotation, back up the file and use `jasyptReencrypt` with the effective old
encryptor settings, then verify the result with the receiving application. In addition to `oldPassword` and
`oldAlgorithm`, starting in `6.1.4` the extension also exposes `oldPasswordEnv`, old asymmetric settings
(`oldPrivateKeyString`, `oldPrivateKeyLocation`, `oldPrivateKeyFormat`, `oldAsymmetricHybrid`), and old AES-GCM
settings (`oldGcmSecretKeyString`, `oldGcmSecretKeyLocation`, `oldGcmSecretKeyPassword`, `oldGcmSecretKeyPasswordEnv`,
`oldGcmSecretKeySalt`, `oldGcmSecretKeyAlgorithm`, `oldGcmLegacyDecryption`), with additional old asymmetric hardening
settings (`oldAsymmetricAlgorithm`, `oldAsymmetricStrictHybrid`, `oldAsymmetricHybridAuthenticated`,
`oldAsymmetricMinKeyBits`) available starting in `6.2.0`. For other PBE-only old settings such as a
nondefault old key-obtention iteration count, use the standalone CLI's `reencrypt` command with
`--old-key-obtention-iterations`.

```groovy
jasypt {
    password = providers.gradleProperty('jasyptPassword')
        .orElse(providers.environmentVariable('JASYPT_ENCRYPTOR_PASSWORD'))
    value = 'plain value'
}
```

All tasks also accept `algorithm`, `suite`, `keyId`, `activeKeyId`, `pqPublicKeyLocation`, `pqPrivateKeyLocation`,
`wrappedDek`, `keyOut`, `publicOut`, `privateOut`, `config`, `encoding`, delimiter, old-encryptor, and `oldMajorVersion`
properties (plus `profile` and the additional `6.1.4+` environment/old-encryptor properties above) through the `jasypt`
extension. `suite` selects one of the 6 `JSB\x03` agile profiles (`7.2.0+`): symmetric `xaes-256-gcm`,
`argon2id-xaes-256-gcm`, `pbkdf2-xaes-256-gcm`, or asymmetric post-quantum `ml-kem-1024`, `x25519-ml-kem-768`,
`p384-ml-kem-1024` (when unset, `password` defaults to symmetric `AES-256-GCM`). See the
[Encryption Primer & Mode Reference](../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md) and
[Use JSB3 Suites, Key Rings & Post-Quantum KEM](../docs/how-to/jsb3-keyring-argon2-and-pqc.md) for mode details,
`jasyptKeygen`, and `JSB\x03` examples.
Do not put real passwords directly in a build script; prefer `passwordEnv` / `oldPasswordEnv` /
`oldGcmSecretKeyPasswordEnv` (`6.1.4+`) or Gradle providers backed by properties or environment variables. Note that
`passwordEnv`, `oldPasswordEnv`, and `oldGcmSecretKeyPasswordEnv` pass the environment variable value literally
(including `${...}`), whereas a Spring application may expand `${...}` when binding configuration — avoid placeholder
syntax in those passwords or verify encrypt/decrypt interoperability with your application before modifying files.
