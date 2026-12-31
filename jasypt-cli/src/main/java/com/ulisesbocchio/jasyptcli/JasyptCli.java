package com.ulisesbocchio.jasyptcli;

import com.ulisesbocchio.jasyptmavenplugin.encrypt.AtomicFileWriter;
import com.ulisesbocchio.jasyptmavenplugin.encrypt.EncryptionService;
import com.ulisesbocchio.jasyptmavenplugin.encrypt.UpgradePresets;
import com.ulisesbocchio.jasyptmavenplugin.mojo.Application;
import com.ulisesbocchio.jasyptmavenplugin.mojo.PluginApplicationBuilder;
import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextFinding;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextInspector;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.InspectedProperty;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.PostQuantumKeys;
import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import com.ulisesbocchio.jasyptspringboot.encryptor.WrappedDekStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.Provider;
import java.security.Security;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Standalone command-line entry point for the file, value, and zero-key inspection operations.
 * @since 6.1.0
 */
public final class JasyptCli {
    private static final String DEFAULT_ENCRYPT_PREFIX = "ENC(";
    private static final String DEFAULT_ENCRYPT_SUFFIX = ")";
    private static final String DEFAULT_DECRYPT_PREFIX = "DEC(";
    private static final String DEFAULT_DECRYPT_SUFFIX = ")";

    /** Exit code returned by {@code jasypt inspect} when {@code --fail-on} matches one or more findings. */
    static final int EXIT_POLICY_VIOLATION = 3;

    private static final List<String> DIRECT_ENCRYPTOR_OPTIONS = List.of(
            "gcm-secret-key-location",
            "gcm-secret-key-string",
            "gcm-secret-key-salt",
            "gcm-secret-key-algorithm",
            "gcm-legacy-decryption",
            "gcm-min-key-bits",
            "gcm-per-encryption-salt",
            "public-key-location",
            "public-key-string",
            "public-key-format",
            "private-key-location",
            "private-key-string",
            "private-key-format",
            "asymmetric-algorithm",
            "asymmetric-hybrid",
            "asymmetric-strict-hybrid",
            "asymmetric-hybrid-authenticated",
            "asymmetric-reject-v1-hybrid",
            "asymmetric-min-key-bits",
            "quantum-safe-only",
            "suite",
            "key-id",
            "active-key-id",
            "pq-public-key-location",
            "pq-public-key-string",
            "pq-private-key-location",
            "pq-private-key-string",
            "wrapped-dek",
            "key-obtention-iterations",
            "pool-size",
            "provider-name",
            "provider-class-name",
            "salt-generator-classname",
            "iv-generator-classname",
            "string-output-type",
            "password-gcm-dual-read",
            "password-gcm-legacy-algorithm"
    );

    private static final Set<String> BOOLEAN_DIRECT_OPTIONS = Set.of(
            "gcm-legacy-decryption",
            "gcm-per-encryption-salt",
            "asymmetric-hybrid",
            "asymmetric-strict-hybrid",
            "asymmetric-hybrid-authenticated",
            "asymmetric-reject-v1-hybrid",
            "quantum-safe-only",
            "password-gcm-dual-read"
    );

    private static final Map<String, String> RENAMED_DIRECT_OPTIONS = Map.of(
            "argon2-memory-kib", "argon2.memory-kib",
            "argon2-iterations", "argon2.iterations",
            "argon2-parallelism", "argon2.parallelism",
            "argon2-max-memory-kib", "argon2.max-memory-kib",
            "argon2-max-iterations", "argon2.max-iterations",
            "argon2-max-parallelism", "argon2.max-parallelism"
    );

    private static final Set<String> INTEGER_DIRECT_OPTIONS = Set.of(
            "gcm-min-key-bits",
            "asymmetric-min-key-bits",
            "key-obtention-iterations",
            "pool-size",
            "argon2-memory-kib",
            "argon2-iterations",
            "argon2-parallelism",
            "argon2-max-memory-kib",
            "argon2-max-iterations",
            "argon2-max-parallelism"
    );

    private static final Set<String> STDIN_BOOLEAN_FLAGS = Set.of(
            "value-stdin",
            "password-stdin",
            "old-password-stdin",
            "gcm-secret-key-password-stdin",
            "old-gcm-secret-key-password-stdin"
    );

    private static final Set<String> IGNORED_SCAN_DIRS = Set.of(
            ".git", "target", "build", "node_modules", ".gradle", ".idea"
    );

    private JasyptCli() {
    }

