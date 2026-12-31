[← Documentation Index](../README.md) · [Encryption Primer & Mode Reference](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md) · [Install the CLI](../how-to/install-cli.md)

> **Version:** **`7.2.x` *(current)*** · [Previous Version Docs: `6.2.x`](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/reference/cli-and-plugin-commands.md)

# CLI, Maven Plugin & Gradle Plugin Reference

Objective command and option reference for `jasypt` CLI (`6.1.0+`, Homebrew/installer since `6.2.1`), `jasypt-maven-plugin` (`3.0.0+`), and `jasypt-gradle-plugin` (`6.1.1+`).

---

## Command Comparison

| Operation | `jasypt` CLI | Maven Plugin (`jasypt:*`) | Gradle Plugin | Since |
|---|---|---|---|---|
| Print version | `jasypt --version` / `-V` | — | — | `6.2.1` |
| Encrypt file in place (`DEC(...)` → `ENC(...)`) | `jasypt encrypt --file ...` | `mvn jasypt:encrypt` | `./gradlew jasyptEncrypt` | Maven `3.0.0` · CLI `6.1.0` · Gradle `6.1.1` |
| Print decrypted file to stdout | `jasypt decrypt --file ...` | `mvn jasypt:decrypt` | `./gradlew jasyptDecrypt` | Maven `3.0.0` · CLI `6.1.0` · Gradle `6.1.1` |
| Encrypt a single value | `jasypt encrypt-value --value ...` | `mvn jasypt:encrypt-value` | `./gradlew jasyptEncryptValue` | Maven `3.0.2` · CLI `6.1.0` · Gradle `6.1.1` |
| Decrypt a single value | `jasypt decrypt-value --value ...` | `mvn jasypt:decrypt-value` | `./gradlew jasyptDecryptValue` | Maven `3.0.2` · CLI `6.1.0` · Gradle `6.1.1` |
| Rotate keys/settings in place | `jasypt reencrypt --file ...` | `mvn jasypt:reencrypt` | `./gradlew jasyptReencrypt` | Maven `3.0.3` · CLI `6.1.0` · Gradle `6.1.1` |
| Upgrade from an older major version | `jasypt upgrade --file ...` | `mvn jasypt:upgrade` | `./gradlew jasyptUpgrade` | Maven `3.0.3` · CLI `6.1.0` · Gradle `6.1.1` |
| Inspect wire formats & generate CycloneDX 1.6 CBOM (zero keys) | `jasypt inspect --dir ... --format cbom` | `mvn jasypt:inspect` | `./gradlew jasyptInspect` | `7.1.0` |
| Generate 256-bit `XAES`/`AES` key or PQ `ML-KEM` key pair | `jasypt keygen --suite ...` | `mvn jasypt:keygen` | `./gradlew jasyptKeygen` | `7.2.0` |
| Generate & wrap a 256-bit DEK (two-tier SOPS-style mode) | `jasypt wrap-dek ...` | — | — | `7.2.0` |
| Load decrypted properties into build | — | `mvn jasypt:load` | — | `3.0.0` |

---

## `jasypt` CLI Options

### General Options

