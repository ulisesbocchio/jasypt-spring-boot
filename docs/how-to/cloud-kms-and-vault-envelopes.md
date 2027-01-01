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
4. Working DEK buffers (including the copy passed to `wrapKey`) are zeroed immediately in `finally` blocks; an optional bounded LRU + TTL unwrapped-DEK cache (`cache-max-entries`, `cache-ttl`, zeroed on eviction and context shutdown) prevents KMS API throttling on repeated decryptions.
5. `CiphertextInspector` and `jasypt inspect --format cbom` decode `0x20` envelopes with **zero keys and zero KMS network calls**, reporting `KMS-Envelope(<providerId>)+XAES-256-GCM`, `kid`, and CycloneDX 1.6 CBOM entries.

---

## 1. Provision Your KMS Key & Add the Optional Starter

### AWS KMS (`jasypt-spring-boot-kms-aws`)

1. Provision a symmetric AWS KMS key and grant your workload IAM role `kms:Decrypt` (and `kms:Encrypt` for operators/CI encrypting properties):
   ```bash
   aws kms create-key --description "Spring Boot app secrets" --region us-east-1
   ```
2. Add the starter and configure `application.yml`:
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

### Google Cloud KMS (`jasypt-spring-boot-kms-gcp`)

1. Provision a Cloud KMS key ring and symmetric key, and grant your service account `roles/cloudkms.cryptoKeyDecrypter` (and `cryptoKeyEncrypter` where needed):
   ```bash
   gcloud kms keyrings create app-ring --location=global
   gcloud kms keys create app-key --keyring=app-ring --location=global --purpose=encryption
   ```
2. Add the starter and configure `application.yml`:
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
   - Uses Application Default Credentials (Workload Identity / GCE metadata / service account) by default; override with a custom `KeyManagementServiceClient` `@Bean`.

### Azure Key Vault (`jasypt-spring-boot-kms-azure`)

1. Provision an RSA or HSM key in Azure Key Vault and grant `wrapKey` / `unwrapKey` via Azure RBAC (`Key Vault Crypto User`):
   ```bash
   az keyvault key create --vault-name my-vault --name app-key --kty RSA --size 3072
   ```
2. Add the starter and configure `application.yml`:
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
           key-identifier: https://my-vault.vault.azure.net/keys/app-key
           wrap-algorithm: RSA-OAEP-256
           key-alias-id: azure-prod-1
   ```
   - Uses `DefaultAzureCredential` by default; override `TokenCredential` or `CryptographyClient` `@Bean`s if needed.
   - `AzureKmsKeyWrapper` records the exact versioned key ID returned on wrap and validates same-vault / same-key origin before unwrapping, so ciphertexts survive key rotations even when configured with a versionless `key-identifier`.

### HashiCorp Vault Transit (`jasypt-spring-boot-vault-transit`)

1. Enable Vault's Transit engine and create a key:
   ```bash
   vault secrets enable transit
   vault write -f transit/keys/app-secrets
   ```
2. Add the zero-extra-dependency starter and configure `application.yml`:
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
   - Uses pure JDK 17 `java.net.http.HttpClient`, enforces `https://` for non-loopback hosts, and validates `mount` / `key-name` against path traversal.
   - Register a custom `VaultTransitClient` `@Bean` for AppRole, Kubernetes auth, or Spring Vault integration.

---

## 2. Encrypt Values for `application.yml`

### Option A — Direct Per-Property `JSB\x03` `0x20` Envelopes

Encrypt individual secrets using your application's `StringEncryptor` bean (or a standalone Java utility with `KmsEnvelopeEncryptor`):

```java
// Example: encrypt a property value using AWS KMS (or swap in GcpKmsKeyWrapper / AzureKmsKeyWrapper / VaultTransitKeyWrapper)
try (KmsClient kms = KmsClient.builder().region(Region.US_EAST_1).build();
     KmsEnvelopeEncryptor encryptor = new KmsEnvelopeEncryptor(KmsEnvelopeEncryptor.Config
             .builder(new AwsKmsKeyWrapper(kms, keyArn, Map.of("service", "checkout")))
             .keyId("aws-prod-1")
             .build())) {
    String encPassword = "ENC(" + encryptor.encrypt("db-password-value") + ")";
    // Paste encPassword into application.yml
}
```

### Option B — Two-Tier Shared DEK (`wrapped-dek`, 1 KMS Call Per Startup)

When an application has many `ENC(...)` properties and you want **at most one KMS unwrap call at startup** plus compact ~116-char per-property ciphertexts, generate a 256-bit DEK wrapped by your KMS and encrypt individual values with the standard `jasypt` CLI / Maven / Gradle tools:

```java
// 1. One-time setup: generate and wrap a 256-bit DEK with your KMS wrapper
String rawDek = PostQuantumKeys.generateRawAes256KeyBase64();
String wrappedDek = "ENC(" + kmsEnvelopeEncryptor.encrypt(rawDek) + ")";
// Place wrappedDek in jasypt.encryptor.wrapped-dek
```

```bash
# 2. Encrypt individual properties compactly with the raw 256-bit DEK (JSB3 XAES-256-GCM)
jasypt encrypt-value \
  --suite xaes-256-gcm \
  --key-id dek-v1 \
  --gcm-secret-key-string "$RAW_DEK" \
  --value "db-password-value"
```

```yaml
jasypt:
  encryptor:
    kms:
      aws:
        key-id: arn:aws:kms:us-east-1:123456789012:key/your-key-id
    # Paste the complete ENC(...) output from Step 1 directly (do not double-wrap)
    wrapped-dek: <output-from-step-1>

spring:
  datasource:
    # Paste the complete ENC(...) output from Step 2 directly (do not double-wrap)
    password: <output-from-step-2>
```

All four KMS/Vault auto-configurations automatically detect `jasypt.encryptor.wrapped-dek` (including camelCase `wrappedDek` and env-var `JASYPT_ENCRYPTOR_WRAPPED_DEK`) and compose `WrappedDekStringEncryptor`.

---

## 3. Retrieve Decrypted Values in Spring Boot & Audit with CBOM

Once the starter and `application.yml` are configured, inject properties normally via `@Value`, `@ConfigurationProperties`, or `Environment`:

```java
@Service
public class PaymentGatewayClient {

    private final String dbPassword;

    public PaymentGatewayClient(@Value("${spring.datasource.password}") String dbPassword) {
        this.dbPassword = dbPassword; // Automatically decrypted via JSB3 0x20 KMS envelope
    }
}
```

Audit your encrypted YAML/properties files in CI with **zero keys and zero KMS network calls**:

```bash
jasypt inspect --file src/main/resources/application.yml --format cbom
```

---

## 4. Custom KMS / HSM Provider via `KmsKeyWrapper` SPI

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
