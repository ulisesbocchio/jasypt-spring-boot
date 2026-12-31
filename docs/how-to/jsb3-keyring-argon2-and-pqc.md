[← Documentation Index](../README.md) · [Encryption Primer & Mode Reference](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md) · [CLI & Plugin Reference](../reference/cli-and-plugin-commands.md) · [Configuration Reference](../reference/configuration-properties.md)

> **Applies to:** `7.2.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/README.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** `JSB\x03` agile suites, `XAES-256-GCM`, `Argon2id`, Post-Quantum `ML-KEM` / PQ-T Hybrid KEM, live multi-key rotation rings (`keys.<kid>.*`), `wrapped-dek`, `keygen`, and `wrap-dek` `7.2.0`

# How to Use `JSB\x03` Suites: `XAES-256-GCM`, `Argon2id`, Live Key Rings & Post-Quantum `ML-KEM`

`7.2.0` introduces the unified, self-describing **`JSB\x03`** cryptographic envelope (`jasypt-spring-boot-crypto`) with **zero third-party runtime dependencies**, giving you:

| Suite (`jasypt.encryptor.suite`) | Type | Wire ID | Primitives | NIST PQ Level | When to Use |
|---|---|---|---|---|---|
| `xaes-256-gcm` | **Symmetric** (raw key) | `0x01` | C2SP `XAES-256-GCM` (192-bit nonce, 256-bit key) | Symmetric 256-bit | **Recommended symmetric default for high-volume / cloud / multi-region secrets** — immune to 96-bit GCM nonce-collision limits |
| `argon2id-xaes-256-gcm` | **Symmetric** (password) | `0x02` | Clean-room RFC 9106 `Argon2id` + `XAES-256-GCM` | Symmetric 256-bit | **Recommended password mode** — GPU/ASIC memory-hard KDF (`19 MiB`, `t=2`, `p=1` OWASP default) with DoS ceilings |
| `pbkdf2-xaes-256-gcm` | **Symmetric** (password) | `0x03` | `PBKDF2-HMAC-SHA256/512` + `XAES-256-GCM` | Symmetric 256-bit | FIPS-friendly PBKDF2 combined with `JSB\x03` key-ID routing and 192-bit nonces |
| `ml-kem-1024` | **Asymmetric** (PQC KEM) | `0x10` | Pure Post-Quantum `ML-KEM-1024` + `HKDF-SHA-384` + `AES-256-GCM` | Level 5 (CNSA 2.0) | CNSA 2.0 pure post-quantum public-key encryption |
| `x25519-ml-kem-768` | **Asymmetric** (PQ/T Hybrid) | `0x11` | PQ/T Hybrid `X25519` + `ML-KEM-768` + `HKDF-SHA-256` + `AES-256-GCM` | Level 3 (IETF / TLS) | General-purpose quantum-resistant public-key encryption replacing RSA (alias `xwing`) |
| `p384-ml-kem-1024` | **Asymmetric** (PQ/T Hybrid) | `0x12` | CNSA 2.0 PQ/T Hybrid `P-384` + `ML-KEM-1024` + `HKDF-SHA-384` + `AES-256-GCM` | Level 5 (CNSA 2.0) | High-assurance hybrid replacing RSA with NIST P-384 + ML-KEM-1024 |

> **Zero-Dependency Runtime:** `XAES-256-GCM`, `Argon2id`, `HKDF`, and `BLAKE2b` run on **pure JDK 17+** with no external libraries. Post-Quantum `ML-KEM` runs **natively with zero dependencies on Java 24/25+** (OpenJDK JEP 496) and automatically bridges to Bouncy Castle (`org.bouncycastle:bcprov-jdk18on >= 1.79`) when placed on the classpath on Java 17/21.

---

## 1. Symmetric `XAES-256-GCM` (192-Bit Nonce, Zero Dependencies)

### Generate a 256-bit key (`0600` file)

```bash
jasypt keygen --suite xaes-256-gcm --out ./secrets/xaes-2026-q1.key
```

<details>
<summary><b>Or generate with Maven / Gradle</b></summary>

```bash
# Maven
mvn com.github.ulisesbocchio:jasypt-maven-plugin:7.2.1:keygen \
  -Djasypt.plugin.suite=xaes-256-gcm \
  -Djasypt.plugin.out=./secrets/xaes-2026-q1.key
```

```groovy
// Gradle
jasypt {
    suite = 'xaes-256-gcm'
    keyOut = layout.projectDirectory.file('secrets/xaes-2026-q1.key')
}
// ./gradlew jasyptKeygen
```

</details>

### Encrypt with CLI, Maven or Gradle & Configure Spring Boot

```bash
jasypt encrypt-value \
  --suite xaes-256-gcm \
  --key-id 2026-q1 \
  --gcm-secret-key-location file:./secrets/xaes-2026-q1.key \
  --value "my-db-secret"
