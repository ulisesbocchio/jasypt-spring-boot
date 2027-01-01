[← Documentation Index](../README.md) · [Encryption Primer & Mode Reference](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md) · [Configuration Reference](../reference/configuration-properties.md)

> **Applies to:** `7.2.x` (`7.3.0+` for Cloud KMS / Vault modules) · **Since:** `JSB\x03` `0x20` (`KmsEnvelopeEncryptor`, `KmsKeyWrapper`, and the four optional KMS/Vault starters) `7.3.0`

# How to Use Cloud KMS & HashiCorp Vault Transit Envelope Encryption

Starting in `7.3.0`, `jasypt-spring-boot` provides four **optional, zero-bloat starter modules** that delegate master key custody to your cloud KMS or HashiCorp Vault while encrypting property values locally with pure-JDK C2SP **`XAES-256-GCM`** inside the unified **`JSB\x03`** (`SuiteID = 0x20`) authenticated envelope:

| Optional Starter Module | Provider ID (`JSB\x03`) | Extra Dependencies | Activation Property |
|---|---|---|---|
| [`jasypt-spring-boot-kms-aws`](../../jasypt-spring-boot-kms-aws/README.md) | `aws-kms` | `software.amazon.awssdk:kms` | `jasypt.encryptor.kms.aws.key-id` |
| [`jasypt-spring-boot-kms-gcp`](../../jasypt-spring-boot-kms-gcp/README.md) | `gcp-kms` | `com.google.cloud:google-cloud-kms` | `jasypt.encryptor.kms.gcp.key-resource-name` |
| [`jasypt-spring-boot-kms-azure`](../../jasypt-spring-boot-kms-azure/README.md) | `azure-kv` | `azure-security-keyvault-keys` + `azure-identity` | `jasypt.encryptor.kms.azure.key-identifier` |
| [`jasypt-spring-boot-vault-transit`](../../jasypt-spring-boot-vault-transit/README.md) | `vault-transit` | **None** (pure JDK 17 `HttpClient`) | `jasypt.encryptor.kms.vault.uri` + `key-name` |

> **Zero Bloat in Core Modules:** `jasypt-spring-boot-crypto`, `jasypt-spring-boot`, `jasypt-spring-boot-starter`, `jasypt-cli`, `jasypt-maven-plugin`, and `jasypt-gradle-plugin` retain **zero cloud SDK dependencies**. Add only the specific provider module you use.

---

## How `JSB\x03` `0x20` Envelope Encryption Works

1. On encryption, `KmsEnvelopeEncryptor` generates a fresh **256-bit Data Encryption Key (DEK)** locally via `SecureRandom`.
2. The provider's `KmsKeyWrapper` wraps the 32-byte DEK via AWS KMS / GCP Cloud KMS / Azure Key Vault / Vault Transit.
3. `KmsEnvelopeEncryptor` encodes `providerId` and `wrappedDek` into `JSB\x03` `SuiteParams`, authenticates the **entire header** (`Magic | 0x20 | Flags | KeyID | providerId | wrappedDek`) as AEAD Associated Data (AAD), and encrypts the property value with **192-bit-nonce `XAES-256-GCM`**.
4. Working DEK buffers are zeroed immediately in a `finally` block; an optional bounded LRU + TTL unwrapped-DEK cache (`cache-max-entries`, `cache-ttl`, zeroed on eviction and context shutdown) prevents KMS API throttling on repeated decryptions.
5. `CiphertextInspector` decodes `0x20` envelopes with **zero keys and zero KMS network calls**, reporting `KMS-Envelope(<providerId>)+XAES-256-GCM`, `kid`, and CycloneDX 1.6 CBOM entries.

---

## 1. AWS KMS (`jasypt-spring-boot-kms-aws`)

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-kms-aws</artifactId>
    <version>${jasypt-spring-boot.version}</version>
</dependency>
```

```yaml
jasypt:
  encryptor:
    kms:
      aws:
        key-id: arn:aws:kms:us-east-1:123456789012:key/your-key-id
        region: us-east-1
        key-alias-id: aws-prod-1
        encryption-context:
          service: checkout
