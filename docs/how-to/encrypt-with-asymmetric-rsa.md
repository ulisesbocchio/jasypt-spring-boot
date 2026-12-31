[← Documentation Index](../README.md) · [Encryption Primer & Mode Reference](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md) · [Configuration Reference](../reference/configuration-properties.md#asymmetric-rsa--hybrid-encryption)

> **Applies to:** `7.2.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/how-to/encrypt-with-asymmetric-rsa.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** RSA 2.1.1 · Hybrid 6.0.0 · Hardened OAEP + Hybrid v2 6.1.4 (default 7.0.0)

# How to Encrypt Properties with Asymmetric RSA & Hybrid Keys

Asymmetric encryption separates write access from read access: developers and CI encrypt secrets using a **public key** (safe to share or commit), while only the target runtime holds the **private key** needed to decrypt.

> **Hardened defaults in `7.0+`:** OAEP-SHA256 (`RSA/ECB/OAEPWithSHA-256AndMGF1Padding`), authenticated v2 hybrid envelopes (`AES-256-GCM` for arbitrary-length secrets), strict hybrid validation, and a `2048`-bit key floor are all enabled **automatically** — no extra algorithm flags needed.
>
> **Need Post-Quantum asymmetric key separation?** See `ml-kem-1024`, `x25519-ml-kem-768`, and `p384-ml-kem-1024` (plus compact two-tier `wrapped-dek`) in [Use JSB3 Suites, Key Rings & Post-Quantum KEM](jsb3-keyring-argon2-and-pqc.md) or compare all modes in the [Encryption Primer](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md).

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

> **Tooling version:** The shortened commands below rely on `7.0.0+` asymmetric defaults (OAEP-SHA256 + authenticated hybrid v2). Upgrade your `jasypt` CLI (`jasypt --version` ≥ `7.0.0`) and Gradle plugin (`7.0.0+`) first — a `6.2.x` CLI writes raw RSA ciphertext that `7.0+` strict-hybrid mode rejects unless you pass `--asymmetric-algorithm RSA/ECB/OAEPWithSHA-256AndMGF1Padding --asymmetric-hybrid true --asymmetric-hybrid-authenticated true`.

<details open>
<summary><b>CLI (<code>jasypt</code>)</b></summary>

```bash
jasypt encrypt-value \
  --public-key-location file:src/main/resources/public_key.pem \
  --public-key-format PEM \
  --value "my-prod-secret"
# ENC(...)
```

</details>

<details>
<summary><b>Maven Plugin</b></summary>

```bash
mvn com.github.ulisesbocchio:jasypt-maven-plugin:7.2.1:encrypt-value \
  -Djasypt.encryptor.public-key-location="file:src/main/resources/public_key.pem" \
  -Djasypt.encryptor.public-key-format="PEM" \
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
./gradlew jasyptEncryptValue -PjasyptValue="my-prod-secret"
```

</details>

### Encrypt a File In Place (`DEC(...)` → `ENC(...)`)

```bash
jasypt encrypt \
  --file src/main/resources/application.yml \
  --public-key-location file:src/main/resources/public_key.pem \
  --public-key-format PEM
```

---

## 3. Configure Spring Boot (Runtime Uses the Private Key)

Add `jasypt-spring-boot-starter` (`7.2.1`) and put `private-key-format: PEM` + `ENC(...)` values in `application.yml` (hardened OAEP-SHA256 + strict authenticated v2 hybrid + 2048-bit minimum key size are enabled by default in `7.0+`):

```yaml
# src/main/resources/application.yml
jasypt:
  encryptor:
    private-key-format: PEM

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
- **Upgrading legacy `6.x` raw-RSA secrets?** → [Upgrading to 7.0.0: Asymmetric RSA Ciphertexts](../migration/upgrading-to-7.0.md#3-asymmetric-rsa-ciphertexts-raw-rsa--hardened-oaep--authenticated-hybrid-v2)
- **All asymmetric properties:** [Configuration Reference](../reference/configuration-properties.md#asymmetric-rsa--hybrid-encryption)
