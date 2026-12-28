[← Documentation Index](../README.md) · [Configuration Reference](../reference/configuration-properties.md#authenticated-aes-256-gcm-encryption)

# How to Encrypt Properties with AES-256-GCM (Password)

Use authenticated AES-256-GCM derived from a passphrase via PBKDF2 (`600,000` iterations, random 16-byte salt per encryptor, embedded in the `JSB\x02` ciphertext header so only the password is required to decrypt).

There are two equivalent property ways to configure password-mode AES-256-GCM:
- **`jasypt.encryptor.password` + `jasypt.encryptor.algorithm: AES-256-GCM`** *(recommended in `6.2+` — matches the planned `7.0` default)*
- **`jasypt.encryptor.gcm-secret-key-password`** *(dedicated GCM password property; do not also set `jasypt.encryptor.password`)*

---

## 1. Prepare Your Master Password

Export a strong passphrase in your shell (never commit it to Git):

```bash
export JASYPT_ENCRYPTOR_PASSWORD="my-strong-passphrase"
```

---

## 2. Encrypt Your Properties

### Encrypt a Single Value

<details open>
<summary><b>CLI (<code>jasypt</code>)</b></summary>

```bash
# Recommended (6.2+ unified password + AES-256-GCM)
jasypt encrypt-value \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --algorithm AES-256-GCM \
  --value "my-api-token"
# ENC(SlNCA...)

# Or using dedicated gcm-secret-key-password (unset JASYPT_ENCRYPTOR_PASSWORD if exported, since it takes precedence)
unset JASYPT_ENCRYPTOR_PASSWORD
JASYPT_GCM_PASSWORD="my-strong-passphrase" jasypt encrypt-value \
  --gcm-secret-key-password-env JASYPT_GCM_PASSWORD \
  --value "my-api-token"
```

</details>

<details>
<summary><b>Maven Plugin</b></summary>

```bash
mvn com.github.ulisesbocchio:jasypt-maven-plugin:6.2.1:encrypt-value \
  -Djasypt.encryptor.password="$JASYPT_ENCRYPTOR_PASSWORD" \
  -Djasypt.encryptor.algorithm="AES-256-GCM" \
  -Djasypt.plugin.value="my-api-token"
```

</details>

<details>
<summary><b>Gradle Plugin</b></summary>

In `build.gradle`:

```groovy
jasypt {
    value = providers.gradleProperty('jasyptValue')
}
```

```bash
JASYPT_ENCRYPTOR_PASSWORD="my-strong-passphrase" \
JASYPT_ENCRYPTOR_ALGORITHM="AES-256-GCM" \
./gradlew jasyptEncryptValue -PjasyptValue="my-api-token"
```

</details>

### Encrypt a File In Place (`DEC(...)` → `ENC(...)`)

```yaml
# src/main/resources/application.yml
jasypt:
  encryptor:
    algorithm: AES-256-GCM

api:
  token: DEC(my-api-token)
```

```bash
jasypt encrypt \
  --file src/main/resources/application.yml \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --algorithm AES-256-GCM
```

---

## 3. Configure Spring Boot

Add `jasypt-spring-boot-starter` (`6.2.1`), set `algorithm: AES-256-GCM`, and place `ENC(...)` in `application.yml`:

```yaml
# src/main/resources/application.yml
jasypt:
  encryptor:
    algorithm: AES-256-GCM

api:
  token: ENC(SlNCA...)
```

Start your application with the password in an environment variable:

```bash
JASYPT_ENCRYPTOR_PASSWORD="my-strong-passphrase" mvn spring-boot:run
```

> **Using `gcm-secret-key-password` instead?** Omit `jasypt.encryptor.algorithm` and pass `JASYPT_ENCRYPTOR_GCM_SECRET_KEY_PASSWORD="my-strong-passphrase"`.

---

## 4. Retrieve & Decrypt in Your App

```java
@Value("${api.token}")
private String apiToken; // "my-api-token"
```

Or bind with `@ConfigurationProperties`:

```java
@ConfigurationProperties(prefix = "api")
public record ApiProps(String token) {}
```

Verify in a test:

```java
@SpringBootTest
@TestPropertySource(properties = "jasypt.encryptor.password=my-strong-passphrase")
class GcmPasswordDecryptionTest {

    @Value("${api.token}")
    String apiToken;

    @Test
    void decryptsToken() {
        assertThat(apiToken).isEqualTo("my-api-token");
    }
}
```

---

## Runnable Sample & See Also

- **Sample app:** [`jasypt-spring-boot-demo-custom-encryptor-gcm`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-custom-encryptor-gcm) (`nosalt` and `password` profiles)
- **Migrating existing PBE secrets with zero downtime?** → [Preparing for 7.0: Dual-Read PBE → GCM Migration](../migration/preparing-for-7.0.md#3-opt-in-to-authenticated-password-aes-256-gcm)
- **All GCM properties & derived-key cache settings:** [Configuration Reference](../reference/configuration-properties.md#authenticated-aes-256-gcm-encryption)