| Flag | Default | Since | Description |
|---|---|---|---|
| `-h`, `--help` | — | `6.1.0` | Print usage and exit `0` |
| `-V`, `--version` | — | `6.2.1` | Print `jasypt <version>` and exit `0` |
| `--file <path>` | — | `6.1.0` | Target `.properties` or `.yml` file (`encrypt`, `decrypt`, `reencrypt`, `upgrade`; repeatable for `inspect`) |
| `--dir <path>` | — | `7.1.0` | Recursively scan `.properties`/`.yml`/`.yaml` files for `inspect` |
| `--value <value>` | — | `6.1.0` | Target value (`encrypt-value`, `decrypt-value`, `inspect`) |
| `--value-env <name>` | — | `7.1.0` | Environment variable containing the target value (secret-safe) |
| `--value-stdin` | `false` | `7.1.0` | Read target value from `stdin` (secret-safe; strips one trailing newline) |
| `--format <text\|json\|cbom>` | `text` | `7.1.0` | Output format for `inspect` (`cbom` emits CycloneDX 1.6 JSON) |
| `--fail-on <list>` | — | `7.1.0` | Exit code `3` on matching `inspect` findings (`legacy`, `quantum-vulnerable`, `unauthenticated`, `weak-kdf`, `weak-key`, `invalid`, `any`) |
| `--config <location>` | `optional:file:./src/main/resources/` | `6.1.0` | Spring `spring.config.location` |
| `--profile <profile>` | — | `6.1.0` | Active Spring profile (`spring.profiles.active`) |
| `--encoding <charset>` | `UTF-8` | `6.1.0` | File character encoding (strict UTF-8 / charset validation) |
| `--encrypt-prefix <text>` | `ENC(` | `6.1.0` | Encrypted value prefix |
| `--encrypt-suffix <text>` | `)` | `6.1.0` | Encrypted value suffix |
| `--decrypt-prefix <text>` | `DEC(` | `6.1.0` | Plaintext marker prefix |
| `--decrypt-suffix <text>` | `)` | `6.1.0` | Plaintext marker suffix |

### `JSB\x03`, Keygen, `Argon2id` & Post-Quantum KEM Options

| Flag | Maps To | Since |
|---|---|---|
| `--suite <name>` | `jasypt.encryptor.suite` (encrypt/decrypt/wrap-dek suites: `xaes-256-gcm`, `argon2id-xaes-256-gcm`, `pbkdf2-xaes-256-gcm`, `ml-kem-1024`, `x25519-ml-kem-768`, `p384-ml-kem-1024`; `keygen` target suites: `aes-256-gcm`, `xaes-256-gcm`, `ml-kem-1024`, `x25519-ml-kem-768`, `p384-ml-kem-1024`) | `7.2.0` |
| `--key-id <kid>` | `jasypt.encryptor.key-id` | `7.2.0` |
| `--active-key-id <kid>` | `jasypt.encryptor.active-key-id` | `7.2.0` |
| `--pq-public-key-location <loc>` | `jasypt.encryptor.pq-public-key-location` | `7.2.0` |
| `--pq-public-key-string <pem>` | `jasypt.encryptor.pq-public-key-string` *(literal)* | `7.2.0` |
| `--pq-private-key-location <loc>` | `jasypt.encryptor.pq-private-key-location` | `7.2.0` |
| `--pq-private-key-string <pem>` | `jasypt.encryptor.pq-private-key-string` *(literal)* | `7.2.0` |
| `--wrapped-dek <ENC(...)>` | `jasypt.encryptor.wrapped-dek` *(literal)* | `7.2.0` |
| `--argon2-memory-kib <n>` | `jasypt.encryptor.argon2.memory-kib` | `7.2.0` |
| `--argon2-iterations <n>` | `jasypt.encryptor.argon2.iterations` | `7.2.0` |
| `--argon2-parallelism <n>` | `jasypt.encryptor.argon2.parallelism` | `7.2.0` |
| `--argon2-max-memory-kib <n>` | `jasypt.encryptor.argon2.max-memory-kib` | `7.2.0` |
| `--argon2-max-iterations <n>` | `jasypt.encryptor.argon2.max-iterations` | `7.2.0` |
| `--argon2-max-parallelism <n>` | `jasypt.encryptor.argon2.max-parallelism` | `7.2.0` |
| `--out <path>` | Output file for `keygen` symmetric key (written `0600`) | `7.2.0` |
| `--public-out <path>` | Output file for `keygen` Post-Quantum / PQ-T hybrid public key PEM | `7.2.0` |
| `--private-out <path>` | Output file for `keygen` Post-Quantum / PQ-T hybrid private key PEM (written `0600`) | `7.2.0` |

### AES-256-GCM Options

