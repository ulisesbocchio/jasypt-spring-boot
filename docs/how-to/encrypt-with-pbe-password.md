[← Documentation Index](../README.md) · [Configuration Reference](../reference/configuration-properties.md#core--password-based-encryption)

# How to Encrypt Properties with Password-Based Encryption (PBE)

Classic Jasypt password-based encryption (`PBEWITHHMACSHA512ANDAES_256`, `210,000` PBKDF2 iterations, random salt & IV) is the default in `6.x` when only `jasypt.encryptor.password` is set.

> **For new projects:** Consider [AES-256-GCM (256-Bit Key)](encrypt-with-aes-gcm-key.md) or [AES-256-GCM (Password)](encrypt-with-aes-gcm-password.md) for authenticated (tamper-evident) encryption. Version `7.0` will default `jasypt.encryptor.password` to `AES-256-GCM`.

---

## 1. Prepare Your Master Password

Export the encryption password in your shell (never commit it to source control):

```bash
export JASYPT_ENCRYPTOR_PASSWORD="my-master-password"
```

---

## 2. Encrypt Your Properties

### Encrypt a Single Value

<details open>
<summary><b>CLI (<code>jasypt</code>)</b></summary>

```bash
jasypt encrypt-value \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --value "my-secret-value"
# ENC(...)
```

</details>

<details>
<summary><b>Maven Plugin</b></summary>

```bash
mvn com.github.ulisesbocchio:jasypt-maven-plugin:6.2.1:encrypt-value \
  -Djasypt.encryptor.password="$JASYPT_ENCRYPTOR_PASSWORD" \
  -Djasypt.plugin.value="my-secret-value"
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
JASYPT_ENCRYPTOR_PASSWORD="my-master-password" \
./gradlew jasyptEncryptValue -PjasyptValue="my-secret-value"
```

</details>

### Encrypt a File In Place (`DEC(...)` → `ENC(...)`)

```yaml
# src/main/resources/application.yml
secret:
  property: DEC(my-secret-value)
```

```bash
jasypt encrypt \
  --file src/main/resources/application.yml \
  --password-env JASYPT_ENCRYPTOR_PASSWORD
```

---

## 3. Configure Spring Boot

Add `jasypt-spring-boot-starter` (`6.2.1`) and store the `ENC(...)` value in `application.yml` (no extra `jasypt.encryptor.*` properties needed for defaults):

```yaml
# src/main/resources/application.yml
secret:
  property: ENC(<ciphertext-from-step-2>)
```

Run your application with `JASYPT_ENCRYPTOR_PASSWORD`:

```bash
JASYPT_ENCRYPTOR_PASSWORD="my-master-password" mvn spring-boot:run
```

> **Optional tuning:** If decrypting many properties at startup, you can customize `jasypt.encryptor.algorithm` or `jasypt.encryptor.key-obtention-iterations` (see [Architecture & Security Tradeoffs](../explanation/architecture-and-security.md#choosing-between-encryption-modes)). Note that existing ciphertexts are bound to the algorithm and iteration count used to encrypt them — re-encrypt existing values with matching settings (for example via `jasypt reencrypt`) before switching application configuration.

---

## 4. Retrieve & Decrypt in Your App

```java
@Value("${secret.property}")
private String secretProperty; // "my-secret-value"
```

Or via `Environment`:

```java
String secret = environment.getProperty("secret.property");
```

Verify in a test:

```java
@SpringBootTest
@TestPropertySource(properties = "jasypt.encryptor.password=my-master-password")
class PbeDecryptionTest {

    @Value("${secret.property}")
    String secretProperty;

    @Test
    void decryptsPbeProperty() {
        assertThat(secretProperty).isEqualTo("my-secret-value");
    }
}
```

---

## Runnable Samples & See Also

- **Sample apps:** [`jasypt-spring-boot-demo-simple-starter`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-simple-starter) · [`jasypt-spring-boot-demo-ivgenerator`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-ivgenerator)
- **Ready to move from PBE to authenticated AES-256-GCM?** → [Preparing for 7.0](../migration/preparing-for-7.0.md#3-opt-in-to-authenticated-password-aes-256-gcm)
- **All PBE properties:** [Configuration Reference](../reference/configuration-properties.md#core--password-based-encryption)
