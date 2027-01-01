# `jasypt-spring-boot-vault-transit`

Zero-extra-dependency HashiCorp Vault Transit envelope encryption starter for [`jasypt-spring-boot`](../README.md) (`7.3.0+`).

Wraps freshly generated 256-bit Data Encryption Keys (DEKs) through Vault's Transit secrets engine (`/v1/{mount}/encrypt/{keyName}` and `/v1/{mount}/decrypt/{keyName}`) using pure JDK 17 `java.net.http.HttpClient` and encrypts property values locally with C2SP `XAES-256-GCM` inside the unified `JSB\x03` (`0x20`) authenticated envelope.

---

## When to Use This Module

- You run **HashiCorp Vault** (self-hosted, Vault Enterprise, or HCP Vault) and want Vault Transit to hold master keys and enforce ACLs/audit logs without pulling Spring Vault or heavy third-party HTTP libraries into your app.
- You want GitOps-friendly `ENC(...)` values in `application.yml` with centralized Vault key rotation and revocation (new unwraps fail immediately; cached DEKs remain usable until `cache-ttl` expiry, `cache-mode=MEMORY` property caches clear on refresh/restart, and `wrapped-dek` retains its shared DEK in the singleton encryptor until application restart or encryptor bean replacement).
- **When NOT to use:** Offline/air-gapped apps (use `JSB\x03` `xaes-256-gcm` / `ML-KEM`), or Stage 2 `jasypt.encryptor.early=true` `ConfigData` bootstrap (Vault Transit registers a Spring `@Bean` inside the `ApplicationContext`, which runs after `ConfigData` loading).

---

## Dependency

Keep `jasypt-spring-boot-starter` and add this zero-extra-dependency module:

```xml
<!-- Available starting in jasypt-spring-boot 7.3.0 -->
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-vault-transit</artifactId>
    <version>${jasypt-spring-boot.version}</version>
</dependency>
```

---

## How Authentication Works

`HttpVaultTransitClient` resolves the `X-Vault-Token` header on requests in this order:

1. `jasypt.encryptor.kms.vault.token` property (handy for local dev or tests)
2. `jasypt.encryptor.kms.vault.token-file` filesystem path (recommended in Kubernetes/VMs with Vault Agent / K8s Agent Injector sink file such as `/vault/secrets/token`)
3. `VAULT_TOKEN` environment variable

For Vault Enterprise / HCP Vault, set `jasypt.encryptor.kms.vault.namespace` to send the `X-Vault-Namespace` header.

**Minimum Vault ACL Policy:**
- **Runtime app token:** `path "transit/decrypt/app-secrets" { capabilities = ["update"] }`
- **CI / developer encrypting secrets:** `path "transit/encrypt/app-secrets" { capabilities = ["update"] }`

---

## Is Any Extra Spring Wiring Needed?

**No** for token / `token-file` / `VAULT_TOKEN` authentication. Setting `jasypt.encryptor.kms.vault.uri` and `jasypt.encryptor.kms.vault.key-name` activates `VaultTransitAutoConfiguration` automatically (via `AutoConfiguration.imports`) and registers:

| Auto-Configured Bean | Guard | Purpose |
|---|---|---|
| `VaultTransitClient` (`HttpVaultTransitClient`) | `@ConditionalOnMissingBean(VaultTransitClient.class)` | Pure JDK 17 `HttpClient` calling `/v1/{mount}/encrypt\|decrypt/{keyName}` |
| `KmsKeyWrapper` (`VaultTransitKeyWrapper`) | `@ConditionalOnMissingBean(KmsKeyWrapper.class)` | Bridges Vault Transit `vault:vN:...` ciphertext bytes to `KmsEnvelopeEncryptor` |
| `jasyptStringEncryptor` (`KmsEnvelopeEncryptor` or `WrappedDekStringEncryptor`) | `@ConditionalOnMissingBean(name = "jasyptStringEncryptor")` | Encrypts/decrypts `ENC(...)` values automatically for `@Value`, `@ConfigurationProperties`, and `Environment` |

- If `uri` or `key-name` is **not** set, the entire auto-configuration backs off cleanly.
- **Custom auth escape hatch:** If your application authenticates via AppRole, Kubernetes auth directly from Java, or Spring Vault, register your own `@Bean VaultTransitClient` — the wrapper and encryptor will use it automatically.

---

## Configuration

```yaml
jasypt:
  encryptor:
    kms:
      vault:
        uri: https://vault.example.com:8200    # required (https:// enforced for non-loopback hosts)
        token-file: /vault/secrets/token       # or token: / VAULT_TOKEN env var
        namespace: payments                    # optional X-Vault-Namespace (HCP / Enterprise)
        mount: transit                         # default: transit
        key-name: app-secrets                  # required
        context: ""                            # optional UTF-8 derivation context for derived transit keys
        allow-insecure-http: false             # set true only for non-loopback plaintext dev/test clusters
        connect-timeout: 5s
        read-timeout: 10s
        key-alias-id: vault-prod-2026          # optional kid stamped in JSB3 header for CBOM/auditing
        cache-ttl: 5m                          # unwrapped DEK cache TTL (0s disables)
        cache-max-entries: 64                  # bounded LRU size (0 disables)
    # Optional two-tier mode: unwrap ONE shared DEK at startup instead of calling Vault per property:
    # wrapped-dek: ENC(...)
```

- Enforces `https://` for all non-loopback Vault URIs unless `allow-insecure-http: true` is explicitly set (loopback `127.0.0.1` / `localhost` allows `http://` for local `vault server -dev` testing).
- Validates `mount` and `key-name` against path traversal and redacts `token` in `toString()`.
- Automatically composes with two-tier `jasypt.encryptor.wrapped-dek` when configured.

See the full walkthrough (encryption workflow, two-tier `wrapped-dek`, CBOM inspection, and local testing): [Cloud KMS & Vault Transit Envelopes](../docs/how-to/cloud-kms-and-vault-envelopes.md).
