# jasypt-spring-boot
**[Jasypt](http://www.jasypt.org)** integration for Spring Boot 4

## Requirements

| jasypt-spring-boot | Spring Boot | Java |
|--------------------|-------------|------|
| 6.x | 4.0, 4.1 and 4.2 (built against 4.2.0 and Spring Cloud 2026.0.0) | 17, 21 and 25 |
| 5.0.x | 4.0, 4.1 and 4.2 (built against 4.2.0 and Spring Cloud 2026.0.0) | 17, 21 and 25 |
| 4.0.x | 3.5 | 17 or later |

Versions 5.x and 6.x require Spring Boot 4: use the 4.0.x line on Spring Boot 3.5. Coming from 4.x, first read
[Upgrading from 4.x to 5.0.0](#upgrading-from-4x-to-500), then
[Upgrading from 5.0.x to 6.0.0](#upgrading-from-50x-to-600) for the changed encryption defaults.

[![Java CI](https://github.com/ulisesbocchio/jasypt-spring-boot/actions/workflows/maven.yml/badge.svg?branch=master)](https://github.com/ulisesbocchio/jasypt-spring-boot/actions/workflows/maven.yml?query=branch%3Amaster)
[![Gitter](https://badges.gitter.im/Join%20Chat.svg)](https://gitter.im/ulisesbocchio/jasypt-spring-boot?utm_source=badge&utm_medium=badge&utm_campaign=pr-badge)
[![Maven Central](https://img.shields.io/maven-central/v/com.github.ulisesbocchio/jasypt-spring-boot-starter.svg)](https://central.sonatype.com/artifact/com.github.ulisesbocchio/jasypt-spring-boot-starter)
[![GitHub release](https://img.shields.io/github/release/ulisesbocchio/jasypt-spring-boot.svg)](https://github.com/ulisesbocchio/jasypt-spring-boot/releases)
[![Github All Releases](https://img.shields.io/github/downloads/ulisesbocchio/jasypt-spring-boot/total.svg)](https://github.com/ulisesbocchio/jasypt-spring-boot/releases)
[![MIT License](https://img.shields.io/badge/license-MIT-blue.svg?style=flat)](https://github.com/ulisesbocchio/jasypt-spring-boot/blob/master/LICENSE)
[![volkswagen status](https://auchenberg.github.io/volkswagen/volkswargen_ci.svg?v=1)](https://github.com/ulisesbocchio/jasypt-spring-boot)

[![Paypal](https://www.paypalobjects.com/en_US/i/btn/btn_donateCC_LG.gif)](https://www.paypal.com/cgi-bin/webscr?cmd=_s-xclick&hosted_button_id=9J2V5HJT8AZF8)

[!["Buy Me A Coffee"](https://www.buymeacoffee.com/assets/img/custom_images/yellow_img.png)](https://www.buymeacoffee.com/ulisesbd)

Jasypt Spring Boot provides Encryption support for property sources in Spring Boot Applications.<br/>
There are 3 ways to integrate `jasypt-spring-boot` in your project:

- Simply adding the starter jar `jasypt-spring-boot-starter` to your classpath if using `@SpringBootApplication` or `@EnableAutoConfiguration` will enable encryptable properties across the entire Spring Environment
- Adding `jasypt-spring-boot` to your classpath and adding `@EnableEncryptableProperties` to your main Configuration class to enable encryptable properties across the entire Spring Environment
- Adding `jasypt-spring-boot` to your classpath and declaring individual encryptable property sources with `@EncryptablePropertySource`
## What's new?
### Go to [Releases](https://github.com/ulisesbocchio/jasypt-spring-boot/releases)

### 6.0.0 highlights

- Stronger password-derived key defaults and a versioned password-based AES-GCM format with stored, authenticated
  salt and iteration metadata. Read the migration instructions before upgrading existing ciphertext.
- Custom encryptor injection and early bean wiring fixes; custom environment prefix/suffix rebinding and working proxy mode.
- Runtime refresh wrapping, including composite property-source discovery for Spring Cloud Kubernetes.
- Configurable asymmetric cipher transformations and opt-in RSA-wrapped AES-GCM encryption for long values.
- Platform-default `SecureRandom` salt/IV generators, multiline Base64 key-file handling, and custom AES-GCM providers.
- Opt-in early property-source wrapping, runtime reflection hints, and a Maven plaintext Base64 marker for delimiter-containing values.
- Maven plugin conversion logs omit plaintext values; decrypt goals still deliberately print plaintext.

## Upgrading from 4.x to 5.0.0

Artifact coordinates, annotations, property names, property defaults and the encryption defaults are the same as in 4.x:
values encrypted with 4.x are read by 5.0.0 without re-encrypting. What changes:

### 1. Spring Boot 4.0 or later is required

Move the application to Spring Boot 4 first (see the
[Spring Boot 4.0 Migration Guide](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide)), then
set the version of `jasypt-spring-boot-starter`, `jasypt-spring-boot` and `jasypt-maven-plugin` to `5.0.0`. An application
on Spring Boot 3 fails at startup with 5.0.0 (`NoClassDefFoundError: org/springframework/boot/env/PropertySourceInfo`) and
stays on the 4.0.x line. Java 17 remains the minimum.

### 2. Values from `@DynamicPropertySource` and `DynamicPropertyRegistrar` are not decrypted

4.x decrypted an `ENC(...)` value registered through `@DynamicPropertySource` or a `DynamicPropertyRegistrar`. 5.0.0 leaves
Spring's `DynamicValuesPropertySource` alone, so that Spring's handling of dynamic properties keeps working, and such a value
reaches the application as the `ENC(...)` text. In a test that relied on this, either register the decrypted value (decrypt
it in the supplier), or put the encrypted value somewhere else, for instance in the `properties` attribute of
`@SpringBootTest`, in `@TestPropertySource` or in a test configuration file, where it is decrypted as before.

### 3. A property that refers to itself fails with Spring's error

Reading a property whose value contains a placeholder for itself, such as `AA=${AA}`, or `${name:#{default}}` used as the
value of `name`, fails with Spring's `Circular placeholder reference` (`PlaceholderResolutionException`), the same as without
this library. 4.x ended in a `StackOverflowError`. Give the default a different property name or set the value from another
source.

### 4. Maven plugin

- `encrypt`, `decrypt`, `reencrypt` and `upgrade` read and write the file in the project's `project.build.sourceEncoding`,
  and in UTF-8 if the project sets none. 4.x used the default encoding of the JVM. If your files are in another encoding and
  the project does not declare it, pass `-Djasypt.plugin.encoding=<encoding>`; the goal fails without writing anything when the
  file is not valid in the encoding it is read with.
- `spring.main.*` and `logging.*` settings in the project's configuration files are not applied to the goals anymore.
- A goal that changes nothing does not rewrite the file.

### 5. If your code uses the library's classes

- `EncryptablePropertySource` also extends Spring Boot's `PropertySourceInfo`. Both methods have defaults, so an
  implementation of your own compiles unchanged.
- The constructors of `DefaultPropertyResolver` throw `NullPointerException` (4.x: `IllegalArgumentException`) for a null
  encryptor or detector, and no longer accept a null `Environment`.
- `Singleton` may call its supplier more than once when several threads make the first call at the same time; one result is
  kept. A null supplier is rejected in the constructor.
- In the Maven plugin, `EncryptionService.decryptValue` throws `IllegalStateException` for a value it cannot decrypt, with
  the original exception as its cause.

### New in 5.0.0, nothing to do

- `jasypt.encryptor.reset-logging-system`, see [Logging system reset](#logging-system-reset).
- Java 25 is supported.
- A bean that re-installs `SLF4JBridgeHandler` to get `java.util.logging` output back after startup is no longer needed.

## Upgrading from 5.0.x to 6.0.0

Version 6.0.0 changes the defaults for password-based encryption to address
[CVE-2026-9370](https://nvd.nist.gov/vuln/detail/CVE-2026-9370). This is a breaking change: values encrypted by
5.0.x remain readable only when the old settings are selected or while they are migrated with the Maven plugin.
Values encrypted with a key or with asymmetric encryption are unchanged.

Set the versions of `jasypt-spring-boot-starter`, `jasypt-spring-boot` and `jasypt-maven-plugin` to `6.0.0`, then
run the upgrade goal with `-Djasypt.plugin.old.major-version=5` for files encrypted with 5.0.x defaults:

```bash
mvn jasypt:upgrade -Djasypt.plugin.old.major-version=5 -Djasypt.encryptor.password="the password"
# OR
mvn jasypt:upgrade -Djasypt.plugin.old.major-version=5 -Djasypt.encryptor.gcm-secret-key-password="the password"
```

See [Upgrading encrypted values to 6.0](#upgrading-encrypted-values-to-60) for the temporary compatibility settings
and the migration details.

## What to do First?
Use one of the following 3 methods (briefly explained above):

1. Simply add the starter jar dependency to your project if your Spring Boot application uses `@SpringBootApplication` or `@EnableAutoConfiguration` and encryptable properties will be enabled across the entire Spring Environment (This means any system property, environment property, command line argument, application.properties, application-*.properties, yaml properties, and any other property sources can contain encrypted properties):

	```xml
    <dependency>
            <groupId>com.github.ulisesbocchio</groupId>
            <artifactId>jasypt-spring-boot-starter</artifactId>
            <version>6.1.4</version>
    </dependency>
	```
2. IF you don't use `@SpringBootApplication` or `@EnableAutoConfiguration` Auto Configuration annotations then add this dependency to your project:
	
	```xml
    <dependency>
            <groupId>com.github.ulisesbocchio</groupId>
            <artifactId>jasypt-spring-boot</artifactId>
            <version>6.1.4</version>
    </dependency>
	```

	And then add `@EnableEncryptableProperties` to you Configuration class. For instance:

	```java
    @Configuration
    @EnableEncryptableProperties
    public class MyApplication {
        ...
    }
	```
 And encryptable properties will be enabled across the entire Spring Environment (This means any system property, environment property, command line argument, application.properties, yaml properties, and any other custom property sources can contain encrypted properties)

3. IF you don't use `@SpringBootApplication` or `@EnableAutoConfiguration` Auto Configuration annotations and you don't want to enable encryptable properties across the entire Spring Environment, there's a third option. First add the following dependency to your project:
	
	```xml
    <dependency>
            <groupId>com.github.ulisesbocchio</groupId>
            <artifactId>jasypt-spring-boot</artifactId>
            <version>6.1.4</version>
    </dependency>
	```
	And then add as many `@EncryptablePropertySource` annotations as you want in your Configuration files. Just like you do with Spring's `@PropertySource` annotation. For instance:
	
	```java
	@Configuration
	@EncryptablePropertySource(name = "EncryptedProperties", value = "classpath:encrypted.properties")
	public class MyApplication {
		...
	}
	```
Conveniently, there's also a `@EncryptablePropertySources` annotation that one could use to group annotations of type `@EncryptablePropertySource` like this:

```java
	@Configuration
	@EncryptablePropertySources({@EncryptablePropertySource("classpath:encrypted.properties"),
	                             @EncryptablePropertySource("classpath:encrypted2.properties")})
	public class MyApplication {
		...
	}
```

Also, note that as of version 1.8, `@EncryptablePropertySource` supports YAML files
	
## Custom Environment
As of version ~~1.7~~ 1.15, a 4th method of enabling encryptable properties exists for some special cases. A custom `ConfigurableEnvironment` class is provided: ~~`EncryptableEnvironment`~~ `StandardEncryptableEnvironment` and `StandardEncryptableServletEnvironment` that can be used with `SpringApplicationBuilder` to define the custom environment this way:

```java
new SpringApplicationBuilder()
    .environment(new StandardEncryptableEnvironment())
    .sources(YourApplicationClass.class).run(args);

```

This method would only require using a dependency for `jasypt-spring-boot`. No starter jar dependency is required. This method is useful for early access of encrypted properties on bootstrap. While not required in most scenarios could be useful when customizing Spring Boot's init behavior or integrating with certain capabilities that are configured very early, such as Logging configuration. For a concrete example, this is the only method with which Spring Properties replacement in `logback-spring.xml` files, using the `springProperty` tag, sees the decrypted value from the first time the logging system is initialized. With the other methods the logging system is first initialized with the encrypted text (`ENC(...)`) and gets the decrypted value when it is initialized again, see [Logging system reset](#logging-system-reset). For instance:

```xml
<springProperty name="user" source="db.user"/>
<springProperty name="password" source="db.password"/>
<appender name="db" class="ch.qos.logback.classic.db.DBAppender">
    <connectionSource
        class="ch.qos.logback.core.db.DriverManagerConnectionSource">
        <driverClass>org.postgresql.Driver</driverClass>
        <url>jdbc:postgresql://localhost:5432/simple</url>
        <user>${user}</user>
        <password>${password}</password>
    </connectionSource>
</appender>
```

This mechanism could be used for instance (as shown) to initialize Database Logging Appender that require sensitive credentials to be passed.
Alternatively, if a custom `StringEncryptor` is needed to be provided, a static builder method is provided `StandardEncryptableEnvironment#builder` for customization (other customizations are possible):

```java
StandardEncryptableEnvironment
    .builder()
    .encryptor(new MyEncryptor())
    .build()
```

`StandardEncryptableEnvironment` and `StandardEncryptableServletEnvironment` also read
`jasypt.encryptor.property.prefix`, `jasypt.encryptor.property.suffix` and the property-filter settings from
`application.properties`, `application.yml` and active-profile configuration files. The defaults are rebound as
property sources are added, removed or replaced during startup; an explicitly supplied detector or filter is not replaced.

## How everything Works?

This will trigger some configuration to be loaded that basically does 2 things:

1. It registers a Spring post processor that decorates all PropertySource objects contained in the Spring Environment so they are "encryption aware" and detect when properties are encrypted following jasypt's property convention.
2. It defines a default `StringEncryptor` that can be configured through regular properties, system properties, or command line arguments.

## Where do I put my encrypted properties?
When using METHODS 1 and 2 you can define encrypted properties in any of the PropertySource contained in the Environment. For instance, using the @PropertySource annotation:

```java
    @SpringBootApplication
    @EnableEncryptableProperties
    @PropertySource(name="EncryptedProperties", value = "classpath:encrypted.properties")
    public class MyApplication {
        ...
    }
```
And your encrypted.properties file would look something like this:

```properties
	secret.property=ENC(nrmZtkF7T0kjG/VodDvBw93Ct8EgjCA+)
```
Now when you do `environment.getProperty("secret.property")` or use `@Value("${secret.property}")` what you get is the decrypted version of `secret.property`.<br/>
When using METHOD 3 (`@EncryptablePropertySource`) then you can access the encrypted properties the same way, the only difference is that you must put the properties in the resource that was declared within the `@EncryptablePropertySource` annotation so that the properties can be decrypted properly.

## Password-based Encryption Configuration
Jasypt uses an `StringEncryptor` to decrypt properties. For all 3 methods, if no custom `StringEncryptor` (see the [Custom Encryptor](#customEncryptor) section for details) is found in the Spring Context, one is created automatically that can be configured through the following properties (System, properties file, command line arguments, environment variable, etc.):

<table border="1">
      <tr>
          <td>Key</td><td>Required</td><td>Default Value</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.password</td><td><b>True</b></td><td> - </td>
      </tr>
      <tr>
          <td>jasypt.encryptor.algorithm</td><td>False</td><td>PBEWITHHMACSHA512ANDAES_256</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.key-obtention-iterations</td><td>False</td><td>210000 (600000 if the algorithm is not based on HMAC-SHA512)</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.pool-size</td><td>False</td><td>1</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.provider-name</td><td>False</td><td>null</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.provider-class-name</td><td>False</td><td>null</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.salt-generator-classname</td><td>False</td><td>com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.iv-generator-classname</td><td>False</td><td>com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.string-output-type</td><td>False</td><td>base64</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.proxy-property-sources</td><td>False</td><td>false</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.skip-property-sources</td><td>False</td><td>empty list</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.reset-logging-system</td><td>False</td><td>true</td>
      </tr>
  </table>

The only property required is the encryption password, the rest could be left to use default values. While all this properties could be declared in a properties file, the encryptor password should not be stored in a property file, it should rather be passed as system property, command line argument, or environment variable and as far as its name is `jasypt.encryptor.password` it'll work.<br/>

`jasypt.encryptor.key-obtention-iterations` is the number of hashing iterations used to turn the password into the encryption key. Since version 6.0.0 the default follows the [OWASP recommendations for PBKDF2](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html#pbkdf2): 210,000 for algorithms based on HMAC-SHA512, such as the default `PBEWITHHMACSHA512ANDAES_256`, and 600,000 for any other algorithm. Earlier versions defaulted to 1,000, see [Upgrading encrypted values to 6.0](#upgrading-encrypted-values-to-60) if you have values encrypted by them.<br/>
The iterations are what makes guessing the password expensive, and they cost the application the same: with this type of encryption the key is derived again for every value that is decrypted, which took about 0.2 seconds per encrypted property in our measurements. Each property is decrypted once and then cached. If that is too slow for the number of encrypted properties you have, use [AES 256-GCM Encryption](#aes-256-gcm-encryption), which derives the key once for all the values that were encrypted together, or with a key instead of a password, which derives nothing.<br/>

The default algorithm, `PBEWITHHMACSHA512ANDAES_256`, is AES-256 in CBC mode with PKCS#5 padding, and it is not authenticated: nothing in an encrypted value says whether it was decrypted with the right key. A wrong password (or a wrong number of iterations) is noticed only because the padding of the result is usually invalid, and about 1 time in 256 it is valid by chance. The property then resolves to meaningless text instead of failing. In our measurements with freshly encrypted values, 806 of 200,000 decryptions with a wrong password returned text instead of an error. A value that was altered is not reliably rejected either. This is a property of the algorithm, the same in earlier versions. If a wrong password or an altered value must always be rejected, use [AES 256-GCM Encryption](#aes-256-gcm-encryption), which is authenticated.<br/>

With `provider-name` and `provider-class-name` left at `null` the JVM picks the security provider, which is `SunJCE` for the default algorithm.

`proxy-property-sources`, `skip-property-sources` and `reset-logging-system` control integration rather than cryptography.
`skip-property-sources` is described in [Filter out `PropertySource` classes from being introspected](#filter-out-propertysource-classes-from-being-introspected),
`reset-logging-system` in [Logging system reset](#logging-system-reset), and the additional `early` setting in
[Early property-source wrapping](#early-property-source-wrapping). Every property is listed in the
[Configuration properties reference](#configuration-properties-reference).

`jasypt.encryptor.proxy-property-sources` tells `jasypt-spring-boot` how property values are intercepted for decryption. The default value, `false`, uses custom wrapper implementations of `PropertySource`, `EnumerablePropertySource`, and `MapPropertySource`. With `true` the interception mechanism uses CGLib proxies on each specific `PropertySource` implementation.

Proxy mode is supported in 6.0.0, including Spring Boot 4.2 web startup and
relaxed environment-variable binding. On released 5.0.0, keep the default: proxy mode fails at startup with
`IllegalArgumentException: object is not an instance of declaring class` when Spring Boot reads the proxied property sources.

## <a name="early-property-source-wrapping"></a>Early property-source wrapping

Most applications should use the default lifecycle. If an integration reads encrypted values from a
`BeanDefinitionRegistryPostProcessor`, before the normal Jasypt `BeanFactoryPostProcessor` runs, opt in with:

```properties
jasypt.encryptor.early=true
```

This wraps the property sources during Spring Boot environment preparation, before bean definition post-processors run.
The early phase uses the built-in encryptor, detector, filter, and resolver; custom Jasypt beans cannot be relied on there.
Use this only for integrations that require the earlier lifecycle, and keep `false` (the default) otherwise.

## <a name="customEncryptor"></a>Use you own Custom Encryptor
For custom configuration of the encryptor and the source of the encryptor password you can always define your own StringEncryptor bean in your Spring Context, and the default encryptor will be ignored. For instance:

```java
    @Bean("jasyptStringEncryptor")
    public StringEncryptor stringEncryptor() {
        PooledPBEStringEncryptor encryptor = new PooledPBEStringEncryptor();
        SimpleStringPBEConfig config = new SimpleStringPBEConfig();
        config.setPassword("password");
        config.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
        config.setKeyObtentionIterations("210000");
        config.setPoolSize("1");
        config.setProviderName("SunJCE");
        config.setSaltGeneratorClassName("org.jasypt.salt.RandomSaltGenerator");
        config.setIvGeneratorClassName("org.jasypt.iv.RandomIvGenerator");
        config.setStringOutputType("base64");
        encryptor.setConfig(config);
        return encryptor;
    }
```
Notice that the bean name is required, as `jasypt-spring-boot` detects custom String Encyptors by name as of version `1.5`. The default bean name is:

``` jasyptStringEncryptor ```

But one can also override this by defining property:

``` jasypt.encryptor.bean ```

So for instance, if you define `jasypt.encryptor.bean=encryptorBean` then you would define your custom encryptor with that name:

```java
    @Bean("encryptorBean")
    public StringEncryptor stringEncryptor() {
        ...
    }
```

The custom encryptor can also be a component, and it can take its settings through constructor, field or method injection:

```java
    @Component("jasyptStringEncryptor")
    public class MyEncryptor implements StringEncryptor {

        public MyEncryptor(@Value("${jasypt.encryptor.password}") String password) {
            ...
        }
        ...
    }
```

Things to know about a custom encryptor bean:

* When you inject a `StringEncryptor` by type you get your own bean. The `StringEncryptor` that `jasypt-spring-boot` defines, named `lazyJasyptStringEncryptor`, is a fallback bean (`@Fallback`): it is injected by type only when the application defines no `StringEncryptor` of its own, and it can always be injected with `@Qualifier("lazyJasyptStringEncryptor")`. The same goes for custom `EncryptablePropertyDetector`, `EncryptablePropertyResolver` and `EncryptablePropertyFilter` beans.
* The bean is created the first time an encrypted property is read, and that can be very early: when the logging configuration has an encrypted property, or when an environment variable holds an encrypted value, it happens before Spring has registered its bean post-processors. `@Autowired`, `@Value`, `@PostConstruct` and `@ConfigurationProperties` work for the bean and for the beans it depends on even then, but anything else that relies on a bean post-processor, such as AOP proxies, may not be applied to them.
* Nothing the bean needs in order to be created can depend on an encrypted property, since decrypting it requires the bean. If you keep encrypted values in environment variables, give the encryptor its settings with `@Value` or read them from the `Environment` rather than from a `@ConfigurationProperties` bean: binding configuration properties reads every environment variable. The startup error tells you when this is the problem.
* The default detector and filter re-read their `jasypt.encryptor.property.*` settings whenever top-level property sources are added, removed or replaced, so a configuration-center source that arrives after startup's first plain property reads still takes effect. Changes nested inside an existing `CompositePropertySource` do not trigger a re-read; replace the top-level source instead. The default encryptor reads its settings once, at its first use, from the sources present then; changing the password or algorithm after that requires a restart. The custom bean-name settings (`jasypt.encryptor.bean` and the detector/filter/resolver bean names) are read when the lazy beans are created, so their sources must be present by bean creation.
* To build the bean from the same `jasypt.encryptor.*` settings the default encryptor uses, call `JasyptEncryptorConfigurationProperties.bindConfigProps(environment)` with the injected `ConfigurableEnvironment` and pass the result to `StringEncryptorBuilder`. That helper binds from an unwrapped copy of the property sources, so it never decrypts `ENC(...)` values while binding and is safe even when the bean defers its creation to the first decryption. Do not bind with `Binder.get(environment)` directly: Boot copies the whole system-environment map while binding, which decrypts every encrypted environment variable and recurses into the encryptor being created (a `StackOverflowError` when creation is deferred to first use).

## Custom Property Detector, Prefix, Suffix and/or Resolver

As of `jasypt-spring-boot-1.10` there are new extensions points. `EncryptablePropertySource` now uses `EncryptablePropertyResolver` to resolve all properties:

```java
public interface EncryptablePropertyResolver {
    String resolvePropertyValue(String value);
}
```

Implementations of this interface are responsible of both **detecting** and **decrypting** properties. The default implementation, `DefaultPropertyResolver` uses the before mentioned
`StringEncryptor` and a new `EncryptablePropertyDetector`.

### Provide a Custom `EncryptablePropertyDetector`

You can override the default implementation by providing a Bean of type `EncryptablePropertyDetector` with name `encryptablePropertyDetector` or if you wanna provide
your own bean name, override property `jasypt.encryptor.property.detector-bean` and specify the name you wanna give the bean. When providing this, you'll be responsible for
detecting encrypted properties.
Example:

```java
private static class MyEncryptablePropertyDetector implements EncryptablePropertyDetector {
    @Override
    public boolean isEncrypted(String value) {
        if (value != null) {
            return value.startsWith("ENC@");
        }
        return false;
    }

    @Override
    public String unwrapEncryptedValue(String value) {
        return value.substring("ENC@".length());
    }
}
```

```java
@Bean(name = "encryptablePropertyDetector")
    public EncryptablePropertyDetector encryptablePropertyDetector() {
        return new MyEncryptablePropertyDetector();
    }
```

### Provide a Custom Encrypted Property `prefix` and `suffix`

If all you want to do is to have different prefix/suffix for encrypted properties, you can keep using all the default implementations
and just override the following properties in `application.properties` (or `application.yml`):

```YAML
jasypt:
  encryptor:
    property:
      prefix: "ENC@["
      suffix: "]"
```

### Decrypting Encrypted Fragments Inside Larger Values

By default, `jasypt-spring-boot` decrypts a property only when its entire trimmed value is wrapped with the configured
prefix and suffix (for example, `ENC(...)`). Some integrations—such as Redisson's `spring.redis.redisson.config`—accept
an embedded YAML, JSON, or connection string as a single property value. To decrypt one or more encrypted fragments
embedded inside larger single-line or multi-line property values while preserving surrounding text and line breaks,
opt in with:

```YAML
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

Behavior and constraints when `jasypt.encryptor.property.decrypt-embedded=true`:

* Whole-value properties (`ENC(...)`) continue to decrypt as before.
* Each fragment starts at the configured `prefix` and ends at the first matching `suffix`, supporting multiple fragments
  within a single-line or multi-line value.
* Requires the default delimiter-based detector (`DefaultPropertyDetector`) with a non-empty `prefix` and a non-empty
  `suffix`. Enabling `decrypt-embedded` with a custom `EncryptablePropertyDetector` bean or an empty `prefix`/`suffix`
  fails with an `IllegalStateException`.
* Unterminated fragments (missing closing suffix), empty fragments (`ENC()`), or fragments that fail decryption throw a
  `DecryptionException` rather than silently returning ciphertext.
* If an application also has properties containing literal text that resembles `ENC(...)`, either exclude those property
  names with [Using Filters](#using-filters) (keeping the default `(?i)^jasypt[._]encryptor[._].*` exclusion) or choose
  custom `prefix`/`suffix` delimiters that do not collide with literal text.
* Filter exclusions (`jasypt.encryptor.property.filter.*` or a custom `EncryptablePropertyFilter`) are also respected
  when another property references an excluded property via `${...}` placeholders (for example `${excluded.note}` or
  `${excluded.note:ENC(...)}`). Note that `jasypt.encryptor.skip-property-sources` bypasses property-source wrapping
  entirely, so properties from skipped sources are indistinguishable from unwrapped sources when referenced by placeholder;
  prefer `jasypt.encryptor.property.filter.exclude-sources` or `exclude-names` when you want exclusions enforced across
  placeholder references.
* Spring placeholder syntax inside values (`${key:default}`, nested braces such as JSON defaults `${k:{"p":"ENC(...)"}}`,
  custom `}` suffixes like `${k:ENC{...}}`, escaped prefixes `\${...}`, and escaped separators `\:` in keys) follows
  Spring's placeholder parsing rules, with a maximum placeholder nesting depth of 32 for expressions containing encrypted
  fragments.
* To prevent second-order placeholder expansion or injection when a decrypted secret itself contains `${...}`, embedded
  mode escapes complete `${...}` tokens in decrypted output using Spring's default placeholder escape character (`\`,
  controlled by `spring.placeholder.escapeCharacter.default`). Standard Spring lookups (`Environment.getProperty`,
  `@Value`, and `@ConfigurationProperties`) unescape these back to the exact literal secret while still resolving
  placeholders outside `ENC(...)`. Direct callers that bypass Spring's placeholder resolution (such as reading a wrapped
  `PropertySource` or `DefaultPropertyResolver` directly) will observe the escaped `\${...}` form; if Spring placeholder
  escaping is disabled (`spring.placeholder.escapeCharacter.default=`), decrypted plaintext is returned unescaped.

### Provide a Custom `EncryptablePropertyResolver`

You can override the default implementation by providing a Bean of type `EncryptablePropertyResolver` with name `encryptablePropertyResolver` or if you wanna provide
your own bean name, override property `jasypt.encryptor.property.resolver-bean` and specify the name you wanna give the bean. When providing this, you'll be responsible for
detecting and decrypting encrypted properties.
Example:

```java
    class MyEncryptablePropertyResolver implements EncryptablePropertyResolver {
    
    
        private final PooledPBEStringEncryptor encryptor;
    
        public MyEncryptablePropertyResolver(char[] password) {
            this.encryptor = new PooledPBEStringEncryptor();
            SimpleStringPBEConfig config = new SimpleStringPBEConfig();
            config.setPasswordCharArray(password);
            config.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
            config.setKeyObtentionIterations("210000");
            config.setPoolSize(1);
            config.setProviderName("SunJCE");
            config.setSaltGeneratorClassName("org.jasypt.salt.RandomSaltGenerator");
            config.setIvGeneratorClassName("org.jasypt.iv.RandomIvGenerator");
            config.setStringOutputType("base64");
            encryptor.setConfig(config);
        }
    
        @Override
        public String resolvePropertyValue(String value) {
            if (value != null && value.startsWith("{cipher}")) {
                return encryptor.decrypt(value.substring("{cipher}".length()));
            }
            return value;
        }
    }
```

```java
@Bean(name="encryptablePropertyResolver")
    EncryptablePropertyResolver encryptablePropertyResolver(@Value("${jasypt.encryptor.password}") String password) {
        return new MyEncryptablePropertyResolver(password.toCharArray());
    }
```

The resolver bean above takes the password from `jasypt.encryptor.password`. The default filter leaves the library's own
configuration out of decryption, avoiding a lookup through the resolver while that resolver is being created. If you override
`exclude-names`, keep this exclusion when your custom resolver depends on these properties (see [Using Filters](#using-filters)):

```properties
jasypt.encryptor.property.filter.exclude-names=(?i)^jasypt[._]encryptor[._].*
```

Notice that by overriding `EncryptablePropertyResolver`, any other configuration or overrides you may have for prefixes, suffixes, 
`EncryptablePropertyDetector` and `StringEncryptor` will stop working since the Default resolver is what uses them. You'd have to
wire all that stuff yourself. Fortunately, you don't have to override this bean in most cases, the previous options should suffice.

But as you can see in the implementation, the detection and decryption of the encrypted properties are internal to `MyEncryptablePropertyResolver`

## Using Filters

`jasypt-spring-boot:2.1.0` introduces a new feature to specify property filters. The filter is part of the `EncryptablePropertyResolver` API
and allows you to determine which properties or property sources to contemplate for decryption. This is, before even examining the actual
property value to search for, or try to, decrypt it.

### DefaultPropertyFilter properties

By default, the `DefaultPropertyResolver` uses `DefaultPropertyFilter`, which allows you to specify the following string pattern lists:

* jasypt.encryptor.property.filter.include-sources: Specify the property sources name patterns to be included for decryption
* jasypt.encryptor.property.filter.exclude-sources: Specify the property sources name patterns to be EXCLUDED for decryption
* jasypt.encryptor.property.filter.include-names: Specify the property name patterns to be included for decryption
* jasypt.encryptor.property.filter.exclude-names: Specify the property name patterns to be EXCLUDED for decryption

Each entry is a Java regular expression that has to match the **whole** property name or property source name: `^secret\..*`
selects every property that starts with `secret.`, while `secret` only selects a property named exactly `secret`. A property
is examined when neither its name nor the name of its source matches an exclude pattern and, if include patterns are set,
one of the two names matches an include pattern. An invalid expression makes the application fail at startup with a
`PatternSyntaxException`.

The default value of `exclude-names` is the single pattern `(?i)^jasypt[._]encryptor[._].*`. It excludes the library's own
configuration, including dotted names such as `jasypt.encryptor.password` and environment-variable names such as
`JASYPT_ENCRYPTOR_PASSWORD`. Setting `exclude-names` replaces this default; it does not append to it. To retain the exclusion
while adding another pattern, use (in a `.properties` file, where a backslash is written twice):

```properties
jasypt.encryptor.property.filter.exclude-names=(?i)^jasypt[._]encryptor[._].*,^internal\\..*
```

### Provide a custom `EncryptablePropertyFilter`

You can override the default implementation by providing a Bean of type `EncryptablePropertyFilter` with name `encryptablePropertyFilter` or if you wanna provide
your own bean name, override property `jasypt.encryptor.property.filter-bean` and specify the name you wanna give the bean. When providing this, you'll be responsible for
detecting properties and/or property sources you want to contemplate for decryption.
Example:

```java
    class MyEncryptablePropertyFilter implements EncryptablePropertyFilter {
    
        public boolean shouldInclude(PropertySource<?> source, String name) {
            return name.startsWith("encrypted.");
        }
    }
```

```java
@Bean(name="encryptablePropertyFilter")
    EncryptablePropertyFilter encryptablePropertyFilter() {
        return new MyEncryptablePropertyFilter();
    }
```

Notice that for this mechanism to work, you should not provide a custom `EncryptablePropertyResolver` and use the default
resolver instead. If you provide custom resolver, you are responsible for the entire process of detecting and decrypting
properties.

## Filter out `PropertySource` classes from being introspected
Define a comma-separated list of fully-qualified class names to be skipped from introspection. This classes will not be
wrapped/proxied by this plugin and thereby properties contained in them won't be supported encryption/decryption:

```properties
jasypt.encryptor.skip-property-sources=org.springframework.boot.env.RandomValuePropertySource,org.springframework.boot.ansi.AnsiPropertySource
```

Spring's `DynamicValuesPropertySource`, used by `@DynamicPropertySource` and `DynamicPropertyRegistrar`, is skipped by default.
This preserves Spring's dynamic property registration and supplier evaluation; values from this source are not decrypted.

## Encryptable Properties cache refresh
Encrypted properties are cached within your application and in certain scenarios, like when using externalized configuration
from a config server the properties need to be refreshed when they changed. For this `jasypt-spring-boot` registers a
`RefreshScopeRefreshedEventListener` that listens to the following events by default to clear the encrypted properties cache:
```java
public static final List<String> EVENT_CLASS_NAMES = Arrays.asList(
            "org.springframework.cloud.context.scope.refresh.RefreshScopeRefreshedEvent",
            "org.springframework.cloud.context.environment.EnvironmentChangeEvent",
            "org.springframework.boot.web.server.servlet.context.ServletWebServerInitializedEvent"
    );
```
A class that is not on the class path is ignored. The first two events belong to Spring Cloud; the third is
Spring Boot 4's servlet web-server initialization event.

Should you need to register extra events that you would like to trigger an encrypted cache invalidation you can add them
using the following property (separate by comma if more than one needed):
```properties
jasypt.encryptor.refreshed-event-classes=org.springframework.boot.context.event.ApplicationStartedEvent
```

## Refreshing configuration at runtime
Encrypted properties keep working when the configuration of a running application changes: a Spring Cloud refresh
(`/actuator/refresh`, `ContextRefresher`), a ConfigMap or Secret reloaded by Spring Cloud
Kubernetes, a configuration client such as Nacos that replaces its property source when the configuration changes.

**Property sources added or replaced after startup.** With the starter or `@EnableEncryptableProperties`, a property source
that is added to the environment after startup, or that replaces one that was already encryptable, is made encryptable on
the next application event, before any other listener of that event reads the environment. Whoever changes the
configuration publishes such an event for the rest of the application to pick the change up (Spring Cloud's
`EnvironmentChangeEvent`, Nacos' `NacosConfigReceivedEvent`), so beans that are rebound or refreshed get decrypted values.
A standard Spring environment does not tell when its property sources change, so between the change and the event the new
property source returns the values as they are stored. If your application reads properties from other threads at that
moment, or nothing publishes an event after the change, use the [custom environment](#custom-environment), which makes
property sources encryptable at the moment they are added. Applications that only use `@EncryptablePropertySource` are not
affected: only the annotated files are encryptable, before and after a refresh.

**Overridden values that cannot be decrypted.** To find out what a refresh changed, Spring Cloud reads every property of
every property source, including the ones the application never sees because a property source of higher precedence has a
property of the same name. That is the case when a profile has its own `jasypt.encryptor.password` and overrides encrypted
properties of `application.yml`: the values in `application.yml` cannot be decrypted with the profile's password. Such a
value is returned as it is stored instead of failing the refresh. A value that cannot be decrypted and that no other
property source overrides still fails, as it does when the application reads it. A custom `EncryptablePropertyResolver`
gets the same behaviour without doing anything; it can override `isOverridden(PropertySource, String)` to decide otherwise.

The list of changed keys that Spring Cloud reports for a refresh (the response of `/actuator/refresh`, the keys of the
`EnvironmentChangeEvent`) also names the encrypted properties of the configuration files it loaded again, whether their
values changed or not: it compares the decrypted values from before the refresh with the stored values after it.

**Property sources made of other property sources.** A `CompositePropertySource`, and Spring Cloud's
`BootstrapPropertySource`, are replaced by an encryptable property source that is a `CompositePropertySource` itself and
still gives access to the original property sources through `getPropertySources()`. Libraries that look for their own
property sources in the environment keep finding them; Spring Cloud Kubernetes detects changed ConfigMaps and Secrets that
way. The composite decrypts; the property sources inside it return the values as they are stored.

## Logging system reset
Spring Boot initializes logging before `jasypt-spring-boot` makes the property sources encryptable. So that encrypted
properties used in the logging configuration get decrypted, `jasypt-spring-boot` resets the logging system and lets Spring
Boot initialize it again once the property sources are wrapped. Anything an application added to the logging system before
the application context is refreshed (appenders or filters added from an `ApplicationContextInitializer`, for instance) is
discarded by that reset. If your logging configuration uses no encrypted properties you can switch the reset off:
```properties
jasypt.encryptor.reset-logging-system=false
```
`jasypt.encryptor.*` settings are read raw, without decryption, since they are needed to build the encryptor itself:
do not encrypt them, and do not set them through a placeholder that references an encrypted property
(`jasypt.encryptor.reset-logging-system=${some.encrypted.flag}` will not resolve to the decrypted value).

## Maven Plugin

A Maven plugin is provided with a number of helpful utilities.

To use the plugin, just add the following to your pom.xml:

```xml
<build>
  <plugins>
    <plugin>
      <groupId>com.github.ulisesbocchio</groupId>
      <artifactId>jasypt-maven-plugin</artifactId>
      <version>6.1.4</version>
    </plugin>
  </plugins>
</build>
```

When using this plugin, the easiest way to provide your encryption password is via a system property i.e.
-Djasypt.encryptor.password="the password".

By default, the plugin will consider encryption configuration in standard Spring boot configuration files under
./src/main/resources. You can also use system properties or environment variables to supply this configuration.

Keep in mind that the rest of your application code and resources are not available to the plugin because Maven plugins
do not share a classpath with projects. If your application provides encryption configuration via a StringEncryptor
bean then this will not be picked up.

In general, it is recommended to just rely on the secure default configuration.

### Standalone CLI

For environments without Maven, the `jasypt-cli` module produces an executable `-exec` jar with the same Spring Boot
encryption configuration and placeholder behavior as the plugin. The following example uses the 6.1.4 release;
before modifying a file, check that your installed CLI's `--help` lists `--password-env`:

```bash
java -jar jasypt-cli-6.1.4-exec.jar --help
java -jar jasypt-cli-6.1.4-exec.jar encrypt \
  --file ./config/application.properties \
  --password-env JASYPT_ENCRYPTOR_PASSWORD
```

The CLI supports `encrypt`, `decrypt`, `encrypt-value`, `decrypt-value`, `reencrypt`, and `upgrade`. File encryption
updates the file in place; file decryption prints the decrypted content without changing the file. Use `--config` to
load a Spring configuration location, `--algorithm` and `--password` for direct encryptor settings, and `--encoding`
for a non-UTF-8 file. For a password that is not exposed in the process command line, set it through a protected
environment or secret manager and name that variable with `--password-env`. `reencrypt` also accepts
`--old-password-env` for its previous password. Each environment-variable option is mutually exclusive with its
matching legacy password option (`--password` or `--old-password`); those existing options remain supported.
An explicitly selected `--password-env` or `--password` value takes precedence over Spring configuration, system
properties, and other environment variables. Spring placeholders in legacy `--password` values are resolved against the
loaded configuration before the override is applied; unresolved placeholders are rejected.
Environment variables can still be inherited or inspected according to the operating system's process controls.

`encrypt` encrypts only `DEC(...)` values; it does not re-encrypt existing `ENC(...)` values. Before an in-place
operation, ensure the selected password and settings match both the existing ciphertext and the receiving application.
Otherwise the file can contain values requiring different passwords. For a password rotation, back up the file and use
`reencrypt` with the effective old password and settings, then verify the result with the receiving application.

**Important:** `--password-env` and `--old-password-env` use the environment value literally, including `${...}`.
An ordinary Spring application may resolve `${...}` in its environment-supplied password while binding configuration,
so its effective password can differ and it may be unable to decrypt CLI ciphertext. Avoid placeholder syntax in
these passwords, or verify interoperability with the actual application before modifying files. Keep a backup before
using an in-place operation. For `reencrypt`, `--old-password-env` must contain the **effective password used to
create the existing ciphertext**, which may be the expanded value rather than the original environment string.

Run the CLI with `--help` for the complete option list. A configuration file can also provide
the current password.

### Gradle Plugin

The `jasypt-gradle-plugin` provides Gradle equivalents for the standalone CLI and Maven plugin:

```groovy
pluginManagement {
    repositories {
        mavenCentral()
    }
}

plugins {
    id 'com.github.ulisesbocchio.jasypt' version '6.1.4'
}

jasypt {
    password = providers.environmentVariable('JASYPT_ENCRYPTOR_PASSWORD')
    file = layout.projectDirectory.file('src/main/resources/application.properties')
}
```

It registers `jasyptEncrypt`, `jasyptDecrypt`, `jasyptEncryptValue`, `jasyptDecryptValue`, `jasyptReencrypt`, and
`jasyptUpgrade`. See the [Gradle plugin README](jasypt-gradle-plugin/README.md) for the full configuration and
legacy `buildscript` application form.

### Encryption

To encrypt a single value run:

```bash
mvn jasypt:encrypt-value -Djasypt.encryptor.password="the password" -Djasypt.plugin.value="theValueYouWantToEncrypt"
```

To encrypt placeholders in `src/main/resources/application.properties`, simply wrap any string with `DEC(...)`.
For example:

```properties
sensitive.password=DEC(secret value)
regular.property=example
```

Then run:

```bash
mvn jasypt:encrypt -Djasypt.encryptor.password="the password"
```

Which would edit that file in place resulting in:

```properties
sensitive.password=ENC(encrypted)
regular.property=example
```

The file name and location can be customised.

A placeholder ends at the first `)`. For a value containing `)`, use another prefix and suffix
(`-Djasypt.plugin.decrypt.prefix`, `-Djasypt.plugin.decrypt.suffix`) or a UTF-8 Base64 plaintext marker:
`DEC(base64:YWFhKWJiYg==)` encrypts `aaa)bbb`. Base64 is encoding, not protection; protect the plaintext file.
These options, the file encoding
(`-Djasypt.plugin.encoding`, UTF-8 unless the project says otherwise) and more options are described in the
[plugin's README](jasypt-maven-plugin/README.md).

### Decryption

To decrypt a single value run:

```bash
mvn jasypt:decrypt-value -Djasypt.encryptor.password="the password" -Djasypt.plugin.value="DbG1GppXOsFa2G69PnmADvQFI3esceEhJYbaEIKCcEO5C85JEqGAhfcjFMGnoRFf"
```

To decrypt placeholders in `src/main/resources/application.properties`, simply wrap any string with `ENC(...)`. For
example:

```properties
sensitive.password=ENC(encrypted)
regular.property=example
```

This can be decrypted as follows:

```bash
mvn jasypt:decrypt -Djasypt.encryptor.password="the password"
```

Which would output the decrypted contents to the screen:

```properties
sensitive.password=DEC(decrypted)
regular.property=example
```

Note that outputting to the screen, rather than editing the file in place, is designed to reduce
accidental committing of decrypted values to version control. When decrypting, you most likely
just want to check what value has been encrypted, rather than wanting to permanently decrypt that
value.

### Re-encryption
Changing the configuration for existing encrypted properties is slightly awkward using the encrypt/decrypt goals. You
must run the decrypt goal using the old configuration, then copy the decrypted output back into the original file, then
run the encrypt goal with the new configuration.

The re-encrypt goal simplifies this by re-encrypting a file in place. 2 sets of configuration must be provided. The
new configuration is supplied in the same way as you would configure the other maven goals. The old configuration
is supplied via system properties prefixed with "jasypt.plugin.old" instead of "jasypt.encryptor".

For example, to re-encrypt application.properties that was previously encrypted with the password OLD and then
encrypt with the new password NEW:

```bash
mvn jasypt:reencrypt -Djasypt.plugin.old.password=OLD -Djasypt.encryptor.password=NEW
```

*Note: All old configuration must be passed as system properties. Environment variables and Spring Boot configuration
files are not supported.*

### Upgrade
Sometimes the default encryption configuration might change between versions of jasypt-spring-boot. You can
automatically upgrade your encrypted properties to the new defaults with the upgrade goal. This will decrypt your
application.properties file using the old default configuration and re-encrypt using the new default configuration.

```bash
mvn jasypt:upgrade -Djasypt.encryptor.password=EXAMPLE
```

You can also pass the system property `-Djasypt.plugin.old.major-version` to specify the version you are upgrading from.
This will always default to the last major version where the configuration changed:

<table border="1">
      <tr>
          <td>jasypt.plugin.old.major-version</td><td>Old defaults that are assumed</td>
      </tr>
      <tr>
          <td>5 (default), 4 or 3</td><td>The rest of your current configuration, with 1000 key obtention iterations unless <code>jasypt.encryptor.key-obtention-iterations</code> is set, and for AES-GCM with a password the format written before 6.0.0. See <a href="#upgrading-encrypted-values-to-60">Upgrading encrypted values to 6.0</a></td>
      </tr>
      <tr>
          <td>2</td><td><code>PBEWithMD5AndDES</code>, 1000 key obtention iterations, no IV generator. This was the 2.x default</td>
      </tr>
  </table>

### Load
You can also decrypt a properties file and load all of its properties into memory and make them accessible to Maven. This is useful when you want to make encrypted properties available to other Maven plugins.

You can chain the goals of the later plugins directly after this one. For example, with flyway:

```bash
mvn jasypt:load flyway:migrate -Djasypt.encryptor.password="the password"
```

You can also specify a prefix for each property with `-Djasypt.plugin.keyPrefix=example.`. This
helps to avoid potential clashes with other Maven properties.

### Changing the file path

For all the above utilities, the path of the file you are encrypting/decrypting defaults to
`file:src/main/resources/application.properties`.

This can be changed using the `-Djasypt.plugin.path` system property.

You can encrypt a file in your test resources directory:

```bash
mvn jasypt:encrypt -Djasypt.plugin.path="file:src/test/resources/application.properties" -Djasypt.encryptor.password="the password"
```

Or with a different name:

```bash
mvn jasypt:encrypt -Djasypt.plugin.path="file:src/main/resources/flyway.properties" -Djasypt.encryptor.password="the password"
```

Or with a different file type (the plugin supports any plain text file format including YAML):

```bash
mvn jasypt:encrypt -Djasypt.plugin.path="file:src/main/resources/application.yaml" -Djasypt.encryptor.password="the password"
```

**Note that the load goal only supports .property files**

### Spring profiles and other spring config
You can override any spring config you support in your application when running the plugin, for instance selecting a given spring profile:
 
```bash
mvn jasypt:encrypt -Dspring.profiles.active=cloud -Djasypt.encryptor.password="the password" 
```

The configuration is read from `./src/main/resources/`; set `-Dspring.config.location` to read it from somewhere else.
`spring.main.*` and `logging.*` settings found there are for your application and are not applied to the plugin.
### Multi-module maven projects
To encrypt/decrypt properties in multi-module projects disable recursion with `-N` or `--non-recursive` on the maven command:
```bash
mvn jasypt:upgrade -Djasypt.plugin.path=file:server/src/test/resources/application-test.properties  -Djasypt.encryptor.password=supersecret -N
```

## Asymmetric Encryption
`jasypt-spring-boot:2.1.1` introduces a new feature to encrypt/decrypt properties using asymmetric encryption with a pair of private/public keys
in DER or PEM formats.

For long values, set `jasypt.encryptor.asymmetric-hybrid=true`: a fresh AES-128 key encrypts the value with
AES-GCM and is wrapped with RSA using `asymmetric-algorithm`. Decryption recognizes the hybrid envelope automatically
and also reads existing raw-RSA values. Both sides must use the same RSA transformation. The default remains raw RSA;
the hybrid option is not a change to the AES-256-GCM mode described below.

### Config Properties

The following are the configuration properties you can use to config asymmetric decryption of properties;

<table border="1">
      <tr>
          <td>Key</td><td>Default Value</td><td>Description</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.private-key-string</td><td>null</td><td> private key for decryption in String format</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.private-key-location</td><td>null</td><td>location of the private key for decryption in spring resource format</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.private-key-format</td><td>DER</td><td>Format of the private key. DER or PEM</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.public-key-string</td><td>null</td><td>public key for encryption in String format</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.public-key-location</td><td>null</td><td>location of the public key for encryption in spring resource format</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.public-key-format</td><td>DER</td><td>Format of the public key. DER or PEM</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.asymmetric-algorithm</td><td>RSA</td><td>JCA cipher transformation, for example RSA/ECB/PKCS1Padding or RSA/ECB/OAEPWithSHA-256AndMGF1Padding</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.asymmetric-hybrid</td><td>false</td><td>Use a versioned RSA-wrapped AES-GCM format for long values</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.asymmetric-strict-hybrid</td><td>false</td><td>Opt-in (6.1.4+): reject raw-RSA payloads when hybrid mode is enabled, and reject hybrid envelopes when disabled</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.asymmetric-hybrid-authenticated</td><td>false</td><td>Opt-in (6.1.4+): write v2 hybrid envelopes with an AES-256 DEK and GCM AAD over the envelope header and wrapped key (decryption always accepts both v1 and v2)</td>
      </tr>
      <tr>
          <td>jasypt.encryptor.asymmetric-min-key-bits</td><td>0</td><td>Opt-in (6.1.4+): minimum RSA key modulus size in bits (for example 2048); 0 disables validation in 6.x</td>
      </tr>
  </table>
  
  You should either use `private-key-string` or `private-key-location`, the String format takes precedence if set.
  To specify a private key in DER format with `private-key-string`, please encode the key bytes to `base64`.
  Starting in `6.1.4`, `private-key-location` and `public-key-location` accept local `classpath:` and `file:` Spring
  resource locations (filesystem keys require `file:/path`, `file:///path`, or `file:relative/path`, as bare paths
  resolve on the classpath) and reject remote/nested URL schemes (`http:`, `https:`, `ftp:`, `jar:`) as well as
  remote-host `file://host/...` URLs.
  The private key is enough to decrypt; the public key properties are only needed to encrypt, for instance with the
  [Maven Plugin](#maven-plugin). Spring Boot's relaxed binding also accepts the camel case form of these names
  (`privateKeyString`), which the samples below use.

  For new asymmetric deployments on `6.1.4+`, the recommended opt-in hardening configuration (and planned 7.0 default
  direction) is `asymmetric-algorithm=RSA/ECB/OAEPWithSHA-256AndMGF1Padding`, `asymmetric-hybrid=true`,
  `asymmetric-strict-hybrid=true`, `asymmetric-hybrid-authenticated=true`, and `asymmetric-min-key-bits=2048`. The 6.x
  defaults remain unchanged for backwards compatibility with existing ciphertext.
  
  __Note__ that `jasypt.encryptor.password` still takes precedences for PBE encryption over the asymmetric config.

### Sample config

#### DER key as string
```yaml
jasypt:
    encryptor:
      privateKeyString: MIIEvAIBADANBgkqhkiG9w0BAQEFAASCBKYwggSiAgEAAoIBAQCtB/IYK8E52CYMZTpyIY9U0HqMewyKnRvSo6s+9VNIn/HSh9+MoBGiADa2MaPKvetS3CD3CgwGq/+LIQ1HQYGchRrSORizOcIp7KBx+Wc1riatV/tcpcuFLC1j6QJ7d2I+T7RA98Sx8X39orqlYFQVysTw/aTawX/yajx0UlTW3rNAY+ykeQ0CBHowtTxKM9nGcxLoQbvbYx1iG9JgAqye7TYejOpviOH+BpD8To2S8zcOSojIhixEfayay0gURv0IKJN2LP86wkpAuAbL+mohUq1qLeWdTEBrIRXjlnrWs1M66w0l/6JwaFnGOqEB6haMzE4JWZULYYpr2yKyoGCRAgMBAAECggEAQxURhs1v3D0wgx27ywO3zeoFmPEbq6G9Z6yMd5wk7cMUvcpvoNVuAKCUlY4pMjDvSvCM1znN78g/CnGF9FoxJb106Iu6R8HcxOQ4T/ehS+54kDvL999PSBIYhuOPUs62B/Jer9FfMJ2veuXb9sGh19EFCWlMwILEV/dX+MDyo1qQaNzbzyyyaXP8XDBRDsvPL6fPxL4r6YHywfcPdBfTc71/cEPksG8ts6um8uAVYbLIDYcsWopjVZY/nUwsz49xBCyRcyPnlEUJedyF8HANfVEO2zlSyRshn/F+rrjD6aKBV/yVWfTEyTSxZrBPl4I4Tv89EG5CwuuGaSagxfQpAQKBgQDXEe7FqXSaGk9xzuPazXy8okCX5pT6545EmqTP7/JtkMSBHh/xw8GPp+JfrEJEAJJl/ISbdsOAbU+9KAXuPmkicFKbodBtBa46wprGBQ8XkR4JQoBFj1SJf7Gj9ozmDycozO2Oy8a1QXKhHUPkbPQ0+w3efwoYdfE67ZodpFNhswKBgQDN9eaYrEL7YyD7951WiK0joq0BVBLK3rwO5+4g9IEEQjhP8jSo1DP+zS495t5ruuuuPsIeodA79jI8Ty+lpYqqCGJTE6muqLMJDiy7KlMpe0NZjXrdSh6edywSz3YMX1eAP5U31pLk0itMDTf2idGcZfrtxTLrpRffumowdJ5qqwKBgF+XZ+JRHDN2aEM0atAQr1WEZGNfqG4Qx4o0lfaaNs1+H+knw5kIohrAyvwtK1LgUjGkWChlVCXb8CoqBODMupwFAqKL/IDImpUhc/t5uiiGZqxE85B3UWK/7+vppNyIdaZL13a1mf9sNI/p2whHaQ+3WoW/P3R5z5uaifqM1EbDAoGAN584JnUnJcLwrnuBx1PkBmKxfFFbPeSHPzNNsSK3ERJdKOINbKbaX+7DlT4bRVbWvVj/jcw/c2Ia0QTFpmOdnivjefIuehffOgvU8rsMeIBsgOvfiZGx0TP3+CCFDfRVqjIBt3HAfAFyZfiP64nuzOERslL2XINafjZW5T0pZz8CgYAJ3UbEMbKdvIuK+uTl54R1Vt6FO9T5bgtHR4luPKoBv1ttvSC6BlalgxA0Ts/AQ9tCsUK2JxisUcVgMjxBVvG0lfq/EHpL0Wmn59SHvNwtHU2qx3Ne6M0nQtneCCfR78OcnqQ7+L+3YCMqYGJHNFSard+dewfKoPnWw0WyGFEWCg==

```

#### DER key as a resource location
```yaml
jasypt:
    encryptor:
      privateKeyLocation: classpath:private_key.der

```

#### PEM key as string
```yaml
jasypt:
    encryptor:
      privateKeyFormat: PEM
      privateKeyString: |-
          -----BEGIN PRIVATE KEY-----
          MIIEvAIBADANBgkqhkiG9w0BAQEFAASCBKYwggSiAgEAAoIBAQCtB/IYK8E52CYM
          ZTpyIY9U0HqMewyKnRvSo6s+9VNIn/HSh9+MoBGiADa2MaPKvetS3CD3CgwGq/+L
          IQ1HQYGchRrSORizOcIp7KBx+Wc1riatV/tcpcuFLC1j6QJ7d2I+T7RA98Sx8X39
          orqlYFQVysTw/aTawX/yajx0UlTW3rNAY+ykeQ0CBHowtTxKM9nGcxLoQbvbYx1i
          G9JgAqye7TYejOpviOH+BpD8To2S8zcOSojIhixEfayay0gURv0IKJN2LP86wkpA
          uAbL+mohUq1qLeWdTEBrIRXjlnrWs1M66w0l/6JwaFnGOqEB6haMzE4JWZULYYpr
          2yKyoGCRAgMBAAECggEAQxURhs1v3D0wgx27ywO3zeoFmPEbq6G9Z6yMd5wk7cMU
          vcpvoNVuAKCUlY4pMjDvSvCM1znN78g/CnGF9FoxJb106Iu6R8HcxOQ4T/ehS+54
          kDvL999PSBIYhuOPUs62B/Jer9FfMJ2veuXb9sGh19EFCWlMwILEV/dX+MDyo1qQ
          aNzbzyyyaXP8XDBRDsvPL6fPxL4r6YHywfcPdBfTc71/cEPksG8ts6um8uAVYbLI
          DYcsWopjVZY/nUwsz49xBCyRcyPnlEUJedyF8HANfVEO2zlSyRshn/F+rrjD6aKB
          V/yVWfTEyTSxZrBPl4I4Tv89EG5CwuuGaSagxfQpAQKBgQDXEe7FqXSaGk9xzuPa
          zXy8okCX5pT6545EmqTP7/JtkMSBHh/xw8GPp+JfrEJEAJJl/ISbdsOAbU+9KAXu
          PmkicFKbodBtBa46wprGBQ8XkR4JQoBFj1SJf7Gj9ozmDycozO2Oy8a1QXKhHUPk
          bPQ0+w3efwoYdfE67ZodpFNhswKBgQDN9eaYrEL7YyD7951WiK0joq0BVBLK3rwO
          5+4g9IEEQjhP8jSo1DP+zS495t5ruuuuPsIeodA79jI8Ty+lpYqqCGJTE6muqLMJ
          Diy7KlMpe0NZjXrdSh6edywSz3YMX1eAP5U31pLk0itMDTf2idGcZfrtxTLrpRff
          umowdJ5qqwKBgF+XZ+JRHDN2aEM0atAQr1WEZGNfqG4Qx4o0lfaaNs1+H+knw5kI
          ohrAyvwtK1LgUjGkWChlVCXb8CoqBODMupwFAqKL/IDImpUhc/t5uiiGZqxE85B3
          UWK/7+vppNyIdaZL13a1mf9sNI/p2whHaQ+3WoW/P3R5z5uaifqM1EbDAoGAN584
          JnUnJcLwrnuBx1PkBmKxfFFbPeSHPzNNsSK3ERJdKOINbKbaX+7DlT4bRVbWvVj/
          jcw/c2Ia0QTFpmOdnivjefIuehffOgvU8rsMeIBsgOvfiZGx0TP3+CCFDfRVqjIB
          t3HAfAFyZfiP64nuzOERslL2XINafjZW5T0pZz8CgYAJ3UbEMbKdvIuK+uTl54R1
          Vt6FO9T5bgtHR4luPKoBv1ttvSC6BlalgxA0Ts/AQ9tCsUK2JxisUcVgMjxBVvG0
          lfq/EHpL0Wmn59SHvNwtHU2qx3Ne6M0nQtneCCfR78OcnqQ7+L+3YCMqYGJHNFSa
          rd+dewfKoPnWw0WyGFEWCg==
          -----END PRIVATE KEY-----

```

#### PEM key as a resource location
```yaml
jasypt:
    encryptor:
      privateKeyFormat: PEM
      privateKeyLocation: classpath:private_key.pem

```

### Encrypting properties

You can encrypt properties with the public key using the [Maven Plugin](#maven-plugin), by passing
`jasypt.encryptor.public-key-string` or `jasypt.encryptor.public-key-location` (and `jasypt.encryptor.public-key-format`)
instead of a password, or with the following code snippet:

#### DER Format

```java
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor;
import org.jasypt.encryption.StringEncryptor;

public class PropertyEncryptor {
    public static void main(String[] args) {
        SimpleAsymmetricConfig config = new SimpleAsymmetricConfig();
        config.setPublicKey("MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEArQfyGCvBOdgmDGU6ciGPVNB6jHsMip0b0qOrPvVTSJ/x0offjKARogA2tjGjyr3rUtwg9woMBqv/iyENR0GBnIUa0jkYsznCKeygcflnNa4mrVf7XKXLhSwtY+kCe3diPk+0QPfEsfF9/aK6pWBUFcrE8P2k2sF/8mo8dFJU1t6zQGPspHkNAgR6MLU8SjPZxnMS6EG722MdYhvSYAKsnu02Hozqb4jh/gaQ/E6NkvM3DkqIyIYsRH2smstIFEb9CCiTdiz/OsJKQLgGy/pqIVKtai3lnUxAayEV45Z61rNTOusNJf+icGhZxjqhAeoWjMxOCVmVC2GKa9sisqBgkQIDAQAB");
        StringEncryptor encryptor = new SimpleAsymmetricStringEncryptor(config);
        String message = "chupacabras";
        String encrypted = encryptor.encrypt(message);
        System.out.printf("Encrypted message %s\n", encrypted);
    }
}
```

#### PEM Format

```java
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor;
import org.jasypt.encryption.StringEncryptor;
import static com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography.KeyFormat.PEM;

public class PropertyEncryptor {
    public static void main(String[] args) {
        SimpleAsymmetricConfig config = new SimpleAsymmetricConfig();
        config.setKeyFormat(PEM);
        config.setPublicKey("-----BEGIN PUBLIC KEY-----\n" +
                "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEArQfyGCvBOdgmDGU6ciGP\n" +
                "VNB6jHsMip0b0qOrPvVTSJ/x0offjKARogA2tjGjyr3rUtwg9woMBqv/iyENR0GB\n" +
                "nIUa0jkYsznCKeygcflnNa4mrVf7XKXLhSwtY+kCe3diPk+0QPfEsfF9/aK6pWBU\n" +
                "FcrE8P2k2sF/8mo8dFJU1t6zQGPspHkNAgR6MLU8SjPZxnMS6EG722MdYhvSYAKs\n" +
                "nu02Hozqb4jh/gaQ/E6NkvM3DkqIyIYsRH2smstIFEb9CCiTdiz/OsJKQLgGy/pq\n" +
                "IVKtai3lnUxAayEV45Z61rNTOusNJf+icGhZxjqhAeoWjMxOCVmVC2GKa9sisqBg\n" +
                "kQIDAQAB\n" +
                "-----END PUBLIC KEY-----\n");
        StringEncryptor encryptor = new SimpleAsymmetricStringEncryptor(config);
        String message = "chupacabras";
        String encrypted = encryptor.encrypt(message);
        System.out.printf("Encrypted message %s\n", encrypted);
    }
}
```
## AES 256-GCM Encryption
As of version 3.0.5, AES 256-GCM Encryption is supported. To use this type of encryption, set the property `jasypt.encryptor.gcm-secret-key-string`, `jasypt.encryptor.gcm-secret-key-location`, or `jasypt.encryptor.gcm-secret-key-password`.<br/>
The underlying algorithm used is `AES/GCM/NoPadding` so make sure that's installed in your JDK.<br/>
AES-GCM is authenticated: decrypting with a wrong key or password, or decrypting a value that was altered, always fails. The default password-based algorithm does not give that guarantee, see [Password-based Encryption Configuration](#password-based-encryption-configuration).<br/>
The `SimpleGCMByteEncryptor` uses an `IvGenerator` to encrypt properties. You can configure that with property
`jasypt.encryptor.iv-generator-classname` if you don't want to use the default implementation
`SecureRandomIvGenerator`.
### Using a key
When using a key via `jasypt.encryptor.gcm-secret-key-string` or `jasypt.encryptor.gcm-secret-key-location`, make sure you encode your key in base64.
The base64 string value could set to `jasypt.encryptor.gcm-secret-key-string`, or just can save it in a file and use a spring resource locator to that file in property `jasypt.encryptor.gcm-secret-key-location` (starting in `6.1.4`, local `classpath:` and `file:` locations are supported — filesystem keys require `file:/path`, `file:///path`, or `file:relative/path` because bare paths resolve on the classpath — while remote/nested URL schemes such as `http:`, `https:`, `ftp:`, and `jar:` and remote-host `file://host/...` URLs are rejected). For instance:
```properties
jasypt.encryptor.gcm-secret-key-string=PNG5egJcwiBrd+E8go1tb9PdPvuRSmLSV3jjXBmWlIU=
#OR
jasypt.encryptor.gcm-secret-key-location=classpath:secret_key.b64
#OR
jasypt.encryptor.gcm-secret-key-location=file:/full/path/secret_key.b64
#OR
jasypt.encryptor.gcm-secret-key-location=file:relative/path/secret_key.b64
```
Optionally, you can create your own `StringEncryptor` bean:
```java
@Bean("encryptorBean")
public StringEncryptor stringEncryptor() {
    SimpleGCMConfig config = new SimpleGCMConfig();
	config.setSecretKey("PNG5egJcwiBrd+E8go1tb9PdPvuRSmLSV3jjXBmWlIU=");
	return new SimpleGCMStringEncryptor(config);
}
```
### Using a password
Alternatively, you can use a password to encrypt/decrypt properties using AES 256-GCM. The key is derived from the
password with PBKDF2, a salt and a number of iterations. These are the properties you need to/can set:
```properties
jasypt.encryptor.gcm-secret-key-password=chupacabras
#Optional, defaults to 600000
jasypt.encryptor.key-obtention-iterations=600000
#Optional, defaults to a random salt. If provided, specify 16 bytes in base64 format
jasypt.encryptor.gcm-secret-key-salt=HrqoFr44GtkAhhYN+jP8Ag==
#Optional, defaults to PBKDF2WithHmacSHA256
jasypt.encryptor.gcm-secret-key-algorithm=PBKDF2WithHmacSHA256
```
Values in a `.properties` file are not quoted: quotes would become part of the value.
Make sure this parameters are the same if you're encrypting your secrets with external tools.
Optionally, you can create your own `StringEncryptor` bean:
```java
@Bean("encryptorBean")
public StringEncryptor stringEncryptor() {
    SimpleGCMConfig config = new SimpleGCMConfig();
	config.setSecretKeyPassword("chupacabras");
	config.setSecretKeyIterations(600000);
	config.setSecretKeyAlgorithm("PBKDF2WithHmacSHA256");
	return new SimpleGCMStringEncryptor(config);
}
```
Since version 6.0.0 the salt and the number of iterations are stored in each encrypted value, so only the password
(and `gcm-secret-key-algorithm`, if you changed it) is needed to decrypt. `key-obtention-iterations` and
`gcm-secret-key-salt` only say how new values are encrypted, and can change without affecting values that exist:

* When no salt is configured, each encryptor generates a random one the first time it encrypts. Everything encrypted
by that encryptor, for instance a whole file in one run of the [Maven Plugin](#maven-plugin), shares that salt.
* Deriving a key is slow on purpose (about 0.1 seconds in our measurements with the default iterations), so the
encryptor derives each key once: an application pays for one derivation per distinct salt among its encrypted values,
not one per value. Configure `gcm-secret-key-salt` with random bytes of your own if you want all values of a deployment
to share one salt no matter when they were encrypted.
* Starting in `6.1.4`, to guard against untrusted ciphertexts claiming an excessive PBKDF2 iteration count,
`jasypt.encryptor.gcm-max-decryption-iterations` (default `1000000`) bounds the PBKDF2 iteration count before key
derivation for both current-format decryption and encryption (if `key-obtention-iterations` exceeds this limit,
encryption fails before deriving a key; it does not bound explicitly configured legacy key derivation under
`gcm-legacy-decryption=true`). Raise this limit when intentionally reading or creating trusted values with a higher
iteration count.

Versions before 6.0.0 did not store the salt, used an all-zero salt when `gcm-secret-key-salt` was not set, and
defaulted to 1000 iterations ([CVE-2026-9370](https://nvd.nist.gov/vuln/detail/CVE-2026-9370)). Values encrypted by them
are rejected unless you ask for them to be read, see [Upgrading encrypted values to 6.0](#upgrading-encrypted-values-to-60).

If you're encrypting your secrets with external tools, an encrypted value is the base64 encoding of:

<table border="1">
      <tr>
          <td>Bytes</td><td>Content</td>
      </tr>
      <tr>
          <td>4</td><td>the characters <code>JSB</code> followed by the byte <code>0x02</code></td>
      </tr>
      <tr>
          <td>4</td><td>number of PBKDF2 iterations, big-endian</td>
      </tr>
      <tr>
          <td>16</td><td>PBKDF2 salt</td>
      </tr>
      <tr>
          <td>12</td><td>AES-GCM IV</td>
      </tr>
      <tr>
          <td>rest</td><td>AES-256-GCM ciphertext followed by its 128 bit tag. The 24 bytes before the IV are the additional authenticated data</td>
      </tr>
  </table>

Values encrypted with a key instead of a password are unchanged: the IV followed by the ciphertext and tag.
### Encrypting properties with AES GCM-256
You can use the [Maven Plugin](#maven-plugin) or follow a similar strategy as explained in [Asymmetric Encryption](#asymmetric-encryption)'s [Encrypting Properties](#encrypting-properties) 
## Upgrading encrypted values to 6.0
Version 6.0.0 changes how a password is turned into a key, to fix
[CVE-2026-9370](https://nvd.nist.gov/vuln/detail/CVE-2026-9370). Values encrypted with a key
(`gcm-secret-key-string`, `gcm-secret-key-location`) or with asymmetric encryption are not affected. Values encrypted
with a password by an earlier version need the settings below. Explicitly pinning the old iteration count preserves
PBE compatibility, but password-based AES-GCM also needs its legacy-format opt-in:

<table border="1">
      <tr>
          <td>Type of encryption</td><td>Before 6.0.0</td><td>Since 6.0.0</td><td>What happens to existing values</td>
      </tr>
      <tr>
          <td><code>jasypt.encryptor.password</code></td>
          <td>1000 iterations by default</td>
          <td>210000 iterations by default (600000 if the algorithm is not based on HMAC-SHA512)</td>
          <td>Decryption fails unless <code>key-obtention-iterations</code> is set to the value they were encrypted with</td>
      </tr>
      <tr>
          <td><code>jasypt.encryptor.gcm-secret-key-password</code></td>
          <td>1000 iterations by default, an all-zero salt unless <code>gcm-secret-key-salt</code> is set, neither stored in the value</td>
          <td>600000 iterations by default, a random salt unless <code>gcm-secret-key-salt</code> is set, both stored in the value</td>
          <td>Decryption fails unless <code>gcm-legacy-decryption</code> is enabled</td>
      </tr>
  </table>

You can keep reading the existing values for a while, re-encrypt them, or both.

### Keep reading existing values
* `jasypt.encryptor.password`: set `jasypt.encryptor.key-obtention-iterations=1000`. This is the old behavior exactly,
so new values are encrypted with 1000 iterations as well, and a warning is logged when the encryptor is created. An encrypted value of this
type does not say how many iterations it was encrypted with, so there is no way to read both kinds at once.
* `jasypt.encryptor.gcm-secret-key-password`: leave your other settings as they are and add
`jasypt.encryptor.gcm-legacy-decryption=true`. Values written before 6.0.0 are then decrypted the old way, with
`gcm-secret-key-salt` or the all-zero salt, and with `key-obtention-iterations` or 1000 iterations. New values are always
written in the new format, and old and new values can be mixed, so you can re-encrypt them one source at a time. A
warning is logged when the encryptor is created while the setting is on. With a custom bean, the equivalent is
`SimpleGCMConfig.setLegacyDecryption(true)` and, if you had changed it, `SimpleGCMConfig.setLegacySecretKeyIterations(...)`.

### Re-encrypt existing values
The [Maven Plugin](#maven-plugin)'s upgrade goal decrypts a file with your current configuration completed with the old
defaults, and encrypts it again with your current configuration:
```bash
mvn jasypt:upgrade -Djasypt.encryptor.password="the password"
#OR
mvn jasypt:upgrade -Djasypt.encryptor.gcm-secret-key-password="the password"
```
See [Changing the file path](#changing-the-file-path) for files other than `application.properties`. Some things to know:

* The goal assumes 1000 iterations only when `key-obtention-iterations` is not set. If you set it to 1000 to keep reading
your values, remove it before you run the goal, otherwise the values are re-encrypted with 1000 iterations again. If you
had set it to some other value and now want the default, use the [re-encryption](#re-encryption) goal with
`-Djasypt.plugin.old.key-obtention-iterations` instead.
* With `gcm-secret-key-password` the goal can be run again on a file that is already upgraded. With `password` a second
run fails, because the values can no longer be decrypted with the old iterations.
* The goal treats everything between the prefix and the suffix as an encrypted value, and a file is either upgraded as a
whole or left untouched. It fails on a file where that is not true, for instance one with `ENC(${SOME_PLACEHOLDER})`, or
one that also declares a custom `jasypt.encryptor.property.prefix`.
* Values in such files, and values that are not in files at all, for instance in environment variables or a
configuration server, can be re-encrypted one at a time with the `decrypt-value` and `encrypt-value` goals: decrypt with
the old settings described above, encrypt without them.
```bash
mvn jasypt:decrypt-value -Djasypt.encryptor.password="the password" -Djasypt.encryptor.key-obtention-iterations=1000 -Djasypt.plugin.value="ENC(...)"
mvn jasypt:encrypt-value -Djasypt.encryptor.password="the password" -Djasypt.plugin.value="DEC(the decrypted value)"
```

Once everything is re-encrypted, remove `key-obtention-iterations=1000` or `gcm-legacy-decryption`.

## Demo App
The [jasypt-spring-boot-samples](https://github.com/ulisesbocchio/jasypt-spring-boot-samples) repo contains working Spring Boot app examples;
its README explains how to build them.

[jasypt-spring-boot-demo-simple-starter](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-simple-starter)
uses the starter with the default encryptor and no password in its code or configuration. Build it with Maven and run:

```
	java -jar target/jasypt-spring-boot-demo-simple-starter-0.1-SNAPSHOT.jar --jasypt.encryptor.password=password
```
And you'll be passing the encryption password as a command line argument.
Run it like this:

```
	java -Djasypt.encryptor.password=password -jar target/jasypt-spring-boot-demo-simple-starter-0.1-SNAPSHOT.jar
```
And you'll be passing the encryption password as a System property.

If you need to pass this property as an Environment Variable you can accomplish this by creating application.properties or application.yml and adding:
```
jasypt.encryptor.password=${JASYPT_ENCRYPTOR_PASSWORD:}
```
or in YAML
```
jasypt:
    encryptor:
        password: ${JASYPT_ENCRYPTOR_PASSWORD:}
```
basically what this does is to define the `jasypt.encryptor.password` property pointing to a different property `JASYPT_ENCRYPTOR_PASSWORD` that you can set with an Environment Variable, and you can also override via System Properties. This technique can also be used to translate property name/values for any other library you need.
This is also available in the Demo app. So you can run the Demo app like this:

```
JASYPT_ENCRYPTOR_PASSWORD=password java -jar target/jasypt-spring-boot-demo-simple-starter-0.1-SNAPSHOT.jar
```

**Note:** When using Gradle as build tool, processResources task fails because of '$' character, to solve this you just need to scape this variable like this '\\$'.

## Other Demo Apps
[jasypt-spring-boot-demo](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo) is a comprehensive Demo that showcases all possible ways to encrypt/decrypt properties. It defines its own `StringEncryptor` bean with the demo password in the code, so it needs no `jasypt.encryptor.password`, and it expects the environment variable `FOO_BAR` to hold an encrypted value (its test sets `ENC(nrmZtkF7T0kjG/VodDvBw93Ct8EgjCA+)`).
The other modules of the [samples repo](https://github.com/ulisesbocchio/jasypt-spring-boot-samples) demo isolated scenarios, one per module, each with a test.

## Configuration properties reference

All properties of the library, as bound by `JasyptEncryptorConfigurationProperties`. "-" means no default.

| Property | Default | Description |
|----------|---------|-------------|
| `jasypt.encryptor.password` | - | Password of the default password-based encryptor |
| `jasypt.encryptor.algorithm` | `PBEWITHHMACSHA512ANDAES_256` | Algorithm of the password-based encryptor (set to `AES-256-GCM` or `AES/GCM/NoPadding` with `password` to opt in to authenticated AES-256-GCM ahead of 7.0) |
| `jasypt.encryptor.password-gcm-dual-read` | `false` | Opt-in migration mode for `password` + `algorithm=AES-256-GCM`: writes authenticated AES-256-GCM (`JSB\x02`) while still decrypting legacy PBE ciphertexts |
| `jasypt.encryptor.password-gcm-legacy-algorithm` | `PBEWITHHMACSHA512ANDAES_256` | Legacy PBE algorithm used for non-`JSB\x02` fallback reads when `password-gcm-dual-read=true` |
| `jasypt.encryptor.key-obtention-iterations` | `210000` (`600000` for non-HMAC-SHA512 algorithms) | Hashing iterations used to obtain the key from the password |
| `jasypt.encryptor.pool-size` | `1` | Size of the encryptor pool |
| `jasypt.encryptor.provider-name` | - | Name of the security provider |
| `jasypt.encryptor.provider-class-name` | - | Class name of the security provider |
| `jasypt.encryptor.salt-generator-classname` | `com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator` | Salt generator |
| `jasypt.encryptor.iv-generator-classname` | `com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator` | IV generator |
| `jasypt.encryptor.string-output-type` | `base64` | Encoding of the encrypted text, `base64` or `hexadecimal` |
| `jasypt.encryptor.private-key-string` | - | Private key for [asymmetric encryption](#asymmetric-encryption) |
| `jasypt.encryptor.private-key-location` | - | Location of the private key, as a Spring resource |
| `jasypt.encryptor.private-key-format` | `DER` | `DER` or `PEM` |
| `jasypt.encryptor.public-key-string` | - | Public key for asymmetric encryption |
| `jasypt.encryptor.public-key-location` | - | Location of the public key, as a Spring resource |
| `jasypt.encryptor.public-key-format` | `DER` | `DER` or `PEM` |
| `jasypt.encryptor.asymmetric-algorithm` | `RSA` | JCA cipher transformation for asymmetric encryption (recommended opt-in hardening: `RSA/ECB/OAEPWithSHA-256AndMGF1Padding`) |
| `jasypt.encryptor.asymmetric-hybrid` | `false` | Use versioned RSA-wrapped AES-GCM encryption for long values |
| `jasypt.encryptor.asymmetric-strict-hybrid` | `false` | Opt-in: reject raw-RSA payloads when hybrid mode is enabled (and hybrid envelopes when disabled) |
| `jasypt.encryptor.asymmetric-hybrid-authenticated` | `false` | Opt-in: write v2 hybrid envelopes with AES-256 DEK and GCM AAD over the header and wrapped key |
| `jasypt.encryptor.asymmetric-min-key-bits` | `0` | Opt-in: minimum RSA modulus size in bits (for example `2048`) |
| `jasypt.encryptor.gcm-secret-key-string` | - | Base64 key for [AES 256-GCM](#aes-256-gcm-encryption) |
| `jasypt.encryptor.gcm-secret-key-location` | - | Location of the base64 key, as a Spring resource |
| `jasypt.encryptor.gcm-secret-key-password` | - | Password to derive the AES 256-GCM key from |
| `jasypt.encryptor.gcm-secret-key-salt` | - | Base64 salt used with `gcm-secret-key-password` |
| `jasypt.encryptor.gcm-secret-key-algorithm` | `PBKDF2WithHmacSHA256` | Algorithm used with `gcm-secret-key-password` |
| `jasypt.encryptor.gcm-legacy-decryption` | `false` | Temporarily allow pre-6.0 password-based AES-GCM values during migration |
| `jasypt.encryptor.gcm-max-decryption-iterations` | `1000000` | Maximum PBKDF2 iteration count accepted from a password-based AES-GCM ciphertext header |
| `jasypt.encryptor.gcm-derived-key-cache-size` | `512` | Maximum distinct `(salt, iterations)` PBKDF2 derived keys kept in the password-based AES-GCM LRU cache |
| `jasypt.encryptor.bean` | `jasyptStringEncryptor` | Name of a [custom `StringEncryptor` bean](#customEncryptor) |
| `jasypt.encryptor.property.prefix` | `ENC(` | Prefix of an encrypted value |
| `jasypt.encryptor.property.suffix` | `)` | Suffix of an encrypted value |
| `jasypt.encryptor.property.decrypt-embedded` | `false` | Decrypt prefix/suffix encrypted fragments embedded inside larger single-line or multi-line property values |
| `jasypt.encryptor.property.detector-bean` | `encryptablePropertyDetector` | Name of a custom `EncryptablePropertyDetector` bean |
| `jasypt.encryptor.property.resolver-bean` | `encryptablePropertyResolver` | Name of a custom `EncryptablePropertyResolver` bean |
| `jasypt.encryptor.property.filter-bean` | `encryptablePropertyFilter` | Name of a custom `EncryptablePropertyFilter` bean |
| `jasypt.encryptor.property.filter.include-sources` | - | Property source name patterns to include, see [Using Filters](#using-filters) |
| `jasypt.encryptor.property.filter.exclude-sources` | - | Property source name patterns to exclude |
| `jasypt.encryptor.property.filter.include-names` | - | Property name patterns to include |
| `jasypt.encryptor.property.filter.exclude-names` | `(?i)^jasypt[._]encryptor[._].*` | Property name patterns to exclude; overriding replaces the default |
| `jasypt.encryptor.proxy-property-sources` | `false` | Use CGLIB proxies instead of wrappers; see [Password-based Encryption Configuration](#password-based-encryption-configuration) |
| `jasypt.encryptor.skip-property-sources` | empty | `PropertySource` classes that are not wrapped |
| `jasypt.encryptor.refreshed-event-classes` | empty | Extra events that clear the cache of decrypted values |
| `jasypt.encryptor.reset-logging-system` | `true` | See [Logging system reset](#logging-system-reset) |
| `jasypt.encryptor.early` | `false` | Wrap property sources during environment preparation for integrations that read them before bean factory post-processing |
| `jasypt.encryptor.bootstrap` | `true` | Starter only: enables encryptable properties in a Spring Cloud bootstrap context |

When more than one kind of key is configured, `jasypt.encryptor.password` wins, then the asymmetric keys, then the AES
256-GCM settings. `key-obtention-iterations` and `iv-generator-classname` also apply to AES 256-GCM.

## Runtime reflection hints

The library registers Spring AOT reflection hints for the built-in salt/IV generators and Jasypt normalization
classes. These hints cover configuration-driven construction; applications using custom generators, providers,
or resources may need their own hints. Validate your application's native executable separately.

## Randomness and security providers

The default salt and IV generators use the platform's `new SecureRandom()` selection rather than requesting
`SHA1PRNG`. This lets the configured JCA provider choose its default random implementation. It is not FIPS
certification: approved algorithms, provider configuration, and application deployment remain your responsibility.
AES-GCM accepts `provider-name` or `provider-class-name`, including a provider configured as a plugin dependency.
Base64 AES key files may include line breaks.


[//]: # (## Flattr)

[//]: # ([![Flattr this git repo]&#40;http://api.flattr.com/button/flattr-badge-large.png&#41;]&#40;https://flattr.com/@ubocchio/github/ulisesbocchio&#41;)
