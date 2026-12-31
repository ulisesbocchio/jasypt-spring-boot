[← Documentation Index](../README.md) · [CLI & Plugin Reference](../reference/cli-and-plugin-commands.md)

> **Applies to:** `7.2.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/how-to/encrypt-files-and-rotate-keys.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** Maven encrypt/load 3.0.0 · reencrypt 3.0.3 · CLI 6.1.0 · Gradle 6.1.1

# How to Encrypt Files, Rotate Keys & Load Properties

Practical recipes for batch file encryption, zero-plaintext-on-disk key rotation (`reencrypt`), handling secrets that contain `)`, and loading decrypted properties into other Maven plugins (`jasypt:load`).

---

## 1. Encrypt & Decrypt Entire Files

Wrap plaintext secrets with `DEC(...)` in `application.yml` or `application.properties`:

```yaml
spring:
  datasource:
    username: app_user
    password: DEC(super-secret-db-pass)
```

Run `encrypt` to replace only `DEC(...)` tokens in place with `ENC(...)` (existing `ENC(...)` values, comments, and formatting are preserved; writes are atomic). Run `decrypt` to print the decrypted file to stdout without modifying disk:

<details open>
<summary><b>CLI (<code>jasypt</code>)</b></summary>

```bash
export JASYPT_ENCRYPTOR_PASSWORD="my-password"

# Encrypt DEC(...) -> ENC(...) in place
jasypt encrypt --file src/main/resources/application.yml --password-env JASYPT_ENCRYPTOR_PASSWORD

# Print decrypted output to stdout (does not modify the file)
jasypt decrypt --file src/main/resources/application.yml --password-env JASYPT_ENCRYPTOR_PASSWORD
```

</details>

<details>
<summary><b>Maven Plugin</b></summary>

```bash
# Default target is file:src/main/resources/application.properties
mvn jasypt:encrypt -Djasypt.encryptor.password="my-password"

# Target a YAML file explicitly
mvn jasypt:encrypt \
  -Djasypt.plugin.path=file:src/main/resources/application.yml \
  -Djasypt.encryptor.password="my-password"

# Multi-module project: add -N (non-recursive)
mvn -N jasypt:encrypt \
  -Djasypt.plugin.path=file:my-module/src/main/resources/application.yml \
  -Djasypt.encryptor.password="my-password"
```

</details>

<details>
<summary><b>Gradle Plugin</b></summary>

```groovy
// build.gradle
plugins {
    id 'com.github.ulisesbocchio.jasypt' version '7.2.1'
}

jasypt {
    passwordEnv = 'JASYPT_ENCRYPTOR_PASSWORD'
    oldPasswordEnv = providers.gradleProperty('jasyptOldPasswordEnv')
    file = layout.projectDirectory.file('src/main/resources/application.yml')
    value = providers.gradleProperty('jasyptValue')
}
```

```bash
JASYPT_ENCRYPTOR_PASSWORD="my-password" ./gradlew jasyptEncrypt
JASYPT_ENCRYPTOR_PASSWORD="my-password" ./gradlew jasyptDecrypt
```

</details>

---

## 2. Rotate Keys or Algorithms Without Writing Plaintext (`reencrypt`)

`reencrypt` decrypts every `ENC(...)` value in memory using the old credentials and writes fresh `ENC(...)` values using the new credentials atomically:

<details open>
<summary><b>CLI — Password Rotation</b></summary>

```bash
OLD_PASS="old-password" NEW_PASS="new-password" \
jasypt reencrypt \
  --file src/main/resources/application.yml \
  --old-password-env OLD_PASS \
  --password-env NEW_PASS
```

</details>

<details>
<summary><b>CLI — Rotate AES-256-GCM Key File</b></summary>

```bash
jasypt reencrypt \
  --file src/main/resources/application.yml \
  --old-gcm-secret-key-location file:/etc/myapp/old_key.b64 \
  --gcm-secret-key-location file:/etc/myapp/new_key.b64
```

</details>

<details>
<summary><b>Maven Plugin — Password Rotation</b></summary>

```bash
mvn jasypt:reencrypt \
  -Djasypt.plugin.path=file:src/main/resources/application.yml \
  -Djasypt.plugin.old.password="old-password" \
  -Djasypt.encryptor.password="new-password"
```

</details>

<details>
<summary><b>Gradle Plugin — Password Rotation</b></summary>

```bash
OLD_PASS="old-password" JASYPT_ENCRYPTOR_PASSWORD="new-password" \
./gradlew jasyptReencrypt -PjasyptOldPasswordEnv=OLD_PASS
```

</details>

---

## 3. Encrypt Secrets That Contain `)` (`base64:` Marker)

Because `)` terminates `DEC(...)`, Base64-encode any plaintext containing `)` and prefix it with `base64:`:

```bash
printf '%s' 'my)secret)with)parens' | base64
# bXkp...
```

```properties
db.password=DEC(base64:bXkp...)
```

`encrypt` and `encrypt-value` decode the Base64 payload before encrypting so your application receives the exact original string `my)secret)with)parens`.

---

## 4. Load Decrypted Properties for Other Maven Plugins (`jasypt:load`)

Maven plugins such as Flyway, Liquibase, or MyBatis can consume decrypted properties during a Maven build by binding `jasypt:load` to `initialize`:

```xml
<plugin>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-maven-plugin</artifactId>
    <version>7.2.1</version>
    <executions>
        <execution>
            <phase>initialize</phase>
            <goals>
                <goal>load</goal>
            </goals>
            <configuration>
                <path>file:src/main/resources/application.properties</path>
            </configuration>
        </execution>
    </executions>
</plugin>
```

> `jasypt:load` is Maven-specific (it exposes decrypted values as Maven project properties).

---

## See Also

- [Install the `jasypt` CLI](install-cli.md)
- [Full CLI Flags, Maven Goals & Gradle DSL Reference](../reference/cli-and-plugin-commands.md)
- [Upgrading Major Versions (`upgrade`)](../migration/upgrading-to-6.x.md)
