[← Documentation Index](../README.md) · [Back to Project README](../../README.md) · [Encryption Primer](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md)

# Architecture, Spring Lifecycle & Security Tradeoffs

How `jasypt-spring-boot` plugs into Spring Boot 4's startup lifecycle, every Spring interface/class it registers or extends (and *why*), how early `ConfigData` bootstrap binding works under the hood, and how to weigh security tradeoffs across encryption modes.

---

## Spring Boot 4 Startup Timeline

Spring Boot loads configuration across **five distinct phases**. Most applications only need **Phase 3 (standard `BeanFactoryPostProcessor`)**, while opt-in early integrations (`jasypt.encryptor.early=true` or `StandardEncryptableEnvironment`) hook into Phases 0–2.

```mermaid
flowchart TD
    P0["Phase 0: BootstrapRegistryInitializer\n(before Environment exists)\nEarlyEncryptablePropertiesBootstrapRegistryInitializer\nregisters BindHandler if absent"]
    P1["Phase 1: ConfigDataEnvironmentPostProcessor\n(HIGHEST_PRECEDENCE + 10)\nProcesses spring.config.import\nOpt-in resolvers pass BindHandler ->\nEarlyEncryptablePropertiesBindHandler (active if early=true)"]
    P2["Phase 2: EnvironmentPostProcessors\n• EarlyEncryptablePropertySourcesEnvironmentPostProcessor (+100, if early=true)\n• EncryptableLoggingEnvironmentListener\n• EncryptableSystemEnvironmentPropertySourceWrapperGetSourceWrapperEnvironmentListener"]
    P3["Phase 3: BeanFactoryPostProcessors (DEFAULT)\n• EnableEncryptablePropertiesBeanFactoryPostProcessor (wraps/proxies PropertySources)\n• EncryptablePropertySourceBeanFactoryPostProcessor (@EncryptablePropertySource)\n• BeanNamePlaceholderRegistryPostProcessor (resolves ${...} in jasypt.* bean names)"]
    P4["Phase 4: ApplicationContext, Actuator & Runtime\n• JasyptSpringBootAutoConfiguration & optional KMS/Vault starters\n• JasyptActuatorSanitizerConfiguration (/actuator/env & /configprops masking)\n• RefreshScopeRefreshedEventListener & NewPropertySourcesListener\n• Lazy decryption on first ENC(...) property lookup"]

    P0 --> P1 --> P2 --> P3 --> P4
```

---

## Complete Map of Spring Classes Used, Registered & Extended

Everything `jasypt-spring-boot` hooks into in Spring Framework / Spring Boot falls into five groups:

### A. Early Lifecycle Hooks (`META-INF/spring.factories` in `jasypt-spring-boot`)

These run **before** the `ApplicationContext` finishes refreshing, registered automatically via `META-INF/spring.factories`:

