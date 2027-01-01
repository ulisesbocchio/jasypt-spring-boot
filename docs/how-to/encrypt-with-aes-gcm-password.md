[← Documentation Index](../README.md) · [Encryption Primer & Mode Reference](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md) · [Configuration Reference](../reference/configuration-properties.md#authenticated-aes-256-gcm-encryption)

> **Applies to:** `7.3.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/how-to/encrypt-with-aes-gcm-password.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** gcm-secret-key-password 3.0.4 · password + AES-256-GCM 6.2.0 (default 7.0.0)

# How to Encrypt Properties with AES-256-GCM (Password)

Use authenticated AES-256-GCM derived from a passphrase via PBKDF2 (`600,000` iterations, random 16-byte salt per encryptor, embedded in the `JSB\x02` ciphertext header so only the password is required to decrypt).

Starting in **`7.0.0`**, this **Symmetric** mode is the **default** whenever you set `jasypt.encryptor.password` — no extra `jasypt.encryptor.algorithm` property is required. (`jasypt.encryptor.gcm-secret-key-password` also remains supported when `jasypt.encryptor.password` is not set.)

> **Want a memory-hard KDF (`Argon2id`) or live multi-key rotation (`keys.<kid>.*`)?** See the `7.2.0+` `JSB\x03` `argon2id-xaes-256-gcm` and `pbkdf2-xaes-256-gcm` suites in [Use JSB3 Suites, Key Rings & Post-Quantum KEM](jsb3-keyring-argon2-and-pqc.md) (or compare all modes in the [Encryption Primer](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md)).

---

## 1. Prepare Your Master Password

Export a strong passphrase in your shell (never commit it to Git):

```bash
export JASYPT_ENCRYPTOR_PASSWORD="my-strong-passphrase"
```

---

## 2. Encrypt Your Properties

### Encrypt a Single Value

> **Tooling version:** The shortened commands below omit `--algorithm AES-256-GCM` because `7.0.0+` defaults password mode to `AES-256-GCM`. Ensure your `jasypt` CLI (`jasypt --version`, upgrade via `brew upgrade jasypt` or `install.sh --version 7.3.0`) and Gradle plugin (`7.0.0+`) are updated first; if you are still on `6.2.x` tooling, pass `--algorithm AES-256-GCM` / `JASYPT_ENCRYPTOR_ALGORITHM="AES-256-GCM"` explicitly.

<details open>
<summary><b>CLI (<code>jasypt</code>)</b></summary>

```bash
# Default in 7.0+ (jasypt.encryptor.password uses AES-256-GCM automatically)
jasypt encrypt-value \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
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
mvn com.github.ulisesbocchio:jasypt-maven-plugin:7.3.0:encrypt-value \
  -Djasypt.encryptor.password="$JASYPT_ENCRYPTOR_PASSWORD" \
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
./gradlew jasyptEncryptValue -PjasyptValue="my-api-token"
```

</details>

### Encrypt a File In Place (`DEC(...)` → `ENC(...)`)

```yaml
# src/main/resources/application.yml
api:
  token: DEC(my-api-token)
```

```bash
jasypt encrypt \
  --file src/main/resources/application.yml \
  --password-env JASYPT_ENCRYPTOR_PASSWORD
```

---

## 3. Configure Spring Boot

Add `jasypt-spring-boot-starter` (`7.3.0`) and place `ENC(...)` in `application.yml` (no extra `jasypt.encryptor.*` properties needed):

```yaml
# src/main/resources/application.yml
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
- **Migrating existing `6.x` PBE secrets with zero downtime?** → [Upgrading to 7.0.0: Password-Mode Ciphertexts](../migration/upgrading-to-7.0.md#2-password-mode-ciphertexts-pbe--aes-256-gcm)
- **All GCM properties & derived-key cache settings:** [Configuration Reference](../reference/configuration-properties.md#authenticated-aes-256-gcm-encryption)
