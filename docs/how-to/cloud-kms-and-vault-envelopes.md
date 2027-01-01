[← Documentation Index](../README.md) · [Encryption Primer & Mode Reference](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md) · [Architecture & Spring Lifecycle](../explanation/architecture-and-security.md) · [Configuration Reference](../reference/configuration-properties.md)

> **Applies to:** `7.3.0+` · **Since:** `JSB\x03` `0x20` (`KmsEnvelopeEncryptor`, `KmsKeyWrapper`, and the four optional KMS/Vault starters) `7.3.0`

# How to Use Cloud KMS & HashiCorp Vault Transit Envelope Encryption

Starting in `7.3.0`, `jasypt-spring-boot` provides four **optional, zero-bloat starter modules** that delegate master key custody to AWS KMS, Google Cloud KMS, Azure Key Vault, or HashiCorp Vault Transit while encrypting property values locally with pure-JDK C2SP **`XAES-256-GCM`** inside the unified **`JSB\x03`** (`SuiteID = 0x20`) authenticated envelope:

| Optional Starter Module | Provider ID (`JSB\x03`) | Extra Dependencies | Activation Property | Default Auth Mechanism |
|---|---|---|---|---|
| [`jasypt-spring-boot-kms-aws`](../../jasypt-spring-boot-kms-aws/README.md) | `aws-kms` | `software.amazon.awssdk:kms` | `jasypt.encryptor.kms.aws.key-id` | AWS SDK v2 `DefaultCredentialsProvider` (IRSA / Pod Identity / IMDS / SSO) |
| [`jasypt-spring-boot-kms-gcp`](../../jasypt-spring-boot-kms-gcp/README.md) | `gcp-kms` | `com.google.cloud:google-cloud-kms` | `jasypt.encryptor.kms.gcp.key-resource-name` | Google Application Default Credentials (Workload Identity / Metadata / JSON key) |
| [`jasypt-spring-boot-kms-azure`](../../jasypt-spring-boot-kms-azure/README.md) | `azure-kv` | `azure-security-keyvault-keys` + `azure-identity` | `jasypt.encryptor.kms.azure.key-identifier` | Azure `DefaultAzureCredential` (Workload Identity / Managed Identity / Azure CLI) |
| [`jasypt-spring-boot-vault-transit`](../../jasypt-spring-boot-vault-transit/README.md) | `vault-transit` | **None** (pure JDK 17 `HttpClient`) | `jasypt.encryptor.kms.vault.uri` + `key-name` | `token`, `token-file` (Vault Agent sink), or `VAULT_TOKEN` env var |

> **Zero Bloat in Core Modules:** `jasypt-spring-boot-crypto`, `jasypt-spring-boot`, `jasypt-spring-boot-starter`, `jasypt-cli`, `jasypt-maven-plugin`, and `jasypt-gradle-plugin` retain **zero cloud SDK dependencies**. Add only the single provider starter your application uses.

---

## When Should You Use a KMS / Vault Starter?

Use a Cloud KMS or Vault Transit module when you want **GitOps-friendly encrypted config files (`ENC(...)` in `application.yml`) without storing any master password or raw AES key in environment variables or Kubernetes `Secret`s**:

| Scenario | Best Choice | Why |
|---|---|---|
| **Production apps on AWS / GCP / Azure / Vault with Workload Identity** | **Cloud KMS / Vault starter (`7.3.0+`)** | Zero master secret in env vars; access governed by IAM/RBAC/Vault ACLs; centralized audit logs (CloudTrail / Cloud Audit Logs / Azure Monitor / Vault Audit); centralized key rotation & revocation (new unwraps fail immediately; cached DEKs remain usable until `cache-ttl` expiry, `cache-mode=MEMORY` property caches clear on refresh/restart, and `wrapped-dek` retains its shared DEK in the singleton encryptor until application restart or encryptor bean replacement). |
| **Many `ENC(...)` properties per app + strict KMS API quota/latency** | **Cloud KMS / Vault starter + `jasypt.encryptor.wrapped-dek`** | Makes **1 KMS unwrap call at startup** instead of 1 per property, while keeping per-property ciphertexts compact (~116 chars). |
| **Air-gapped / offline apps or zero cloud dependencies** | **`JSB\x03` `xaes-256-gcm` / `argon2id-xaes-256-gcm` / `ML-KEM`** | No network dependency on KMS at startup. |
| **Stage 2 `ConfigData` bootstrap (`jasypt.encryptor.early=true`)** | **Built-in `JSB\x03` / AES-GCM / RSA (NOT KMS starters)** | KMS starters register Spring `@Bean`s inside the `ApplicationContext`, which does not exist yet during `ConfigDataLocationResolver` execution. |