| Jasypt Class | Spring SPI Implemented / Extended | What It Does & Why It Exists |
|---|---|---|
| `EarlyEncryptablePropertiesBootstrapRegistryInitializer` | `BootstrapRegistryInitializer` | Runs in Phase 0 (before `Environment` exists) and calls `registry.registerIfAbsent(BindHandler.class, ...)` to register `EarlyEncryptablePropertiesBindHandler`. Inert unless `jasypt.encryptor.early=true`; never overrides a user-supplied `BindHandler`. |
| `EarlyEncryptablePropertiesBindHandler` | `AbstractBindHandler` (`BindHandler`) | Intercepts `Binder.bind(...)` calls during Phase 1 (`ConfigData` loading) when a `ConfigDataLocationResolver` opts in by retrieving the registered `BindHandler` from `BootstrapContext` and passing it to its binder (and `early=true`). See [Why `EarlyEncryptablePropertiesBindHandler` Is Structured That Way](#why-earlyencryptablepropertiesbindhandler-is-structured-that-way) for a full breakdown. |
| `EarlyEncryptablePropertySourcesEnvironmentPostProcessor` | `EnvironmentPostProcessor`, `Ordered` (`+100`) | When `early=true`, wraps `Environment` `PropertySource`s during Phase 2 so `BeanDefinitionRegistryPostProcessor`s can read decrypted properties before Phase 3 runs. |
| `EncryptableLoggingEnvironmentListener` | `EnvironmentPostProcessor` | Coordinates early logging system behavior (`StartupLogInitializer` / logging reset) when logging config itself contains encrypted properties. |
| `EncryptableSystemEnvironmentPropertySourceWrapperGetSourceWrapperEnvironmentListener` | `EnvironmentPostProcessor` | Bootstraps `EncryptableMapWrapper` map delegation on `SystemEnvironmentPropertySource` so Spring Boot's `Binder` (which copies the system-env map directly) still sees decrypted values without infinite recursion. |
| `BootstrapSpringApplicationListener` | `ApplicationListener<ApplicationEnvironmentPreparedEvent>` | Logs the active `Environment` class at bootstrap for troubleshooting custom environments (`StandardEncryptableEnvironment`). |
| `IncompatibleEncryptorBeanFailureAnalyzer` | `AbstractFailureAnalyzer<IncompatibleEncryptorBeanException>` | Produces a clear startup diagnostic when a `7.0+` app registers a legacy `org.jasypt.encryption.StringEncryptor` bean without `jasypt-spring-boot-jasypt-compat`. |

### B. Auto-Configuration & Bean-Factory Post-Processors (`AutoConfiguration.imports` & `@EnableEncryptableProperties`)

| Jasypt Class | Spring Mechanism / Interface | What It Does & Why It Exists |
|---|---|---|
| `JasyptSpringBootAutoConfiguration` | `@AutoConfiguration` (`AutoConfiguration.imports` in `starter`) | Entry point for `jasypt-spring-boot-starter`; imports `EnableEncryptablePropertiesConfiguration` automatically without requiring `@EnableEncryptableProperties`. |
| `JasyptSpringCloudBootstrapConfiguration` | `BootstrapConfiguration` (`spring.factories` in `starter`) | Legacy Spring Cloud `bootstrap.yml` support when `spring-cloud-starter-bootstrap` is on the classpath. |
| `EnableEncryptablePropertiesConfiguration` | `@Configuration` (imported by starter or `@EnableEncryptableProperties`) | Imports `EncryptablePropertyResolverConfiguration`, `CachingConfiguration`, and `JasyptActuatorSanitizerConfiguration`; binds `JasyptEncryptorConfigurationProperties`. |
| `EnableEncryptablePropertiesBeanFactoryPostProcessor` | `BeanFactoryPostProcessor`, `Ordered` | **Core default hook (Phase 3):** Iterates `ConfigurableEnvironment.getPropertySources()` and wraps (or CGLIB-proxies) every eligible `PropertySource` before normal beans are instantiated. Also handles logging reset when `reset-logging-system=true`. |
| `EncryptablePropertySourceBeanFactoryPostProcessor` | `BeanFactoryPostProcessor` | Loads `@EncryptablePropertySource` / `@EncryptablePropertySources` declarations into the `Environment` wrapped as encryptable sources. |
| `BeanNamePlaceholderRegistryPostProcessor` | `BeanDefinitionRegistryPostProcessor` | Resolves `${...}` placeholders in `jasypt.encryptor.bean`, `detector-bean`, `resolver-bean`, and `filter-bean` bean names before lookup. |
| `EncryptablePropertyResolverConfiguration` | `@Configuration` | Registers the default lazy SPI beans (`DefaultLazyEncryptor`, `DefaultLazyPropertyDetector`, `DefaultLazyPropertyFilter`, `DefaultLazyPropertyResolver`) and `EncryptablePropertySourceConverter`. |
| `JasyptActuatorSanitizerConfiguration` | `@Configuration` (conditional on `SanitizingFunction`) | Auto-registers `EncryptablePropertySanitizingFunction` (`SanitizingFunction`) so `/actuator/env` and `/actuator/configprops` mask every `ENC(...)` property (regardless of name), `${...}` aliases, and all `jasypt.encryptor.*` settings. |
| `AwsKmsAutoConfiguration` / `GcpKmsAutoConfiguration` / `AzureKmsAutoConfiguration` / `VaultTransitAutoConfiguration` | `@AutoConfiguration` (optional `7.3.0+` KMS/Vault modules) | Conditionally register the cloud SDK / HTTP client, `KmsKeyWrapper`, and `jasyptStringEncryptor` (`KmsEnvelopeEncryptor` / `WrappedDekStringEncryptor`) when their provider property prefix is configured. |
| `JasyptCompatAutoConfiguration` | `@AutoConfiguration` (optional `jasypt-spring-boot-jasypt-compat`) | Bridges legacy `org.jasypt.encryption.StringEncryptor` beans to Jasypt's native `com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor` SPI. |

### C. Runtime Refresh, Events & GraalVM AOT

| Jasypt Class | Spring Interface | What It Does & Why It Exists |
|---|---|---|
| `RefreshScopeRefreshedEventListener` | `ApplicationListener<ApplicationEvent>` | Listens for `RefreshScopeRefreshedEvent`, `EnvironmentChangeEvent`, and custom `jasypt.encryptor.refreshed-event-classes` to clear decrypted caches and re-wrap any newly added `PropertySource`s. |
| `NewPropertySourcesListener` | `ApplicationListener<ApplicationEvent>` | Ensures dynamically added `PropertySource`s are wrapped when events fire. |
| `JasyptRuntimeHints` | `RuntimeHintsRegistrar` | Registers GraalVM native-image reflection/resource hints for Spring AOT builds. |

### D. `PropertySource` Decorators (`WRAPPER` vs. `PROXY` Mode)

`EncryptablePropertySourceConverter` converts each `PropertySource` in the `Environment` using one of two strategies:

- **`WRAPPER` mode *(default)*:** Wraps Spring's `PropertySource` hierarchy with matching subclasses (`EncryptablePropertySourceWrapper`, `EncryptableEnumerablePropertySourceWrapper`, `EncryptableMapPropertySourceWrapper`, `EncryptableSystemEnvironmentPropertySourceWrapper`, `EncryptableCompositePropertySourceWrapper`, `EncryptableConfigurationPropertySourcesPropertySource`). Each delegates `getProperty(name)` to `CachingDelegateEncryptablePropertySource`.
- **`PROXY` mode (`jasypt.encryptor.proxy-property-sources=true`):** Uses Spring AOP `ProxyFactory` with `EncryptablePropertySourceMethodInterceptor` (and `EncryptableMutablePropertySourcesInterceptor`) so callers doing `instanceof` checks against concrete `PropertySource` types (such as Spring Cloud Config / custom `PropertySource` subclasses) still see the original class. Final classes and command-line sources automatically fall back to wrappers.

### E. Custom `Environment` Subclasses (Opt-In Earliest Bootstrap)

| Jasypt Class | Spring Base Class | When Used |
|---|---|---|
| `StandardEncryptableEnvironment` | `StandardEnvironment` | Passed explicitly to `new SpringApplicationBuilder(...).environment(new StandardEncryptableEnvironment())` when you need decryption inside `customizePropertySources` / earliest Logback bootstrap before even `ConfigData` runs. |
| `StandardEncryptableServletEnvironment` | `StandardServletEnvironment` | Servlet-web variant of `StandardEncryptableEnvironment` (e.g. encrypted Tomcat SSL keystore passwords). |

---

## Why `EarlyEncryptablePropertiesBindHandler` Is Structured That Way

At first glance, early `ConfigData` support looks like a lot of code compared to the rest of the library. Here is the high-level picture of how the two classes split responsibilities and **why** each piece exists:

- **`EarlyEncryptablePropertiesBootstrapRegistryInitializer` (~25 lines)** is intentionally tiny: Spring Boot calls `initialize(BootstrapRegistry)` in Phase 0, and it simply runs `registry.registerIfAbsent(BindHandler.class, ...)` to make `EarlyEncryptablePropertiesBindHandler` available to any `ConfigDataLocationResolver` that asks for it.
- **`EarlyEncryptablePropertiesBindHandler`** does the real work during Phase 1 (`ConfigData` loading) because **the `Environment` and `ApplicationContext` do not exist yet** — Spring Boot's `ConfigDataEnvironment` is binding properties directly through a `Binder` backed by `ConfigurationPropertySource`s.

A naive 20-line `BindHandler` that just calls `encryptor.decrypt(result)` in `onSuccess` breaks on six real-world Spring Boot `Binder` edge cases. Each block in `EarlyEncryptablePropertiesBindHandler` solves one specific case:

1. **Typed property recovery (`onFailure` + `onSuccess`):**
   When a vendor binds `Integer port` or `Duration timeout` from `ENC(...)`, Spring Boot's `BindConverter` tries to parse `"ENC(...)"` as an integer and throws a `BindException` **before** `onSuccess` is ever called. `onFailure` catches that failure, decrypts the raw `ConfigurationProperty`, and returns the plaintext `String` so Spring Boot's *original* `BindConverter` converts it (preserving custom `Converter`s). Conversely, permissive types like `char[]` or `Path` accept `"ENC(...)"` without failing, so `onSuccess` inspects `originProperty` for non-`String` targets too.
2. **Preserving property-source precedence inside lists & maps (`onStart` root-source snapshot):**
   When `Binder` recurses into nested lists or maps, `BindContext.getSources()` can narrow to a single source. Snapshotting `rootSources` at `depth == 0` ensures higher-precedence sources (e.g. env vars overriding `application.yml`) always win when reading `jasypt.encryptor.*` settings.
3. **Live cache invalidation without per-property KDF overhead (`CachedState`):**
   Rebuilding `DefaultLazyEncryptor` (and its PBKDF2/Argon2id/filter state) on every bound property would be slow, yet `ConfigData` adds new sources mid-bootstrap and custom sources can mutate. `CachedState` caches the resolved filter/resolver/environment and automatically invalidates if the source list or bound `jasypt.encryptor.*` values change.
4. **Filter & original-key-name parity (`resolveOriginalPropertyName`):**
   Spring Boot's `Binder` normalizes every property name to canonical kebab-case (`vendor.config.password`), while user `jasypt.encryptor.property.filter.exclude-names` regexes often match camelCase or uppercase `VENDOR_CONFIG_PASSWORD` env vars. The handler maps canonical names back to physical keys in the originating `EnumerablePropertySource` before evaluating the filter.
5. **Placeholder aliases & `decrypt-embedded` safety (`resolveTemplateAlias` & `resolutionEnvironment`):**
   `Binder` expands `${...}` placeholders **before** invoking `onSuccess`. If `included.alias=${excluded.secret}`, simply decrypting `result` would silently bypass `exclude-names`! To prevent that, when `originProperty` contains `${...}`, the handler re-evaluates the raw template through a lightweight filter- and decrypt-aware `Environment` (`resolutionEnvironment`) so excluded targets stay encrypted while included embedded fragments decrypt and literal `\${...}` sequences inside decrypted secrets are unescaped without being expanded.
6. **Non-`PropertySource` `ConfigurationPropertySource` adaptation (`adaptConfigurationSource`):**
   Some callers pass `MapConfigurationPropertySource` or custom `ConfigurationPropertySource`s that do not wrap a Spring `PropertySource`. Adapting `IterableConfigurationPropertySource` into an `EnumerablePropertySource` allows `jasypt.encryptor.keys.<kid>.*` key-ring enumeration to work identically during bootstrap.

---

## How Runtime Property Lookup & Caching Work

Once `PropertySource`s are decorated (Phase 3 by default, or Phase 2 with `early=true`), every property lookup flows through a 4-stage lazy pipeline:

1. **Filter (`EncryptablePropertyFilter`):** Decides whether a `(PropertySource, propertyName)` pair should be inspected at all. By default, `jasypt.encryptor.*` properties are excluded so the encryptor's own configuration is never recursively decrypted.
2. **Cache (`CachingDelegateEncryptablePropertySource` + `CacheMode`):** Caches decrypted values keyed by property name and raw ciphertext (`MEMORY` by default; `TTL` expires entries after `cache-ttl`; `NONE` does not retain decrypted values in the resolver cache, though callers still receive plaintext). If the underlying raw value changes, the cache misses automatically; Spring Cloud refresh events clear the cache explicitly.
3. **Detector (`EncryptablePropertyDetector`):** Checks whether the raw value matches `ENC(...)` (or locates embedded `ENC(...)` fragments when `decrypt-embedded=true`).
4. **Encryptor (`DefaultLazyEncryptor`):** Instantiated lazily on the **first** encrypted property read. If your application has no `ENC(...)` values, the encryptor is never created — so omitting `jasypt.encryptor.password` never breaks startup.

> **Why `EnvCopy` exists (recursion guard, issue #485):** Whenever Jasypt itself binds `jasypt.encryptor.*` (including inside `JasyptEncryptorConfigurationProperties.bindConfigProps` and the optional KMS/Vault starters' `KmsEncryptorSupport.bindSafely`), it binds against an unwrapped copy of the environment's property sources (`EnvCopy`). Without `EnvCopy`, Spring Boot's `Binder` copies the whole `SystemEnvironmentPropertySource` map while binding, which would trigger decryption of every encrypted env var *while the encryptor is still being constructed*, causing a `StackOverflowError`.

---

## Choosing Between Encryption Modes

For a complete plain-English guide to **symmetric vs. asymmetric** encryption, what **`suite` (`JSB\x03`)** means, every option/default, and mode selection precedence, see the **[Encryption Primer & Mode Reference](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md)**.

| Mode | Type | Confidentiality | Integrity / Tamper Detection | Startup Latency | Operational Fit |
|---|---|---|---|---|---|
| **`JSB\x03` `xaes-256-gcm` (256-bit key)** | **Symmetric** | C2SP `XAES-256-GCM` (192-bit nonce) | **Yes (128-bit GCM tag + AAD over header & `kid`)** | Sub-millisecond | **Recommended modern symmetric mode (`7.2.0+`)** — 192-bit nonce raises the safe random-nonce limit far beyond 96-bit GCM & supports live `keys.<kid>.*` rotation rings |
| **`JSB\x03` `argon2id-xaes-256-gcm` (password)** | **Symmetric** | RFC 9106 `Argon2id` + `XAES-256-GCM` | **Yes (128-bit GCM tag + AAD)** | ~1 Argon2id derivation per unique `(salt, params)` (LRU cached) | **Strongest password mode (`7.2.0+`)** — memory-hard KDF resists GPU/ASIC cracking, pure JDK 17 |
| **`JSB\x03` `pbkdf2-xaes-256-gcm` (password)** | **Symmetric** | `PBKDF2-HMAC-SHA256/512` + `XAES-256-GCM` | **Yes (128-bit GCM tag + AAD)** | ~1 PBKDF2 derivation per unique `(salt, iters)` (LRU cached) | FIPS-friendly PBKDF2 password mode with `JSB\x03` `kid` routing & 192-bit nonces |
| **`JSB\x03` `0x20` Cloud KMS / Vault Transit** | **Envelope (KMS)** | KMS/Vault-wrapped DEK + `XAES-256-GCM` | **Yes (128-bit GCM tag + AAD over header, provider & wrapped DEK)** | 1 KMS unwrap per unique DEK (LRU+TTL cached; 1 total with `wrapped-dek`) | **Zero-master-secret cloud production (`7.3.0+`)** — IAM/Workload Identity auth, audit logs & centralized key revocation (effective after DEK `cache-ttl` expiry or restart; `cache-mode=MEMORY` clears on refresh/restart, while `wrapped-dek` retains its shared DEK in the singleton encryptor until restart or bean replacement) |
| **AES-256-GCM (256-bit key)** | **Symmetric** | `AES-256-GCM` (96-bit IV) | **Yes (128-bit GCM tag)** | Sub-millisecond | Fast single-key production/CI setup with a secret manager or mounted key file |
| **AES-256-GCM (password)** | **Symmetric** | `PBKDF2WithHmacSHA256` (600k) + `AES-256-GCM` (`JSB\x02`) | **Yes (128-bit GCM tag + AAD)** | ~1 PBKDF2 derivation per unique `(salt, iterations)` (LRU cached, default 512) | **Default in `7.0+`** when setting `jasypt.encryptor.password` — authenticated encryption from a passphrase |
| **`JSB\x03` `ml-kem-1024` / PQ-T Hybrid** | **Asymmetric** *(PQC)* | `ML-KEM` (+ optional `X25519` / `P-384`) + `AES-256-GCM` | **Yes (128-bit GCM tag + AAD)** | Fast (or 1 KEM unwrap total with `wrapped-dek`) | **Post-quantum public/private key separation (`7.2.0+`)** — native on Java 24/25+; requires `bcprov-jdk18on >= 1.79` on Java 17/21 (or a registered `KEM` provider on Java 21) |
| **Asymmetric RSA + Authenticated Hybrid v2** | **Asymmetric** | `RSA-OAEP-SHA256` + `AES-256-GCM` | **Yes (GCM tag + AAD over header & wrapped DEK)** | Fast (1 RSA unwrap per secret) | **Default in `7.0+`** for RSA keys — writers (devs/CI) never hold the private decryption key |
| **PBE (`PBEWITHHMACSHA512ANDAES_256`)** | **Symmetric** | `AES-256-CBC` | **No (unauthenticated CBC)** | 1 PBKDF2 derivation per secret (no salt reuse) | Legacy compatibility (`algorithm: PBEWITHHMACSHA512ANDAES_256`, opt-in in `7.0+`) |

### Why PBKDF2 Iteration Counts Matter

- Default `7.0+` password mode (`AES-256-GCM` / `PBKDF2WithHmacSHA256`) uses `600,000` iterations; opt-in PBE uses `210,000` iterations for `PBEWITHHMACSHA512ANDAES_256` and `600,000` for other PBKDF2 algorithms (per OWASP recommendations, addressing CVE-2026-9370).
- In **PBE**, every encrypted property has its own random salt, so decrypting `N` secrets performs `N` PBKDF2 derivations at startup.
- In **password-mode AES-256-GCM**, `SimpleGCMByteEncryptor` caches derived keys in a bounded LRU cache (`gcm-derived-key-cache-size`, default `512`, keyed by `(salt, iterations)`). Values encrypted by the same encryptor instance share a salt and derive the key only once; values encrypted separately with distinct random salts derive once each up to the cache bound.
- In **raw-key AES-256-GCM** and **`JSB\x03` `xaes-256-gcm`**, there is no PBKDF2 derivation at all — startup decryption is instantaneous regardless of how many secrets you have.

---

## The Zero-Spring Crypto Module (`jasypt-spring-boot-crypto`)

Introduced in `6.2.0`, [`jasypt-spring-boot-crypto`](../../jasypt-spring-boot-crypto/README.md) provides:
- Library-owned `StringEncryptor`, `ByteEncryptor`, `SaltGenerator`, `IvGenerator`, and (`7.3.0+`) `KmsKeyWrapper` / `KmsEnvelopeEncryptor` SPIs with **zero Spring**, **zero cloud SDK**, and **zero `org.jasypt:jasypt`** runtime dependencies.
- A clean-room MIT-licensed, byte-for-byte Jasypt-wire-compatible PBE implementation (`JasyptCompatiblePBEByteEncryptor` / `JasyptCompatiblePBEStringEncryptor`) verified bidirectionally against `org.jasypt:jasypt:1.9.3`.
- Pure-JDK `JSB\x03` (`XAES-256-GCM`, RFC 9106 `Argon2id`, `ML-KEM` / PQ-T hybrid via adaptive `KemBridge`) and zero-key `CiphertextInspector` + CycloneDX 1.6 CBOM generator.

In `7.0.0`, `org.jasypt:jasypt:1.9.3` is completely removed from every core module (`jasypt-spring-boot`, starter, Maven plugin, CLI, and Gradle plugin). Applications that still register legacy `org.jasypt.encryption.StringEncryptor` beans can opt into [`jasypt-spring-boot-jasypt-compat`](../../jasypt-spring-boot-jasypt-compat/README.md). Existing `ENC(...)` ciphertexts stay readable when the encryptor uses the same parameters that created them (see [Upgrading to `7.0.0`](../migration/upgrading-to-7.0.md) and [Upgrading to `6.x`](../migration/upgrading-to-6.x.md)).
