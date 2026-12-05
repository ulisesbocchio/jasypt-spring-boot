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

## Installation

Add the plugin to your `pom.xml`:

```xml
<build>
  <plugins>
    <plugin>
      <groupId>com.github.ulisesbocchio</groupId>
      <artifactId>jasypt-maven-plugin</artifactId>
      <version>5.0.0</version>
    </plugin>
  </plugins>
</build>
```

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

| Property | Description | Default |
|----------|-------------|---------|
| `jasypt.encryptor.password` | Encryption password | Required |
| `jasypt.encryptor.algorithm` | Encryption algorithm | `PBEWITHHMACSHA512ANDAES_256` |
| `jasypt.encryptor.key-obtention-iterations` | Key obtention iterations | `1000` |
| `jasypt.encryptor.pool-size` | Encryptor pool size | `1` |
| `jasypt.encryptor.provider-name` | Security provider name | `SunJCE` |
| `jasypt.encryptor.salt-generator-classname` | Salt generator class | `org.jasypt.salt.RandomSaltGenerator` |
| `jasypt.encryptor.iv-generator-classname` | IV generator class | `org.jasypt.iv.RandomIvGenerator` |
| `jasypt.encryptor.string-output-type` | Output encoding | `base64` |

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

A placeholder ends at the suffix (`)`) that follows its prefix. When a line has one `)` after `DEC(`, up to the next
placeholder on that line, there is nothing to decide. When it has more, the value or the text after it contains a `)`,
and the line is read like this:

- A placeholder in quotes ends at the `)` that is followed by the closing quote, whatever comes after the quote.
- Any other placeholder ends at the last `)` of the line if only blanks follow it, or at the last `)` before a `#`
  comment (a `#` that follows a blank) if only blanks are between the two.

```properties
password=DEC(aaa)bbb)
```

```yaml
password: "DEC(aaa)bbb)"   # the secret is aaa)bbb in both files
```

Every other line with more than one `)` makes the goal fail with `cannot tell where the value of 'password' on line 2
ends` and leaves the file untouched. The plugin does not guess, because encrypting up to the first `)` would leave the
rest of a secret in the file in plain text. That covers:

- text after the placeholder, as in `DEC(aaa)bbb) and more` or `[DEC(a)b), DEC(c)d)]`
- a `#` directly after an unquoted placeholder, `DEC(aaa)bbb)#comment`, which is not a comment
- a placeholder that spans lines and is followed by another `)` on its last line
- outside `.yml` and `.yaml` files, an unquoted placeholder followed by a comment that ends in `)`, as in
  `DEC(aaa) # rotate (monthly)`: the `#` could be part of the value. In a YAML file it is a comment and the line is fine.

Placeholders with a single `)` are not affected: several on one line (`[DEC(a), DEC(b)]`), followed by other text, or
spanning lines. `decrypt`, `reencrypt` and `upgrade` read encrypted values, which cannot contain a `)`.

For a value the rule does not cover, put the placeholder in quotes or at the end of its line, or choose a prefix and
suffix that cannot appear in your values, for example:

```bash
mvn jasypt:encrypt -Djasypt.encryptor.password="mypassword" \
  -Djasypt.plugin.decrypt.prefix="DEC[[" -Djasypt.plugin.decrypt.suffix="]]"
```

The prefixes and suffixes of all goals can be changed with `jasypt.plugin.encrypt.prefix`, `jasypt.plugin.encrypt.suffix`,
`jasypt.plugin.decrypt.prefix` and `jasypt.plugin.decrypt.suffix`. If you change the encrypt prefix or suffix, configure
your application with the same `jasypt.encryptor.property.prefix` and `jasypt.encryptor.property.suffix`.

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
- `private-key-format` - Old key format
- And other encryption properties...

Every `ENC(...)` value is decrypted with the old configuration and encrypted again with the new one. `DEC(...)`
placeholders that are still in the file are encrypted with the new configuration as well. The file is only written if
all values could be decrypted.

