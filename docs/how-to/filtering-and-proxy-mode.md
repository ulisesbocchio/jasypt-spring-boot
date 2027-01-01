[← Documentation Index](../README.md) · [Configuration Reference](../reference/configuration-properties.md#lifecycle-wrapping--spring-cloud)

> **Applies to:** `7.2.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/how-to/filtering-and-proxy-mode.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** Proxy mode 1.15 · Filter 2.1.0 · skip-property-sources 3.0.1 · early 6.0.0 *(ConfigData bootstrap binding 7.3.0)*

# How to Filter Properties, Skip Sources, Use Proxy Mode & Early Wrapping

Control which properties and `PropertySource`s are inspected, preserve concrete `PropertySource` classes, or wrap sources earlier during startup.

---

## 1. Filter by Property Name or Source Name

All filter patterns are full-match Java regular expressions (invalid regexes fail fast with `PatternSyntaxException`):

```yaml
jasypt:
  encryptor:
    property:
      filter:
        include-names:
          - ^app\.secrets\..*
        exclude-names:
          # Setting exclude-names replaces the default — keep the jasypt.encryptor exclusion!
          - (?i)^jasypt[._]encryptor[._].*
          - ^internal\..*
```

Or define a custom `EncryptablePropertyFilter` bean named `encryptablePropertyFilter`:

```java
@Bean("encryptablePropertyFilter")
public EncryptablePropertyFilter encryptablePropertyFilter() {
    return (source, name) -> name.startsWith("encrypted.");
}
```

> Prefer `filter.exclude-sources` / `exclude-names` over `skip-property-sources` when you want exclusions enforced even through `${...}` placeholder indirection.

**Samples:** [`jasypt-spring-boot-demo-custom-resolver-bean`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-custom-resolver-bean) · [`jasypt-spring-boot-demo-indirect-password`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-indirect-password)

---

## 2. Skip Entire `PropertySource` Classes

Prevent specific `PropertySource` classes from being wrapped or proxied at all (`DynamicValuesPropertySource` is always skipped by default):

```yaml
jasypt:
  encryptor:
    skip-property-sources:
      - org.springframework.boot.env.RandomValuePropertySource
      - org.springframework.boot.ansi.AnsiPropertySource
```

---

## 3. Preserve Concrete `PropertySource` Classes (`proxy-property-sources`)

By default, property sources are wrapped in wrapper classes. If a framework inspects concrete `PropertySource` types, enable CGLIB proxy mode:

```yaml
jasypt:
  encryptor:
    proxy-property-sources: true
```

Final classes and command-line sources automatically fall back to wrappers.

**Sample:** [`jasypt-spring-boot-demo-web`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-web) (`SampleWebApplicationProxyPropertySourcesTest`)

---

## 4. Early Property-Source Wrapping & Bootstrap `ConfigData` Binding (`early=true`)

### Why Early Mode Exists (Spring Boot 4 Startup Order)

During Spring Boot 4 startup, property sources are read across four distinct stages:

1. **`BootstrapRegistryInitializer`** — initializes `BootstrapContext` before the `Environment` exists.
2. **`ConfigDataEnvironmentPostProcessor`** (`HIGHEST_PRECEDENCE + 10`) — processes `spring.config.import` and invokes `ConfigDataLocationResolver`s (such as Alibaba Nacos, Spring Cloud Consul, or custom resolvers). Resolvers that explicitly opt in by retrieving the `BindHandler` registered by Jasypt (`EarlyEncryptablePropertiesBindHandler`, or a custom `BindHandler` delegating to it) from `BootstrapContext` and passing it to `context.getBinder().bind(...)` decrypt `ENC(...)` values during `ConfigData` loading. Resolvers that do not pass the registered `BindHandler` (for example, Spring Cloud Vault's `VaultConfigLocationResolver`) are not decrypted during Stage 2.
3. **`EarlyEncryptablePropertySourcesEnvironmentPostProcessor`** (`HIGHEST_PRECEDENCE + 100`) — wraps loaded `PropertySource`s during environment preparation (for integrations reading properties inside a `BeanDefinitionRegistryPostProcessor`).
4. **Standard `BeanFactoryPostProcessor`** *(default)* — wraps `PropertySource`s once the `ApplicationContext` is created and custom `StringEncryptor` beans are available.

When an external config client binds credentials during Stage 2 (`ConfigData` loading) or reads properties in Stage 3 (`BeanDefinitionRegistryPostProcessor`), Stage 4 hasn't run yet. Enabling `jasypt.encryptor.early=true` activates **both** Stage 2 (`EarlyEncryptablePropertiesBindHandler`) and Stage 3 (`EarlyEncryptablePropertySourcesEnvironmentPostProcessor`).

### Enabling Early Mode

```yaml
spring:
  config:
    import: optional:nacos:app.yml   # or consul:, or any ConfigDataLocationResolver that passes BootstrapContext's BindHandler

jasypt:
  encryptor:
    early: true                      # supports placeholders (${ENABLE_EARLY:true}) and Boolean aliases (on/yes)
    password: ${JASYPT_ENCRYPTOR_PASSWORD}   # or JSB3 suite / gcm-secret-key / keys.<kid>.* key ring

# Vendor bootstrap properties are decrypted when the ConfigDataLocationResolver retrieves
# Jasypt's registered BindHandler (EarlyEncryptablePropertiesBindHandler) from BootstrapContext
# and passes it to context.getBinder().bind(...):
vendor:
  config:
    password: ENC(...)               # String value
    port: ENC(...)                   # Typed Integer / Duration / custom converters also decrypt cleanly
    timeout: ENC(...)
    dsn: "redis://user:ENC(...)@localhost:6379"  # works when jasypt.encryptor.property.decrypt-embedded=true
```

### What `EarlyEncryptablePropertiesBindHandler` Supports

- **Source precedence & live refresh:** Preserves exact Spring Boot property-source precedence (including root-source precedence when binding indexed lists/maps) and automatically refreshes if new `ConfigData` sources arrive or mutable sources change mid-bootstrap.
- **Typed conversion recovery:** Decrypts `ENC(...)` values bound to `String`, `Integer`, `Duration`, `char[]`, `Path`, and both strict and permissive custom Spring `Converter`s using the original `Binder`'s `BindConverter`.
- **Full filter & alias parity:** Always excludes `jasypt.encryptor.*`, honors `jasypt.encryptor.property.filter.*` (matching original camelCase and `SYSTEM_ENV` property names), respects `jasypt.encryptor.skip-property-sources` (with placeholder resolution), preserves exclusions across `${...}` aliases, supports `jasypt.encryptor.property.decrypt-embedded` (unescaping literal `${...}` without expanding it), and skips already-wrapped `EncryptablePropertySource`s.
- **Live key rings in `ConfigData`:** Supports `jasypt.encryptor.keys.<kid>.*` and `active-key-id` even from map-backed `ConfigurationPropertySource`s.

### Custom `ConfigDataLocationResolver` Contract

`EarlyEncryptablePropertiesBootstrapRegistryInitializer` (auto-registered via `META-INF/spring.factories`) calls `registry.registerIfAbsent(BindHandler.class, ...)` so any user-supplied `BindHandler` registration always takes precedence. Vendor or custom `ConfigDataLocationResolver`s explicitly opt in by retrieving the registered `BindHandler` from `BootstrapContext` and passing it to `context.getBinder()`:

```java
BindHandler handler = context.getBootstrapContext().isRegistered(BindHandler.class)
        ? context.getBootstrapContext().get(BindHandler.class)
        : BindHandler.DEFAULT;
VendorProps props = context.getBinder()
        .bind("vendor.config", Bindable.of(VendorProps.class), handler)
        .orElseGet(VendorProps::new);
```

### Caveats & Limitations

- **Built-in Jasypt components only during bootstrap:** Because `ConfigData` loading runs before the `ApplicationContext` exists, `early=true` uses the built-in encryptor (default `AES-256-GCM`, `JSB\x03` suites, `keys.<kid>.*` key rings, RSA, raw GCM, or PBE), detector, filter, and resolver. Custom `@Bean` `StringEncryptor`s — including the optional Cloud KMS / Vault Transit starters — are created later in the `ApplicationContext` and are **not** active during `ConfigData` bootstrap.
- **Keep `false` unless needed:** Leave `jasypt.encryptor.early=false` (the default) for normal applications that do not decrypt properties inside `ConfigDataLocationResolver` or `BeanDefinitionRegistryPostProcessor`.
- **Deep dive:** For the complete Spring Boot 4 startup timeline, every Spring SPI class registered/extended by `jasypt-spring-boot`, and why `EarlyEncryptablePropertiesBindHandler` is structured the way it is, see [Architecture, Spring Lifecycle & Security Tradeoffs](../explanation/architecture-and-security.md).
