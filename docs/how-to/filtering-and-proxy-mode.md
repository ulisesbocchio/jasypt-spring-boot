[← Documentation Index](../README.md) · [Configuration Reference](../reference/configuration-properties.md#lifecycle-wrapping--spring-cloud)

> **Applies to:** `7.2.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/how-to/filtering-and-proxy-mode.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** Proxy mode 1.15 · Filter 2.1.0 · skip-property-sources 3.0.1 · early 6.0.0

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

## 4. Early Property-Source Wrapping & Bootstrap ConfigData Binding

If a third-party integration reads encrypted properties inside a `BeanDefinitionRegistryPostProcessor` (before Jasypt's normal `BeanFactoryPostProcessor` runs) or binds bootstrap configuration inside a `ConfigDataLocationResolver` (such as Nacos, Consul, or Vault via `BootstrapRegistry`'s `BindHandler`), enable early mode:

```yaml
jasypt:
  encryptor:
    early: true
```

> Uses the built-in encryptor, detector, filter, and resolver during bootstrap and environment preparation (custom Jasypt beans are not yet available). Keep `false` (default) unless needed. `EarlyEncryptablePropertiesBootstrapRegistryInitializer` registers the early `BindHandler` with `registerIfAbsent`, so user-supplied `BindHandler` registrations always take precedence.
