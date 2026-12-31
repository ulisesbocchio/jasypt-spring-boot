package com.ulisesbocchio.jasyptcli;

import com.ulisesbocchio.jasyptmavenplugin.encrypt.AtomicFileWriter;
import com.ulisesbocchio.jasyptmavenplugin.encrypt.EncryptionService;
import com.ulisesbocchio.jasyptmavenplugin.encrypt.UpgradePresets;
import com.ulisesbocchio.jasyptmavenplugin.mojo.Application;
import com.ulisesbocchio.jasyptmavenplugin.mojo.PluginApplicationBuilder;
import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;

import java.io.InputStream;
import java.io.PrintStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Standalone command-line entry point for the file and value operations provided by the Maven plugin.
 * @since 6.1.3
 */
public final class JasyptCli {
    private static final String DEFAULT_ENCRYPT_PREFIX = "ENC(";
    private static final String DEFAULT_ENCRYPT_SUFFIX = ")";
    private static final String DEFAULT_DECRYPT_PREFIX = "DEC(";
    private static final String DEFAULT_DECRYPT_SUFFIX = ")";

    private static final List<String> DIRECT_ENCRYPTOR_OPTIONS = List.of(
            "gcm-secret-key-location",
            "gcm-secret-key-string",
            "gcm-secret-key-salt",
            "gcm-secret-key-algorithm",
            "gcm-legacy-decryption",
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
            "asymmetric-min-key-bits",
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

    private static final java.util.Set<String> BOOLEAN_DIRECT_OPTIONS = java.util.Set.of(
            "gcm-legacy-decryption",
            "asymmetric-hybrid",
            "asymmetric-strict-hybrid",
            "asymmetric-hybrid-authenticated",
            "password-gcm-dual-read"
    );

    private static final java.util.Set<String> INTEGER_DIRECT_OPTIONS = java.util.Set.of(
            "asymmetric-min-key-bits",
            "key-obtention-iterations",
            "pool-size"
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
        return run(args, output, error, System.getenv());
    }

    static int run(String[] args, PrintStream output, PrintStream error, Map<String, String> environment) {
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
            return execute(arguments, output, environment);
        } catch (CliException e) {
            error.println("Error: " + e.getMessage());
            return 2;
        } catch (Exception e) {
            error.println("Error: " + e.getMessage());
            return 1;
        }
    }

