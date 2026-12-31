package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.encrypt.EncryptionService;
import lombok.extern.slf4j.Slf4j;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Parameter;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;

import java.util.HashMap;
import java.util.Map;

/**
 * A mojo that spins up a Spring Boot application for any encrypt/decrypt function. The application reads the
 * project's configuration to find the <code>jasypt.encryptor.*</code> settings, and is closed when the goal ends.
 *
 * @author Rupert Madden-Abbott
 * @version $Id: $Id
 */
@SuppressWarnings({"FieldCanBeLocal", "FieldMayBeFinal"})
@Slf4j
public abstract class AbstractJasyptMojo extends AbstractMojo {

    /**
     * The encrypted property prefix
     */
    @Parameter(property = "jasypt.plugin.encrypt.prefix", defaultValue = "ENC(")
    private String encryptPrefix = "ENC(";

    /**
     * The encrypted property suffix
     */
    @Parameter(property = "jasypt.plugin.encrypt.suffix", defaultValue = ")")
    private String encryptSuffix = ")";

    /**
     * The decrypted property prefix
     */
    @Parameter(property = "jasypt.plugin.decrypt.prefix", defaultValue = "DEC(")
    private String decryptPrefix = "DEC(";

    /**
     * The decrypted property suffix
     */
    @Parameter(property = "jasypt.plugin.decrypt.suffix", defaultValue = ")")
    private String decryptSuffix = ")";

    /**
     * Environment variable name containing {@code jasypt.encryptor.password} (secret-safe alternative to passing
     * {@code -Djasypt.encryptor.password=...} on the command line).
     *
     * @since 7.1.0
     */
    @Parameter(property = "jasypt.plugin.passwordEnv")
    private String passwordEnv;

    /**
     * Environment variable name containing {@code jasypt.encryptor.gcm-secret-key-password}.
     *
     * @since 7.1.0
     */
    @Parameter(property = "jasypt.plugin.gcmSecretKeyPasswordEnv")
    private String gcmSecretKeyPasswordEnv;

    private Environment environment;

    /**
     * <p>Getter for the field <code>environment</code>.</p>
     *
     * @return a {@link org.springframework.core.env.Environment} object
     */
    protected Environment getEnvironment() {
        return environment;
    }

    /** {@inheritDoc} */
    @Override
    public void execute() throws MojoExecutionException {
        Map<String, Object> defaultProperties = new HashMap<>();
        defaultProperties.put("spring.config.location", "optional:file:./src/main/resources/");

        Map<String, Object> envOverrides = new HashMap<>();
        if (passwordEnv != null && !passwordEnv.isBlank()) {
            envOverrides.put("jasypt.encryptor.password", new StringBuilder(requireEnv(passwordEnv, "jasypt.plugin.passwordEnv")));
        }
        if (gcmSecretKeyPasswordEnv != null && !gcmSecretKeyPasswordEnv.isBlank()) {
            envOverrides.put("jasypt.encryptor.gcm-secret-key-password", new StringBuilder(requireEnv(gcmSecretKeyPasswordEnv, "jasypt.plugin.gcmSecretKeyPasswordEnv")));
        }

        PluginApplicationBuilder builder = new PluginApplicationBuilder();
        if (!envOverrides.isEmpty()) {
            builder.initializers(ctx -> ctx.getEnvironment().getPropertySources()
                    .addFirst(new MapPropertySource("jasyptPluginEnv", envOverrides)));
        }
        try (ConfigurableApplicationContext context = builder
                .sources(Application.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .registerShutdownHook(false)
                .properties(defaultProperties)
                .run()) {

            this.environment = context.getEnvironment();

            String[] activeProfiles = context.getEnvironment().getActiveProfiles();
            String profiles = activeProfiles.length != 0 ? String.join(",", activeProfiles) : "Default";
            log.info("Active Profiles: {}", profiles);
            StringEncryptor encryptor = context.getBean(StringEncryptor.class);
            run(new EncryptionService(encryptor), context, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
        }
    }

    /**
     * Resolves a required non-empty environment variable without echoing its value in error messages.
     *
     * @since 7.1.0
     */
    protected String requireEnv(String variableName, String parameterName) throws MojoExecutionException {
        String val = lookupEnv(variableName);
        if (val == null || val.isEmpty()) {
            throw new MojoExecutionException("Environment variable specified by " + parameterName + " is not set or is empty");
        }
        return val;
    }

    protected String lookupEnv(String variableName) {
        return System.getenv(variableName);
    }

    /**
     * Run the encryption task.
     *
     * @param encryptionService the service for encryption
     * @param context           app context
     */
    abstract void run(EncryptionService encryptionService, ConfigurableApplicationContext context, String encryptPrefix, String encryptSuffix, String decryptPrefix, String decryptSuffix)
            throws MojoExecutionException;
}
