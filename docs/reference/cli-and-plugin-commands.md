[← Documentation Index](../README.md) · [Install the CLI](../how-to/install-cli.md)

# CLI, Maven Plugin & Gradle Plugin Reference

Objective command and option reference for `jasypt` CLI, `jasypt-maven-plugin`, and `jasypt-gradle-plugin`.

---

## Command Comparison

| Operation | `jasypt` CLI | Maven Plugin (`jasypt:*`) | Gradle Plugin |
|---|---|---|---|
| Print version | `jasypt --version` / `-V` | — | — |
| Encrypt file in place (`DEC(...)` → `ENC(...)`) | `jasypt encrypt --file ...` | `mvn jasypt:encrypt` | `./gradlew jasyptEncrypt` |
| Print decrypted file to stdout | `jasypt decrypt --file ...` | `mvn jasypt:decrypt` | `./gradlew jasyptDecrypt` |
| Encrypt a single value | `jasypt encrypt-value --value ...` | `mvn jasypt:encrypt-value` | `./gradlew jasyptEncryptValue` |
| Decrypt a single value | `jasypt decrypt-value --value ...` | `mvn jasypt:decrypt-value` | `./gradlew jasyptDecryptValue` |
| Rotate keys/settings in place | `jasypt reencrypt --file ...` | `mvn jasypt:reencrypt` | `./gradlew jasyptReencrypt` |
| Upgrade from an older major version | `jasypt upgrade --file ...` | `mvn jasypt:upgrade` | `./gradlew jasyptUpgrade` |
| Load decrypted properties into build | — | `mvn jasypt:load` | — |

---

## `jasypt` CLI Options

### General Options

| Flag | Default | Description |
|---|---|---|
| `-h`, `--help` | — | Print usage and exit `0` |
| `-V`, `--version` | — | Print `jasypt <version>` and exit `0` |
| `--file <path>` | — | Target `.properties` or `.yml` file (`encrypt`, `decrypt`, `reencrypt`, `upgrade`) |
| `--value <value>` | — | Target value (`encrypt-value`, `decrypt-value`) |
| `--config <location>` | `optional:file:./src/main/resources/` | Spring `spring.config.location` |
| `--profile <profile>` | — | Active Spring profile (`spring.profiles.active`) |
| `--encoding <charset>` | `UTF-8` | File character encoding (strict UTF-8 / charset validation) |
| `--encrypt-prefix <text>` | `ENC(` | Encrypted value prefix |
| `--encrypt-suffix <text>` | `)` | Encrypted value suffix |
| `--decrypt-prefix <text>` | `DEC(` | Plaintext marker prefix |
| `--decrypt-suffix <text>` | `)` | Plaintext marker suffix |

### AES-256-GCM Options

| Flag | Maps To |
|---|---|
| `--gcm-secret-key-location <loc>` | `jasypt.encryptor.gcm-secret-key-location` |
| `--gcm-secret-key-string <b64>` | `jasypt.encryptor.gcm-secret-key-string` *(literal)* |
| `--gcm-secret-key-password-env <name>` | `jasypt.encryptor.gcm-secret-key-password` *(literal from env)* |
| `--gcm-secret-key-password <password>` | `jasypt.encryptor.gcm-secret-key-password` *(legacy)* |
| `--gcm-secret-key-salt <b64>` | `jasypt.encryptor.gcm-secret-key-salt` *(literal)* |
| `--gcm-secret-key-algorithm <alg>` | `jasypt.encryptor.gcm-secret-key-algorithm` |
| `--gcm-legacy-decryption <bool>` | `jasypt.encryptor.gcm-legacy-decryption` |

### Asymmetric RSA Options

| Flag | Maps To |
|---|---|
| `--public-key-location <loc>` | `jasypt.encryptor.public-key-location` |
| `--public-key-string <text>` | `jasypt.encryptor.public-key-string` *(literal)* |
| `--public-key-format <DER\|PEM>` | `jasypt.encryptor.public-key-format` |
| `--private-key-location <loc>` | `jasypt.encryptor.private-key-location` |
| `--private-key-string <text>` | `jasypt.encryptor.private-key-string` *(literal)* |
| `--private-key-format <DER\|PEM>` | `jasypt.encryptor.private-key-format` |
| `--asymmetric-algorithm <alg>` | `jasypt.encryptor.asymmetric-algorithm` |
| `--asymmetric-hybrid <bool>` | `jasypt.encryptor.asymmetric-hybrid` |
| `--asymmetric-strict-hybrid <bool>` | `jasypt.encryptor.asymmetric-strict-hybrid` |
| `--asymmetric-hybrid-authenticated <bool>` | `jasypt.encryptor.asymmetric-hybrid-authenticated` |
| `--asymmetric-min-key-bits <n>` | `jasypt.encryptor.asymmetric-min-key-bits` |

