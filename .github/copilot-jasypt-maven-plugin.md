# Module playbook: `jasypt-maven-plugin`

This module is a **Maven plugin** (goal prefix `jasypt`) that:
- boots a tiny Spring Boot context
- obtains a `StringEncryptor` (configured the same way as jasypt-spring-boot)
- encrypts/decrypts either whole files (placeholder replacement) or single values

---

## 1) Public contract: goals + parameters

Treat these as stable API. Any behavior/parameter change needs docs + tests updates.

Goals (as documented in `jasypt-maven-plugin/README.md`):
- `encrypt`
- `decrypt`
- `encrypt-value`
- `decrypt-value`
- `reencrypt`
- `upgrade`
- `load`
- `inspect`
- `keygen`

Core parameters (from README + `@Parameter` declarations across mojos):
- `jasypt.plugin.path`
- `jasypt.plugin.encoding` (file goals; default `${project.build.sourceEncoding}`, then UTF-8; never the JVM default)
- `jasypt.plugin.value`
- `jasypt.plugin.keyPrefix`
- `jasypt.plugin.encrypt.prefix` (default `ENC(`)
- `jasypt.plugin.encrypt.suffix` (default `)`)
- `jasypt.plugin.decrypt.prefix` (default `DEC(`)
- `jasypt.plugin.decrypt.suffix` (default `)`)
- `jasypt.plugin.old.*` (used for reencrypt/upgrade flows)

---

## 2) Where it starts (entrypoints)

### Spring context bootstrapping
- `mojo/AbstractJasyptMojo`
  - `execute()` creates a `PluginApplicationBuilder` (a `SpringApplicationBuilder`) with:
    - `.sources(Application.class)`
    - `.web(NONE)`, `.bannerMode(OFF)`, `.registerShutdownHook(false)`
    - `spring.config.location=optional:file:./src/main/resources/`
  - captures the `Environment`
  - obtains `StringEncryptor` from the context
  - calls `run(new EncryptionService(encryptor), context, ...)`
  - closes the context when the goal ends
- `mojo/PluginApplicationBuilder`
  - does not bind the project's `spring.main.*` to the plugin's application and removes Spring Boot's
    `LoggingApplicationListener`, so the project's `logging.*` is not applied either

Implication:
- The plugin inherits jasypt configuration using Spring Boot’s property loading.
- The project's configuration files are read for `jasypt.encryptor.*`; settings meant for the project's own application
  (web application type, logging) must not change how the goals run.
- Keep this context lightweight; don’t add logging implementations (the module intentionally excludes logback/log4j and uses `slf4j-simple`).

### Placeholder encryption/decryption logic
- `encrypt/EncryptionService`
  - uses a linear `indexOf` + `StringBuilder` scan for non-empty delimiters (avoiding quadratic regex backtracking on unclosed prefixes) and falls back to `Pattern.DOTALL` regex with `Pattern.quote` for empty delimiters
  - `encrypt` and `decrypt`: a placeholder ends at the first suffix, as in 4.0.4; a value that contains the suffix
    is not supported (issue 324 is open). Text after the placeholder (quotes, comments) is never part of the value
  - `reencrypt`: passes each value from the old encryptor to the new one; never writes decrypted text in between
- `encrypt/AtomicFileWriter`
  - shared by `FileService.write` and `JasyptCli.writeFile` for strict-encoding sibling-temp-file writes with symlink refusal, best-effort atomic replace (non-atomic fallback if unsupported), and best-effort POSIX permission preservation; keep it free of Maven API imports (`jasypt-cli` does not include `maven-plugin-api` at runtime)

---

## 3) Behavioral invariants (don’t break these)

### File-vs-console semantics
- `encrypt` mutates files (writes encrypted output)
- `decrypt` is read-only (prints decrypted output; does not write)
- `load` loads and decrypts properties into Maven project properties

### Prefix/suffix behavior
- Defaults must remain `ENC(` / `)` and `DEC(` / `)`
- Prefix/suffix can contain regex special characters; escaping is intentional and must remain

### Multi-line placeholders
- DOTALL matching is intentional so placeholders can span lines

### Security and logs
- Don’t log secrets.
  - `EncryptionService` conversion logs contain only simple key identifiers and line numbers, never matched or replacement values. Multiline/unsafe metadata falls back to a line number.
  - `encrypt-value` does not echo its input. Plaintext is intentionally printed only as the result of `decrypt` and `decrypt-value`.
  - Maven's own verbose diagnostics may expose command-line properties. Do not promise that `mvn -X` hides secrets supplied through arguments or other plugins.
  - Extend `SecretsNotLoggedTest` and the real-Maven `debug-log` fixture for logging changes.
  - Preserve the shipped first-suffix parser and its compatibility sweep. Do not silently restore greedy parsing or import the deferred delimiter prototype into a maintenance fix.

### Wrong-password tests
- Use `TestEncryptors.rejectedBy(reader, writer, plain)` for ciphertext that must fail to decrypt. AES-CBC can accept random wrong-key padding, so a freshly encrypted wrong-password value is not a deterministic negative fixture.

---

## 4) Common edge cases (test mentally when changing regex logic)

- Multiple placeholders in one file
- Nested/adjacent placeholders
- Empty placeholder payloads
- Prefix/suffix that include characters like `[` `]` `(` `)` `.` `*` `?` etc.
- Large files (avoid quadratic string operations)

---

## 5) Validation

Run:
- plugin unit tests (`src/test`, every goal executed in-process): `mvn -pl jasypt-maven-plugin -am test`
- plugin integration tests (`src/it`, maven-invoker-plugin, goals run by a real Maven): `mvn -pl jasypt-maven-plugin -am verify`
- full repo: `mvn verify`

When you change goal behavior or parameters:
- add or change a unit test, and an integration test in `src/it` when the behavior depends on Maven or on the project
- update `jasypt-maven-plugin/README.md`
- ensure the plugin descriptor still matches (generated by `maven-plugin-plugin`)
