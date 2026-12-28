# Build Plugins & Standalone CLI

`jasypt-spring-boot` ships three official tools backed by the exact same encryption engine and Spring Boot configuration binding:

| Tool | Artifact / Plugin ID | Best For | Full Reference |
|---|---|---|---|
| **Maven Plugin** | `com.github.ulisesbocchio:jasypt-maven-plugin:6.2.0` | Maven projects (also includes `jasypt:load` for Flyway/MyBatis) | [Maven Plugin README](../jasypt-maven-plugin/README.md) |
| **Standalone CLI** | `jasypt-cli-6.2.0-exec.jar` | CI/CD pipelines, ops scripts, non-Maven/non-Gradle environments | [Maven & CLI README](../jasypt-maven-plugin/README.md#standalone-cli) |
| **Gradle Plugin** | `id 'com.github.ulisesbocchio.jasypt' version '6.2.0'` | Gradle builds (Groovy & Kotlin DSL, Gradle 8.10 / 9.1+) | [Gradle Plugin README](../jasypt-gradle-plugin/README.md) |

> **Contents**
> - [Installation](#installation)
> - [Common Operations](#common-operations)
>   - [Encrypt & Decrypt Files](#encrypt--decrypt-files)
>   - [Encrypt & Decrypt Single Values](#encrypt--decrypt-single-values)
>   - [Rotate Keys or Settings (`reencrypt`)](#rotate-keys-or-settings-reencrypt)
>   - [Upgrade Across Major Versions (`upgrade`)](#upgrade-across-major-versions-upgrade)
>   - [Load Properties for Other Maven Plugins (`load`)](#load-properties-for-other-maven-plugins-load)
> - [Values Containing `)` (`base64:` Plaintext Marker)](#values-containing--base64-plaintext-marker)
> - [Safety & File-Handling Guarantees](#safety--file-handling-guarantees)

---

## Installation

<details open>
<summary><b>Maven Plugin</b></summary>

```xml
<build>
  <plugins>
    <plugin>
      <groupId>com.github.ulisesbocchio</groupId>
      <artifactId>jasypt-maven-plugin</artifactId>
      <version>6.2.0</version>
    </plugin>
  </plugins>
</build>
```

</details>

<details>
<summary><b>Gradle Plugin</b></summary>

```groovy
// settings.gradle
pluginManagement {
    repositories {
        mavenCentral()
    }
}

// build.gradle
plugins {
    id 'com.github.ulisesbocchio.jasypt' version '6.2.0'
}

jasypt {
    passwordEnv = 'JASYPT_ENCRYPTOR_PASSWORD'
    file = layout.projectDirectory.file('src/main/resources/application.properties')
    value = providers.gradleProperty('jasyptValue')
}
```

</details>

<details>
<summary><b>Standalone CLI</b></summary>

Download `jasypt-cli-6.2.0-exec.jar` from Maven Central (classifier `exec`):

```bash
java -jar jasypt-cli-6.2.0-exec.jar --help
```

Or build from a source checkout (the executable JAR is written under `jasypt-cli/target/`):

```bash
mvn -pl jasypt-cli -am package
java -jar jasypt-cli/target/jasypt-cli-*-exec.jar --help
```

</details>

---

## Common Operations

### Encrypt & Decrypt Files

Mark plaintext values with `DEC(...)` in `application.properties` or `application.yml`, then run `encrypt` to replace them in place with `ENC(...)` (existing `ENC(...)` values are untouched). Maven defaults to `file:src/main/resources/application.properties`; pass `-Djasypt.plugin.path=file:src/main/resources/application.yml` when operating on a YAML file:

```bash
# Maven (default application.properties)
mvn jasypt:encrypt -Djasypt.encryptor.password="my-password"
mvn jasypt:decrypt -Djasypt.encryptor.password="my-password"

# Maven (YAML file)
mvn jasypt:encrypt -Djasypt.plugin.path=file:src/main/resources/application.yml -Djasypt.encryptor.password="my-password"

# Standalone CLI (reads password from environment variable without exposing it on the command line)
JASYPT_ENCRYPTOR_PASSWORD="my-password" java -jar jasypt-cli-6.2.0-exec.jar encrypt \
  --file src/main/resources/application.yml \
  --password-env JASYPT_ENCRYPTOR_PASSWORD

# Gradle
JASYPT_ENCRYPTOR_PASSWORD="my-password" ./gradlew jasyptEncrypt
JASYPT_ENCRYPTOR_PASSWORD="my-password" ./gradlew jasyptDecrypt
```

> [!NOTE]
> `encrypt` updates files in place only when content actually changes; `decrypt` prints the decrypted text to stdout without modifying the file. For multi-module Maven builds, add `-N` (`--non-recursive`) and `-Djasypt.plugin.path=file:module/src/main/resources/application.yml`.

### Encrypt & Decrypt Single Values

Encrypt or decrypt a single secret without touching any configuration file (works even outside a project):

```bash
# Maven
mvn jasypt:encrypt-value -Djasypt.encryptor.password="my-password" -Djasypt.plugin.value="my-secret"
mvn jasypt:decrypt-value -Djasypt.encryptor.password="my-password" -Djasypt.plugin.value="ENC(...)"

# CLI
JASYPT_ENCRYPTOR_PASSWORD="my-password" java -jar jasypt-cli-6.2.0-exec.jar encrypt-value \
  --password-env JASYPT_ENCRYPTOR_PASSWORD --value "my-secret"

# Gradle
JASYPT_ENCRYPTOR_PASSWORD="my-password" ./gradlew jasyptEncryptValue -PjasyptValue="my-secret"
```

### Rotate Keys or Settings (`reencrypt`)

Re-encrypt every `ENC(...)` value in a file in place from old settings to new settings without ever writing plaintext to disk:

```bash
# Password rotation (Maven)
mvn jasypt:reencrypt \
  -Djasypt.plugin.old.password="OLD" \
  -Djasypt.encryptor.password="NEW"

# Password rotation (CLI with env vars)
OLD_PASS="OLD" NEW_PASS="NEW" java -jar jasypt-cli-6.2.0-exec.jar reencrypt \
  --file src/main/resources/application.yml \
  --old-password-env OLD_PASS \
  --password-env NEW_PASS

# Asymmetric RSA -> OAEP-SHA256 + authenticated v2 hybrid (CLI, 6.2.0+)
java -jar jasypt-cli-6.2.0-exec.jar reencrypt \
  --file src/main/resources/application.yml \
  --config file:./hardened-asymmetric.properties \
  --old-private-key-location file:./private_key.pem \
  --old-private-key-format PEM \
  --old-asymmetric-algorithm RSA \
  --old-asymmetric-hybrid false \
  --old-asymmetric-strict-hybrid false \
  --old-asymmetric-min-key-bits 2048
```

### Upgrade Across Major Versions (`upgrade`)

Decrypts a file using an older major version's defaults and re-encrypts it using **your project's current `jasypt.encryptor.*` target settings**. Note that `old-major-version=6` only selects the old decryption defaults — configure your hardened target settings (for example OAEP + v2 hybrid or `algorithm=AES-256-GCM`; see [Encryption Modes](encryption-modes.md)) in `application.yml` / `application.properties` or `-D` flags before running `upgrade`:

| `old-major-version` | Assumed Old Defaults |
|---|---|
| `6` *(new in 6.2.0)* | 6.x asymmetric defaults (`RSA`, `hybrid=false`, `strict-hybrid=false`, `hybrid-authenticated=false`, `min-key-bits=0`) and legacy PBE algorithm when targeting `algorithm=AES-256-GCM` |
| `5` *(default)*, `4`, `3` | Pre-6.0 key-derivation defaults (`1000` iterations unless explicitly set; pre-6.0 password AES-GCM format) |
| `2` *(deprecated in 6.2.0)* | `PBEWithMD5AndDES`, `1000` iterations, `NoIvGenerator` (scheduled for removal in `7.0.0`) |

```bash
# After configuring hardened asymmetric or AES-256-GCM target settings in application.yml:
mvn jasypt:upgrade -Djasypt.plugin.old.major-version=6 -Djasypt.plugin.path=file:src/main/resources/application.yml

# Upgrade pre-6.0 values (5.x / 4.x / 3.x) in application.properties to 6.x defaults:
mvn jasypt:upgrade -Djasypt.plugin.old.major-version=5 -Djasypt.encryptor.password="my-password"
```

### Load Properties for Other Maven Plugins (`load`)

Decrypt a `.properties` file directly into Maven project properties for downstream plugins (such as Flyway or MyBatis). Honors custom `jasypt.plugin.encrypt.prefix` / `jasypt.plugin.encrypt.suffix` delimiters:

```bash
mvn jasypt:load flyway:migrate -Djasypt.encryptor.password="my-password" -Djasypt.plugin.keyPrefix="db."
```

---

## Values Containing `)` (`base64:` Plaintext Marker)

Because a placeholder ends at the first closing suffix (`)`), either choose custom delimiters (`-Djasypt.plugin.decrypt.prefix="DEC[[" -Djasypt.plugin.decrypt.suffix="]]"`) or encode the plaintext as UTF-8 Base64 with the `base64:` marker:

```properties
# Plaintext "p@ss)word" -> Base64 "cEBzcyl3b3Jk"
db.password=DEC(base64:cEBzcyl3b3Jk)
```

`encrypt` decodes `base64:` once before encrypting; `decrypt` and `reencrypt` never reinterpret the marker.

---

## Safety & File-Handling Guarantees

- **Atomic, strict writes:** File-mutating operations (`encrypt`, `reencrypt`, `upgrade`) enforce strict charset encoding (defaulting to `project.build.sourceEncoding` / UTF-8), refuse symbolic-link targets, write via a sibling temporary file with best-effort atomic replace, and preserve POSIX permissions on a best-effort basis.
- **No secret echoing:** Conversion logs omit plaintext and replacement values; `load` escapes control characters in logged property names.
- **CLI `--password-env` note:** `--password-env` and `--old-password-env` pass environment variable values literally (including `${...}`), whereas a Spring Boot app may expand `${...}` during config binding. Avoid placeholder syntax in those passwords or verify decryption with your app before modifying files.
- **Isolated classpath:** Build tools do not load your application's classes or custom `StringEncryptor` beans. To use a custom JCA provider (such as Bouncy Castle), add it to the plugin's `<dependencies>` and set `jasypt.encryptor.provider-class-name`.

---

**Next:** [Upgrading & Migration Guide →](migration.md) | [← Documentation Home](README.md)
