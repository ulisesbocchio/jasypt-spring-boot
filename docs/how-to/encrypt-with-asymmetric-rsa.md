[← Documentation Index](../README.md) · [Configuration Reference](../reference/configuration-properties.md#asymmetric-rsa--hybrid-encryption)

# How to Encrypt Properties with Asymmetric RSA & Hybrid Keys

Asymmetric encryption separates write access from read access: developers and CI encrypt secrets using a **public key** (safe to share or commit), while only the target runtime holds the **private key** needed to decrypt.

> **Recommended settings (`6.2+` / `7.0`-ready):** Always enable OAEP-SHA256 padding, authenticated v2 hybrid envelopes (supports arbitrary-length secrets with AES-256-GCM), strict hybrid validation, and a 2048-bit key floor.

---

## 1. Generate an RSA Key Pair

Generate a 2048-bit PKCS#8 private key and X.509 public key in PEM format:

```bash
# Private key — create with 0600 permissions OUTSIDE Git
mkdir -p -m 700 /etc/myapp
(umask 077 && openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out /etc/myapp/private_key.pem)

# Public key — safe to share with developers / commit in src/main/resources/
openssl pkey -in /etc/myapp/private_key.pem -pubout -out src/main/resources/public_key.pem
```

<details>
<summary><b>Optional: Convert keys to binary DER format</b></summary>

```bash
openssl pkcs8 -topk8 -inform PEM -outform DER -in /etc/myapp/private_key.pem -out /etc/myapp/private_key.der -nocrypt
openssl pkey -pubin -in src/main/resources/public_key.pem -outform DER -out src/main/resources/public_key.der
```

</details>

---

## 2. Encrypt Your Properties (Using the Public Key Only)

Developers and CI pipelines need **only `public_key.pem`** to encrypt:

### Encrypt a Single Value

<details open>
<summary><b>CLI (<code>jasypt</code>)</b></summary>

```bash
jasypt encrypt-value \
  --public-key-location file:src/main/resources/public_key.pem \
  --public-key-format PEM \
  --asymmetric-algorithm RSA/ECB/OAEPWithSHA-256AndMGF1Padding \
  --asymmetric-hybrid true \
  --asymmetric-hybrid-authenticated true \
  --value "my-prod-secret"
# ENC(...)
```

</details>

<details>
<summary><b>Maven Plugin</b></summary>

```bash
mvn com.github.ulisesbocchio:jasypt-maven-plugin:6.2.1:encrypt-value \
  -Djasypt.encryptor.public-key-location="file:src/main/resources/public_key.pem" \
  -Djasypt.encryptor.public-key-format="PEM" \
  -Djasypt.encryptor.asymmetric-algorithm="RSA/ECB/OAEPWithSHA-256AndMGF1Padding" \
  -Djasypt.encryptor.asymmetric-hybrid=true \
  -Djasypt.encryptor.asymmetric-hybrid-authenticated=true \
  -Djasypt.plugin.value="my-prod-secret"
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
JASYPT_ENCRYPTOR_PUBLIC_KEY_LOCATION="file:src/main/resources/public_key.pem" \
JASYPT_ENCRYPTOR_PUBLIC_KEY_FORMAT="PEM" \
JASYPT_ENCRYPTOR_ASYMMETRIC_ALGORITHM="RSA/ECB/OAEPWithSHA-256AndMGF1Padding" \
JASYPT_ENCRYPTOR_ASYMMETRIC_HYBRID=true \
JASYPT_ENCRYPTOR_ASYMMETRIC_HYBRID_AUTHENTICATED=true \
./gradlew jasyptEncryptValue -PjasyptValue="my-prod-secret"
```

</details>

### Encrypt a File In Place (`DEC(...)` → `ENC(...)`)

```bash
jasypt encrypt \
  --file src/main/resources/application.yml \
  --public-key-location file:src/main/resources/public_key.pem \
  --public-key-format PEM \
  --asymmetric-algorithm RSA/ECB/OAEPWithSHA-256AndMGF1Padding \
  --asymmetric-hybrid true \
  --asymmetric-hybrid-authenticated true
```

---

## 3. Configure Spring Boot (Runtime Uses the Private Key)

Add `jasypt-spring-boot-starter` (`6.2.1`) and put the non-secret algorithm settings + `ENC(...)` values in `application.yml`:

```yaml
# src/main/resources/application.yml
jasypt:
  encryptor:
    private-key-format: PEM
    asymmetric-algorithm: RSA/ECB/OAEPWithSHA-256AndMGF1Padding
    asymmetric-hybrid: true
    asymmetric-strict-hybrid: true
    asymmetric-hybrid-authenticated: true
    asymmetric-min-key-bits: 2048

payment:
  api-key: ENC(<ciphertext-from-step-2>)
```

Inject the private key at runtime via environment variable (file location or inline PEM string):

```bash
# Option A: Private key file path
JASYPT_ENCRYPTOR_PRIVATE_KEY_LOCATION="file:/etc/myapp/private_key.pem" mvn spring-boot:run

# Option B: Inline PEM string (e.g. from Kubernetes Secret / Vault)
JASYPT_ENCRYPTOR_PRIVATE_KEY_STRING="$(cat /etc/myapp/private_key.pem)" mvn spring-boot:run
```

> **Using DER keys?** Omit `private-key-format` / `public-key-format` (or set to `DER`, which is the default).

---

## 4. Retrieve & Decrypt in Your App

```java
@Value("${payment.api-key}")
private String paymentApiKey; // "my-prod-secret"
```

Verify in a test:

```java
@SpringBootTest
@TestPropertySource(properties = "jasypt.encryptor.private-key-location=file:/etc/myapp/private_key.pem")
class AsymmetricDecryptionTest {

    @Value("${payment.api-key}")
    String paymentApiKey;

    @Test
    void decryptsWithPrivateKey() {
        assertThat(paymentApiKey).isEqualTo("my-prod-secret");
    }
}
```

---

## Runnable Samples & See Also

- **Sample apps:** [`jasypt-spring-boot-demo-simple-asymmetric`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-simple-asymmetric) (PEM) · [`jasypt-spring-boot-demo-simple-asymmetric-der`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-simple-asymmetric-der) (DER)
- **Upgrading legacy raw-RSA secrets?** → [Preparing for 7.0: Hardened Asymmetric Defaults](../migration/preparing-for-7.0.md#2-opt-in-to-hardened-asymmetric-defaults)
- **All asymmetric properties:** [Configuration Reference](../reference/configuration-properties.md#asymmetric-rsa--hybrid-encryption)