---

## Do You Need Any Extra Spring Wiring?

**No.** For standard cloud/Vault setups, you write **zero Java configuration code**:

1. Keep `jasypt-spring-boot-starter` and add **one** provider starter (`kms-aws`, `kms-gcp`, `kms-azure`, or `vault-transit`).
2. Set the provider's activation property in `application.yml` (or env vars).
3. Ensure your workload has IAM/RBAC/Vault permission to unwrap/decrypt with that key.

Each starter registers a Spring Boot `@AutoConfiguration` via `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` that automatically creates three beans — **only** when its activation property is set (`@ConditionalOnProperty`) and **only** when you haven't supplied your own (`@ConditionalOnMissingBean`):

1. **Provider SDK / HTTP client** (`KmsClient`, `KeyManagementServiceClient`, `TokenCredential` + `CryptographyClient`, or `VaultTransitClient`)
2. **`KmsKeyWrapper`** bridging the provider's wrap/unwrap API to `jasypt-spring-boot-crypto`
3. **`@Bean(name = "jasyptStringEncryptor", destroyMethod = "close")`** (`KmsEnvelopeEncryptor`, automatically wrapped in `WrappedDekStringEncryptor` if `jasypt.encryptor.wrapped-dek` is configured)

Because `jasypt-spring-boot`'s `DefaultLazyEncryptor` automatically picks up any `StringEncryptor` bean named `jasyptStringEncryptor`, every `@Value`, `@ConfigurationProperties`, `Environment.getProperty(...)`, and `@RefreshScope` lookup decrypts `ENC(...)` values transparently.

> **Important Lifecycle Note:** Because KMS starters register a Spring `@Bean("jasyptStringEncryptor")`, they activate during normal `ApplicationContext` startup — **not** during Stage 2 `jasypt.encryptor.early=true` `ConfigData` loading (which runs before the `ApplicationContext` exists). See [Architecture & Spring Lifecycle](../explanation/architecture-and-security.md) for the exact startup order.

### Custom Wiring Escape Hatches (Optional)

Every auto-configured bean is guarded by `@ConditionalOnMissingBean`. If you need custom credentials, proxy settings, VPC/FIPS endpoints, retry policies, or mocks in tests, define **just the bean you want to replace** and the rest of the starter still auto-wires around it. Note that overriding only `KmsKeyWrapper` does **not** suppress the starter's auto-configured provider client bean (for example, `GcpKmsAutoConfiguration` still calls `KeyManagementServiceClient.create()` via ADC), so if your custom `KmsKeyWrapper` replaces cloud connectivity or runs without default cloud credentials, also supply a custom/mock provider client bean (or omit the starter's activation property and register `jasyptStringEncryptor` directly):

| Provider | Override This Bean to Customize Transport / Auth | Override This Bean for Custom Wrapping |
|---|---|---|
| AWS KMS | `software.amazon.awssdk.services.kms.KmsClient` | `KmsKeyWrapper` |
| GCP Cloud KMS | `com.google.cloud.kms.v1.KeyManagementServiceClient` | `KmsKeyWrapper` |
| Azure Key Vault | `TokenCredential`, `CryptographyClient`, and/or `AzureVersionedClientResolver` | `KmsKeyWrapper` |
| Vault Transit | `VaultTransitClient` (e.g. AppRole, K8s auth, Spring Vault) | `KmsKeyWrapper` |

---

## How `JSB\x03` `0x20` Envelope Encryption Works

