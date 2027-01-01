# `jasypt-spring-boot-jasypt-compat`

Optional `7.0+` compatibility bridge for applications that still define custom Spring beans implementing the legacy `org.jasypt.encryption.StringEncryptor` interface.

> **Prefer migrating directly when possible:** Most applications do not need this module — simply change your custom bean import from `org.jasypt.encryption.StringEncryptor` to `com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor` so your application has zero runtime dependency on unmaintained `org.jasypt:jasypt:1.9.3`.

## Maven

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-starter</artifactId>
    <version>7.3.0</version>
</dependency>
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-jasypt-compat</artifactId>
    <version>7.3.0</version>
</dependency>
```

## Gradle

```groovy
implementation 'com.github.ulisesbocchio:jasypt-spring-boot-starter:7.3.0'
implementation 'com.github.ulisesbocchio:jasypt-spring-boot-jasypt-compat:7.3.0'
```

## What It Provides

- **Automatic Spring Boot bridging (`JasyptCompatAutoConfiguration`):** Automatically detects legacy `org.jasypt.encryption.StringEncryptor` beans registered under `jasypt.encryptor.bean` (default `jasyptStringEncryptor`) and adapts them transparently with bidirectional exception translation (`EncryptionOperationNotPossibleException <-> EncryptionException`).
- **Explicit adapters (`JasyptCompatAdapters`):** `fromJasypt(...)`, `toJasypt(...)`, `toCryptoSaltGenerator(...)`, and `toCryptoIvGenerator(...)` for manual wiring or non-Boot contexts.
