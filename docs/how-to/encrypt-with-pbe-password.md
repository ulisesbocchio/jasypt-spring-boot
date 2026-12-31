[← Documentation Index](../README.md) · [Encryption Primer & Mode Reference](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md) · [Configuration Reference](../reference/configuration-properties.md#core--password-based-encryption)

> **Applies to:** `7.2.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/how-to/encrypt-with-pbe-password.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** 1.0.0 (zero-org.jasypt clean-room codec since 6.2.0; opt-in since 7.0.0)

# How to Encrypt Properties with Password-Based Encryption (PBE)

Classic Jasypt-wire-compatible password-based encryption (`PBEWITHHMACSHA512ANDAES_256`, `210,000` PBKDF2 iterations, random salt & IV) is powered by the clean-room MIT codec in `jasypt-spring-boot-crypto` (zero `org.jasypt:jasypt` dependency) and is **explicitly opt-in** in `7.0+` via `jasypt.encryptor.algorithm: PBEWITHHMACSHA512ANDAES_256`.

> **For new projects:** Use the `7.0+` default [AES-256-GCM (Password)](encrypt-with-aes-gcm-password.md), [AES-256-GCM (256-Bit Key)](encrypt-with-aes-gcm-key.md), or `JSB\x03` `argon2id-xaes-256-gcm` / `xaes-256-gcm` ([JSB3 Guide](jsb3-keyring-argon2-and-pqc.md)) for authenticated (tamper-evident) encryption. See the [Encryption Primer](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md) for a full comparison.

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
  --algorithm PBEWITHHMACSHA512ANDAES_256 \
  --value "my-secret-value"
# ENC(...)
```

</details>

<details>
<summary><b>Maven Plugin</b></summary>

```bash
mvn com.github.ulisesbocchio:jasypt-maven-plugin:7.2.1:encrypt-value \
  -Djasypt.encryptor.password="$JASYPT_ENCRYPTOR_PASSWORD" \
  -Djasypt.encryptor.algorithm="PBEWITHHMACSHA512ANDAES_256" \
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
JASYPT_ENCRYPTOR_ALGORITHM="PBEWITHHMACSHA512ANDAES_256" \
./gradlew jasyptEncryptValue -PjasyptValue="my-secret-value"
```

</details>

### Encrypt a File In Place (`DEC(...)` → `ENC(...)`)

```yaml
# src/main/resources/application.yml
jasypt:
  encryptor:
    algorithm: PBEWITHHMACSHA512ANDAES_256

secret:
  property: DEC(my-secret-value)
```

```bash
jasypt encrypt \
  --file src/main/resources/application.yml \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --algorithm PBEWITHHMACSHA512ANDAES_256
```

---

## 3. Configure Spring Boot

Add `jasypt-spring-boot-starter` (`7.2.1`), set `jasypt.encryptor.algorithm: PBEWITHHMACSHA512ANDAES_256`, and store the `ENC(...)` value in `application.yml`:

```yaml
# src/main/resources/application.yml
jasypt:
  encryptor:
    algorithm: PBEWITHHMACSHA512ANDAES_256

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
- **Ready to move from PBE to authenticated AES-256-GCM?** → [Upgrading to 7.0.0: Password-Mode Ciphertexts](../migration/upgrading-to-7.0.md#2-password-mode-ciphertexts-pbe--aes-256-gcm)
- **All PBE properties:** [Configuration Reference](../reference/configuration-properties.md#core--password-based-encryption)
