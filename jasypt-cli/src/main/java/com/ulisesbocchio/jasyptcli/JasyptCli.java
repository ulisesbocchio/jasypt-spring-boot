package com.ulisesbocchio.jasyptcli;

import com.ulisesbocchio.jasyptmavenplugin.encrypt.EncryptionService;
import com.ulisesbocchio.jasyptmavenplugin.mojo.Application;
import com.ulisesbocchio.jasyptmavenplugin.mojo.PluginApplicationBuilder;
import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.jasypt.encryption.StringEncryptor;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.beans.BeanUtils;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.io.PrintStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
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
        Map<String, Object> properties = new HashMap<>();
        properties.put("spring.config.location", arguments.get("config", "optional:file:./src/main/resources/"));
        properties.put("spring.main.web-application-type", "none");
        if (!arguments.has("password-env")) {
            putIfPresent(properties, "jasypt.encryptor.password", password);
        }
        putIfPresent(properties, "jasypt.encryptor.algorithm", arguments.get("algorithm", null));
        putIfPresent(properties, "spring.profiles.active", arguments.get("profile", null));

        PluginApplicationBuilder builder = new PluginApplicationBuilder();
        if (arguments.has("password-env")) {
            // A non-String CharSequence is converted by Spring after placeholder resolution.
            builder.initializers(context -> context.getEnvironment().getPropertySources().addFirst(
                    new MapPropertySource("jasyptCliPassword",
                            Map.of("jasypt.encryptor.password", new StringBuilder(password)))));
        }
        try (ConfigurableApplicationContext context = builder
                .sources(Application.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .registerShutdownHook(false)
                .properties(properties)
                .run()) {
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
                case "reencrypt" -> reencryptFile(arguments, service, oldPassword,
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
            String encryptPrefix,
            String encryptSuffix,
            String decryptPrefix,
            String decryptSuffix
    ) {
        Path path = file(arguments);
        Charset charset = charset(arguments);
        String original = readFile(path, charset);
        EncryptionService oldService = oldService(arguments, oldPassword);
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

    private static EncryptionService oldService(Arguments arguments, String password) {
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        setIfPresent(properties::setPassword, password);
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
            throw new CliException("--old-major-version must be 2, 3, 4, or 5", e);
        }
        JasyptEncryptorConfigurationProperties properties = new JasyptEncryptorConfigurationProperties();
        ConfigurableEnvironment environment = (ConfigurableEnvironment) context.getEnvironment();
        if (majorVersion == 2) {
            setIfPresent(properties::setPassword, environment.getProperty("jasypt.encryptor.password"));
            properties.setAlgorithm("PBEWithMD5AndDES");
            properties.setKeyObtentionIterations("1000");
            properties.setPoolSize("1");
            properties.setProviderName(null);
            properties.setProviderClassName(null);
            properties.setSaltGeneratorClassname("org.jasypt.salt.RandomSaltGenerator");
            properties.setIvGeneratorClassname("org.jasypt.iv.NoIvGenerator");
            properties.setStringOutputType("base64");
        } else if (majorVersion == 3 || majorVersion == 4 || majorVersion == 5) {
            JasyptEncryptorConfigurationProperties current =
                    JasyptEncryptorConfigurationProperties.bindConfigProps(environment);
            BeanUtils.copyProperties(current, properties);
            properties.applyDefaultsBeforeVersion6();
        } else {
            throw new CliException("--old-major-version must be 2, 3, 4, or 5");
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
            Files.write(path, contents.getBytes(charset));
        } catch (IOException e) {
            throw new CliException("unable to write file " + path, e);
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
                      --password <password>     Current password (literal; legacy option)
                      --password-env <name>     Environment variable containing current password
                      --algorithm <algorithm>   jasypt.encryptor.algorithm
                      --old-password <value>    Previous password (literal; legacy option)
                      --old-password-env <name> Environment variable containing previous password
                      --old-algorithm <value>   Previous algorithm for reencrypt
                      --old-major-version <n>   Previous major version for upgrade (default 5)
                      --config <location>       Spring config location
                      --profile <profile>       Active Spring profile
                      --encoding <charset>      File encoding (default UTF-8)
                      --encrypt-prefix <text>   Encrypted value prefix (default ENC()
                      --encrypt-suffix <text>   Encrypted value suffix (default ))
                      --decrypt-prefix <text>   Plaintext value prefix (default DEC()
                      --decrypt-suffix <text>   Plaintext value suffix (default ))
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
