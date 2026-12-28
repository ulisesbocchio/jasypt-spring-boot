package com.ulisesbocchio.jasyptcli;

import com.ulisesbocchio.jasyptmavenplugin.encrypt.AtomicFileWriter;
import com.ulisesbocchio.jasyptmavenplugin.encrypt.EncryptionService;
import com.ulisesbocchio.jasyptmavenplugin.encrypt.UpgradePresets;
import com.ulisesbocchio.jasyptmavenplugin.mojo.Application;
import com.ulisesbocchio.jasyptmavenplugin.mojo.PluginApplicationBuilder;
import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography;
import org.jasypt.encryption.StringEncryptor;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;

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

/**
 * Standalone command-line entry point for the file and value operations provided by the Maven plugin.
 */
public final class JasyptCli {
    private static final String DEFAULT_ENCRYPT_PREFIX = "ENC(";
    private static final String DEFAULT_ENCRYPT_SUFFIX = ")";
    private static final String DEFAULT_DECRYPT_PREFIX = "DEC(";
    private static final String DEFAULT_DECRYPT_SUFFIX = ")";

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
            majorVersion = Integer.parseInt(arguments.get("old-major-version", "5"));
        } catch (NumberFormatException e) {
            throw new CliException("--old-major-version must be 2, 3, 4, 5, or 6", e);
        }
        ConfigurableEnvironment environment = (ConfigurableEnvironment) context.getEnvironment();
        JasyptEncryptorConfigurationProperties properties;
        try {
            properties = UpgradePresets.forMajorVersion(majorVersion, environment);
        } catch (IllegalArgumentException e) {
            throw new CliException("--old-major-version must be 2, 3, 4, 5, or 6", e);
        }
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

    static final class Arguments {
        private final String command;
        private final Map<String, String> options;
        private final boolean help;

        private Arguments(String command, Map<String, String> options, boolean help) {
            this.command = command;
            this.options = options;
            this.help = help;
        }

        static Arguments parse(String[] args) {
            if (args.length == 0) {
                return new Arguments("", Map.of(), true);
            }
            String command = args[0];
            if (command.equals("-h") || command.equals("--help")) {
                return new Arguments("", Map.of(), true);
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
            return new Arguments(command, options, help);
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

        static String usage() {
            return """
                    Usage: java -jar jasypt-cli.jar <command> [options]

                    Commands:
                      encrypt        Encrypt DEC(...) placeholders in a file in place
                      decrypt        Decrypt ENC(...) placeholders and print the file
                      encrypt-value  Encrypt one value and print ENC(...)
                      decrypt-value  Decrypt one value and print the plaintext
                      reencrypt      Re-encrypt a file using --old-* settings
                      upgrade        Upgrade a file from the defaults of an older major version

                    Options:
                      --file <path>             File for encrypt/decrypt
                      --value <value>           Value for encrypt-value/decrypt-value
                      --password <password>     Current password (Spring placeholders resolved; legacy option)
                      --password-env <name>     Environment variable containing current password
                      --algorithm <algorithm>   jasypt.encryptor.algorithm
                      --old-password <value>    Previous password (literal; legacy option)
                      --old-password-env <name> Environment variable containing previous password
                      --old-algorithm <value>   Previous algorithm for reencrypt
                      --old-private-key-string <v>          Previous private key string for reencrypt
                      --old-private-key-location <v>        Previous private key location for reencrypt
                      --old-private-key-format <DER|PEM>    Previous private key format for reencrypt
                      --old-asymmetric-algorithm <v>        Previous asymmetric cipher transformation for reencrypt
                      --old-asymmetric-hybrid <bool>        Previous asymmetric hybrid mode for reencrypt
                      --old-asymmetric-strict-hybrid <bool> Previous asymmetric strict-hybrid mode for reencrypt
                      --old-asymmetric-hybrid-authenticated <bool> Previous asymmetric v2 hybrid mode for reencrypt
                      --old-asymmetric-min-key-bits <n>     Previous asymmetric min RSA key bits for reencrypt
                      --old-gcm-secret-key-string <v>       Previous GCM secret key string for reencrypt
                      --old-gcm-secret-key-location <v>     Previous GCM secret key location for reencrypt
                      --old-gcm-secret-key-password <v>     Previous GCM password (literal) for reencrypt
                      --old-gcm-secret-key-password-env <n> Env var with previous GCM password for reencrypt
                      --old-gcm-secret-key-salt <v>         Previous GCM salt for reencrypt
                      --old-gcm-secret-key-algorithm <v>    Previous GCM key algorithm for reencrypt
                      --old-gcm-legacy-decryption <bool>    Allow legacy pre-6.0 GCM decryption on reencrypt
                      --old-major-version <n>   Previous major version for upgrade (default 5)
                      --config <location>       Spring config location
                      --profile <profile>       Active Spring profile
                      --encoding <charset>      File encoding (default UTF-8)
                      --encrypt-prefix <text>   Encrypted value prefix (default ENC()
                      --encrypt-suffix <text>   Encrypted value suffix (default ))
                      --decrypt-prefix <text>   Plaintext value prefix (default DEC()
                      --decrypt-suffix <text>   Plaintext value suffix (default ))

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