    public static void main(String[] args) {
        int exitCode;
        try {
            exitCode = run(args, System.out, System.err);
        } catch (CliException e) {
            System.err.println("Error: " + e.getMessage());
            exitCode = 2;
        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
            exitCode = 1;
        }
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    public static int run(String[] args, PrintStream output, PrintStream error) {
        return run(args, output, error, System.getenv(), System.in);
    }

    static int run(String[] args, PrintStream output, PrintStream error, Map<String, String> environment) {
        return run(args, output, error, environment, System.in);
    }

    static int run(String[] args, PrintStream output, PrintStream error, Map<String, String> environment, InputStream stdin) {
        try {
            Arguments arguments = Arguments.parse(args);
            if (arguments.version()) {
                output.println("jasypt " + version());
                return 0;
            }
            if (arguments.help()) {
                output.println(Arguments.usage());
                return 0;
            }
            return execute(arguments, output, error, environment, stdin);
        } catch (CliException e) {
            error.println("Error: " + e.getMessage());
            return 2;
        } catch (Exception e) {
            error.println("Error: " + e.getMessage());
            return 1;
        }
    }

    private static int execute(Arguments arguments, PrintStream output, PrintStream error,
                               Map<String, String> environment, InputStream stdin) {
        String command = arguments.command();
        if (!SetOfCommands.isSupported(command)) {
            throw new CliException("unknown command\n\n" + Arguments.usage());
        }
        if (arguments.has("help")) {
            output.println(Arguments.usage());
            return 0;
        }
        validateSingleStdinFlag(arguments);

        if ("inspect".equals(command)) {
            return inspectCommand(arguments, output, error, environment, stdin);
        }
        if ("keygen".equals(command)) {
            return keygenCommand(arguments, output, error);
        }

        Charset charset = charset(arguments);
        SecretInput passwordInput = secret(arguments, "password", "password-env", "password-stdin", "password-file", environment, stdin, charset);
        SecretInput gcmPasswordInput = secret(arguments, "gcm-secret-key-password", "gcm-secret-key-password-env",
                "gcm-secret-key-password-stdin", "gcm-secret-key-password-file", environment, stdin, charset);
        SecretInput oldPasswordInput = command.equals("reencrypt")
                ? secret(arguments, "old-password", "old-password-env", "old-password-stdin", "old-password-file", environment, stdin, charset)
                : null;
        SecretInput oldGcmPasswordInput = command.equals("reencrypt")
                ? secret(arguments, "old-gcm-secret-key-password", "old-gcm-secret-key-password-env",
                "old-gcm-secret-key-password-stdin", "old-gcm-secret-key-password-file", environment, stdin, charset)
                : null;

        // Read value from stdin/env/argv before booting Spring so failures are instant and stdin is consumed once.
        String encryptPrefix = arguments.get("encrypt-prefix", DEFAULT_ENCRYPT_PREFIX);
        String encryptSuffix = arguments.get("encrypt-suffix", DEFAULT_ENCRYPT_SUFFIX);
        String decryptPrefix = arguments.get("decrypt-prefix", DEFAULT_DECRYPT_PREFIX);
        String decryptSuffix = arguments.get("decrypt-suffix", DEFAULT_DECRYPT_SUFFIX);
        String inputValue = null;
        if ("encrypt-value".equals(command) || "decrypt-value".equals(command)) {
            inputValue = valueInput(arguments, environment, stdin, charset);
        }

        Map<String, Object> properties = new HashMap<>();
        properties.put("spring.config.location", arguments.get("config", "optional:file:./src/main/resources/"));
        properties.put("spring.main.web-application-type", "none");
        putIfPresent(properties, CliPasswordEnvironmentPostProcessor.ALGORITHM_PROPERTY, arguments.get("algorithm", null));
        for (String option : DIRECT_ENCRYPTOR_OPTIONS) {
            String value = arguments.get(option, null);
            if (value != null) {
                validateDirectOption(option, value);
                properties.put(CliPasswordEnvironmentPostProcessor.OVERRIDE_PREFIX + option, value);
            }
        }
        for (Map.Entry<String, String> renamed : RENAMED_DIRECT_OPTIONS.entrySet()) {
            String value = arguments.get(renamed.getKey(), null);
            if (value != null) {
                validateDirectOption(renamed.getKey(), value);
                properties.put(CliPasswordEnvironmentPostProcessor.OVERRIDE_PREFIX + renamed.getValue(), value);
            }
        }

        List<String> springArgs = new ArrayList<>();
        String profile = arguments.get("profile", null);
        if (profile != null) {
            springArgs.add("--spring.profiles.active=" + profile);
        }

        PluginApplicationBuilder builder = new PluginApplicationBuilder();
        if (passwordInput != null) {
            properties.put(CliPasswordEnvironmentPostProcessor.PASSWORD_PROPERTY, passwordInput.value);
            properties.put(CliPasswordEnvironmentPostProcessor.LITERAL_PROPERTY, passwordInput.literal);
        }
        if (gcmPasswordInput != null) {
            properties.put(CliPasswordEnvironmentPostProcessor.GCM_PASSWORD_PROPERTY, gcmPasswordInput.value);
            properties.put(CliPasswordEnvironmentPostProcessor.GCM_LITERAL_PROPERTY, gcmPasswordInput.literal);
        }
        try (ConfigurableApplicationContext context = builder
                .sources(Application.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .registerShutdownHook(false)
                .properties(properties)
                .run(springArgs.toArray(String[]::new))) {
            StringEncryptor encryptor = context.getBean(StringEncryptor.class);
            EncryptionService service = new EncryptionService(encryptor);

            switch (command) {
                case "encrypt" -> encryptFile(arguments, service, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
                case "decrypt" -> output.print(decryptFile(arguments, service, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix));
                case "encrypt-value" -> output.println(encryptPrefix + service.encryptValue(unwrapPrefixSuffix(inputValue, decryptPrefix, decryptSuffix))
                        + encryptSuffix);
                case "decrypt-value" -> output.println(service.decryptValue(unwrapPrefixSuffix(inputValue, encryptPrefix, encryptSuffix)));
                case "reencrypt" -> reencryptFile(arguments, service,
                        oldPasswordInput == null ? null : oldPasswordInput.value,
                        oldGcmPasswordInput == null ? null : oldGcmPasswordInput.value,
                        encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
                case "upgrade" -> upgradeFile(arguments, service, context, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
                case "wrap-dek" -> {
                    StringEncryptor resolved = encryptor instanceof DefaultLazyEncryptor lazy
                            ? lazy.unwrap()
                            : encryptor;
                    StringEncryptor master = resolved instanceof WrappedDekStringEncryptor wde
                            ? wde.masterEncryptor()
                            : resolved;
                    output.println(WrappedDekStringEncryptor.wrapNewDek(master));
                }
                default -> throw new CliException("unsupported command '" + command + "'");
            }
        }
        return 0;
    }

    /**
     * Zero-Spring key generation for symmetric 256-bit keys ({@code xaes-256-gcm} / {@code aes-256-gcm}) and
     * Post-Quantum / PQ-T Hybrid KEM key pairs ({@code ml-kem-1024}, {@code x25519-ml-kem-768}, {@code p384-ml-kem-1024}).
     */
    private static int keygenCommand(Arguments arguments, PrintStream output, PrintStream error) {
        String suiteArg = arguments.get("suite", "xaes-256-gcm").trim();
        String norm = suiteArg.toLowerCase(Locale.ROOT).replace('_', '-').replace('+', '-');
        if ("aes-256-gcm".equals(norm) || "xaes-256-gcm".equals(norm) || "xaes".equals(norm)) {
            String keyB64 = PostQuantumKeys.generateRawAes256KeyBase64();
            String outPath = arguments.get("out", null);
            if (outPath != null) {
                writeKeyFile(Path.of(outPath), keyB64 + "\n", true);
                output.println("Wrote 256-bit key (0600) to " + outPath);
            } else {
                output.println(keyB64);
            }
            return 0;
        }
        Jsb3Suite suite;
        try {
            suite = Jsb3Suite.parse(suiteArg);
        } catch (IllegalArgumentException e) {
            throw new CliException(e.getMessage(), e);
        }
        if (!suite.isAsymmetricKem()) {
            throw new CliException("keygen --suite supports aes-256-gcm, xaes-256-gcm, ml-kem-1024, x25519-ml-kem-768, or p384-ml-kem-1024");
        }
        Provider provider = resolveCliProvider(arguments);
        String pubOut = arguments.get("public-out", null);
        String privOut = arguments.get("private-out", null);
        if ((pubOut != null) != (privOut != null)) {
            throw new CliException("specify both --public-out and --private-out (or neither) so neither key of the generated pair is discarded");
        }
        if (pubOut != null && AtomicFileWriter.isSameOutputPath(Path.of(pubOut), Path.of(privOut))) {
            throw new CliException("--public-out and --private-out must refer to different files");
        }
        PostQuantumKeys.GeneratedKeyPair kp = PostQuantumKeys.generateKeyPair(suite, provider);
        if (pubOut != null) {
            try {
                AtomicFileWriter.writeKeyPair(Path.of(pubOut), kp.publicKeyPem(),
                        Path.of(privOut), kp.privateKeyPem(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new CliException("Unable to write key pair: " + e.getMessage(), e);
            }
            output.println("Wrote " + suite.cliName() + " public key to " + pubOut);
            output.println("Wrote " + suite.cliName() + " private key (0600) to " + privOut);
        } else {
            output.print(kp.publicKeyPem());
            output.print(kp.privateKeyPem());
        }
        return 0;
    }

    private static Provider resolveCliProvider(Arguments arguments) {
        String className = arguments.get("provider-class-name", null);
        if (className != null && !className.isBlank()) {
            try {
                Class<?> clazz = Class.forName(className.trim(), false, JasyptCli.class.getClassLoader());
                if (!Provider.class.isAssignableFrom(clazz)) {
                    throw new CliException("Provider class does not extend java.security.Provider: " + className);
                }
                return (Provider) clazz.getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException e) {
                throw new CliException("Unable to instantiate provider class " + className + ": " + e.getMessage(), e);
            }
        }
        String name = arguments.get("provider-name", null);
        if (name != null && !name.isBlank()) {
            Provider p = Security.getProvider(name.trim());
            if (p == null) {
                throw new CliException("JCA provider not registered: " + name);
            }
            return p;
        }
        return null;
    }

    private static void writeKeyFile(Path path, String content, boolean ownerOnly) {
        try {
            if (Files.exists(path) && Files.isSymbolicLink(path)) {
                throw new CliException("Refusing to write key through symbolic link: " + path);
            }
            Path parent = path.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (ownerOnly) {
                AtomicFileWriter.writeOwnerOnly(path, content, StandardCharsets.UTF_8);
            } else {
                AtomicFileWriter.write(path, content, StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new CliException("Unable to write key file " + path + ": " + e.getMessage(), e);
        }
    }

    /**
     * Zero-key, zero-Spring cryptographic inspection &amp; CycloneDX 1.6 CBOM command.
     */
    private static int inspectCommand(Arguments arguments, PrintStream output, PrintStream error,
                                      Map<String, String> environment, InputStream stdin) {
        String format = arguments.get("format", "text").trim().toLowerCase(Locale.ROOT);
        if (!"text".equals(format) && !"json".equals(format) && !"cbom".equals(format)) {
            throw new CliException("--format must be text, json, or cbom");
        }
        Set<CiphertextFinding> failOn;
        try {
            failOn = CiphertextFinding.parseFailOn(arguments.get("fail-on", null));
        } catch (IllegalArgumentException e) {
            throw new CliException(e.getMessage(), e);
        }

        String encryptPrefix = arguments.get("encrypt-prefix", DEFAULT_ENCRYPT_PREFIX);
        String encryptSuffix = arguments.get("encrypt-suffix", DEFAULT_ENCRYPT_SUFFIX);
        Charset charset = charset(arguments);

        List<String> files = arguments.getAll("file");
        String dirArg = arguments.get("dir", null);
        boolean hasValueSource = arguments.has("value") || arguments.has("value-env") || arguments.isFlagEnabled("value-stdin");

        if (files.isEmpty() && dirArg == null && !hasValueSource) {
            throw new CliException("inspect requires --file, --dir, --value, --value-env, or --value-stdin");
        }

        List<InspectedProperty> inspected = new ArrayList<>();
        if (hasValueSource) {
            String raw = valueInput(arguments, environment, stdin, charset);
            String token = unwrapPrefixSuffix(raw.trim(), encryptPrefix, encryptSuffix);
            String sourceLabel = arguments.isFlagEnabled("value-stdin") ? "<stdin>"
                    : (arguments.has("value-env") ? "<env>" : "<value>");
            inspected.add(new InspectedProperty(sourceLabel, 1, "", CiphertextInspector.inspect(token)));
        }
        for (String filePath : files) {
            Path path = Path.of(filePath);
            inspected.addAll(CiphertextInspector.inspectText(filePath, readFile(path, charset), encryptPrefix, encryptSuffix));
        }
        if (dirArg != null) {
            Path root = Path.of(dirArg);
            if (!Files.isDirectory(root)) {
                throw new CliException("--dir must point to an existing directory: " + dirArg);
            }
            for (Path candidate : collectConfigFiles(root)) {
                String label = root.relativize(candidate).toString().replace('\\', '/');
                inspected.addAll(CiphertextInspector.inspectText(label, readFile(candidate, charset), encryptPrefix, encryptSuffix));
            }
        }

        String rendered = switch (format) {
            case "json" -> CiphertextInspector.formatJson(inspected);
            case "cbom" -> CiphertextInspector.formatCbomJson(inspected, version());
            default -> CiphertextInspector.formatText(inspected);
        };
        output.print(rendered);

        if (CiphertextInspector.matchesFailOn(inspected, failOn)) {
            error.println("Policy check failed: one or more encrypted values matched --fail-on=" + arguments.get("fail-on", ""));
            return EXIT_POLICY_VIOLATION;
        }
        return 0;
    }

    private static List<Path> collectConfigFiles(Path root) {
        List<Path> found = new ArrayList<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!dir.equals(root)) {
                        Path name = dir.getFileName();
                        if (name != null && IGNORED_SCAN_DIRS.contains(name.toString())) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    Path name = file.getFileName();
                    if (name != null) {
                        String lower = name.toString().toLowerCase(Locale.ROOT);
                        if (lower.endsWith(".properties") || lower.endsWith(".yml") || lower.endsWith(".yaml")) {
                            found.add(file);
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new CliException("unable to scan directory " + root, e);
        }
        found.sort(Comparator.comparing(Path::toString));
        return found;
    }

    private static void validateSingleStdinFlag(Arguments arguments) {
        List<String> enabled = new ArrayList<>();
        for (String flag : STDIN_BOOLEAN_FLAGS) {
            if (arguments.isFlagEnabled(flag)) {
                enabled.add("--" + flag);
            }
        }
        if (enabled.size() > 1) {
            throw new CliException("only one stdin option may be used at a time, got: " + String.join(", ", enabled));
        }
    }

    private static void encryptFile(
            Arguments arguments,
            EncryptionService service,
            String encryptPrefix,
            String encryptSuffix,
            String decryptPrefix,
            String decryptSuffix
    ) {
        Path path = file(arguments);
        Charset charset = charset(arguments);
        String original = readFile(path, charset);
        String encrypted = service.encrypt(original, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
        if (!original.equals(encrypted)) {
            writeFile(path, encrypted, charset);
        }
    }

    private static String decryptFile(
            Arguments arguments,
            EncryptionService service,
            String encryptPrefix,
            String encryptSuffix,
            String decryptPrefix,
            String decryptSuffix
    ) {
        return service.decrypt(readFile(file(arguments), charset(arguments)),
                encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
    }

    private static void reencryptFile(
            Arguments arguments,
            EncryptionService service,
            String oldPassword,
            String oldGcmPassword,
            String encryptPrefix,
            String encryptSuffix,
            String decryptPrefix,
            String decryptSuffix
    ) {
        Path path = file(arguments);
        Charset charset = charset(arguments);
        String original = readFile(path, charset);
        EncryptionService oldService = oldService(arguments, oldPassword, oldGcmPassword);
        String reencrypted = service.reencrypt(original, oldService, encryptPrefix, encryptSuffix);
        String encrypted = service.encrypt(reencrypted, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
        if (!original.equals(encrypted)) {
            writeFile(path, encrypted, charset);
        }
    }

    private static void upgradeFile(
            Arguments arguments,
            EncryptionService service,
            ConfigurableApplicationContext context,
            String encryptPrefix,
            String encryptSuffix,
            String decryptPrefix,
            String decryptSuffix
    ) {
        Path path = file(arguments);
        Charset charset = charset(arguments);
        String original = readFile(path, charset);
        EncryptionService oldService = upgradeService(arguments, context);
        String reencrypted = service.reencrypt(original, oldService, encryptPrefix, encryptSuffix);
        String encrypted = service.encrypt(reencrypted, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
        if (!original.equals(encrypted)) {
            writeFile(path, encrypted, charset);
        }
    }

    private static EncryptionService oldService(Arguments arguments, String password, String oldGcmPassword) {
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        setIfPresent(properties::setPassword, password);
        setIfPresent(properties::setPrivateKeyString, arguments.get("old-private-key-string", null));
        setIfPresent(properties::setPrivateKeyLocation, arguments.get("old-private-key-location", null));
        String keyFormat = arguments.get("old-private-key-format", null);
        if (keyFormat != null) {
            try {
                properties.setPrivateKeyFormat(AsymmetricCryptography.KeyFormat.valueOf(keyFormat.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw new CliException("--old-private-key-format must be DER or PEM", e);
            }
        }
        setIfPresent(properties::setAsymmetricAlgorithm, arguments.get("old-asymmetric-algorithm", null));
        setBooleanIfPresent(properties::setAsymmetricHybrid, arguments, "old-asymmetric-hybrid");
        setBooleanIfPresent(properties::setAsymmetricStrictHybrid, arguments, "old-asymmetric-strict-hybrid");
        setBooleanIfPresent(properties::setAsymmetricHybridAuthenticated, arguments, "old-asymmetric-hybrid-authenticated");
        setBooleanIfPresent(properties::setAsymmetricRejectV1Hybrid, arguments, "old-asymmetric-reject-v1-hybrid");
        setIntIfPresent(properties::setAsymmetricMinKeyBits, arguments, "old-asymmetric-min-key-bits");
        setIfPresent(properties::setGcmSecretKeyString, arguments.get("old-gcm-secret-key-string", null));
        setIfPresent(properties::setGcmSecretKeyLocation, arguments.get("old-gcm-secret-key-location", null));
        setIfPresent(properties::setGcmSecretKeyPassword, oldGcmPassword);
        setIfPresent(properties::setGcmSecretKeySalt, arguments.get("old-gcm-secret-key-salt", null));
        setIfPresent(properties::setGcmSecretKeyAlgorithm, arguments.get("old-gcm-secret-key-algorithm", null));
        setBooleanIfPresent(properties::setGcmLegacyDecryption, arguments, "old-gcm-legacy-decryption");
        setIntIfPresent(properties::setGcmMinKeyBits, arguments, "old-gcm-min-key-bits");
        setIfPresent(properties::setAlgorithm, arguments.get("old-algorithm", null));
        setIfPresent(properties::setKeyObtentionIterations, arguments.get("old-key-obtention-iterations", null));
        setIfPresent(properties::setPoolSize, arguments.get("old-pool-size", null));
        setIfPresent(properties::setProviderName, arguments.get("old-provider-name", null));
        setIfPresent(properties::setProviderClassName, arguments.get("old-provider-class-name", null));
        setIfPresent(properties::setSaltGeneratorClassname, arguments.get("old-salt-generator-classname", null));
        setIfPresent(properties::setIvGeneratorClassname, arguments.get("old-iv-generator-classname", null));
        setIfPresent(properties::setStringOutputType, arguments.get("old-string-output-type", null));
        setIfPresent(properties::setSuite, arguments.get("old-suite", null));
        setIfPresent(properties::setPqPrivateKeyString, arguments.get("old-pq-private-key-string", null));
        setIfPresent(properties::setPqPrivateKeyLocation, arguments.get("old-pq-private-key-location", null));
        setIfPresent(properties::setWrappedDek, arguments.get("old-wrapped-dek", null));
        setIntIfPresent(properties.getArgon2()::setMaxMemoryKib, arguments, "old-argon2-max-memory-kib");
        setIntIfPresent(properties.getArgon2()::setMaxIterations, arguments, "old-argon2-max-iterations");
        setIntIfPresent(properties.getArgon2()::setMaxParallelism, arguments, "old-argon2-max-parallelism");
        return new EncryptionService(new StringEncryptorBuilder(properties, "jasypt.cli.old").build());
    }

    private static void validateDirectOption(String option, String value) {
        String trimmed = value.trim();
        if ("public-key-format".equals(option) || "private-key-format".equals(option)) {
            try {
                AsymmetricCryptography.KeyFormat.valueOf(trimmed.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new CliException("--" + option + " must be DER or PEM", e);
            }
        } else if (BOOLEAN_DIRECT_OPTIONS.contains(option)) {
            if (!"true".equalsIgnoreCase(trimmed) && !"false".equalsIgnoreCase(trimmed)) {
                throw new CliException("--" + option + " must be true or false");
            }
        } else if (INTEGER_DIRECT_OPTIONS.contains(option)) {
            try {
                Integer.parseInt(trimmed);
            } catch (NumberFormatException e) {
                throw new CliException("--" + option + " must be an integer", e);
            }
        }
    }

    private static void setBooleanIfPresent(java.util.function.Consumer<Boolean> setter, Arguments arguments, String name) {
        String value = arguments.get(name, null);
        if (value == null) {
            return;
        }
        if ("true".equalsIgnoreCase(value.trim())) {
            setter.accept(Boolean.TRUE);
        } else if ("false".equalsIgnoreCase(value.trim())) {
            setter.accept(Boolean.FALSE);
        } else {
            throw new CliException("--" + name + " must be true or false");
        }
    }

    private static void setIntIfPresent(java.util.function.IntConsumer setter, Arguments arguments, String name) {
        String value = arguments.get(name, null);
        if (value == null) {
            return;
        }
        try {
            setter.accept(Integer.parseInt(value.trim()));
        } catch (NumberFormatException e) {
            throw new CliException("--" + name + " must be an integer", e);
        }
    }

    private static SecretInput secret(
            Arguments arguments,
            String directOption,
            String envOption,
            String stdinOption,
            String fileOption,
            Map<String, String> environment,
            InputStream stdin,
            Charset charset
    ) {
        boolean hasDirect = arguments.has(directOption);
        boolean hasEnv = arguments.has(envOption);
        boolean hasStdin = arguments.isFlagEnabled(stdinOption);
        boolean hasFile = arguments.has(fileOption);
        int count = (hasDirect ? 1 : 0) + (hasEnv ? 1 : 0) + (hasStdin ? 1 : 0) + (hasFile ? 1 : 0);
        if (count == 0) {
            return null;
        }
        if (count > 1) {
            if (hasDirect && hasEnv && !hasStdin && !hasFile) {
                throw new CliException("--" + directOption + " and --" + envOption + " cannot be used together");
            }
            throw new CliException("specify at most one of --" + directOption + ", --" + envOption
                    + ", --" + stdinOption + ", or --" + fileOption);
        }
        if (hasEnv) {
            String variableName = arguments.get(envOption, "");
            if (variableName.isBlank()) {
                throw new CliException("--" + envOption + " requires an environment variable name");
            }
            String value = environment.get(variableName);
            if (value == null || value.isEmpty()) {
                throw new CliException("the environment variable specified by --" + envOption + " is not set or is empty");
            }
            return new SecretInput(value, true);
        }
        if (hasStdin) {
            String value = readSecretStream(stdin, charset, "--" + stdinOption);
            return new SecretInput(value, true);
        }
        if (hasFile) {
            String pathStr = arguments.get(fileOption, "");
            if (pathStr.isBlank()) {
                throw new CliException("--" + fileOption + " requires a file path");
            }
            String value = stripSingleTrailingNewline(readFile(Path.of(pathStr), charset));
            if (value.isEmpty()) {
                throw new CliException("the file specified by --" + fileOption + " is empty");
            }
            return new SecretInput(value, true);
        }
        return new SecretInput(arguments.get(directOption, null), false);
    }

    private static String valueInput(Arguments arguments, Map<String, String> environment, InputStream stdin, Charset charset) {
        boolean hasDirect = arguments.has("value");
        boolean hasEnv = arguments.has("value-env");
        boolean hasStdin = arguments.isFlagEnabled("value-stdin");
        int count = (hasDirect ? 1 : 0) + (hasEnv ? 1 : 0) + (hasStdin ? 1 : 0);
        if (count == 0) {
            throw new CliException("--value, --value-env, or --value-stdin is required for " + arguments.command());
        }
        if (count > 1) {
            throw new CliException("specify at most one of --value, --value-env, or --value-stdin");
        }
        if (hasEnv) {
            String variableName = arguments.get("value-env", "");
            if (variableName.isBlank()) {
                throw new CliException("--value-env requires an environment variable name");
            }
            String value = environment.get(variableName);
            if (value == null || value.isEmpty()) {
                throw new CliException("the environment variable specified by --value-env is not set or is empty");
            }
            return value;
        }
        if (hasStdin) {
            return readSecretStream(stdin, charset, "--value-stdin");
        }
        return required(arguments, "value");
    }

    private static String readSecretStream(InputStream stdin, Charset charset, String optionLabel) {
        try {
            byte[] bytes = stdin.readAllBytes();
            String decoded = charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            String value = stripSingleTrailingNewline(decoded);
            if (value.isEmpty()) {
                throw new CliException("standard input for " + optionLabel + " is empty");
            }
            return value;
        } catch (CharacterCodingException e) {
            throw new CliException("unable to decode standard input for " + optionLabel + " as " + charset.name(), e);
        } catch (IOException e) {
            throw new CliException("unable to read standard input for " + optionLabel, e);
        }
    }

    private static String stripSingleTrailingNewline(String value) {
        if (value.endsWith("\r\n")) {
            return value.substring(0, value.length() - 2);
        }
        if (value.endsWith("\n")) {
            return value.substring(0, value.length() - 1);
        }
        return value;
    }

    private static EncryptionService upgradeService(Arguments arguments, ConfigurableApplicationContext context) {
        int majorVersion;
        try {
            majorVersion = Integer.parseInt(arguments.get("old-major-version", "6"));
        } catch (NumberFormatException e) {
            throw new CliException("--old-major-version must be 3, 4, 5, or 6", e);
        }
        if (majorVersion == 2) {
            throw new CliException("--old-major-version=2 was removed in 7.0; use 'reencrypt' with explicit --old-* settings");
        }
        if (majorVersion < 3 || majorVersion > 6) {
            throw new CliException("--old-major-version must be 3, 4, 5, or 6");
        }
        ConfigurableEnvironment environment = (ConfigurableEnvironment) context.getEnvironment();
        JasyptEncryptorConfigurationProperties properties = UpgradePresets.forMajorVersion(majorVersion, environment);
        return new EncryptionService(new StringEncryptorBuilder(properties, "jasypt.cli.old").build());
    }

    private static <T> void setIfPresent(java.util.function.Consumer<T> setter, T value) {
        if (value != null) {
            setter.accept(value);
        }
    }

    private static String readFile(Path path, Charset charset) {
        try {
            byte[] bytes = Files.readAllBytes(path);
            return charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new CliException("unable to read file " + path + " as " + charset.name(), e);
        } catch (IOException e) {
            throw new CliException("unable to read file " + path, e);
        }
    }

    private static void writeFile(Path path, String contents, Charset charset) {
        try {
            AtomicFileWriter.write(path, contents, charset);
        } catch (CharacterCodingException e) {
            throw new CliException("unable to write file " + path + " as " + charset.name(), e);
        } catch (IOException e) {
            throw new CliException("unable to write file " + path + ": " + e.getMessage(), e);
        }
    }

    private static String unwrapPrefixSuffix(String value, String prefix, String suffix) {
        if (value.startsWith(prefix) && value.endsWith(suffix) && value.length() >= prefix.length() + suffix.length()) {
            return value.substring(prefix.length(), value.length() - suffix.length());
        }
        return value;
    }

    private static Path file(Arguments arguments) {
        return Path.of(required(arguments, "file"));
    }

    private static Charset charset(Arguments arguments) {
        String encoding = arguments.get("encoding", StandardCharsets.UTF_8.name());
        try {
            return Charset.forName(encoding);
        } catch (IllegalArgumentException e) {
            throw new CliException("unknown encoding '" + encoding + "'", e);
        }
    }

    private static String required(Arguments arguments, String name) {
        String value = arguments.get(name, null);
        if (value == null || value.isBlank()) {
            throw new CliException("--" + name + " is required for " + arguments.command());
        }
        return value;
    }

    private static void putIfPresent(Map<String, Object> properties, String key, String value) {
        if (value != null) {
            properties.put(key, value);
        }
    }

    private record SecretInput(String value, boolean literal) {
    }

    private record SetOfCommands() {
        private static boolean isSupported(String command) {
            return command.equals("encrypt") || command.equals("decrypt")
                    || command.equals("encrypt-value") || command.equals("decrypt-value")
                    || command.equals("reencrypt") || command.equals("upgrade")
                    || command.equals("inspect") || command.equals("keygen")
                    || command.equals("wrap-dek");
        }
    }

    static String version() {
        try (InputStream stream = JasyptCli.class.getResourceAsStream("/jasypt-cli.properties")) {
            if (stream != null) {
                Properties props = new Properties();
                props.load(stream);
                String v = props.getProperty("version");
                if (v != null && !v.isBlank() && !v.contains("${")) {
                    return v.trim();
                }
            }
        } catch (IOException ignored) {
            // Fall back to package metadata below.
        }
        Package pkg = JasyptCli.class.getPackage();
        String implVersion = pkg != null ? pkg.getImplementationVersion() : null;
        return (implVersion != null && !implVersion.isBlank()) ? implVersion : "dev";
    }

    static final class Arguments {
        private final String command;
        private final Map<String, String> options;
        private final Map<String, List<String>> multiOptions;
        private final boolean help;
        private final boolean version;

        private Arguments(String command, Map<String, String> options, Map<String, List<String>> multiOptions, boolean help, boolean version) {
            this.command = command;
            this.options = options;
            this.multiOptions = multiOptions;
            this.help = help;
            this.version = version;
        }

        static Arguments parse(String[] args) {
            if (args.length == 0) {
                return new Arguments("", Map.of(), Map.of(), true, false);
            }
            String command = args[0];
            if (command.equals("-h") || command.equals("--help")) {
                return new Arguments("", Map.of(), Map.of(), true, false);
            }
            if (command.equals("-V") || command.equals("--version")) {
                return new Arguments("", Map.of(), Map.of(), false, true);
            }
            Map<String, String> options = new HashMap<>();
            Map<String, List<String>> multiOptions = new HashMap<>();
            boolean help = false;
            for (int i = 1; i < args.length; i++) {
                String argument = args[i];
                if (argument.equals("-h") || argument.equals("--help")) {
                    help = true;
                    continue;
                }
                if (!argument.startsWith("--")) {
                    throw new CliException("expected an option after the command");
                }
                String option = argument.substring(2);
                int equals = option.indexOf('=');
                String name;
                String value;
                if (equals >= 0) {
                    name = option.substring(0, equals);
                    value = option.substring(equals + 1);
                    if (STDIN_BOOLEAN_FLAGS.contains(name)
                            && !"true".equalsIgnoreCase(value.trim())
                            && !"false".equalsIgnoreCase(value.trim())) {
                        throw new CliException("--" + name + " must be true or false");
                    }
                } else if (STDIN_BOOLEAN_FLAGS.contains(option)) {
                    name = option;
                    value = "true";
                } else {
                    if (i + 1 >= args.length || args[i + 1].startsWith("--")) {
                        throw new CliException("an option requires a value");
                    }
                    name = option;
                    value = args[++i];
                }
                options.put(name, value);
                multiOptions.computeIfAbsent(name, ignored -> new ArrayList<>()).add(value);
            }
            return new Arguments(command, options, multiOptions, help, false);
        }

        String command() {
            return command;
        }

        String get(String name, String defaultValue) {
            return options.getOrDefault(name, defaultValue);
        }

        List<String> getAll(String name) {
            return multiOptions.getOrDefault(name, List.of());
        }

        boolean has(String name) {
            return options.containsKey(name);
        }

        boolean isFlagEnabled(String name) {
            String value = options.get(name);
            return value != null && "true".equalsIgnoreCase(value.trim());
        }

        boolean help() {
            return help;
        }

        boolean version() {
            return version;
        }

        static String usage() {
            return """
                    Usage: jasypt <command> [options]
                       or: java -jar jasypt-cli-<version>-exec.jar <command> [options]

                    Commands:
                      encrypt        Encrypt DEC(...) placeholders in a file in place
                      decrypt        Decrypt ENC(...) placeholders and print the file
                      encrypt-value  Encrypt one value and print ENC(...)
                      decrypt-value  Decrypt one value and print the plaintext
                      reencrypt      Re-encrypt a file using --old-* settings
                      upgrade        Upgrade a file from the defaults of an older major version
                      inspect        Inspect ENC(...) wire formats & generate CycloneDX 1.6 CBOM (zero keys, zero plaintext)
                      keygen         Generate 256-bit XAES/AES keys or Post-Quantum ML-KEM / PQ-T hybrid key pairs
                      wrap-dek       Generate and wrap a fresh 256-bit DEK with the configured master encryptor (SOPS-style two-tier mode)

                    General Options:
                      -h, --help                Show this help message
                      -V, --version             Print CLI version and exit
                      --file <path>             Target file (repeatable for inspect)
                      --dir <path>              Directory to recursively scan for inspect (.properties/.yml/.yaml)
                      --value <value>           Value for encrypt-value/decrypt-value/inspect
                      --value-env <name>        Env var containing value for encrypt-value/decrypt-value/inspect
                      --value-stdin             Read value from stdin (secret-safe; strips one trailing newline)
                      --config <location>       Spring config location
                      --profile <profile>       Active Spring profile
                      --encoding <charset>      File encoding (default UTF-8)
                      --encrypt-prefix <text>   Encrypted value prefix (default ENC()
                      --encrypt-suffix <text>   Encrypted value suffix (default ))
                      --decrypt-prefix <text>   Plaintext value prefix (default DEC()
                      --decrypt-suffix <text>   Plaintext value suffix (default ))

                    Inspect & CBOM Options:
                      --format <text|json|cbom> Output format for inspect (default text; cbom = CycloneDX 1.6 JSON)
                      --fail-on <list>          Exit 3 on findings: legacy,quantum-vulnerable,unauthenticated,weak-kdf,weak-key,invalid,any

                    JSB3, Keygen, Argon2id & Post-Quantum KEM Options (7.2.0+):
                      --suite <name>                        JSB3 suite: xaes-256-gcm, argon2id-xaes-256-gcm, pbkdf2-xaes-256-gcm, ml-kem-1024, x25519-ml-kem-768, p384-ml-kem-1024
                      --key-id <kid>                        Key identifier stamped into JSB3 header (for key-ring rotation)
                      --active-key-id <kid>                 Active key ID when using a multi-key ring in --config
                      --pq-public-key-location <loc>        PQ / PQ-T hybrid public key resource location (encrypt)
                      --pq-public-key-string <pem>          Inline PQ / PQ-T hybrid public key PEM/Base64 (encrypt)
                      --pq-private-key-location <loc>       PQ / PQ-T hybrid private key resource location (decrypt)
                      --pq-private-key-string <pem>         Inline PQ / PQ-T hybrid private key PEM/Base64 (decrypt)
                      --wrapped-dek <ENC(...)>              Two-tier SOPS-style wrapped 256-bit DEK
                      --argon2-memory-kib <n>               Argon2id memory cost in KiB (default 19456)
                      --argon2-iterations <n>               Argon2id time cost / iterations (default 2)
                      --argon2-parallelism <n>              Argon2id lanes / parallelism (default 1)
                      --out <path>                          Output path for keygen symmetric key (written 0600)
                      --public-out <path>                   Output path for keygen PQ public key PEM
                      --private-out <path>                  Output path for keygen PQ private key PEM (written 0600)

                    AES-256-GCM Options:
                      --gcm-secret-key-location <loc>       Path/resource to Base64 256-bit key
                      --gcm-secret-key-string <b64>         Inline Base64 256-bit key
                      --gcm-secret-key-password-env <name>  Env var containing GCM password
                      --gcm-secret-key-password-stdin       Read GCM password from stdin (secret-safe)
                      --gcm-secret-key-password-file <path> Read GCM password from file (secret-safe)
                      --gcm-secret-key-password <password>  GCM password (legacy option)
                      --gcm-secret-key-salt <b64>           Optional Base64 salt for password GCM
                      --gcm-secret-key-algorithm <alg>      PBKDF2 algorithm (default PBKDF2WithHmacSHA256)
                      --gcm-legacy-decryption <bool>        Allow pre-6.0 password GCM decryption
                      --gcm-min-key-bits <n>                Minimum raw AES key bits (0 disables; 256 recommended)
                      --gcm-per-encryption-salt <bool>      Generate a fresh random salt per encrypt() call

                    Asymmetric RSA Options:
                      --public-key-location <loc>           Public key location (encrypt)
                      --public-key-string <text>            Inline public key (encrypt)
                      --public-key-format <DER|PEM>         Public key format (default DER)
                      --private-key-location <loc>          Private key location (decrypt)
                      --private-key-string <text>           Inline private key (decrypt)
                      --private-key-format <DER|PEM>        Private key format (default DER)
                      --asymmetric-algorithm <alg>          RSA cipher transformation
                      --asymmetric-hybrid <bool>            Enable RSA+AES hybrid encryption
                      --asymmetric-strict-hybrid <bool>     Require payload format to match --asymmetric-hybrid
                      --asymmetric-hybrid-authenticated <b> Use authenticated v2 hybrid envelope
                      --asymmetric-reject-v1-hybrid <bool>  Reject legacy v1 unauthenticated 128-bit hybrid envelopes
                      --asymmetric-min-key-bits <n>         Minimum RSA key size in bits

                    Password, Policy & PBE Options:
                      --password-env <name>                 Env var containing current password
                      --password-stdin                      Read current password from stdin (secret-safe)
                      --password-file <path>                Read current password from file (secret-safe)
                      --password <password>                 Current password (legacy option)
                      --quantum-safe-only <bool>            Fail fast if RSA, legacy PBE, or weak AES key size is configured
                      --algorithm <algorithm>               Encryptor algorithm (e.g. AES-256-GCM or PBE)
                      --key-obtention-iterations <n>        PBKDF2 / key derivation iterations
                      --salt-generator-classname <class>    Salt generator class name
                      --iv-generator-classname <class>      IV generator class name
                      --string-output-type <base64|hex>     String output encoding
                      --password-gcm-dual-read <bool>       Enable PBE + GCM dual-read mode
                      --password-gcm-legacy-algorithm <a>   Legacy PBE algorithm for dual-read
                      --pool-size <n>                       Encryptor pool size
                      --provider-name <name>                JCA provider name
                      --provider-class-name <class>         JCA provider class name

                    Reencrypt / Upgrade Options:
                      --old-major-version <n>               Previous major version for upgrade (default 6)
                      --old-password-env <name>             Env var with previous password
                      --old-password-stdin                  Read previous password from stdin
                      --old-password-file <path>            Read previous password from file
                      --old-password <value>                Previous password (literal; legacy option)
                      --old-algorithm <value>               Previous algorithm
                      --old-key-obtention-iterations <n>    Previous key derivation iterations
                      --old-salt-generator-classname <cls>  Previous salt generator class
                      --old-iv-generator-classname <cls>    Previous IV generator class
                      --old-string-output-type <type>       Previous string output type
                      --old-provider-name <name>            Previous JCA provider name
                      --old-provider-class-name <class>     Previous JCA provider class
                      --old-pool-size <n>                   Previous pool size
                      --old-private-key-string <v>          Previous private key string
                      --old-private-key-location <v>        Previous private key location
                      --old-private-key-format <DER|PEM>    Previous private key format
                      --old-asymmetric-algorithm <v>        Previous asymmetric cipher transformation
                      --old-asymmetric-hybrid <bool>        Previous asymmetric hybrid mode
                      --old-asymmetric-strict-hybrid <bool> Previous asymmetric strict-hybrid mode
                      --old-asymmetric-hybrid-authenticated <b> Previous asymmetric v2 hybrid mode
                      --old-asymmetric-reject-v1-hybrid <b> Previous asymmetric reject-v1-hybrid mode
                      --old-asymmetric-min-key-bits <n>     Previous asymmetric min RSA key bits
                      --old-gcm-secret-key-string <v>       Previous GCM secret key string
                      --old-gcm-secret-key-location <v>     Previous GCM secret key location
                      --old-gcm-secret-key-password-env <n> Env var with previous GCM password
                      --old-gcm-secret-key-password-stdin   Read previous GCM password from stdin
                      --old-gcm-secret-key-password-file <p> Read previous GCM password from file
                      --old-gcm-secret-key-password <v>     Previous GCM password (literal)
                      --old-gcm-secret-key-salt <v>         Previous GCM salt
                      --old-gcm-secret-key-algorithm <v>    Previous GCM key algorithm
                      --old-gcm-legacy-decryption <bool>    Allow legacy pre-6.0 GCM decryption
                      --old-gcm-min-key-bits <n>            Previous GCM min key bits
                      --old-suite <name>                    Previous JSB3 suite for reencrypt
                      --old-pq-private-key-location <loc>   Previous PQ private key location for reencrypt
                      --old-pq-private-key-string <pem>     Previous PQ private key string for reencrypt
                      --old-wrapped-dek <ENC(...)>          Previous wrapped-DEK for reencrypt
                      --old-argon2-max-memory-kib <n>       Previous Argon2id max memory ceiling (KiB) for reencrypt
                      --old-argon2-max-iterations <n>       Previous Argon2id max iterations ceiling for reencrypt
                      --old-argon2-max-parallelism <n>      Previous Argon2id max parallelism ceiling for reencrypt

                    Tip: Use --option=value when passing values that begin with '--'.
                    """;
        }
    }

    private static final class CliException extends RuntimeException {
        private CliException(String message) {
            super(message);
        }

        private CliException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
