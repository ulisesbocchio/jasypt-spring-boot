# Encryption Modes

`jasypt-spring-boot` supports three built-in encryption modes out of the box. Choose the mode that best fits your security requirements and operational model.

## Mode Comparison

| Mode | Trigger Property | Authenticated (AEAD)? | Key Derivation Cost | Best For |
|---|---|---|---|---|
| **Authenticated AES-256-GCM (Key)** | `gcm-secret-key-string` / `gcm-secret-key-location` | **Yes** | None (instant) | **Best security + fastest startup** when managing a 256-bit key |
| **Authenticated AES-256-GCM (Password)** | `gcm-secret-key-password` *or* `password` + `algorithm=AES-256-GCM` *(6.2+)* | **Yes** (`JSB\x02` self-describing envelope) | Once per unique salt (LRU-cached) | **Recommended for password-based deployments** (planned `7.0` default) |
| **Asymmetric RSA / Hybrid v2** | `private-key-string` / `private-key-location` (+ `public-key-*` to encrypt) | **Yes** with `asymmetric-hybrid=true` + `asymmetric-hybrid-authenticated=true` | None | CI/CD teams that encrypt with a **public key** while only prod holds the **private key** |
| **Legacy Password-Based (PBE-CBC)** | `password` (default `PBEWITHHMACSHA512ANDAES_256`) | **No** (CBC + PKCS#5 padding) | Per property at first read (cached after) | Backwards compatibility with existing 3.x–6.x PBE ciphertexts |

> [!NOTE]
> **Key precedence:** When more than one mode's properties are set, `jasypt.encryptor.password` wins first, then asymmetric keys (`private-key-*` / `public-key-*`), then `gcm-secret-key-*`.

> **Contents**
> - [1. Authenticated AES-256-GCM](#1-authenticated-aes-256-gcm)
>   - [Using a 256-Bit Key](#using-a-256-bit-key)
>   - [Using a Password (`gcm-secret-key-password`)](#using-a-password-gcm-secret-key-password)
>   - [Opt-In Authenticated Password Mode (`password` + `AES-256-GCM`, 6.2+)](#opt-in-authenticated-password-mode-password--aes-256-gcm-62)
>   - [Dual-Read Zero-Downtime Migration from PBE-CBC](#dual-read-zero-downtime-migration-from-pbe-cbc)
> - [2. Asymmetric RSA & Hybrid Encryption](#2-asymmetric-rsa--hybrid-encryption)
>   - [Recommended Hardening (6.1.4+ / 6.2+)](#recommended-hardening-614--62)
>   - [DER & PEM Key Configuration](#der--pem-key-configuration)
>   - [Encrypting with the Public Key](#encrypting-with-the-public-key)
> - [3. Password-Based Encryption (PBE)](#3-password-based-encryption-pbe)
>   - [Iteration Counts, Performance & Integrity Tradeoffs](#iteration-counts-performance--integrity-tradeoffs)

---

## 1. Authenticated AES-256-GCM

AES-256-GCM (`AES/GCM/NoPadding`) provides **authenticated encryption**: decrypting with the wrong key/password or decrypting an altered ciphertext **always fails** cleanly.

### Using a 256-Bit Key

Provide a Base64-encoded 256-bit AES key inline or via a local resource (`classpath:` or `file:`):

```properties
jasypt.encryptor.gcm-secret-key-string=PNG5egJcwiBrd+E8go1tb9PdPvuRSmLSV3jjXBmWlIU=
# OR
jasypt.encryptor.gcm-secret-key-location=classpath:secret_key.b64
# OR
jasypt.encryptor.gcm-secret-key-location=file:/etc/myapp/secret_key.b64
# OR
jasypt.encryptor.gcm-secret-key-location=file:relative/path/secret_key.b64
```

Generate a fresh 256-bit Base64 key programmatically with `SimpleGCMByteEncryptor.generateBase64EncodedSecretKey()`, or register a custom bean:

```java
@Bean("jasyptStringEncryptor")
public StringEncryptor stringEncryptor() {
    SimpleGCMConfig config = new SimpleGCMConfig();
    config.setSecretKey("PNG5egJcwiBrd+E8go1tb9PdPvuRSmLSV3jjXBmWlIU=");
    return new SimpleGCMStringEncryptor(config);
}
```

> [!IMPORTANT]
> Starting in `6.1.4`, `*-key-location` and `gcm-secret-key-location` accept only local `classpath:` and `file:` Spring resource locations (`file:/path`, `file:///path`, or `file:relative/path` for filesystem files; bare paths resolve on the classpath). Remote/nested URL schemes (`http:`, `https:`, `ftp:`, `jar:`) and remote-host `file://host/...` URLs are rejected. Base64 key files may contain line breaks.

### Using a Password (`gcm-secret-key-password`)

```properties
jasypt.encryptor.gcm-secret-key-password=your-master-password
# Optional: defaults to 600000
jasypt.encryptor.key-obtention-iterations=600000
# Optional: defaults to a random 16-byte salt (Base64 if explicitly provided)
jasypt.encryptor.gcm-secret-key-salt=HrqoFr44GtkAhhYN+jP8Ag==
# Optional: defaults to PBKDF2WithHmacSHA256
jasypt.encryptor.gcm-secret-key-algorithm=PBKDF2WithHmacSHA256
```

Since `6.0.0`, each password-mode AES-GCM ciphertext uses a self-describing `JSB\x02` header that stores and authenticates the salt and iteration count as GCM AAD:

- Only the password (and `gcm-secret-key-algorithm`, if changed) is needed to decrypt.
- **Fast startup:** PBKDF2 keys are derived once per distinct `(salt, iterations)` pair and retained in an LRU cache (default capacity `512`, configurable via `jasypt.encryptor.gcm-derived-key-cache-size`; a one-time `WARN` is logged if evictions occur).
- **DoS protection:** `jasypt.encryptor.gcm-max-decryption-iterations` (default `1000000`) bounds the iteration count accepted from ciphertext headers before key derivation.
- **Provider routing:** `jasypt.encryptor.provider-name` and `jasypt.encryptor.provider-class-name` route both `SecretKeyFactory` and `Cipher` calls to the configured JCA provider.

### Opt-In Authenticated Password Mode (`password` + `AES-256-GCM`, 6.2+)

Starting in **`6.2.0`**, you can opt in to authenticated AES-256-GCM directly under `jasypt.encryptor.password` — the planned default for `7.0.0`:

```yaml
jasypt:
  encryptor:
    password: ${JASYPT_ENCRYPTOR_PASSWORD}
    algorithm: AES-256-GCM # or AES/GCM/NoPadding
```

Ciphertexts written in this mode use the exact same `JSB\x02` authenticated format as `SimpleGCMStringEncryptor`.

### Dual-Read Zero-Downtime Migration from PBE-CBC

To migrate an existing `jasypt.encryptor.password` deployment from unauthenticated PBE-CBC to authenticated AES-256-GCM without downtime:

> [!IMPORTANT]
> **Always roll out readers first.** PBE-only instances cannot decrypt `JSB\x02` AES-256-GCM ciphertexts. Deploy `password-gcm-dual-read: true` to **every** reader instance sharing a configuration store **before** encrypting or rotating any shared values to `AES-256-GCM`.

```yaml
jasypt:
  encryptor:
    password: ${JASYPT_ENCRYPTOR_PASSWORD}
    algorithm: AES-256-GCM
    password-gcm-dual-read: true
    # Copy any non-default legacy PBE algorithm here (default: PBEWITHHMACSHA512ANDAES_256)
    password-gcm-legacy-algorithm: PBEWITHHMACSHA512ANDAES_256
    # Retain any non-default legacy PBE settings (custom key-obtention-iterations,
    # salt-generator-classname, iv-generator-classname, string-output-type) until all legacy
    # values are rotated. For pre-6.0 (5.x) values written with the old implicit default,
    # explicitly set key-obtention-iterations: 1000 (6.x defaults to 210000 for SHA-512 /
    # 600000 otherwise); if 5.x explicitly configured a different count, retain that count.
    # Note: key-obtention-iterations also applies to new GCM writes while set.
```

- **Encryption** always writes authenticated `JSB\x02` AES-256-GCM.
- **Decryption** inspects the decoded header: `JSB\x02` payloads are decrypted strictly with AES-GCM (and **never** downgraded to PBE on authentication failure), while older PBE ciphertexts decrypt transparently via the legacy PBE codec.
- If migrating from a `NoIvGenerator` PBE algorithm (such as `PBEWithMD5AndDES`), GCM automatically uses `SecureRandomIvGenerator` for writes while preserving `NoIvGenerator` for legacy reads. If your legacy PBE setup uses a custom IV generator implementing only `com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator` (not `org.jasypt.iv.IvGenerator`), `SimpleGCMConfig` requires a Jasypt `IvGenerator` for GCM writes — either implement `org.jasypt.iv.IvGenerator` during the transition, or rotate offline with `reencrypt` passing the custom IV generator only on `-Djasypt.plugin.old.iv-generator-classname` (with `SecureRandomIvGenerator` on the new GCM side) while keeping application-side GCM writes disabled until the legacy IV generator property is removed.
- **Separate old and new iteration counts when rotating:** Because each `JSB\x02` GCM ciphertext stores its iteration count, writing GCM values while a temporary or explicit legacy `key-obtention-iterations` (such as `1000`, or an explicitly configured `210000` for 6.x SHA-512 PBE) is active permanently embeds that lower count in the new GCM ciphertexts (removing the config later only affects future writes). For files containing **only** legacy PBE values, rotate with `jasypt:reencrypt` passing your actual legacy settings (password, algorithm, iteration count, and any custom salt/IV generators) via `-Djasypt.plugin.old.*` and the target GCM settings (`-Djasypt.encryptor.algorithm=AES-256-GCM` and `-Djasypt.encryptor.key-obtention-iterations=600000`) on the new side — `jasypt:upgrade -Djasypt.plugin.old.major-version=6` is only for deployments using implicit 6.x defaults with no explicit `key-obtention-iterations` configured (pass `-Djasypt.plugin.path=file:src/main/resources/application.yml` for YAML):
  ```bash
  mvn jasypt:reencrypt \
    -Djasypt.plugin.path=file:src/main/resources/application.yml \
    -Djasypt.plugin.old.password="my-password" \
    -Djasypt.plugin.old.algorithm=PBEWITHHMACSHA512ANDAES_256 \
    -Djasypt.plugin.old.key-obtention-iterations=1000 \
    -Djasypt.encryptor.password="my-password" \
    -Djasypt.encryptor.algorithm=AES-256-GCM \
    -Djasypt.encryptor.key-obtention-iterations=600000
  ```
- For files that already mix PBE and GCM values, migrate remaining PBE entries individually with `decrypt-value` (using legacy PBE settings) and `encrypt-value` (with `AES-256-GCM` and `key-obtention-iterations=600000`), because `upgrade`/`reencrypt` apply a single old reader across the file.
- If any GCM ciphertexts were previously written with a temporary lower iteration count (such as `1000`), decrypt and re-encrypt them with `600000` iterations; removing the temporary property alone does not upgrade existing ciphertexts.
- Keep `password-gcm-dual-read: true` and legacy reader settings enabled until every PBE value is rotated and all instances have deployed; then remove `password-gcm-dual-read`, `password-gcm-legacy-algorithm`, and any temporary legacy PBE settings.

---

## 2. Asymmetric RSA & Hybrid Encryption

Asymmetric encryption lets developers and CI pipelines encrypt secrets with a **public key** while only the target runtime environment holds the **private key** needed to decrypt.

### Recommended Hardening (6.1.4+ / 6.2+)

> [!TIP]
> For new deployments (and to match the planned **`7.0.0`** defaults), enable explicit OAEP-SHA256 padding, authenticated v2 hybrid envelopes, strict hybrid enforcement, and a 2048-bit key floor:

```yaml
jasypt:
  encryptor:
    private-key-location: file:/etc/myapp/private_key.pem
    private-key-format: PEM
    public-key-location: classpath:public_key.pem # only needed for encrypting
    public-key-format: PEM
    asymmetric-algorithm: RSA/ECB/OAEPWithSHA-256AndMGF1Padding
    asymmetric-hybrid: true
    asymmetric-strict-hybrid: true
    asymmetric-hybrid-authenticated: true
    asymmetric-min-key-bits: 2048
```

Key security details:
- **Cross-provider OAEP parity (`6.2.0+`):** For `RSA/ECB/OAEPWithSHA-{256,384,512}AndMGF1Padding`, `AsymmetricCryptography` passes an explicit `OAEPParameterSpec` with a matching MGF1 hash (`MGF1ParameterSpec.SHA256/384/512`) so SunJCE, Bouncy Castle / BC-FIPS, and OpenSSL agree, while automatically falling back to `MGF1-SHA1` on decrypt for `6.1.4` SunJCE ciphertext compatibility.
- **Hybrid envelopes:** `asymmetric-hybrid=true` wraps an ephemeral AES-GCM data-encryption key (DEK) with RSA, removing RSA's plaintext size limit. Adding `asymmetric-hybrid-authenticated=true` writes the **v2** envelope (`JASYPT-HYBRID-GCM2\0`, AES-256 DEK, GCM AAD binding header + wrapped key); decryption accepts both v1 and v2 envelopes.
- **Strict hybrid enforcement:** `asymmetric-strict-hybrid=true` blocks raw-RSA downgrade payloads when hybrid mode is enabled (and rejects hybrid envelopes when disabled).
- **Provider & HSM support (`6.2.0+`):** `provider-name` and `provider-class-name` route RSA `KeyFactory`, `Cipher`, and AES `KeyGenerator` calls to the configured JCA provider, with automatic `Cipher.WRAP_MODE` / `Cipher.UNWRAP_MODE` fallback for non-extractable HSM / PKCS#11 keys.

### DER & PEM Key Configuration

#### Generate an RSA keypair with OpenSSL

```bash
# Generate 2048-bit PKCS#8 private key (PEM) and X.509 public key (PEM)
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out private_key.pem
openssl rsa -pubout -in private_key.pem -out public_key.pem

# Optional: convert to DER format
openssl pkcs8 -topk8 -inform PEM -outform DER -in private_key.pem -out private_key.der -nocrypt
openssl rsa -pubin -inform PEM -outform DER -in public_key.pem -out public_key.der
```

<details>
<summary><b>Sample YAML Configurations (DER & PEM, Inline String & File Location)</b></summary>

#### PEM key as a resource location
```yaml
jasypt:
  encryptor:
    private-key-format: PEM
    private-key-location: file:/etc/myapp/private_key.pem
```

#### PEM key inline string
```yaml
jasypt:
  encryptor:
    private-key-format: PEM
    private-key-string: |-
      -----BEGIN PRIVATE KEY-----
      MIIEvAIBADANBgkqhkiG9w0BAQEFAASCBKYwggSiAgEAAoIBAQC...
      -----END PRIVATE KEY-----
```

#### DER key as a resource location
```yaml
jasypt:
  encryptor:
    private-key-location: classpath:private_key.der
```

#### DER key inline Base64 string
```yaml
jasypt:
  encryptor:
    private-key-string: MIIEvAIBADANBgkqhkiG9w0BAQEFAASCBKYwggSiAgEAAoIBAQC...
```

> Note: `private-key-string` takes precedence over `private-key-location`. The private key alone is sufficient for decryption at runtime; the public key is only required when encrypting.

</details>

### Encrypting with the Public Key

Use the [Maven Plugin, CLI, or Gradle Plugin](tooling.md) with `public-key-location` / `public-key-string`, or encrypt programmatically in Java:

<details>
<summary><b>Programmatic Java Example (DER & PEM)</b></summary>

```java
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography.KeyFormat;
import org.jasypt.encryption.StringEncryptor;

SimpleAsymmetricConfig config = new SimpleAsymmetricConfig();
config.setKeyFormat(KeyFormat.PEM);
config.setPublicKeyLocation("file:/path/to/public_key.pem");
config.setAlgorithm("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
config.setHybrid(true);
config.setHybridAuthenticatedEnvelope(true);
config.setMinKeyBits(2048);

StringEncryptor encryptor = new SimpleAsymmetricStringEncryptor(config);
String encrypted = encryptor.encrypt("my-secret");
```

</details>

---

## 3. Password-Based Encryption (PBE)

Setting `jasypt.encryptor.password` alone uses password-based encryption (`PBEWITHHMACSHA512ANDAES_256` by default).

Starting in **`6.2.0`**, the default PBE encryptor runs on the library's own clean-room pure-JDK JCA codec in [`jasypt-spring-boot-crypto`](../jasypt-spring-boot-crypto/README.md), which is **byte-for-byte wire-compatible** with Jasypt 1.9.x ciphertexts (supporting AES/DES/3DES/RC4, Unicode NFC password normalization, whitespace-tolerant Base64 decoding, uppercase hexadecimal output, and lock-free thread safety).

| Property | Required | Default |
|---|---|---|
| `jasypt.encryptor.password` | **Yes** | — |
| `jasypt.encryptor.algorithm` | No | `PBEWITHHMACSHA512ANDAES_256` |
| `jasypt.encryptor.key-obtention-iterations` | No | `210000` (HMAC-SHA512) / `600000` (others) |
| `jasypt.encryptor.pool-size` | No | `1` |
| `jasypt.encryptor.provider-name` | No | `null` (JVM default, typically `SunJCE`) |
| `jasypt.encryptor.provider-class-name` | No | `null` |
| `jasypt.encryptor.salt-generator-classname` | No | `com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator` |
| `jasypt.encryptor.iv-generator-classname` | No | `com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator` |
| `jasypt.encryptor.string-output-type` | No | `base64` (`base64` or `hexadecimal`) |

### Iteration Counts, Performance & Integrity Tradeoffs

- **OWASP PBKDF2 defaults (6.0+):** `210,000` iterations for HMAC-SHA512 algorithms and `600,000` for others (pre-6.0 defaulted to `1,000`; see [Migration Guide](migration.md#upgrading-from-50x-to-6x)).
- **Startup cost:** PBE derives a new key for every encrypted property (around ~0.2s per property on first read, then cached). If you have many encrypted properties, [Authenticated AES-256-GCM](#1-authenticated-aes-256-gcm) is dramatically faster because it caches derived keys across values sharing a salt (or requires zero derivation with a raw key).
- **No integrity protection in CBC mode:** `PBEWITHHMACSHA512ANDAES_256` uses AES-256-CBC with PKCS#5 padding without a MAC. Roughly **1 in 256** wrong-password decryptions can produce valid padding by chance and resolve to garbage text instead of failing. For guaranteed authentication and tamper detection, switch to [Authenticated AES-256-GCM](#opt-in-authenticated-password-mode-password--aes-256-gcm-62).

---

**Next:** [Customization & Advanced Spring Integration →](customization.md) | [← Documentation Home](README.md)