1. On encryption, `KmsEnvelopeEncryptor` generates a fresh **256-bit Data Encryption Key (DEK)** locally via `SecureRandom`.
2. The provider's `KmsKeyWrapper` calls AWS KMS / GCP Cloud KMS / Azure Key Vault / Vault Transit to wrap **only the 32-byte DEK** (your actual property plaintext never leaves your JVM).
3. `KmsEnvelopeEncryptor` encodes `providerId` and `wrappedDek` into `JSB\x03` `SuiteParams`, authenticates the **entire header** (`Magic | 0x20 | Flags | KeyID | providerId | wrappedDek`) as AEAD Associated Data (AAD), and encrypts the property value locally with **192-bit-nonce `XAES-256-GCM`**.
4. On decryption, `KmsEnvelopeEncryptor` checks its bounded LRU + TTL cache (keyed by SHA-256 of `(providerId, wrappedDek)`), calls KMS/Vault to unwrap the DEK on a cache miss, verifies the GCM authentication tag + header AAD, and returns the plaintext. All working DEK byte arrays are zeroed immediately in `finally` blocks and on cache eviction / context shutdown (`destroyMethod = "close"`).
5. `CiphertextInspector` and `jasypt inspect --format cbom` decode `0x20` envelopes with **zero keys and zero KMS network calls**, reporting `KMS-Envelope(<providerId>)+XAES-256-GCM`, `kid`, and CycloneDX 1.6 CBOM entries.

---

## 1. Provision Your KMS Key, Configure Auth & Add the Starter

### AWS KMS (`jasypt-spring-boot-kms-aws`)

- **How it authenticates:** `AwsKmsAutoConfiguration` builds `KmsClient.builder().build()`, which uses AWS SDK v2's standard `DefaultCredentialsProvider` chain automatically:
  1. Java system properties (`aws.accessKeyId` / `aws.secretAccessKey`) or environment variables (`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`)
  2. EKS IRSA (`AWS_WEB_IDENTITY_TOKEN_FILE` + `AWS_ROLE_ARN` — requires adding `software.amazon.awssdk:sts` to your app) or EKS Pod Identity (`AWS_CONTAINER_CREDENTIALS_FULL_URI`)
  3. Shared credentials / AWS SSO profile (`~/.aws/credentials`, `~/.aws/config`, `AWS_PROFILE` — SSO profiles require adding `software.amazon.awssdk:sso` and `software.amazon.awssdk:ssooidc`)
  4. ECS task role or EC2 Instance Metadata Service (IMDSv2)
- **Minimum IAM permissions:**
  - **Runtime app role:** `kms:Decrypt` on the target key ARN (least privilege — app cannot encrypt new values unless needed)
  - **CI / developer encrypting secrets:** `kms:Encrypt` on the target key ARN
- **Extra wiring needed?** None — just add the starter and set `jasypt.encryptor.kms.aws.key-id`.

1. Provision a symmetric AWS KMS key:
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
           region: us-east-1                     # optional; falls back to AWS default region chain
           endpoint-override: ""                 # optional; e.g. http://localhost:4566 for LocalStack or VPC/FIPS endpoint
           key-alias-id: aws-prod-1              # optional kid stamped in JSB3 header for CBOM/auditing
           encryption-context:                   # optional AAD enforced by AWS KMS IAM policies
             service: checkout
             env: prod
           cache-ttl: 5m                         # unwrapped DEK cache TTL (0s disables)
           cache-max-entries: 64                 # bounded LRU size (0 disables)
   ```
   - Pins `keyId` on both `Encrypt` and `Decrypt` requests so ciphertexts encrypted under unrelated KMS keys are rejected.
   - Register a custom `@Bean KmsClient` to customize credentials, HTTP client, retry strategy, or FIPS endpoints.

---

### Google Cloud KMS (`jasypt-spring-boot-kms-gcp`)

- **How it authenticates:** `GcpKmsAutoConfiguration` calls `KeyManagementServiceClient.create()`, which uses Google **Application Default Credentials (ADC)** automatically in this order:
  1. `GOOGLE_APPLICATION_CREDENTIALS` environment variable pointing to a service-account or workload-identity-federation JSON file
  2. Local developer credentials from `gcloud auth application-default login` (`~/.config/gcloud/application_default_credentials.json`)
  3. GKE Workload Identity Federation, Cloud Run, App Engine, or GCE attached service account (via the GCP metadata server)
- **Minimum IAM roles:**
  - **Runtime service account:** `roles/cloudkms.cryptoKeyDecrypter` on the CryptoKey
  - **CI / developer encrypting secrets:** `roles/cloudkms.cryptoKeyEncrypter` on the CryptoKey
- **Extra wiring needed?** None — just add the starter and set `jasypt.encryptor.kms.gcp.key-resource-name`.

1. Provision a Cloud KMS key ring and symmetric key:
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
           additional-authenticated-data: checkout-prod   # optional UTF-8 AAD verified by GCP KMS on decrypt
           key-alias-id: gcp-prod-1                       # optional kid for CBOM/auditing
           cache-ttl: 5m
           cache-max-entries: 64
   ```
   - Register a custom `@Bean KeyManagementServiceClient` if you need explicit `CredentialsProvider`, custom endpoints, or mTLS.

