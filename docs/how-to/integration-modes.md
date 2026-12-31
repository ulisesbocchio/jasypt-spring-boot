[← Documentation Index](../README.md) · [Configuration Reference](../reference/configuration-properties.md)

> **Applies to:** `7.0.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/how-to/integration-modes.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** Starter / @EnableEncryptableProperties 1.0.0 · StandardEncryptableEnvironment 2.1.0

# How to Choose a Spring Boot Integration Mode

`jasypt-spring-boot` supports four activation modes depending on how much control you want over Spring's `Environment` lifecycle.

| Mode | Dependency | What Gets Decrypted | When to Use |
|---|---|---|---|
| **1. Starter *(recommended)*** | `jasypt-spring-boot-starter` | Entire Spring `Environment` | 95% of Spring Boot apps — zero annotations |
| **2. `@EnableEncryptableProperties`** | `jasypt-spring-boot` | Entire Spring `Environment` | You want explicit annotation control without auto-configuration |
| **3. `@EncryptablePropertySource`** | `jasypt-spring-boot` | Only the annotated `.properties`/`.yml` files | Legacy/strict apps that only want specific files decrypted |
| **4. `StandardEncryptableEnvironment`** | `jasypt-spring-boot` (or starter) | Entire `Environment` from earliest bootstrap | Encrypted properties read by Logback (`logback-spring.xml`) or before context refresh |

---

## 1. Spring Boot Starter *(Recommended)*

Add `jasypt-spring-boot-starter` (`6.2.1`) — no annotations needed:

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-starter</artifactId>
    <version>6.2.1</version>
</dependency>
```

Encrypted `ENC(...)` values work across `application.yml`, `application.properties`, profile files, `@PropertySource`, environment variables, system properties, command-line arguments, Spring Cloud Config, and Kubernetes ConfigMaps/Secrets.

**Sample:** [`jasypt-spring-boot-demo-simple-starter`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-simple-starter)

---

## 2. `@EnableEncryptableProperties` (Without Starter)

Add the core `jasypt-spring-boot` artifact and annotate a `@Configuration` or `@SpringBootApplication` class:

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot</artifactId>
    <version>6.2.1</version>
</dependency>
```

```java
@SpringBootApplication
@EnableEncryptableProperties
public class MyApplication {
    public static void main(String[] args) {
        SpringApplication.run(MyApplication.class, args);
    }
}
```

**Sample:** [`jasypt-spring-boot-demo`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo)

---

## 3. `@EncryptablePropertySource` (Scoped to Specific Files)

Use `jasypt-spring-boot` without `@EnableEncryptableProperties` to decrypt **only** files declared on `@EncryptablePropertySource` (supports both `.properties` and `.yml`):

```java
@Configuration
@EncryptablePropertySources({
    @EncryptablePropertySource("classpath:encrypted.properties"),
    @EncryptablePropertySource(name = "YamlSecrets", value = "classpath:secrets.yml", ignoreResourceNotFound = true)
})
public class SecretsConfig {}
```

**Sample:** [`jasypt-spring-boot-demo-simple`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-simple)

---

## 4. `StandardEncryptableEnvironment` (Earliest Bootstrap & Logback)

For integrations that read properties before Spring's `BeanFactoryPostProcessor` runs (such as Logback appenders or WAR servlet startup):

```java
public static void main(String[] args) {
    new SpringApplicationBuilder()
        .environment(new StandardEncryptableEnvironment()) // or StandardEncryptableServletEnvironment for web apps
        .sources(MyApplication.class)
        .run(args);
}
```

You can also customize the environment via its builder:

```java
StandardEncryptableEnvironment environment = StandardEncryptableEnvironment.builder()
    .skipPropertySourceClasses(List.of(
        EncryptablePropertySourceConverter.getPropertiesClass(RandomValuePropertySource.class.getName())))
    .build();
```

> **Tip:** To exclude `PropertySource` classes in mode 4, always pass `.skipPropertySourceClasses(...)` on the builder (in addition to `jasypt.encryptor.skip-property-sources` if the starter is also on the classpath), because the custom environment wraps sources before `jasypt.encryptor.skip-property-sources` is applied. If you only need `BeanDefinitionRegistryPostProcessor` timing without replacing the `Environment` class, see [`jasypt.encryptor.early=true`](filtering-and-proxy-mode.md#4-early-property-source-wrapping).

**Samples:** [`jasypt-spring-boot-demo-tomcat-ssl`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-tomcat-ssl) · [`jasypt-spring-boot-demo-simple`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-simple)
