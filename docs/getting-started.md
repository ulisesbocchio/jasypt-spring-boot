# Getting Started

This guide walks through all four ways to integrate `jasypt-spring-boot` into a Spring Boot 4 application, where encrypted properties can live, and how to pass your encryption password safely.

> **Contents**
> - [Integration Modes](#integration-modes)
>   - [1. Spring Boot Starter (Recommended)](#1-spring-boot-starter-recommended)
>   - [2. `@EnableEncryptableProperties` (Without Starter Auto-Configuration)](#2-enableencryptableproperties-without-starter-auto-configuration)
>   - [3. `@EncryptablePropertySource` (Scoped to Specific Files)](#3-encryptablepropertysource-scoped-to-specific-files)
>   - [4. Custom Environment (Earliest Bootstrap & Logback)](#4-custom-environment-earliest-bootstrap--logback)
> - [Where Encrypted Properties Can Live](#where-encrypted-properties-can-live)
> - [Passing the Master Password Safely](#passing-the-master-password-safely)
> - [Running the Demo Apps](#running-the-demo-apps)

---

## Integration Modes

### 1. Spring Boot Starter (Recommended)

If your application uses `@SpringBootApplication` or `@EnableAutoConfiguration`, adding `jasypt-spring-boot-starter` enables transparent decryption across the **entire Spring `Environment`** (application properties/YAML, profile configs, environment variables, system properties, command-line arguments, and Spring Cloud sources).

<details open>
<summary><b>Maven</b></summary>

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-starter</artifactId>
    <version>6.2.0</version>
</dependency>
```

</details>

<details>
<summary><b>Gradle (Groovy / Kotlin)</b></summary>

```groovy
// build.gradle
implementation 'com.github.ulisesbocchio:jasypt-spring-boot-starter:6.2.0'
```

```kotlin
// build.gradle.kts
implementation("com.github.ulisesbocchio:jasypt-spring-boot-starter:6.2.0")
```

</details>

No extra annotations are required.

---

### 2. `@EnableEncryptableProperties` (Without Starter Auto-Configuration)

If you do not use Spring Boot auto-configuration, depend on `jasypt-spring-boot` directly and annotate a `@Configuration` class with `@EnableEncryptableProperties`:

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot</artifactId>
    <version>6.2.0</version>
</dependency>
```

```java
@Configuration
@EnableEncryptableProperties
public class MyApplication {
    // Encryptable properties enabled across the entire Spring Environment
}
```

---

### 3. `@EncryptablePropertySource` (Scoped to Specific Files)

To restrict decryption strictly to specific property files rather than the whole `Environment`, remove `jasypt-spring-boot-starter` (and do not enable `@EnableEncryptableProperties` or a custom encryptable environment), depend on `jasypt-spring-boot` directly, and declare `@EncryptablePropertySource` (supports both `.properties` and `.yml`/`.yaml`):

```java
@Configuration
@EncryptablePropertySource(name = "EncryptedProperties", value = "classpath:encrypted.properties")
public class MyApplication {
}
```

Multiple files can be grouped with `@EncryptablePropertySources`:

```java
@Configuration
@EncryptablePropertySources({
    @EncryptablePropertySource("classpath:encrypted.properties"),
    @EncryptablePropertySource("classpath:encrypted.yml")
})
public class MyApplication {
}
```

---

### 4. Custom Environment (Earliest Bootstrap & Logback)

For integrations that read encrypted properties before Spring's normal `BeanFactoryPostProcessor` phase — such as `<springProperty>` tags in `logback-spring.xml` — supply `StandardEncryptableEnvironment` (or `StandardEncryptableServletEnvironment` for servlet web apps) to `SpringApplicationBuilder`:

```java
new SpringApplicationBuilder()
    .environment(new StandardEncryptableEnvironment())
    .sources(YourApplicationClass.class)
    .run(args);
```

This requires only `jasypt-spring-boot` (no starter needed). Unlike the other modes — where logging initializes once with raw `ENC(...)` and is then reset (see [Logging System Reset](customization.md#logging-system-reset)) — a custom environment decrypts values on the very first logging initialization:

```xml
<!-- logback-spring.xml -->
<springProperty name="user" source="db.user"/>
<springProperty name="password" source="db.password"/>
<appender name="db" class="ch.qos.logback.classic.db.DBAppender">
    <connectionSource class="ch.qos.logback.core.db.DriverManagerConnectionSource">
        <driverClass>org.postgresql.Driver</driverClass>
        <url>jdbc:postgresql://localhost:5432/simple</url>
        <user>${user}</user>
        <password>${password}</password>
    </connectionSource>
</appender>
```

You can also supply a custom encryptor or detector programmatically via the builder:

```java
StandardEncryptableEnvironment environment = StandardEncryptableEnvironment.builder()
    .encryptor(new MyEncryptor())
    .build();
```

`StandardEncryptableEnvironment` and `StandardEncryptableServletEnvironment` automatically bind `jasypt.encryptor.property.prefix`, `jasypt.encryptor.property.suffix`, and filter settings from `application.properties`, `application.yml`, and active profile files, rebinding defaults as property sources change during startup (explicitly supplied detectors/filters are never overwritten).

> [!TIP]
> If you only need decryption during `BeanDefinitionRegistryPostProcessor` execution without replacing the `Environment` class, see [Early Property-Source Wrapping](customization.md#early-property-source-wrapping) (`jasypt.encryptor.early=true`).

---

## Where Encrypted Properties Can Live

With modes 1, 2, and 4, `ENC(...)` values work across eligible `PropertySource`s registered in Spring's `Environment` — including `application.properties`, `application.yml`, profile-specific files, `@PropertySource`, environment variables, system properties, command-line arguments, and Spring Cloud Config / Kubernetes ConfigMaps & Secrets. By default, Spring's `DynamicValuesPropertySource` (`@DynamicPropertySource` and `DynamicPropertyRegistrar`) is skipped, and you can exclude additional sources or property names via `jasypt.encryptor.skip-property-sources` (for starter/annotation-managed wrapping; in mode 4, always pass `.skipPropertySourceClasses(...)` on the builder — with or without the starter — because the custom environment wraps sources earlier and `jasypt.encryptor.skip-property-sources` cannot undo existing wrapping) or `jasypt.encryptor.property.filter.*` (see [Customization](customization.md#filtering-properties--property-sources)):

```properties
# application.properties (or classpath:encrypted.properties)
secret.property=ENC(nrmZtkF7T0kjG/VodDvBw93Ct8EgjCA+)
```

Reading the property through `@Value("${secret.property}")`, `@ConfigurationProperties`, or `environment.getProperty("secret.property")` transparently returns the decrypted value.

With mode 3 (`@EncryptablePropertySource`), only properties declared in the annotated files are decrypted.

---

## Passing the Master Password Safely

> [!CAUTION]
> **Never commit `jasypt.encryptor.password` (or raw private/GCM keys) to source control.** Always inject secrets at runtime via environment variables, a secret manager, or JVM arguments.

### Environment variable (recommended)

Spring Boot's relaxed binding maps `JASYPT_ENCRYPTOR_PASSWORD` directly to `jasypt.encryptor.password`:

```bash
JASYPT_ENCRYPTOR_PASSWORD="your-master-password" java -jar target/my-app.jar
```

Or map a custom environment variable name in `application.yml` / `application.properties`:

```yaml
jasypt:
  encryptor:
    password: ${MY_SECRET_PASSWORD:}
```

> [!NOTE]
> When using Gradle's `processResources` with property expansion, escape `$` as `\$` (or `\\$` in Groovy strings) if the placeholder is inside a filtered resource file.

### System property or command-line argument

```bash
java -Djasypt.encryptor.password="your-master-password" -jar target/my-app.jar
# or
java -jar target/my-app.jar --jasypt.encryptor.password="your-master-password"
```

---

## Running the Demo Apps

The [jasypt-spring-boot-samples](https://github.com/ulisesbocchio/jasypt-spring-boot-samples) repository provides 28 runnable Spring Boot applications demonstrating every feature (starter, custom encryptor, AES-GCM, asymmetric DER/PEM, Spring Cloud Config/Refresh/Kubernetes, Redisson embedded decryption, H2, Tomcat SSL, logging).

For example, build and run [`jasypt-spring-boot-demo-simple-starter`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-simple-starter):

```bash
JASYPT_ENCRYPTOR_PASSWORD=password java -jar target/jasypt-spring-boot-demo-simple-starter-0.1-SNAPSHOT.jar
```

---

**Next:** [Choose an Encryption Mode →](encryption-modes.md) | [← Documentation Home](README.md)