---

### Azure Key Vault (`jasypt-spring-boot-kms-azure`)

- **How it authenticates:** `AzureKmsAutoConfiguration` creates a `DefaultAzureCredential` (`@ConditionalOnMissingBean({CryptographyClient.class, TokenCredential.class})`), which tries Azure's standard credential chain automatically:
  1. Environment variables (`AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_CLIENT_SECRET` or `AZURE_CLIENT_CERTIFICATE_PATH`)
  2. AKS Workload Identity (`AZURE_FEDERATED_TOKEN_FILE`)
  3. Azure Managed Identity (VM, App Service, Container Apps, AKS)
  4. Local developer credentials (`az login` / Azure Developer CLI / IntelliJ / VS Code)
- **Minimum RBAC / Access Policy permissions:**
  - **Runtime identity:** `Key Vault Crypto User` RBAC role (or vault key permission `unwrapKey`)
  - **CI / developer encrypting secrets:** `Key Vault Crypto User` RBAC role (or `wrapKey`)
- **Extra wiring needed?** None — just add the starter and set `jasypt.encryptor.kms.azure.key-identifier`.

1. Provision an RSA or HSM key in Azure Key Vault:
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
           key-identifier: https://my-vault.vault.azure.net/keys/app-key   # versionless (supports rotation) or pinned /<version>
           wrap-algorithm: RSA-OAEP-256                                    # default: RSA-OAEP-256
           key-alias-id: azure-prod-1                                      # optional kid for CBOM/auditing
           cache-ttl: 5m
           cache-max-entries: 64
   ```
   - **Key rotation under a versionless `key-identifier`:** On wrap, `AzureKmsKeyWrapper` records the exact versioned key URL returned by Key Vault inside the authenticated `JSB\x03` header. When unwrapping an older ciphertext after the key rotates, it validates that the embedded URL has the **exact same vault origin and key name** (blocking cross-vault/SSRF redirection) and resolves a cached version-pinned `CryptographyClient` using the active `TokenCredential`.
   - **Custom wiring escape hatches:** Register a custom `@Bean TokenCredential` (reused for both primary and rotated version clients), or a custom `@Bean CryptographyClient`. Note that registering a custom `CryptographyClient` suppresses the auto-configured `TokenCredential`, so if you also need versioned key rotation under a versionless `key-identifier`, also register an `@Bean AzureVersionedClientResolver` (or `@Bean TokenCredential` if default HTTP/proxy settings suffice) — custom HTTP pipelines, proxies, or retry policies configured on your `CryptographyClient` are **not** carried over by `TokenCredential` alone and require a matching `@Bean AzureVersionedClientResolver`.

---

### HashiCorp Vault Transit (`jasypt-spring-boot-vault-transit`)

- **How it authenticates:** `HttpVaultTransitClient` (pure JDK 17 `java.net.http.HttpClient`, zero extra dependencies) resolves the `X-Vault-Token` header in this exact order:
  1. `jasypt.encryptor.kms.vault.token` (explicit property — useful for local dev/tests)
  2. `jasypt.encryptor.kms.vault.token-file` (recommended in Kubernetes/VMs — e.g. Vault Agent / Vault Secrets Operator / K8s Agent Injector sink file `/vault/secrets/token`, re-read so rotated agent tokens are picked up)
  3. `VAULT_TOKEN` environment variable
  - Optionally sends `X-Vault-Namespace` when `jasypt.encryptor.kms.vault.namespace` is set (HCP Vault / Vault Enterprise).
- **Minimum Vault ACL policy:**
  - **Runtime app token:** `path "transit/decrypt/app-secrets" { capabilities = ["update"] }`
  - **CI / developer encrypting secrets:** `path "transit/encrypt/app-secrets" { capabilities = ["update"] }`
- **Extra wiring needed?** None for token/token-file/`VAULT_TOKEN` auth — just add the starter and set `uri` + `key-name`. If you use AppRole, Kubernetes auth directly from Java, or Spring Vault, register a custom `@Bean VaultTransitClient`.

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
           token-file: /vault/secrets/token   # or token: / VAULT_TOKEN env var
           namespace: checkout                # optional X-Vault-Namespace (HCP / Enterprise)
           mount: transit                     # default: transit
           key-name: app-secrets
           context: ""                        # optional UTF-8 context for derived transit keys
           allow-insecure-http: false         # HTTPS enforced for non-loopback hosts by default
           connect-timeout: 5s
           read-timeout: 10s
           key-alias-id: vault-prod-1
           cache-ttl: 5m
           cache-max-entries: 64
   ```