| Flag | Maps To | Since |
|---|---|---|
| `--gcm-secret-key-location <loc>` | `jasypt.encryptor.gcm-secret-key-location` | `6.2.1` |
| `--gcm-secret-key-string <b64>` | `jasypt.encryptor.gcm-secret-key-string` *(literal)* | `6.2.1` |
| `--gcm-secret-key-password-env <name>` | `jasypt.encryptor.gcm-secret-key-password` *(literal from env)* | `6.2.1` |
| `--gcm-secret-key-password-stdin` | `jasypt.encryptor.gcm-secret-key-password` *(literal from stdin)* | `7.1.0` |
| `--gcm-secret-key-password-file <path>` | `jasypt.encryptor.gcm-secret-key-password` *(literal from file)* | `7.1.0` |
| `--gcm-secret-key-password <password>` | `jasypt.encryptor.gcm-secret-key-password` *(legacy)* | `6.2.1` |
| `--gcm-secret-key-salt <b64>` | `jasypt.encryptor.gcm-secret-key-salt` *(literal)* | `6.2.1` |
| `--gcm-secret-key-algorithm <alg>` | `jasypt.encryptor.gcm-secret-key-algorithm` | `6.2.1` |
| `--gcm-legacy-decryption <bool>` | `jasypt.encryptor.gcm-legacy-decryption` | `6.2.1` |
| `--gcm-min-key-bits <n>` | `jasypt.encryptor.gcm-min-key-bits` | `7.1.0` |
| `--gcm-per-encryption-salt <bool>` | `jasypt.encryptor.gcm-per-encryption-salt` | `7.1.0` |

### Asymmetric RSA Options

| Flag | Maps To | Since |
|---|---|---|
| `--public-key-location <loc>` | `jasypt.encryptor.public-key-location` | `6.2.1` |
| `--public-key-string <text>` | `jasypt.encryptor.public-key-string` *(literal)* | `6.2.1` |
| `--public-key-format <DER\|PEM>` | `jasypt.encryptor.public-key-format` | `6.2.1` |
| `--private-key-location <loc>` | `jasypt.encryptor.private-key-location` | `6.2.1` |
| `--private-key-string <text>` | `jasypt.encryptor.private-key-string` *(literal)* | `6.2.1` |
| `--private-key-format <DER\|PEM>` | `jasypt.encryptor.private-key-format` | `6.2.1` |
| `--asymmetric-algorithm <alg>` | `jasypt.encryptor.asymmetric-algorithm` | `6.2.1` |
| `--asymmetric-hybrid <bool>` | `jasypt.encryptor.asymmetric-hybrid` | `6.2.1` |
| `--asymmetric-strict-hybrid <bool>` | `jasypt.encryptor.asymmetric-strict-hybrid` | `6.2.1` |
| `--asymmetric-hybrid-authenticated <bool>` | `jasypt.encryptor.asymmetric-hybrid-authenticated` | `6.2.1` |
| `--asymmetric-reject-v1-hybrid <bool>` | `jasypt.encryptor.asymmetric-reject-v1-hybrid` | `7.1.0` |
| `--asymmetric-min-key-bits <n>` | `jasypt.encryptor.asymmetric-min-key-bits` | `6.2.1` |

### Password / PBE Options

| Flag | Maps To | Since |
|---|---|---|
| `--password-env <name>` | `jasypt.encryptor.password` *(literal from env)* | `6.1.4` |
| `--password-stdin` | `jasypt.encryptor.password` *(literal from stdin)* | `7.1.0` |
| `--password-file <path>` | `jasypt.encryptor.password` *(literal from file)* | `7.1.0` |
| `--password <password>` | `jasypt.encryptor.password` *(legacy, resolves Spring placeholders)* | `6.1.0` |
| `--quantum-safe-only <bool>` | `jasypt.encryptor.quantum-safe-only` | `7.1.0` |
| `--algorithm <alg>` | `jasypt.encryptor.algorithm` | `6.1.0` |
| `--key-obtention-iterations <n>` | `jasypt.encryptor.key-obtention-iterations` | `6.2.1` |
| `--salt-generator-classname <class>` | `jasypt.encryptor.salt-generator-classname` | `6.2.1` |
| `--iv-generator-classname <class>` | `jasypt.encryptor.iv-generator-classname` | `6.2.1` |
| `--string-output-type <base64\|hexadecimal>` | `jasypt.encryptor.string-output-type` | `6.2.1` |
| `--password-gcm-dual-read <bool>` | `jasypt.encryptor.password-gcm-dual-read` | `6.2.1` |
| `--password-gcm-legacy-algorithm <alg>` | `jasypt.encryptor.password-gcm-legacy-algorithm` | `6.2.1` |
| `--pool-size <n>` | `jasypt.encryptor.pool-size` | `6.2.1` |
| `--provider-name <name>` | `jasypt.encryptor.provider-name` | `6.2.1` |
| `--provider-class-name <class>` | `jasypt.encryptor.provider-class-name` | `6.2.1` |