    private static int execute(Arguments arguments, PrintStream output, Map<String, String> environment) {
        String command = arguments.command();
        if (!SetOfCommands.isSupported(command)) {
            throw new CliException("unknown command\n\n" + Arguments.usage());
        }
        if (arguments.has("help")) {
            output.println(Arguments.usage());
            return 0;
        }

        String password = password(arguments, "password", "password-env", environment);
        String gcmPassword = password(arguments, "gcm-secret-key-password", "gcm-secret-key-password-env", environment);
        String oldPassword = command.equals("reencrypt")
                ? password(arguments, "old-password", "old-password-env", environment)
                : null;
        String oldGcmPassword = command.equals("reencrypt")
                ? password(arguments, "old-gcm-secret-key-password", "old-gcm-secret-key-password-env", environment)
                : null;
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

        List<String> springArgs = new ArrayList<>();
        String profile = arguments.get("profile", null);
        if (profile != null) {
            springArgs.add("--spring.profiles.active=" + profile);
        }

        PluginApplicationBuilder builder = new PluginApplicationBuilder();
        if (password != null) {
            properties.put(CliPasswordEnvironmentPostProcessor.PASSWORD_PROPERTY, password);
            properties.put(CliPasswordEnvironmentPostProcessor.LITERAL_PROPERTY, arguments.has("password-env"));
        }
        if (gcmPassword != null) {
            properties.put(CliPasswordEnvironmentPostProcessor.GCM_PASSWORD_PROPERTY, gcmPassword);
            properties.put(CliPasswordEnvironmentPostProcessor.GCM_LITERAL_PROPERTY, arguments.has("gcm-secret-key-password-env"));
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
            String encryptPrefix = arguments.get("encrypt-prefix", DEFAULT_ENCRYPT_PREFIX);
            String encryptSuffix = arguments.get("encrypt-suffix", DEFAULT_ENCRYPT_SUFFIX);
            String decryptPrefix = arguments.get("decrypt-prefix", DEFAULT_DECRYPT_PREFIX);
            String decryptSuffix = arguments.get("decrypt-suffix", DEFAULT_DECRYPT_SUFFIX);

            switch (command) {
                case "encrypt" -> encryptFile(arguments, service, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
                case "decrypt" -> output.print(decryptFile(arguments, service, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix));
                case "encrypt-value" -> output.println(encryptPrefix + service.encryptValue(plainValue(arguments, decryptPrefix, decryptSuffix))
                        + encryptSuffix);
                case "decrypt-value" -> output.println(service.decryptValue(encryptedValue(arguments, encryptPrefix, encryptSuffix)));
                case "reencrypt" -> reencryptFile(arguments, service, oldPassword, oldGcmPassword,
                        encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
                case "upgrade" -> upgradeFile(arguments, service, context, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
                default -> throw new CliException("unsupported command '" + command + "'");
            }
        }
        return 0;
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
        setIntIfPresent(properties::setAsymmetricMinKeyBits, arguments, "old-asymmetric-min-key-bits");
        setIfPresent(properties::setGcmSecretKeyString, arguments.get("old-gcm-secret-key-string", null));
        setIfPresent(properties::setGcmSecretKeyLocation, arguments.get("old-gcm-secret-key-location", null));
        setIfPresent(properties::setGcmSecretKeyPassword, oldGcmPassword);
        setIfPresent(properties::setGcmSecretKeySalt, arguments.get("old-gcm-secret-key-salt", null));
        setIfPresent(properties::setGcmSecretKeyAlgorithm, arguments.get("old-gcm-secret-key-algorithm", null));
        setBooleanIfPresent(properties::setGcmLegacyDecryption, arguments, "old-gcm-legacy-decryption");
        setIfPresent(properties::setAlgorithm, arguments.get("old-algorithm", null));
        setIfPresent(properties::setKeyObtentionIterations, arguments.get("old-key-obtention-iterations", null));
        setIfPresent(properties::setPoolSize, arguments.get("old-pool-size", null));
        setIfPresent(properties::setProviderName, arguments.get("old-provider-name", null));
        setIfPresent(properties::setProviderClassName, arguments.get("old-provider-class-name", null));
        setIfPresent(properties::setSaltGeneratorClassname, arguments.get("old-salt-generator-classname", null));
        setIfPresent(properties::setIvGeneratorClassname, arguments.get("old-iv-generator-classname", null));
        setIfPresent(properties::setStringOutputType, arguments.get("old-string-output-type", null));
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

    private static String password(
            Arguments arguments,
            String passwordOption,
            String environmentOption,
            Map<String, String> environment
    ) {
        if (arguments.has(passwordOption) && arguments.has(environmentOption)) {
            throw new CliException("--" + passwordOption + " and --" + environmentOption + " cannot be used together");
        }
        if (arguments.has(environmentOption)) {
            String variableName = arguments.get(environmentOption, "");
            if (variableName.isBlank()) {
                throw new CliException("--" + environmentOption + " requires an environment variable name");
            }
            String value = environment.get(variableName);
            if (value == null || value.isEmpty()) {
                throw new CliException("the environment variable specified by --" + environmentOption + " is not set or is empty");
            }
            return value;
        }
        return arguments.get(passwordOption, null);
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

    private static String plainValue(Arguments arguments, String decryptPrefix, String decryptSuffix) {
        String value = required(arguments, "value");
        if (value.startsWith(decryptPrefix) && value.endsWith(decryptSuffix)) {
            return value.substring(decryptPrefix.length(), value.length() - decryptSuffix.length());
        }
        return value;
    }

    private static String encryptedValue(Arguments arguments, String encryptPrefix, String encryptSuffix) {
        String value = required(arguments, "value");
        if (value.startsWith(encryptPrefix) && value.endsWith(encryptSuffix)) {
            return value.substring(encryptPrefix.length(), value.length() - encryptSuffix.length());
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

    private record SetOfCommands() {
        private static boolean isSupported(String command) {
            return command.equals("encrypt") || command.equals("decrypt")
                    || command.equals("encrypt-value") || command.equals("decrypt-value")
                    || command.equals("reencrypt") || command.equals("upgrade");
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
        private final boolean help;
        private final boolean version;

        private Arguments(String command, Map<String, String> options, boolean help, boolean version) {
            this.command = command;
            this.options = options;
            this.help = help;
            this.version = version;
        }

        static Arguments parse(String[] args) {
            if (args.length == 0) {
                return new Arguments("", Map.of(), true, false);
            }
            String command = args[0];
            if (command.equals("-h") || command.equals("--help")) {
                return new Arguments("", Map.of(), true, false);
            }
            if (command.equals("-V") || command.equals("--version")) {
                return new Arguments("", Map.of(), false, true);
            }
            Map<String, String> options = new HashMap<>();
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
                if (equals >= 0) {
                    options.put(option.substring(0, equals), option.substring(equals + 1));
                } else {
                    if (i + 1 >= args.length || args[i + 1].startsWith("--")) {
                        throw new CliException("an option requires a value");
                    }
                    options.put(option, args[++i]);
                }
            }
            return new Arguments(command, options, help, false);
        }

        String command() {
            return command;
        }

        String get(String name, String defaultValue) {
            return options.getOrDefault(name, defaultValue);
        }

        boolean has(String name) {
            return options.containsKey(name);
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

                    General Options:
                      -h, --help                Show this help message
                      -V, --version             Print CLI version and exit
                      --file <path>             Target file for encrypt/decrypt/reencrypt/upgrade
                      --value <value>           Value for encrypt-value/decrypt-value
                      --config <location>       Spring config location
                      --profile <profile>       Active Spring profile
                      --encoding <charset>      File encoding (default UTF-8)
                      --encrypt-prefix <text>   Encrypted value prefix (default ENC()
                      --encrypt-suffix <text>   Encrypted value suffix (default ))
                      --decrypt-prefix <text>   Plaintext value prefix (default DEC()
                      --decrypt-suffix <text>   Plaintext value suffix (default ))

                    AES-256-GCM Options:
                      --gcm-secret-key-location <loc>       Path/resource to Base64 256-bit key
                      --gcm-secret-key-string <b64>         Inline Base64 256-bit key
                      --gcm-secret-key-password-env <name>  Env var containing GCM password
                      --gcm-secret-key-password <password>  GCM password (legacy option)
                      --gcm-secret-key-salt <b64>           Optional Base64 salt for password GCM
                      --gcm-secret-key-algorithm <alg>      PBKDF2 algorithm (default PBKDF2WithHmacSHA256)
                      --gcm-legacy-decryption <bool>        Allow pre-6.0 password GCM decryption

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
                      --asymmetric-min-key-bits <n>         Minimum RSA key size in bits

                    Password / PBE Options:
                      --password-env <name>                 Env var containing current password
                      --password <password>                 Current password (legacy option)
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
                      --old-asymmetric-min-key-bits <n>     Previous asymmetric min RSA key bits
                      --old-gcm-secret-key-string <v>       Previous GCM secret key string
                      --old-gcm-secret-key-location <v>     Previous GCM secret key location
                      --old-gcm-secret-key-password-env <n> Env var with previous GCM password
                      --old-gcm-secret-key-password <v>     Previous GCM password (literal)
                      --old-gcm-secret-key-salt <v>         Previous GCM salt
                      --old-gcm-secret-key-algorithm <v>    Previous GCM key algorithm
                      --old-gcm-legacy-decryption <bool>    Allow legacy pre-6.0 GCM decryption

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