```

<details>
<summary><b>Or encrypt with Maven / Gradle</b></summary>

```bash
# Maven
mvn com.github.ulisesbocchio:jasypt-maven-plugin:7.2.1:encrypt-value \
  -Djasypt.encryptor.suite=xaes-256-gcm \
  -Djasypt.encryptor.key-id=2026-q1 \
  -Djasypt.encryptor.gcm-secret-key-location=file:./secrets/xaes-2026-q1.key \
  -Djasypt.plugin.value="my-db-secret"
```

```groovy
// Gradle (configure `jasypt.encryptor.gcm-secret-key-location` in src/main/resources/application.yml
// pointing to the `secrets/xaes-2026-q1.key` generated above — use its absolute path, e.g.
// `file:/path/to/project/secrets/xaes-2026-q1.key`, in multi-project builds so all subprojects resolve it)
jasypt {
    suite = 'xaes-256-gcm'
    keyId = '2026-q1'
    value = 'my-db-secret'
}
// ./gradlew jasyptEncryptValue
```

</details>

```yaml
jasypt:
  encryptor:
    suite: xaes-256-gcm
    key-id: 2026-q1
    gcm-secret-key-location: file:/run/secrets/xaes-2026-q1.key
    quantum-safe-only: true

spring:
  datasource:
    password: <output-from-cli-or-plugin>
```

### Retrieve & Decrypt in Spring Boot

No code changes are needed — inject the decrypted property normally via `@Value`, `@ConfigurationProperties`, or `Environment`:

```java
@Service
public class DatabaseConfig {

    @Value("${spring.datasource.password}")
    private String dbPassword; // "my-db-secret"
}
```

See the runnable Spring Boot integration tests in [`Jsb3StarterIntegrationTest.java`](../../jasypt-spring-boot-starter/src/test/java/com/ulisesbocchio/jasyptspringbootstarter/Jsb3StarterIntegrationTest.java).

---

## 2. Memory-Hard Password Mode: `Argon2id + XAES-256-GCM`

Uses a clean-room RFC 9106 `Argon2id` implementation on pure JDK 17 (OWASP default: `19456` KiB / 19 MiB, `2` iterations, `1` lane, with untrusted header DoS ceilings `max-memory-kib=65536`, `max-iterations=10`, `max-parallelism=4`):

```bash
export JASYPT_ENCRYPTOR_PASSWORD="strong-master-passphrase"
jasypt encrypt-value \
  --suite argon2id-xaes-256-gcm \
  --key-id pw-v1 \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --value "my-api-token"
```

```yaml
jasypt:
  encryptor:
    suite: argon2id-xaes-256-gcm
    key-id: pw-v1
    password: ${JASYPT_ENCRYPTOR_PASSWORD}
    argon2:
      memory-kib: 19456      # 19 MiB (default)
      iterations: 2          # default
      parallelism: 1         # default
      max-memory-kib: 65536  # DoS ceiling on untrusted headers
      max-iterations: 10
      max-parallelism: 4
```

---

## 3. Live Multi-Key Rotation Rings (`keys.<kid>.*`)

Rotate keys with **zero downtime** and **no simultaneous re-encryption of every repository**. Each `JSB\x03` ciphertext carries its authenticated `kid` in its header, so `KeyRingStringEncryptor` dispatches decryption in **$O(1)$** while always encrypting new values with `active-key-id`.

```yaml
jasypt:
  encryptor:
    active-key-id: 2026-q2
    keys:
      2026-q2:
        suite: xaes-256-gcm
        gcm-secret-key-location: file:/run/secrets/xaes-2026-q2.key
      2026-q1:
        suite: xaes-256-gcm
        gcm-secret-key-location: file:/run/secrets/xaes-2026-q1.key
      legacy-pw:
        suite: argon2id-xaes-256-gcm
        password: ${LEGACY_PASSWORD}