### Reencrypt & Upgrade Options

| Flag | Since | Description |
|---|---|---|
| `--old-major-version <3\|4\|5\|6>` | `6.1.0` *(default `6` since `7.0.0`)* | Previous major version preset for `upgrade` (use `reencrypt` for `2.x` values) |
| `--old-password-env <name>` / `--old-password-stdin` / `--old-password-file <path>` / `--old-password <val>` | `6.1.4` / `7.1.0` / `6.1.0` | Previous password for `reencrypt` |
| `--old-gcm-secret-key-password-env <name>` / `--old-gcm-secret-key-password-stdin` / `--old-gcm-secret-key-password-file <path>` / `--old-gcm-secret-key-password <val>` | `6.1.4` / `7.1.0` | Previous GCM password for `reencrypt` |
| `--old-gcm-secret-key-location` / `--old-gcm-secret-key-string` / `--old-gcm-secret-key-salt` / `--old-gcm-secret-key-algorithm` / `--old-gcm-legacy-decryption` / `--old-gcm-min-key-bits` | `6.1.4` / `7.1.0` | Previous GCM settings for `reencrypt` |
| `--old-suite` / `--old-pq-private-key-location` / `--old-pq-private-key-string` / `--old-wrapped-dek` / `--old-argon2-max-*` | `7.2.0` | Previous `JSB\x03`, Post-Quantum KEM, wrapped-DEK, or Argon2id decryption ceiling settings for `reencrypt` |
| `--old-private-key-location` / `--old-private-key-string` / `--old-private-key-format` / `--old-asymmetric-*` | `6.1.4` *(hardened `6.2.0`; `reject-v1-hybrid` `7.1.0`)* | Previous asymmetric settings for `reencrypt` |
| `--old-algorithm` / `--old-key-obtention-iterations` / `--old-salt-generator-classname` / `--old-iv-generator-classname` / `--old-string-output-type` / `--old-provider-name` / `--old-provider-class-name` / `--old-pool-size` | `6.1.0` | Previous PBE settings for `reencrypt` |

> Tip: Use `--option=value` when a value begins with `--`.

---

## Maven & Gradle Plugin Documentation

- **Maven Plugin (`com.github.ulisesbocchio:jasypt-maven-plugin:7.2.1`):** Full `-Djasypt.plugin.*` property tables and `pom.xml` examples in [`jasypt-maven-plugin/README.md`](../../jasypt-maven-plugin/README.md).
- **Gradle Plugin (`com.github.ulisesbocchio.jasypt:7.2.1`):** Full Groovy & Kotlin DSL reference in [`jasypt-gradle-plugin/README.md`](../../jasypt-gradle-plugin/README.md).

---

## Safety & File-Handling Guarantees

- **Safe replacement writes (`6.1.4+`):** File-mutating commands (`encrypt`, `reencrypt`, `upgrade`) write to a sibling temp file and perform a best-effort atomic rename (falling back to a non-atomic replace on filesystems that do not support atomic moves, where a mid-move failure cannot guarantee an intact target).
- **No-op preservation:** Files are untouched when no values change; comments, indentation, and formatting are preserved.
- **Strict encoding (`5.0.0+`):** Invalid byte sequences for the configured `--encoding` / `jasypt.plugin.encoding` fail fast instead of silently substituting replacement characters.
- **Secret redaction (`6.1.4+`):** CLI parse errors and environment-variable errors never echo secret values back to stderr.
