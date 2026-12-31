# Jasypt Maven Plugin

A Maven plugin that provides utilities for encrypting and decrypting properties using Jasypt encryption in Spring Boot applications.

## Overview

The Jasypt Maven Plugin offers several goals to help manage encrypted properties in your Spring Boot projects:

- **encrypt**: Encrypt properties in configuration files
- **decrypt**: Decrypt properties in configuration files  
- **encrypt-value**: Encrypt a single value
- **decrypt-value**: Decrypt a single value
- **reencrypt**: Re-encrypt properties with new configuration
- **upgrade**: Upgrade encrypted properties to new default configuration
- **load**: Load and decrypt properties into Maven properties
- **inspect**: Inspect `ENC(...)` wire formats, generate CycloneDX 1.6 CBOMs, and enforce CI policy gates without keys or decryption (`7.1.0+`)
- **keygen**: Generate 256-bit `XAES-256-GCM` / `AES-256-GCM` keys or Post-Quantum `ML-KEM` / PQ-T hybrid key pairs (`7.2.0+`)

## Installation

Add the plugin to your `pom.xml`:

```xml
<build>
  <plugins>
    <plugin>
      <groupId>com.github.ulisesbocchio</groupId>
      <artifactId>jasypt-maven-plugin</artifactId>
      <version>7.2.1</version>
    </plugin>
  </plugins>
</build>
```

## Standalone CLI

For non-Maven environments, install the standalone `jasypt` CLI via Homebrew (`brew install ulisesbocchio/tap/jasypt`) or `scripts/install.sh` (with automatic SHA-256 verification) — see [Install the `jasypt` CLI](../docs/how-to/install-cli.md) and [`jasypt-cli/README.md`](../jasypt-cli/README.md).

```bash
jasypt --version
jasypt --help
jasypt encrypt \
  --file ./config/application.properties \
  --password-env JASYPT_ENCRYPTOR_PASSWORD
jasypt decrypt-value \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --value "ENC(encrypted_value)"
```

The CLI supports `encrypt`, `decrypt`, `encrypt-value`, `decrypt-value`, `reencrypt`, and `upgrade`. `encrypt` modifies
the selected file only when its contents change; `decrypt` prints the result and leaves the file untouched. Use
`--config` to load Spring configuration, or use `--password-env NAME` to read the current password from an environment
variable instead of placing it in the process command line. For `reencrypt`, `--old-password-env NAME` reads the
previous password from an environment variable. Each environment option conflicts with its corresponding legacy
literal option (`--password` or `--old-password`); those literal options remain supported for compatibility.
An explicitly selected `--password-env`, `--password`, `--algorithm`, or `--profile` option takes precedence over
Spring configuration files, system properties, and other environment variables. `--password-env` uses the environment
value literally, whereas the legacy `--password` option continues resolving Spring placeholders before overriding the
configured password.
Environment variables can still be inherited or inspected according to the operating system's process controls. The
full option list is available by running the CLI with `--help`.

**Important:** `--password-env` and `--old-password-env` use the environment value literally, including `${...}`.
An ordinary Spring application may resolve `${...}` in its environment-supplied password while binding configuration,
so its effective password can differ and it may be unable to decrypt CLI ciphertext. Avoid placeholder syntax in
these passwords, or verify interoperability with the actual application before modifying files. Keep a backup before
using an in-place operation. For `reencrypt`, `--old-password-env` must contain the **effective password used to
create the existing ciphertext**, which may be the expanded value rather than the original environment string.

## Configuration

The plugin uses the same configuration properties as jasypt-spring-boot. You can configure encryption settings through:

- System properties (`-Djasypt.encryptor.password=mypassword`)
- Environment variables
- Spring Boot configuration files (`application.properties`, `application.yml`)
- Command line arguments

### How the plugin reads your project's configuration

Each goal starts a small Spring Boot application inside Maven and asks it for the encryptor. That application loads the
Spring Boot configuration files in `./src/main/resources/` of the directory Maven is run from, with the active profiles,
so `jasypt.encryptor.*` settings in your `application.properties` or `application.yml` are picked up. The directory does
not have to exist.