### Password / PBE Options

| Flag | Maps To |
|---|---|
| `--password-env <name>` | `jasypt.encryptor.password` *(literal from env)* |
| `--password <password>` | `jasypt.encryptor.password` *(legacy, resolves Spring placeholders)* |
| `--algorithm <alg>` | `jasypt.encryptor.algorithm` |
| `--key-obtention-iterations <n>` | `jasypt.encryptor.key-obtention-iterations` |
| `--salt-generator-classname <class>` | `jasypt.encryptor.salt-generator-classname` |
| `--iv-generator-classname <class>` | `jasypt.encryptor.iv-generator-classname` |
| `--string-output-type <base64\|hexadecimal>` | `jasypt.encryptor.string-output-type` |
| `--password-gcm-dual-read <bool>` | `jasypt.encryptor.password-gcm-dual-read` |
| `--password-gcm-legacy-algorithm <alg>` | `jasypt.encryptor.password-gcm-legacy-algorithm` |
| `--pool-size <n>` | `jasypt.encryptor.pool-size` |
| `--provider-name <name>` | `jasypt.encryptor.provider-name` |
| `--provider-class-name <class>` | `jasypt.encryptor.provider-class-name` |

### Reencrypt & Upgrade Options

| Flag | Description |
|---|---|
| `--old-major-version <3\|4\|5\|6>` | Previous major version preset for `upgrade` (default `6`; use `reencrypt` for `2.x` values) |
| `--old-password-env <name>` / `--old-password <val>` | Previous password for `reencrypt` |
| `--old-gcm-secret-key-password-env <name>` / `--old-gcm-secret-key-password <val>` | Previous GCM password for `reencrypt` |
| `--old-gcm-secret-key-location` / `--old-gcm-secret-key-string` / `--old-gcm-secret-key-salt` / `--old-gcm-secret-key-algorithm` / `--old-gcm-legacy-decryption` | Previous GCM settings for `reencrypt` |
| `--old-private-key-location` / `--old-private-key-string` / `--old-private-key-format` / `--old-asymmetric-*` | Previous asymmetric settings for `reencrypt` |
| `--old-algorithm` / `--old-key-obtention-iterations` / `--old-salt-generator-classname` / `--old-iv-generator-classname` / `--old-string-output-type` / `--old-provider-name` / `--old-provider-class-name` / `--old-pool-size` | Previous PBE settings for `reencrypt` |

> Tip: Use `--option=value` when a value begins with `--`.

---

## Maven & Gradle Plugin Documentation

- **Maven Plugin (`com.github.ulisesbocchio:jasypt-maven-plugin:7.0.0`):** Full `-Djasypt.plugin.*` property tables and `pom.xml` examples in [`jasypt-maven-plugin/README.md`](../../jasypt-maven-plugin/README.md).
- **Gradle Plugin (`com.github.ulisesbocchio.jasypt:7.0.0`):** Full Groovy & Kotlin DSL reference in [`jasypt-gradle-plugin/README.md`](../../jasypt-gradle-plugin/README.md).

---

## Safety & File-Handling Guarantees

- **Safe replacement writes:** File-mutating commands (`encrypt`, `reencrypt`, `upgrade`) write to a sibling temp file and perform a best-effort atomic rename (falling back to a non-atomic replace on filesystems that do not support atomic moves, where a mid-move failure cannot guarantee an intact target).
- **No-op preservation:** Files are untouched when no values change; comments, indentation, and formatting are preserved.
- **Strict encoding:** Invalid byte sequences for the configured `--encoding` / `jasypt.plugin.encoding` fail fast instead of silently substituting replacement characters.
- **Secret redaction:** CLI parse errors and environment-variable errors never echo secret values back to stderr.
