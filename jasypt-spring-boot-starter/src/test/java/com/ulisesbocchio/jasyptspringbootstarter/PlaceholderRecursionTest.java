package com.ulisesbocchio.jasyptspringbootstarter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.jupiter.SystemStub;
import uk.org.webcompere.systemstubs.jupiter.SystemStubsExtension;

import java.io.IOException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Values that contain <code>${...}</code> placeholders must behave exactly as they do in plain Spring. Resolving
 * them through the encryptable property sources used to recurse until the stack overflowed (issues #427, #392
 * and #377).
 */
@ExtendWith(SystemStubsExtension.class)
class PlaceholderRecursionTest {

    private static final String SPEL_DEFAULT_SELF_REFERENCE = "${cors.origins.allowed:#{http://localhost:4200}}";

    @SystemStub
    private EnvironmentVariables environmentVariables;

    private ConfigurableApplicationContext context;

    @AfterEach
    void closeContext() {
        if (context != null) {
            context.close();
        }
    }

    // #427: an environment variable whose value is a placeholder

    @Test
    void environmentVariableWithResolvablePlaceholder() {
        // my-value is defined in application.properties, below the system environment in precedence
        environmentVariables.set("MY_VAR", "${my-value}");

        ConfigurableEnvironment environment = start(Config.class);

        assertThat(environment.getProperty("MY_VAR")).isEqualTo("foobar");
        assertThat(environment.getProperty("my.var")).isEqualTo("foobar");
    }

    @Test
    void environmentVariableWithEncryptedPlaceholderTarget() {
        environmentVariables.set("MY_VAR", "${my-secret}");

        ConfigurableEnvironment environment = start(Config.class);

        assertThat(environment.getProperty("MY_VAR")).isEqualTo("mypassword");
    }

    @Test
    void environmentVariableWithUnresolvablePlaceholder() {
        environmentVariables.set("MY_VAR", "${not.defined.anywhere}");

        ConfigurableEnvironment environment = start(Config.class);

        assertThat(environment.getProperty("my-value")).isEqualTo("foobar");
        assertThatThrownBy(() -> environment.getProperty("MY_VAR"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not.defined.anywhere");
        assertThatThrownBy(() -> plainSpring(Map.of("MY_VAR", "${not.defined.anywhere}")).getProperty("MY_VAR"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not.defined.anywhere");
    }

    @Test
    void environmentVariableWithShellSyntaxThatIsNotAPlaceholder() {
        environmentVariables.set("PS1", "user@host:\\$PWD$ ");
        environmentVariables.set("PROMPT_COMMAND", "echo $HOME ${");

        ConfigurableEnvironment environment = start(Config.class);

        assertThat(environment.getProperty("PS1")).isEqualTo("user@host:\\$PWD$ ");
        assertThat(environment.getProperty("PROMPT_COMMAND")).isEqualTo("echo $HOME ${");
    }

    @Test
    void environmentVariableWithPlaceholderInsideTheEncryptedBlock() throws IOException {
        String encrypted = PropertiesLoaderUtils.loadAllProperties("application.properties").getProperty("my-secret");
        String cipherText = encrypted.substring("ENC(".length(), encrypted.length() - 1);
        environmentVariables.set("MY_VAR", "ENC(${cipher.text})");

        // default properties sit below the system environment, so the lookup has to pass through it
        context = new SpringApplicationBuilder(Config.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .properties(Map.of("cipher.text", cipherText))
                .run();

        assertThat(context.getEnvironment().getProperty("MY_VAR")).isEqualTo("mypassword");
    }

    @Test
    void chainedPlaceholdersEndingInAnEncryptedValueAreDecrypted() {
        ConfigurableEnvironment environment = start(Config.class, "--first=${second}", "--second=prefix-${my-secret}");

        assertThat(environment.getProperty("first")).isEqualTo("prefix-mypassword");
    }

    // #392: AA=${AA}

    @Test
    void selfReferencingPropertyFailsWithSpringsCircularReferenceError() {
        ConfigurableEnvironment environment = start(Config.class, "--AA=${AA}");

        assertThat(environment.getProperty("my-value")).isEqualTo("foobar");
        assertThatThrownBy(() -> environment.getProperty("AA"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Circular placeholder reference 'AA'");
        assertThatThrownBy(() -> plainSpring(Map.of("AA", "${AA}")).getProperty("AA"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Circular placeholder reference 'AA'");
    }

    @Test
    void selfReferencingEnvironmentVariableFailsWithSpringsCircularReferenceError() {
        environmentVariables.set("AA", "${AA}");

        ConfigurableEnvironment environment = start(Config.class);

        assertThat(environment.getProperty("my-value")).isEqualTo("foobar");
        assertThatThrownBy(() -> environment.getProperty("AA"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Circular placeholder reference 'AA'");
    }

    // #377: cors.origins.allowed=${cors.origins.allowed:#{http://localhost:4200}}

    @Test
    void selfReferencingPropertyWithSpelDefaultBehavesAsInPlainSpring() {
        ConfigurableEnvironment environment = start(Config.class, "--cors.origins.allowed=" + SPEL_DEFAULT_SELF_REFERENCE);

        assertThat(environment.getProperty("my-value")).isEqualTo("foobar");
        assertThatThrownBy(() -> environment.getProperty("cors.origins.allowed"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Circular placeholder reference 'cors.origins.allowed");
        assertThatThrownBy(() -> plainSpring(Map.of("cors.origins.allowed", SPEL_DEFAULT_SELF_REFERENCE)).getProperty("cors.origins.allowed"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Circular placeholder reference 'cors.origins.allowed");
    }

    @Test
    void selfReferencingPropertyWithSpelDefaultIsOverriddenByEnvironmentVariable() {
        environmentVariables.set("CORS_ORIGINS_ALLOWED", "https://example.org");

        context = new SpringApplicationBuilder(CorsConfig.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .properties(Map.of("cors.origins.allowed", SPEL_DEFAULT_SELF_REFERENCE))
                .run();

        assertThat(context.getEnvironment().getProperty("cors.origins.allowed")).isEqualTo("https://example.org");
        assertThat(context.getBean(CorsConfig.class).allowedOrigins).isEqualTo("https://example.org");
    }

    private ConfigurableEnvironment start(Class<?> source, String... args) {
        context = new SpringApplicationBuilder(source)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .run(args);
        return context.getEnvironment();
    }

    private static ConfigurableEnvironment plainSpring(Map<String, Object> properties) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
        return environment;
    }

    @Configuration
    @EnableAutoConfiguration
    static class Config {
    }

    @Configuration
    @EnableAutoConfiguration
    static class CorsConfig {
        @Value("${cors.origins.allowed}")
        String allowedOrigins;
    }
}
