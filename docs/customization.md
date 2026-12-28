# Customization & Advanced Spring Integration

Every stage of `jasypt-spring-boot`'s property-decryption pipeline can be customized with standard Spring beans or configuration properties.

> **Contents**
> - [Custom `StringEncryptor` Bean](#custom-stringencryptor-bean)
>   - [Using the Zero-Spring Crypto SPI (Recommended in 6.2+)](#using-the-zero-spring-crypto-spi-recommended-in-62)
>   - [Using the Legacy `org.jasypt` Interface](#using-the-legacy-orgjasypt-interface)
>   - [Important Early-Lifecycle Rules](#important-early-lifecycle-rules)
> - [Custom Prefix, Suffix & `EncryptablePropertyDetector`](#custom-prefix-suffix--encryptablepropertydetector)
> - [Decrypting Encrypted Fragments Inside Larger Values (`decrypt-embedded`)](#decrypting-encrypted-fragments-inside-larger-values-decrypt-embedded)
> - [Custom `EncryptablePropertyResolver`](#custom-encryptablepropertyresolver)
> - [Filtering Properties & Property Sources](#filtering-properties--property-sources)
> - [Skipping `PropertySource` Classes](#skipping-propertysource-classes)
> - [Proxy vs Wrapper Mode](#proxy-vs-wrapper-mode)
> - [Early Property-Source Wrapping](#early-property-source-wrapping)
> - [Cache Invalidation & Runtime Refresh (Spring Cloud / Kubernetes)](#cache-invalidation--runtime-refresh-spring-cloud--kubernetes)
> - [Logging System Reset](#logging-system-reset)
> - [GraalVM Native Image / AOT Hints & Security Providers](#graalvm-native-image--aot-hints--security-providers)

---

## Custom `StringEncryptor` Bean

Register a bean named `jasyptStringEncryptor` (or override the name via `jasypt.encryptor.bean`) and `jasypt-spring-boot` will delegate all decryption to your bean instead of creating a default encryptor.

### Using the Zero-Spring Crypto SPI (Recommended in 6.2+)

Starting in **`6.2.0`**, you can implement `com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor` without importing any `org.jasypt.*` types — making your application ready for **`7.0.0`** when `org.jasypt:jasypt` is removed from core:

```java
import com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEConfig;
import com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class EncryptorConfig {

    @Bean("jasyptStringEncryptor")
    public StringEncryptor stringEncryptor() {
        JasyptCompatiblePBEConfig config = new JasyptCompatiblePBEConfig();
        config.setPassword(System.getenv("MY_MASTER_PASSWORD"));
        config.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
        config.setKeyObtentionIterations(210_000);
        return new JasyptCompatiblePBEStringEncryptor(config);
    }
}
```

### Using the Legacy `org.jasypt` Interface

Existing `org.jasypt.encryption.StringEncryptor` beans continue to work seamlessly throughout `6.x`:

```java
@Component("jasyptStringEncryptor")
public class MyEncryptor implements org.jasypt.encryption.StringEncryptor {

    public MyEncryptor(@Value("${jasypt.encryptor.password}") String password) {
        // ...
    }

    @Override
    public String encrypt(String message) { /* ... */ }

    @Override
    public String decrypt(String encryptedMessage) { /* ... */ }
}
```

To customize the bean name:

```properties
jasypt.encryptor.bean=myCustomEncryptor
```

### Important Early-Lifecycle Rules

- **`@Fallback` injection:** The built-in `lazyJasyptStringEncryptor` bean (and the built-in lazy detector, resolver, and filter beans) are marked `@Fallback`. Autowiring `StringEncryptor` by type injects your custom bean; inject `@Qualifier("lazyJasyptStringEncryptor")` if you specifically want the library's lazy wrapper.
- **Early instantiation:** Custom encryptor beans are created on the **first encrypted property read**, which may happen before Spring registers all `BeanPostProcessor`s (for example during logging re-initialization or when an environment variable holds `ENC(...)`). `@Autowired`, `@Value`, `@PostConstruct`, and `@ConfigurationProperties` are supported even that early, though AOP proxies may not yet be active.
- **Avoid decryption recursion:** Nothing your encryptor bean depends on can itself depend on an encrypted property. If environment variables hold `ENC(...)` values, inject settings via `@Value` / `Environment` rather than `@ConfigurationProperties` (binding `@ConfigurationProperties` scans all environment variables).
- **Binding `jasypt.encryptor.*` safely from a custom bean:** Call `JasyptEncryptorConfigurationProperties.bindConfigProps(environment)` and pass the result to `StringEncryptorBuilder`. That helper binds from an unwrapped copy of the property sources and never recurses into decryption. **Do not** call `Binder.get(environment)` directly inside a custom encryptor bean.
- **Dynamic settings re-read:** The default detector and filter re-read `jasypt.encryptor.property.*` when top-level property sources are added, removed, or replaced (nested changes inside an existing `CompositePropertySource` require replacing the top-level source). The default encryptor reads its settings once at first use.

---

## Custom Prefix, Suffix & `EncryptablePropertyDetector`

### Custom delimiters only

```yaml
jasypt:
  encryptor:
    property:
      prefix: "ENC@["
      suffix: "]"
```

### Custom `EncryptablePropertyDetector` bean

Register a bean named `encryptablePropertyDetector` (or customize via `jasypt.encryptor.property.detector-bean`):

```java
@Bean("encryptablePropertyDetector")
public EncryptablePropertyDetector encryptablePropertyDetector() {
    return new EncryptablePropertyDetector() {
        @Override
        public boolean isEncrypted(String value) {
            return value != null && value.startsWith("ENC@");
        }

        @Override
        public String unwrapEncryptedValue(String value) {
            return value.substring("ENC@".length());
        }
    };
}
```

---

## Decrypting Encrypted Fragments Inside Larger Values (`decrypt-embedded`)

By default, `jasypt-spring-boot` decrypts a property only when its **entire** trimmed value is wrapped with `prefix` and `suffix`. Integrations such as Redisson (`spring.redis.redisson.config`) or connection strings embed secrets inside a larger YAML, JSON, or multi-line string. Opt in with:

```yaml
jasypt:
  encryptor:
    property:
      decrypt-embedded: true

spring:
  redis:
    redisson:
      config: |
        singleServerConfig:
          address: redis://localhost:6379
          password: ENC(<ciphertext>)
```

Behavior and constraints:
- Whole-value properties (`ENC(...)`) continue to work unchanged.
- Supports multiple fragments across single-line and multi-line values while preserving surrounding text and line breaks; each fragment ends at the first matching `suffix`.
- Requires the default delimiter-based `DefaultPropertyDetector` with non-empty `prefix` and `suffix` (combining `decrypt-embedded=true` with a custom detector or empty delimiters fails fast with `IllegalStateException`).
- Unterminated fragments, empty fragments (`ENC()`), or decryption failures throw `DecryptionException`.
- Filter exclusions (`jasypt.encryptor.property.filter.*` or a custom `EncryptablePropertyFilter`) are enforced even across `${...}` placeholder references (note: `skip-property-sources` bypasses wrapping completely, so prefer `filter.exclude-sources` / `exclude-names` when placeholder enforcement is required).
- Follows Spring's `PlaceholderParser` rules (nested braces such as `${k:{"p":"ENC(...)"}}`, custom `}` suffixes, escaped `\${...}` and `\:` tokens, max nesting depth 32).
- **Second-order injection protection:** Complete `${...}` tokens inside decrypted secrets are escaped using Spring's default placeholder escape character (`\`, controlled by `spring.placeholder.escapeCharacter.default`). Standard Spring lookups (`Environment.getProperty`, `@Value`, `@ConfigurationProperties`) unescape them back to the exact literal secret without expanding them.

---

## Custom `EncryptablePropertyResolver`

To take full control of both **detection and decryption**, register a bean named `encryptablePropertyResolver` (or override `jasypt.encryptor.property.resolver-bean`). To delegate decryption to the built-in encryptor, inject `@Qualifier("lazyJasyptStringEncryptor") org.jasypt.encryption.StringEncryptor` (or inject your own `com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor` bean if you define one):

```java
@Bean("encryptablePropertyResolver")
public EncryptablePropertyResolver encryptablePropertyResolver(
        @Qualifier("lazyJasyptStringEncryptor") org.jasypt.encryption.StringEncryptor encryptor) {
    return value -> {
        if (value != null && value.startsWith("{cipher}")) {
            return encryptor.decrypt(value.substring("{cipher}".length()));
        }
        return value;
    };
}
```

> [!NOTE]
> A custom `EncryptablePropertyResolver` replaces `EncryptablePropertyDetector`, while `EncryptablePropertyFilter` still runs in the property-source wrapper/caching layer before the resolver is called — excluded properties are not passed to your resolver.

---

## Filtering Properties & Property Sources

`DefaultPropertyFilter` lets you narrow which property sources or property names are inspected before detection/decryption runs:

| Property | Default | Description |
|---|---|---|
| `jasypt.encryptor.property.filter.include-sources` | — | Regex list of property source names to include |
| `jasypt.encryptor.property.filter.exclude-sources` | — | Regex list of property source names to exclude |
| `jasypt.encryptor.property.filter.include-names` | — | Regex list of property names to include |
| `jasypt.encryptor.property.filter.exclude-names` | `(?i)^jasypt[._]encryptor[._].*` | Regex list of property names to exclude |

- Every entry is a Java regular expression that must match the **entire** name (e.g. `^secret\..*`, not `secret`). Invalid patterns fail startup with `PatternSyntaxException`.
- **Setting `exclude-names` replaces the default** (it does not append). Preserve the library's own config exclusion when adding custom patterns:

```properties
jasypt.encryptor.property.filter.exclude-names=(?i)^jasypt[._]encryptor[._].*,^internal\\..*
```

Or define a custom `EncryptablePropertyFilter` bean named `encryptablePropertyFilter` (configurable via `jasypt.encryptor.property.filter-bean`):

```java
@Bean("encryptablePropertyFilter")
public EncryptablePropertyFilter encryptablePropertyFilter() {
    return (source, name) -> name.startsWith("encrypted.");
}
```

---

## Skipping `PropertySource` Classes

To prevent specific `PropertySource` classes from being wrapped or proxied at all:

```properties
jasypt.encryptor.skip-property-sources=org.springframework.boot.env.RandomValuePropertySource,org.springframework.boot.ansi.AnsiPropertySource
```

Spring's `DynamicValuesPropertySource` (used by `@DynamicPropertySource` and `DynamicPropertyRegistrar`) is skipped by default to preserve dynamic supplier semantics.

---

## Proxy vs Wrapper Mode

- **Wrapper mode (`jasypt.encryptor.proxy-property-sources=false`, default):** Decorates property sources with dedicated wrapper subclasses (`PropertySource`, `EnumerablePropertySource`, `MapPropertySource`).
- **Proxy mode (`jasypt.encryptor.proxy-property-sources=true`):** Uses CGLIB proxies around each specific `PropertySource` subclass (automatically falling back to wrappers for `final` and command-line sources). Fully supported on `6.x` including Spring Boot 4.2 web startup and relaxed environment-variable binding.

---

## Early Property-Source Wrapping

If a third-party integration reads encrypted properties from a `BeanDefinitionRegistryPostProcessor` (before Jasypt's normal `BeanFactoryPostProcessor` runs), opt in with:

```properties
jasypt.encryptor.early=true
```

This wraps property sources during Spring Boot environment preparation using the built-in encryptor, detector, filter, and resolver (custom Jasypt beans are not available during this early phase). Keep `false` (default) unless needed.

---

## Cache Invalidation & Runtime Refresh (Spring Cloud / Kubernetes)

Decrypted values are cached per raw value. `RefreshScopeRefreshedEventListener` automatically clears the cache on:
- `org.springframework.cloud.context.scope.refresh.RefreshScopeRefreshedEvent`
- `org.springframework.cloud.context.environment.EnvironmentChangeEvent`
- `org.springframework.boot.web.server.servlet.context.ServletWebServerInitializedEvent`

Register additional refresh trigger events via:

```properties
jasypt.encryptor.refreshed-event-classes=org.springframework.boot.context.event.ApplicationStartedEvent
```

Runtime refresh behaviors (Spring Cloud `/actuator/refresh`, `ContextRefresher`, Spring Cloud Kubernetes ConfigMap/Secret reloads, Nacos):
- **Late-arriving or replaced sources:** Wrapped automatically on the next application event before other listeners read the environment (use a [custom environment](getting-started.md#4-custom-environment-earliest-bootstrap--logback) if sources mutate without publishing an event).
- **Overridden undecryptable values:** If a lower-precedence source contains an `ENC(...)` value encrypted with another profile's key, and a higher-precedence source overrides that property, refresh succeeds without failing on the shadowed value. Unoverridden undecryptable values still fail.
- **Composite property sources:** `CompositePropertySource` and Spring Cloud's `BootstrapPropertySource` are wrapped as encryptable composites that preserve `getPropertySources()`, keeping Spring Cloud Kubernetes change detection intact.

---

## Logging System Reset

Spring Boot initializes logging before `jasypt-spring-boot` wraps property sources, so the library resets and re-initializes the `LoggingSystem` afterward so encrypted properties in logging config are decrypted. If your logging configuration has no encrypted properties and you register custom appenders/filters in an `ApplicationContextInitializer`, disable the reset:

```properties
jasypt.encryptor.reset-logging-system=false
```

> [!NOTE]
> `jasypt.encryptor.*` settings are always read raw (undecrypted) because they configure the encryptor itself. Do not encrypt them or point them to an encrypted placeholder.

---

## GraalVM Native Image / AOT Hints & Security Providers

- **AOT Reflection Hints:** `JasyptRuntimeHints` registers reflection metadata for the built-in salt/IV generators (`com.ulisesbocchio.jasyptspringboot.crypto.*`, `SecureRandom*`, and legacy `org.jasypt.*` generators). Applications using custom generators, providers, or resources may need additional hints.
- **Randomness & JCA Providers:** All built-in salt/IV generators and `AsymmetricCryptography` use lazily initialized `new SecureRandom()` (GraalVM native-image safe, never requesting `SHA1PRNG`). PBE, AES-GCM, and Asymmetric modes all honor `jasypt.encryptor.provider-name` and `jasypt.encryptor.provider-class-name` (e.g., Bouncy Castle, BC-FIPS, or PKCS#11 HSM providers).

---

**Next:** [Build Plugins & Standalone CLI →](tooling.md) | [← Documentation Home](README.md)