```

### Zero-Downtime Rotation Playbook

1. **Add the new key** (`2026-q2`) under `jasypt.encryptor.keys` while keeping `active-key-id: 2026-q1` and roll out to production so every running pod can decrypt `2026-q2`.
2. **Flip `active-key-id: 2026-q2`** — newly encrypted secrets now stamp `kid=2026-q2`, while existing `2026-q1` secrets keep decrypting transparently in $O(1)$.
3. **Gradually re-encrypt** files at your own pace and audit remaining `kid` usage with `jasypt inspect --dir src/main/resources --format json`.
4. **Retire `2026-q1`** only after scanning **every** configuration location that can hold ciphertexts (every service repository, Helm values file, ConfigMap/Secret, and Spring Cloud Config branch — not just `src/main/resources`) and confirming zero properties reference `2026-q1`. Keep an offline backup of the retired key material until you have verified no environment still holds `kid=2026-q1` ciphertexts.

> **Migrating from `7.0`/`7.1` legacy ciphertexts?** If top-level legacy settings (such as `jasypt.encryptor.password` or `gcm-secret-key-location`) are also configured alongside `keys.*`, `KeyRingStringEncryptor` automatically uses them as a fallback when reading non-`JSB\x03` ciphertexts (`JSB\x02`, RSA hybrid, or PBE).

---

## 4. Post-Quantum & PQ/T Hybrid Public-Key Encryption (`ML-KEM`)

Replace quantum-vulnerable RSA with NIST FIPS 203 **`ML-KEM`** (pure `ml-kem-1024`, or hybrid `x25519-ml-kem-768` / `p384-ml-kem-1024`). Developers and CI encrypt using **only the public key**; production holds **only the private key**.

- **Java 24 / 25+:** Native OpenJDK JEP 496 `ML-KEM` — **zero extra dependencies** for both Spring Boot apps and the installed `jasypt` CLI.
- **Java 17 / 21:** Add `org.bouncycastle:bcprov-jdk18on` (`>= 1.79`) to your application classpath (and Maven plugin `<dependencies>` when using Maven). The standalone `jasypt` CLI does not bundle Bouncy Castle, so on a Java 17/21 JDK without native `ML-KEM`, run PQ CLI commands either with a Java 24+ JDK on `PATH`, or by adding `bcprov-jdk18on` through Spring Boot's `PropertiesLauncher` (plain `java -jar` ignores `loader.path`):

```bash
java -Dloader.path=/path/to/bcprov-jdk18on.jar \
  -cp jasypt-cli-7.2.1-exec.jar org.springframework.boot.loader.launch.PropertiesLauncher \
  keygen --suite p384-ml-kem-1024 --public-out pub.pem --private-out priv.pem
```

`KemBridge` detects the provider and uses it automatically.

### Generate a PQ/T Hybrid Key Pair

```bash
jasypt keygen \
  --suite p384-ml-kem-1024 \
  --public-out ./keys/p384-mlkem-pub.pem \
  --private-out ./keys/p384-mlkem-priv.pem
```

### Encrypt Direct Per-Property Values

```bash
jasypt encrypt-value \
  --suite p384-ml-kem-1024 \
  --key-id pq-2026 \
  --pq-public-key-location file:./keys/p384-mlkem-pub.pem \
  --value "my-db-secret"
```

```yaml
jasypt:
  encryptor:
    suite: p384-ml-kem-1024
    key-id: pq-2026
    pq-private-key-location: file:/run/secrets/p384-mlkem-priv.pem
    quantum-safe-only: true
```

---

## 5. Compact Two-Tier SOPS-Style Mode (`wrapped-dek`)

Direct `ML-KEM-1024` / `P-384 + ML-KEM-1024` ciphertexts are ~2.2 KB per property due to the ML-KEM-1024 encapsulation payload. For config files with dozens or hundreds of encrypted properties, use **two-tier `wrapped-dek` mode**:

- One `jasypt.encryptor.wrapped-dek` holds a 256-bit DEK wrapped once with your PQ-KEM (or Key Ring) master encryptor.
- Every individual property is encrypted with `XAES-256-GCM` under that DEK (~116 chars per secret), and all values stay 100% quantum-safe.

### 1. Generate and Wrap a 256-Bit DEK

```bash
WRAPPED_DEK="$(jasypt wrap-dek \
  --suite p384-ml-kem-1024 \
  --key-id pq-2026 \
  --pq-public-key-location file:./keys/p384-mlkem-pub.pem)"
```

### 2. Encrypt Compact Properties with the Wrapped DEK

```bash
jasypt encrypt-value \
  --suite p384-ml-kem-1024 \
  --pq-private-key-location file:./keys/p384-mlkem-priv.pem \
  --wrapped-dek "$WRAPPED_DEK" \
  --value "compact-db-secret"
```

### 3. Configure Spring Boot

```yaml
jasypt:
  encryptor:
    suite: p384-ml-kem-1024
    pq-private-key-location: file:/run/secrets/p384-mlkem-priv.pem
    # Paste the complete ENC(...) output from `jasypt wrap-dek` (do not wrap in a second ENC(...))
    wrapped-dek: <wrapped-dek-from-step-1>
    quantum-safe-only: true

spring:
  datasource:
    # Paste the complete ENC(...) output from `jasypt encrypt-value` (do not wrap in a second ENC(...))
    password: <compact-xaes-ciphertext>
```

---

## 6. Inspecting `JSB\x03` Ciphertexts & CycloneDX 1.6 CBOM

`jasypt inspect` automatically decodes all six `JSB\x03` wire suites, reports their `keyId` and Argon2id/PBKDF2 work factors without keys or decryption, and emits CycloneDX 1.6 CBOM entries with `primitive: "kem"` / `"ae"` and NIST quantum security levels (`3` for `ML-KEM-768`, `5` for `ML-KEM-1024`):

```bash
jasypt inspect --dir src/main/resources --format cbom
jasypt inspect --dir src/main/resources --fail-on legacy,quantum-vulnerable
```

See [Audit, Inspect & CycloneDX CBOM](audit-and-cbom-inspection.md) for CI policy gates.