- To read the configuration from somewhere else, set `spring.config.location`:
  `mvn jasypt:encrypt -Dspring.config.location=file:./config/ -Djasypt.plugin.path=file:config/application.properties`
- `spring.main.*` and `logging.*` settings in those files are meant for your application and are not applied to the
  plugin's. For example `spring.main.web-application-type=servlet`, `logging.config` or `logging.file.name` have no
  effect on the goals. Maven does the logging; `mvn -X` shows the debug output.
- Your application's classes and dependencies are not on the plugin's class path. A custom `StringEncryptor` bean of
  your application is not used.

### Common Configuration Properties

> **Choosing a mode or `suite`?** See the [Encryption Primer & Mode Reference](../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md) for symmetric vs. asymmetric modes, the `7.x` default, and all 6 `JSB\x03` suites, and [Use JSB3 Suites, Key Rings & Post-Quantum KEM](../docs/how-to/jsb3-keyring-argon2-and-pqc.md) for `keys.<kid>.*` and `wrapped-dek` examples.

| Property | Description | Default |
|----------|-------------|---------|
| `jasypt.encryptor.password` | Encryption password (symmetric) | Required for password modes |
| `jasypt.encryptor.suite` | `JSB\x03` agile suite (`7.2.0+`): symmetric `xaes-256-gcm`, `argon2id-xaes-256-gcm`, `pbkdf2-xaes-256-gcm`; asymmetric PQC `ml-kem-1024`, `x25519-ml-kem-768`, `p384-ml-kem-1024` | none (uses classical `algorithm` / key mode) |
| `jasypt.encryptor.key-id` | Optional `JSB\x03` key identifier (`kid`) embedded in the authenticated header (`7.2.0+`) | none |
| `jasypt.encryptor.algorithm` | Classical (non-`JSB\x03`) encryption algorithm | `AES-256-GCM` |
| `jasypt.encryptor.key-obtention-iterations` | Key obtention iterations | `600000` for default `AES-256-GCM` and non-SHA-512 algorithms, `210000` for HMAC-SHA512 PBE (`1000` before 6.0) |
| `jasypt.encryptor.pool-size` | Encryptor pool size | `1` |
| `jasypt.encryptor.provider-name` | Security provider name | none (the JVM picks the provider) |
| `jasypt.encryptor.provider-class-name` | Security provider class, see [Using Another Security Provider](#using-another-security-provider-bouncy-castle) | none |
| `jasypt.encryptor.salt-generator-classname` | Salt generator class | `com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator` |
| `jasypt.encryptor.iv-generator-classname` | IV generator class | `com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator` |
| `jasypt.encryptor.string-output-type` | Output encoding | `base64` |

The defaults are those of jasypt-spring-boot 7.0.0. To read values written with 6.x defaults (PBE or raw RSA), use the
`upgrade` goal's default `jasypt.plugin.old.major-version=6` setting (or `5` for pre-6.0 values). All properties are
listed in the [Configuration properties reference](../docs/reference/configuration-properties.md).

### Asymmetric Encryption Properties

| Property | Description |
|----------|-------------|
| `jasypt.encryptor.private-key-string` | Private key as string (base64 for DER) |
| `jasypt.encryptor.private-key-location` | Private key file location |
| `jasypt.encryptor.private-key-format` | Key format (`DER` or `PEM`) |
| `jasypt.encryptor.public-key-string` | Public key as string |
| `jasypt.encryptor.public-key-location` | Public key file location |
| `jasypt.encryptor.public-key-format` | Key format (`DER` or `PEM`) |

## Goals

### encrypt

Encrypts properties marked with `DEC(...)` in configuration files.

```bash
mvn jasypt:encrypt -Djasypt.encryptor.password="mypassword"
```

**Parameters:**
- `jasypt.plugin.path` - File path (default: `file:src/main/resources/application.properties`)
- `jasypt.plugin.encoding` - Encoding of the file, see [File Encoding](#file-encoding)

**Example:**
```properties
# Before encryption
database.password=DEC(mysecretpassword)
regular.property=normalvalue

# After encryption  
database.password=ENC(encrypted_value_here)
regular.property=normalvalue
```

Only the placeholders are replaced; the rest of the file is kept as it is. If there is nothing to encrypt, the file is
not written at all.

#### Values that contain `)`

A placeholder ends at the first suffix (`)`) after its prefix, wherever it is on the line. What follows it, such as a
closing quote, a comment or more text, is kept as it is:

```yaml
password: "DEC(aaa)"   # rotate (monthly)
```

becomes `password: "ENC(...)"   # rotate (monthly)`.

A value that itself contains the suffix is therefore **not supported** with the default placeholders:
`password=DEC(aaa)bbb)` is encrypted as the value `aaa`, and `bbb)` stays in the file in plain text. For such a value
choose a prefix and suffix that cannot appear in your values, for example:

```bash
mvn jasypt:encrypt -Djasypt.encryptor.password="mypassword" \
  -Djasypt.plugin.decrypt.prefix="DEC[[" -Djasypt.plugin.decrypt.suffix="]]"
```

The prefixes and suffixes of all goals can be changed with `jasypt.plugin.encrypt.prefix`, `jasypt.plugin.encrypt.suffix`,
`jasypt.plugin.decrypt.prefix` and `jasypt.plugin.decrypt.suffix`. If you change the encrypt prefix or suffix, configure
your application with the same `jasypt.encryptor.property.prefix` and `jasypt.encryptor.property.suffix`.

Alternatively, encode the plaintext as Base64 so the encoded value cannot contain the default suffix:

```properties
password=DEC(base64:YWFhKWJiYg==)
```

The plugin decodes the `base64:` marker before encrypting, so this encrypts `aaa)bbb`. The marker is supported for
`jasypt:encrypt` and `jasypt:encrypt-value`; invalid Base64 or malformed UTF-8 is rejected before writing.
The decoded text is not decoded a second time. For literal text beginning with `base64:`, Base64-encode the whole
literal string and use the marker once. Decryption and re-encryption of existing ciphertext do not interpret markers.
Base64 is only encoding: the marked plaintext still needs protection.

### decrypt

Decrypts properties marked with `ENC(...)` and displays the result (does not modify files).

```bash
mvn jasypt:decrypt -Djasypt.encryptor.password="mypassword"
```

**Parameters:**
- `jasypt.plugin.path` - File path (default: `file:src/main/resources/application.properties`)
- `jasypt.plugin.encoding` - Encoding of the file, see [File Encoding](#file-encoding)

### encrypt-value

Encrypts a single value and displays the result.

```bash
mvn jasypt:encrypt-value -Djasypt.encryptor.password="mypassword" -Djasypt.plugin.value="valueToEncrypt"
```

**Parameters:**
- `jasypt.plugin.value` - The value to encrypt (required)

If the value starts with the configured plaintext prefix, it is unwrapped only when it
also ends with the configured plaintext suffix; otherwise the value is encrypted unchanged.

**Example:**
```bash
mvn jasypt:encrypt-value -Djasypt.encryptor.password="mypassword" -Djasypt.plugin.value="mysecretpassword"
# Output: ENC(encrypted_value_here)
```

### decrypt-value

Decrypts a single encrypted value and displays the result.

```bash
mvn jasypt:decrypt-value -Djasypt.encryptor.password="mypassword" -Djasypt.plugin.value="ENC(encrypted_value)"
```

**Parameters:**
- `jasypt.plugin.value` - The encrypted value to decrypt (required)

The encrypted prefix and suffix are removed only when both are present; an unclosed prefix
is treated as part of the value.

### reencrypt

Re-encrypts a file using old configuration to decrypt and new configuration to encrypt.

```bash
mvn jasypt:reencrypt -Djasypt.plugin.old.password="oldpassword" -Djasypt.encryptor.password="newpassword"
```

**Old Configuration Parameters (prefixed with `jasypt.plugin.old.`):**
- `password` - Old encryption password
- `algorithm` - Old algorithm
- `private-key-string` - Old private key
- `private-key-location` - Old private key location
- `private-key-format` - Old key format (`DER` or `PEM`)
- `asymmetric-algorithm` - Old asymmetric cipher transformation (e.g. `RSA`)
- `asymmetric-hybrid` - Whether old asymmetric values used hybrid encryption
- `asymmetric-strict-hybrid` - Whether old asymmetric decryption enforced strict hybrid matching
- `asymmetric-hybrid-authenticated` - Whether old asymmetric encryption used v2 authenticated hybrid envelopes
- `asymmetric-min-key-bits` - Old minimum RSA key modulus size in bits
- `gcm-secret-key-string` - Old Base64 AES-GCM secret key
- `gcm-secret-key-location` - Old AES-GCM secret key file location
- `gcm-secret-key-password` - Old password for PBKDF2-derived AES-GCM key
- `gcm-secret-key-salt` - Old Base64 salt for legacy AES-GCM key derivation
- `gcm-secret-key-algorithm` - Old PBKDF2 algorithm for AES-GCM key derivation
- `gcm-legacy-decryption` - Allow legacy pre-6.0 password-based AES-GCM decryption
- And other PBE encryption properties (`key-obtention-iterations`, `pool-size`, `provider-name`, `provider-class-name`, `salt-generator-classname`, `iv-generator-classname`, `string-output-type`)

Every `ENC(...)` value is decrypted with the old configuration and encrypted again with the new one. `DEC(...)`
placeholders that are still in the file are encrypted with the new configuration as well. The file is only written if
all values could be decrypted.

### upgrade

Upgrades encrypted properties from an older version's default configuration to the current defaults: the values are
decrypted with the defaults of the version given and encrypted again with the current ones.

```bash
mvn jasypt:upgrade -Djasypt.encryptor.password="mypassword"
```

**Parameters:**
- `jasypt.plugin.old.major-version` - Version to upgrade from: `6` (default in `7.0+`) for upgrading 6.x PBE and raw-RSA
  defaults to 7.0 authenticated `AES-256-GCM` / hardened OAEP hybrid defaults, or `5`, `4`, `3` for values encrypted
  with pre-6.0 defaults (`2` was removed in `7.0.0` — use `reencrypt` with explicit old settings)

See [Upgrading to 7.0.0](../docs/migration/upgrading-to-7.0.md) and [Upgrading to 6.x](../docs/migration/upgrading-to-6.x.md#important-upgrade-details--single-value-migration) for what the goal can and cannot convert.

### load

Loads and decrypts properties from a file into Maven properties for use by other plugins.

```bash
mvn jasypt:load flyway:migrate -Djasypt.encryptor.password="mypassword"
```

**Parameters:**
- `jasypt.plugin.path` - Properties file path (default: `file:src/main/resources/application.properties`)
- `jasypt.plugin.keyPrefix` - Prefix to add to property names
- `jasypt.plugin.encrypt.prefix` / `jasypt.plugin.encrypt.suffix` - Custom encrypted value delimiters (default: `ENC(` and `)`)

**Example with Flyway:**
```bash
mvn jasypt:load flyway:migrate -Djasypt.encryptor.password="mypassword" -Djasypt.plugin.keyPrefix="db."
```

### inspect *(since `7.1.0`)*

Inspects `ENC(...)` wire headers across a file, directory, or single value without requiring any encryption key and without decrypting plaintext. Outputs `text`, `json`, or CycloneDX 1.6 `cbom`, and optionally fails the build when policy findings match `jasypt.plugin.failOn`.

```bash
mvn jasypt:inspect \
  -Djasypt.plugin.dir="src/main/resources" \
  -Djasypt.plugin.format="cbom" \
  -Djasypt.plugin.outputFile="target/cbom.json" \
  -Djasypt.plugin.failOn="quantum-vulnerable,weak-kdf"
```

**Parameters:**
- `jasypt.plugin.dir` - Directory to scan recursively for `.properties`, `.yml`, and `.yaml` files
- `jasypt.plugin.path` - Single configuration file to inspect
- `jasypt.plugin.value` - Single encrypted token (with or without `ENC(...)`) to inspect
- `jasypt.plugin.format` - Output format: `text` (default), `json`, or `cbom` (CycloneDX 1.6)
- `jasypt.plugin.failOn` - Comma-separated findings that fail the goal: `legacy`, `weak-kdf`, `weak-key`, `quantum-vulnerable`, `unauthenticated`, `invalid`, or `any`
- `jasypt.plugin.outputFile` - Write the rendered report atomically to a file instead of logging to stdout
- `jasypt.plugin.encoding`, `jasypt.plugin.encrypt.prefix`, `jasypt.plugin.encrypt.suffix` - Charset and custom delimiters

### keygen *(since `7.2.0`)*

Generates a 256-bit symmetric key (`xaes-256-gcm` / `aes-256-gcm`) or a Post-Quantum / PQ-T hybrid KEM key pair (`ml-kem-1024`, `x25519-ml-kem-768`, `p384-ml-kem-1024`) without starting Spring. Private keys and symmetric keys written to disk automatically receive `0600` POSIX permissions and refuse symbolic-link targets.

```bash
# Generate a 256-bit XAES-256-GCM key
mvn jasypt:keygen \
  -Djasypt.plugin.suite=xaes-256-gcm \
  -Djasypt.plugin.out=secrets/xaes.key

# Generate a Post-Quantum / PQ-T hybrid key pair (native on Java 24/25+; Bouncy Castle on Java 17/21)
mvn jasypt:keygen \
  -Djasypt.plugin.suite=p384-ml-kem-1024 \
  -Djasypt.plugin.publicOut=keys/pq-pub.pem \
  -Djasypt.plugin.privateOut=keys/pq-priv.pem
```

**Parameters:**
- `jasypt.plugin.suite` - Target suite: `xaes-256-gcm` (default), `aes-256-gcm`, `ml-kem-1024`, `x25519-ml-kem-768`, or `p384-ml-kem-1024`
- `jasypt.plugin.out` - Output file path for symmetric keys (required; written atomically with `0600` permissions — secret keys are never logged to Maven output)
- `jasypt.plugin.publicOut` / `jasypt.plugin.privateOut` - Output file paths for PQ / PQ-T hybrid key pairs (both required; private key written atomically with `0600` permissions — never logged)

### Secret-Safe Environment Inputs *(since `7.1.0`)*

To avoid passing secrets in `-D` process arguments, supply the **name** of an environment variable instead:
- `jasypt.plugin.passwordEnv` - Environment variable name holding `jasypt.encryptor.password`
- `jasypt.plugin.gcmSecretKeyPasswordEnv` - Environment variable name holding `jasypt.encryptor.gcm-secret-key-password`
- `jasypt.plugin.valueEnv` - Environment variable name holding the single value for `encrypt-value` / `decrypt-value`
- `jasypt.plugin.old.passwordEnv` / `jasypt.plugin.old.gcm-secret-key-passwordEnv` - Environment variable names holding old secrets for `reencrypt`

See [Audit, Inspect & CycloneDX CBOM](../docs/how-to/audit-and-cbom-inspection.md) and [CLI & Plugin Command Reference](../docs/reference/cli-and-plugin-commands.md) for the complete parameter reference.

## File Path Configuration

All file-based goals support the `jasypt.plugin.path` parameter to specify different files:

```bash
# Different file
mvn jasypt:encrypt -Djasypt.plugin.path="file:src/main/resources/database.properties"

# YAML file
mvn jasypt:encrypt -Djasypt.plugin.path="file:src/main/resources/application.yml"

# Test resources
mvn jasypt:encrypt -Djasypt.plugin.path="file:src/test/resources/application-test.properties"
```

## File Encoding

`encrypt`, `decrypt`, `reencrypt` and `upgrade` read and write the file in the encoding given by `jasypt.plugin.encoding`.
It defaults to the project's `project.build.sourceEncoding`, and to UTF-8 if the project does not set one. The default
encoding of the JVM (`file.encoding`) is not used, so the result is the same on every machine.

```bash
mvn jasypt:encrypt -Djasypt.plugin.encoding=ISO-8859-1 -Djasypt.encryptor.password="mypassword"
```

If the file contains bytes that are not valid in that encoding, the goal fails and leaves the file untouched instead of
writing it back garbled. File-mutating goals (`encrypt`, `reencrypt`, `upgrade`) and the standalone CLI write through a
sibling temporary file with strict charset encoding, refuse symbolic-link targets, attempt an atomic replace (falling
back to a non-atomic replace when `ATOMIC_MOVE` is unsupported by the filesystem), and preserve POSIX file permissions
on a best-effort basis. `load` reads the file as a Java properties file (ISO-8859-1 with `\uXXXX` escapes), like Spring
Boot does.

## Spring Profiles

You can use Spring profiles when running the plugin:

```bash
mvn jasypt:encrypt -Dspring.profiles.active=production -Djasypt.encryptor.password="mypassword"
```

## Multi-Module Projects

For multi-module projects, use the `-N` flag to prevent recursion:

```bash
mvn jasypt:encrypt -Djasypt.plugin.path="file:module/src/main/resources/application.properties" -Djasypt.encryptor.password="mypassword" -N
```

## Asymmetric Encryption Example

Using PEM format keys:

```bash
mvn jasypt:encrypt-value \
  -Djasypt.encryptor.public-key-format="PEM" \
  -Djasypt.encryptor.public-key-location="file:src/main/resources/publickey.pem" \
  -Djasypt.plugin.value="valueToEncrypt"
```

## Using Another Security Provider (Bouncy Castle)

The plugin runs with its own class path, so a JCE provider that your application uses has to be added to the plugin as
well. Add it as a dependency of the plugin and name it with `jasypt.encryptor.provider-class-name`:

```xml
<plugin>
  <groupId>com.github.ulisesbocchio</groupId>
  <artifactId>jasypt-maven-plugin</artifactId>
  <version>...</version>
  <dependencies>
    <dependency>
      <groupId>org.bouncycastle</groupId>
      <artifactId>bcprov-jdk18on</artifactId>
      <version>...</version>
    </dependency>
  </dependencies>
</plugin>
```

```bash
mvn jasypt:encrypt-value \
  -Djasypt.encryptor.password="mypassword" \
  -Djasypt.encryptor.provider-class-name=org.bouncycastle.jce.provider.BouncyCastleProvider \
  -Djasypt.encryptor.algorithm=PBEWITHSHA256AND256BITAES-CBC-BC \
  -Djasypt.plugin.value="valueToEncrypt"
```

Use the same provider and algorithm settings in your application. They can also be put in `application.properties`, where
both the plugin and the application read them.

## Logging and sensitive values

Version 6.0.0 does not echo input values in the plugin's conversion logs. DEBUG messages identify a
simple property key and line number when available, otherwise only the line. `encrypt-value` prints its encrypted result
without echoing the input. `decrypt` and `decrypt-value` intentionally print plaintext as their result; protect that output.
The `load` goal escapes control characters in logged property names; decryption errors do not include ciphertext.

This is a contract for the plugin's own messages, not a guarantee that Maven, other plugins, the shell or process listings
hide command-line properties. Verbose Maven diagnostics can expose arguments supplied with `-D`, including credentials.
Do not use real secrets in debug reproductions or assume this logging cleanup makes command-line arguments private.

Placeholder boundaries are unchanged: the first suffix still ends a placeholder. For plaintext containing `)`, use
non-colliding custom delimiters or the Base64 plaintext marker as documented above.

## Troubleshooting

### `Error Decrypting: could not decrypt value. Check ...`
The value was encrypted with different settings than the ones the goal is running with. Check the password first, then
`jasypt.encryptor.algorithm`, `iv-generator-classname`, `key-obtention-iterations` and the other `jasypt.encryptor.*`
settings, including the ones in your `application.properties` and in the active profile. `decrypt` tries every
`ENC(...)` value in the file, so one value that was encrypted with another password makes the goal fail. Values encrypted with the defaults of an earlier major version can be converted with `jasypt:upgrade`: by default (`6`)
it reads values written with `6.x` PBE or raw-RSA defaults, and with `-Djasypt.plugin.old.major-version=5` it reads
values written with pre-6.0 defaults (for `2.x` values, use `jasypt:reencrypt` with explicit `-Djasypt.plugin.old.*`
options).

### `No plugin found for prefix '.plugin.path=file'` or `Unknown lifecycle phase ".plugin.path=..."` on Windows
PowerShell splits arguments such as `-Djasypt.plugin.path=file:...` at the first dot. Quote the whole argument, or run
the command from `cmd`:

```powershell
mvn jasypt:encrypt "-Djasypt.plugin.path=file:src/main/resources/application.yml" "-Djasypt.encryptor.password=mypassword"
```

### Missing Configuration
If you get configuration errors, ensure:
- The encryption password is provided
- Configuration files exist and are accessible
- Spring profiles are correctly specified

### Multi-Module Issues
- Use `-N` flag to avoid recursion
- Specify full paths to configuration files
- Ensure parent POM dependencies are available

### Logging Conflicts
The plugin includes `slf4j-simple` to avoid logging conflicts with Maven's logging system.

## Examples

### Basic Encryption Workflow

1. **Add encrypted placeholders to your properties:**
```properties
database.password=DEC(mysecretpassword)
api.key=DEC(myapikey)
```

2. **Encrypt the file:**
```bash
mvn jasypt:encrypt -Djasypt.encryptor.password="mypassword"
```

3. **Result:**
```properties
database.password=ENC(encrypted_value_1)
api.key=ENC(encrypted_value_2)
```

### Changing Encryption Password

```bash
mvn jasypt:reencrypt -Djasypt.plugin.old.password="oldpassword" -Djasypt.encryptor.password="newpassword"
```

### Using with CI/CD

```bash
# Encrypt in CI pipeline
mvn jasypt:encrypt -Djasypt.encryptor.password="${ENCRYPTION_PASSWORD}"

# Load properties for database migration
mvn jasypt:load flyway:migrate -Djasypt.encryptor.password="${ENCRYPTION_PASSWORD}"
```

## Building and Testing the Plugin

```bash
mvn -pl jasypt-maven-plugin -am verify
```

runs the unit tests (`src/test`), which execute every goal in-process, and then the integration tests (`src/it`), which
run the goals of the freshly built plugin with a real Maven against small projects, one of them a Spring Boot
application whose own test reads the file the plugin encrypted. The integration tests need the Maven that runs the build
and can be skipped with `-Dinvoker.skip=true`.

`mvn install -DskipTests` still runs the Invoker tests: they are separate from Surefire unit tests. For an artifact-only
installation after validation, use `mvn install -DskipTests -Dinvoker.skip=true`. Library CI runs the full `verify`
coverage before that installation; samples CI does not repeat the plugin fixtures while preparing its library dependency.

The fixture builds use the isolated `target/local-repo`, with the outer Maven repository as a file-based dependency
source. CI caches the isolated dependency repository, excluding this build's own artifacts. Each nested Maven invocation
has a 180-second timeout. If a fixture fails while downloading dependencies with HTTP 429, that is Maven Central rate
limiting, not a reason to remove the fixture's assertions.

Library CI uses `mvn verify -Dinvoker.offline=true`. This leaves the outer dependency resolution and Invoker preparation
online but runs child Maven builds offline using the isolated repository and its cached file-based fallback. The fixture
suite tests local plugin behavior, not repository availability. When adding a fixture-only dependency, prepare it through
the Invoker configuration so a cold isolated test repository also works.

## Requirements

- Java 17 or higher to run Maven (the plugin is tested on Java 17, 21 and 25)
- Maven 3.9 (the plugin is built against Maven 3.9.16 and tested with Maven 3.9; older versions are not tested)
- The plugin runs on its own class path, with jasypt-spring-boot 7.2.1 and Spring Boot 4.2.1; `encrypt-value` and
  `decrypt-value` also run in a directory without a project. The application that reads the encrypted values needs
  jasypt-spring-boot with the same encryption settings; for version 7.2.1 of the library that means Spring Boot 4.0 or
  higher.

## License

This project is licensed under the MIT License.