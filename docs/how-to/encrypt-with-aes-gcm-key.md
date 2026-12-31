[← Documentation Index](../README.md) · [Encryption Primer & Mode Reference](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md) · [Configuration Reference](../reference/configuration-properties.md#authenticated-aes-256-gcm-encryption)

> **Applies to:** `7.2.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/how-to/encrypt-with-aes-gcm-key.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** 3.0.4

# How to Encrypt Properties with AES-256-GCM (256-Bit Key)

**Recommended for production and CI/CD (Symmetric).** AES-256-GCM provides authenticated encryption (AEAD) with tamper detection and near-instant startup (no PBKDF2 cost) when you inject a 256-bit secret key from a file, secret manager, or environment variable.

> **Need 192-bit nonces or zero-downtime multi-key rotation (`keys.<kid>.*`)?** Consider the `7.2.0+` `JSB\x03` `xaes-256-gcm` suite in [Use JSB3 Suites, Key Rings & Post-Quantum KEM](jsb3-keyring-argon2-and-pqc.md) (or compare all modes in the [Encryption Primer](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md)).

---

## 1. Generate a 256-Bit Key

Generate a random 32-byte key encoded as Base64 **outside** your Git repository:

```bash
mkdir -p -m 700 /etc/myapp
(umask 077 && openssl rand -base64 32 > /etc/myapp/secret_key.b64)
```

> Never commit `secret_key.b64` to source control. In containers or Kubernetes, mount it as a read-only secret file or inject the Base64 string via an environment variable.

---

## 2. Encrypt Your Properties

### Encrypt a Single Value

<details open>
<summary><b>CLI (<code>jasypt</code>)</b></summary>

```bash
# Using a key file
jasypt encrypt-value \
  --gcm-secret-key-location file:/etc/myapp/secret_key.b64 \
  --value "my-db-secret"
# ENC(...)

# Or using an inline Base64 key from an env var
jasypt encrypt-value \
  --gcm-secret-key-string "$(cat /etc/myapp/secret_key.b64)" \
  --value "my-db-secret"
```

</details>

<details>
<summary><b>Maven Plugin</b></summary>

```bash
mvn com.github.ulisesbocchio:jasypt-maven-plugin:7.2.1:encrypt-value \
  -Djasypt.encryptor.gcm-secret-key-location="file:/etc/myapp/secret_key.b64" \
  -Djasypt.plugin.value="my-db-secret"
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
JASYPT_ENCRYPTOR_GCM_SECRET_KEY_LOCATION="file:/etc/myapp/secret_key.b64" \
./gradlew jasyptEncryptValue -PjasyptValue="my-db-secret"
```

</details>

### Encrypt a File In Place (`DEC(...)` → `ENC(...)`)

Place plaintext markers in `src/main/resources/application.yml`:

```yaml
spring:
  datasource:
    password: DEC(my-db-secret)
```

Then run:

```bash
jasypt encrypt \
  --file src/main/resources/application.yml \
  --gcm-secret-key-location file:/etc/myapp/secret_key.b64
```

Every `DEC(...)` value is replaced in place with `ENC(...)`.

---

## 3. Configure Spring Boot

Add `jasypt-spring-boot-starter` (`7.2.1`), store the encrypted value in `application.yml`, and supply the key at runtime via environment variable:

```yaml
# src/main/resources/application.yml
spring:
  datasource:
    password: ENC(<ciphertext-from-step-2>)
```

Supply the key via **either** a file location **or** an inline Base64 string (do not set `jasypt.encryptor.password`, which takes precedence over GCM key properties):

```bash
# Option A: Key file location (recommended)
JASYPT_ENCRYPTOR_GCM_SECRET_KEY_LOCATION="file:/etc/myapp/secret_key.b64" mvn spring-boot:run

# Option B: Inline Base64 key from secret manager / env var
JASYPT_ENCRYPTOR_GCM_SECRET_KEY_STRING="$(cat /etc/myapp/secret_key.b64)" mvn spring-boot:run
```

---

## 4. Retrieve & Decrypt in Your App

No Jasypt API calls are needed — Spring decrypts the property transparently:

```java
// 1. @Value injection
@Value("${spring.datasource.password}")
private String dbPassword;

// 2. @ConfigurationProperties binding
@ConfigurationProperties(prefix = "spring.datasource")
public record DatasourceProps(String password) {}

// 3. Programmatic Environment lookup
String dbPassword = environment.getProperty("spring.datasource.password");
```

Verify in a test:

```java
@SpringBootTest
@TestPropertySource(properties = "jasypt.encryptor.gcm-secret-key-location=file:/etc/myapp/secret_key.b64")
class GcmKeyDecryptionTest {

    @Value("${spring.datasource.password}")
    String dbPassword;

    @Test
    void decryptsSecret() {
        assertThat(dbPassword).isEqualTo("my-db-secret");
    }
}
```

---

## Runnable Sample & See Also

- **Sample app:** [`jasypt-spring-boot-demo-custom-encryptor-gcm`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-custom-encryptor-gcm) (`location` and `inline` profiles)
- **Rotate keys:** [Encrypt Files & Rotate Keys (`reencrypt`)](encrypt-files-and-rotate-keys.md)
- **All GCM properties:** [Configuration Reference](../reference/configuration-properties.md#authenticated-aes-256-gcm-encryption)