**Warning**: with wrong old settings the goal nearly always fails and leaves the file alone, but it can also succeed and
replace a secret with unreadable text. Keep the file under version control and check the result, see
[Troubleshooting](#a-wrong-password-does-not-always-fail-decrypt-prints-garbage-reencrypt-and-upgrade-write-it).

### upgrade

Upgrades encrypted properties from an older version's default configuration to the current defaults.

```bash
mvn jasypt:upgrade -Djasypt.encryptor.password="mypassword"
```

**Parameters:**
- `jasypt.plugin.old.major-version` - Version to upgrade from (default: `2`)

**Warning**: with a wrong password the goal nearly always fails and leaves the file alone, but it can also succeed and
replace a secret with unreadable text. Keep the file under version control and check the result, see
[Troubleshooting](#a-wrong-password-does-not-always-fail-decrypt-prints-garbage-reencrypt-and-upgrade-write-it).

### load

Loads and decrypts properties from a file into Maven properties for use by other plugins.

```bash
mvn jasypt:load flyway:migrate -Djasypt.encryptor.password="mypassword"
```

**Parameters:**
- `jasypt.plugin.path` - Properties file path (default: `file:src/main/resources/application.properties`)
- `jasypt.plugin.keyPrefix` - Prefix to add to property names

**Example with Flyway:**
```bash
mvn jasypt:load flyway:migrate -Djasypt.encryptor.password="mypassword" -Djasypt.plugin.keyPrefix="db."
```

## What the Goals Print

Plain values are printed only where that is the purpose of the goal: `decrypt` prints the decrypted file and
`decrypt-value` prints the decrypted value. `encrypt-value` prints the encrypted value only, and the other goals print
no values.

With `mvn -X` the goals say which value they convert, by key and line, never the value itself:

```
[DEBUG] Converting the value of 'database.password' on line 4
```

Maven's own `-X` output is outside the plugin's control: it lists the parameters each goal was called with, which
includes `jasypt.plugin.value` and `jasypt.plugin.old.password`. Do not keep `-X` logs of those goals.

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
writing it back garbled. `load` reads the file as a Java properties file (ISO-8859-1 with `\uXXXX` escapes), like Spring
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
  -Dspring.config.location="file:src/main/resources/application.yml" \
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

## Troubleshooting

### `Error Decrypting: could not decrypt '...'`
The value was encrypted with different settings than the ones the goal is running with. Check the password first, then
`jasypt.encryptor.algorithm`, `iv-generator-classname`, `key-obtention-iterations` and the other `jasypt.encryptor.*`
settings, including the ones in your `application.properties` and in the active profile. `decrypt` tries every
`ENC(...)` value in the file, so one value that was encrypted with another password makes the goal fail. Values encrypted
with the defaults of jasypt-spring-boot 2.x can be converted with `jasypt:upgrade`.

### A wrong password does not always fail: `decrypt` prints garbage, `reencrypt` and `upgrade` write it
The default algorithm, `PBEWITHHMACSHA512ANDAES_256`, is AES in CBC mode with padding and has no integrity check. With a
wrong password or wrong settings a value nearly always fails with the error above, but about one value in 256 decrypts
without an error to unreadable text. The same holds for the old `PBEWithMD5AndDES` default that `upgrade` reads. The
plugin cannot tell that text from a real secret, so:

- `decrypt` and `decrypt-value` print the unreadable text instead of failing. The file is not changed.
- `reencrypt` and `upgrade` encrypt the unreadable text with the new settings and **write it to the file in place of
  the secret**. The goal reports success and the original value cannot be recovered from the file.

A goal writes the file only when every `ENC(...)` value in it decrypted, so a file whose values were all encrypted with
another password is very unlikely to be rewritten. The realistic case is a file with one stray value: encrypted with a
different password than the rest, pasted from another environment, or already converted. To be safe:

- Run `reencrypt` and `upgrade` on files that are under version control, and look at the diff: every `ENC(...)` value
  should have changed, and nothing else.
- Run `mvn jasypt:decrypt` with the new settings afterwards and read the values.
- Run `mvn jasypt:decrypt` with the old settings first. If it fails or shows unreadable text, the old settings are not
  the right ones for that file.

AES-GCM (`jasypt.encryptor.gcm-secret-key-string`, `-location` or `-password`, see the main README) checks integrity,
so a wrong key always fails there.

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

## Requirements

- Java 17 or higher
- Maven 3.6 or higher
- Spring Boot 3.5.0 or higher (for the underlying jasypt-spring-boot dependency)

## License

This project is licensed under the MIT License.