```

- Pins `keyId` on both `Encrypt` and `Decrypt` requests so ciphertexts from unrelated KMS keys are rejected.
- Register a custom `KmsClient` `@Bean` to override credentials, HTTP transport, or VPC/FIPS endpoints.

---

## 2. Google Cloud KMS (`jasypt-spring-boot-kms-gcp`)

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-kms-gcp</artifactId>
    <version>${jasypt-spring-boot.version}</version>
</dependency>
```

```yaml
jasypt:
  encryptor:
    kms:
      gcp:
        key-resource-name: projects/my-project/locations/global/keyRings/app-ring/cryptoKeys/app-key
        additional-authenticated-data: checkout-prod
        key-alias-id: gcp-prod-1
```

- Uses Application Default Credentials (Workload Identity / GCE metadata / service account) by default.
- Register a custom `KeyManagementServiceClient` `@Bean` to customize endpoints or credentials.

---

## 3. Azure Key Vault (`jasypt-spring-boot-kms-azure`)

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-kms-azure</artifactId>
    <version>${jasypt-spring-boot.version}</version>
</dependency>
```

```yaml
jasypt:
  encryptor:
    kms:
      azure:
        key-identifier: https://my-vault.vault.azure.net/keys/app-key/0123456789abcdef
        wrap-algorithm: RSA-OAEP-256
        key-alias-id: azure-prod-1
```

- Uses `DefaultAzureCredential` (Managed Identity / Workload Identity) by default.
- Register a custom `CryptographyClient` `@Bean` for custom credentials or Managed HSM endpoints.

---

## 4. HashiCorp Vault Transit (`jasypt-spring-boot-vault-transit`)

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-vault-transit</artifactId>
    <version>${jasypt-spring-boot.version}</version>
</dependency>
```

```yaml
jasypt:
  encryptor:
    kms:
      vault:
        uri: https://vault.example.com:8200
        token-file: /vault/secrets/token   # or VAULT_TOKEN env var
        namespace: checkout
        mount: transit
        key-name: app-secrets
        key-alias-id: vault-prod-1
```

- Uses pure JDK 17 `java.net.http.HttpClient` (zero Vault SDK dependency), enforces `https://` for non-loopback hosts, and validates `mount` / `key-name` against path traversal.
- Register a custom `VaultTransitClient` `@Bean` to integrate AppRole, Kubernetes auth, or Spring Vault.

---

## 5. Two-Tier Shared DEK (`wrapped-dek`) — One KMS Call Per Startup

If your application has dozens of `ENC(...)` properties and you want **at most one KMS unwrap call per application startup** plus compact ~116-char per-property ciphertexts, combine any KMS/Vault module with `jasypt.encryptor.wrapped-dek`:

```yaml
jasypt:
  encryptor:
    kms:
      aws:
        key-id: arn:aws:kms:us-east-1:123456789012:key/your-key-id
    wrapped-dek: ENC(<256-bit-DEK-encrypted-by-KmsEnvelopeEncryptor>)

spring:
  datasource:
    password: ENC(<compact-JSB3-XAES-256-GCM-ciphertext>)
```

All four KMS/Vault auto-configurations automatically detect `jasypt.encryptor.wrapped-dek` and wrap the KMS encryptor in `WrappedDekStringEncryptor`.

---

## 6. Custom KMS / HSM Provider via `KmsKeyWrapper` SPI

Implement `com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsKeyWrapper` (in `jasypt-spring-boot-crypto`) to plug in any custom HSM, PKCS#11 device, or internal key service without rewriting envelope framing, AAD authentication, or DEK caching:

```java
@Bean(name = "jasyptStringEncryptor", destroyMethod = "close")
public KmsEnvelopeEncryptor customHsmEncryptor(KmsKeyWrapper hsmWrapper) {
    return new KmsEnvelopeEncryptor(KmsEnvelopeEncryptor.Config.builder(hsmWrapper)
            .keyId("hsm-slot-1")
            .cacheTtl(Duration.ofMinutes(5))
            .cacheMaxEntries(64)
            .build());
}
```
