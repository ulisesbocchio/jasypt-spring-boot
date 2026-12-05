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
  - `decrypt` and `reencrypt`: regex-based replacement with `Pattern.DOTALL`; prefix/suffix quoted with
    `Pattern.quote`; a value always ends at the first suffix (ciphertext cannot contain it); the replacement is built
    manually via `Matcher#appendReplacement` + `StringBuffer` to avoid regex-group expansion issues
  - `encrypt`: a scan, not a regex (`valueEnd`). One suffix on the rest of the line (up to the next placeholder): that
    is the end. None: the value spans lines and ends at the next suffix. Several: the value may contain the suffix
    (`DEC(aaa)bbb)`), and the end is the suffix followed by the closing quote if the placeholder is quoted, else the
    last suffix when only blanks or a `#` comment follow. Anything else throws `cannot tell where ... ends`
  - `FileFormat` (from the file name) settles one case: in YAML a `#` after a blank is always a comment
  - `reencrypt`: passes each value from the old encryptor to the new one; never writes decrypted text in between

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
- Placeholders can span lines; this is intentional

### Never encrypt part of a value
- `encrypt` must either encrypt a whole value or fail without writing the file. Cutting a value at the first suffix
  leaves the rest of the secret in the file in plain text (that was a bug in the first version of the line rule).
  When a new case cannot be decided, make it an error, not a guess.
- `SuffixInValueTest` runs the matrix (quotes, comments, properties and YAML, all four file goals) and encrypts the
  examples of the README as printed there; keep the README section "Values that contain `)`" and that test together.

### Tests that expect a wrong password to fail
- Use `TestEncryptors.rejectedBy(reader, writer, plain)`, never a freshly encrypted value. AES-CBC without an integrity
  check accepts about 1 wrong-key value in 256 and returns garbage, which made such tests fail at random.
- For the same reason `reencrypt` and `upgrade` can replace a secret with garbage when the old settings are wrong; the
  README says so under Troubleshooting. Do not claim otherwise in docs or messages.

### Security and logs
- Don’t log secrets.
  - Plain values are printed only as the output of `decrypt` and `decrypt-value`.
  - `EncryptionService` logs each replacement at `DEBUG` by key and line number, never by value (neither the text read
    nor the text written). `encrypt-value` does not echo its input.
  - Don't add logging that prints plaintext or decrypted values at any level. Log keys, counts, paths.
  - `SecretsNotLoggedTest` runs every goal with DEBUG on and the `debug-log` integration test runs `mvn -X`; extend them
    when you add a goal or a log statement.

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