---

## 2. Encrypt Values for `application.yml`

Because KMS/Vault encryption requires authenticated access to the cloud KMS or Vault API, pick one of two workflows:

### Option A — Direct Per-Property `JSB\x03` `0x20` Envelopes

Encrypt individual secrets using your application's `StringEncryptor` bean (or a small CI/operator Java helper using `KmsEnvelopeEncryptor`):

```java
// Example: encrypt a property value using AWS KMS (swap in GcpKmsKeyWrapper / AzureKmsKeyWrapper / VaultTransitKeyWrapper)
try (KmsClient kms = KmsClient.builder().region(Region.US_EAST_1).build();
     KmsEnvelopeEncryptor encryptor = new KmsEnvelopeEncryptor(KmsEnvelopeEncryptor.Config
             .builder(new AwsKmsKeyWrapper(kms, keyArn, Map.of("service", "checkout", "env", "prod")))
             .keyId("aws-prod-1")
             .build())) {
    String encPassword = "ENC(" + encryptor.encrypt("db-password-value") + ")";
    // Paste encPassword into application.yml
}
```

### Option B — Two-Tier Shared DEK (`wrapped-dek`, 1 KMS Call Per Startup — Recommended for Many Properties)

When an application has many `ENC(...)` properties and you want **at most one KMS unwrap call at startup** plus compact ~116-char ciphertexts (encrypted with the standard `jasypt` CLI / Maven / Gradle tools!), wrap a single 256-bit DEK with KMS once and encrypt all properties locally with that DEK:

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

## 4. Testing Locally Without Cloud Accounts

- **Mock the provider client bean in `@SpringBootTest`:** Because every starter uses `@ConditionalOnMissingBean`, supply a `@TestConfiguration` bean for `KmsClient` (AWS), `KeyManagementServiceClient` (GCP), `CryptographyClient` + `AzureVersionedClientResolver` (Azure), or `VaultTransitClient` (or point `jasypt.encryptor.kms.vault.uri` at a loopback `http://127.0.0.1:<port>` stub or `vault server -dev`).
- **AWS LocalStack:** Set `jasypt.encryptor.kms.aws.endpoint-override=http://localhost:4566`.
- **Vault Dev Server:** `vault server -dev` listens on `http://127.0.0.1:8200` (loopback HTTP is permitted by default without `allow-insecure-http: true`).

---

## 5. Custom KMS / HSM Provider via `KmsKeyWrapper` SPI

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
