package com.ulisesbocchio.jasyptspringbootstarter;

import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.environment.StandardEncryptableEnvironment;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An environment variable that holds an encrypted value has to be decrypted for relaxed lookups ({@code my.pwd} for
 * {@code MY_PWD}) and for placeholders that go through one, no matter how early the environment is first read.
 * {@code spring-cloud-context} is on the test class path, so its {@code BootstrapApplicationListener} reads the
 * environment before any post-processor runs, and {@link EarlyRelaxedLookupEnvironmentPostProcessor} reads it again
 * right after Spring Boot has rebuilt the system environment property source.
 */
public class EncryptableEnvironmentSystemEnvironmentTest {

    private static String encryptDefault(String password, String value) {
        JasyptEncryptorConfigurationProperties props = new JasyptEncryptorConfigurationProperties();
        props.setPassword(password);
        return "ENC(" + new StringEncryptorBuilder(props, "jasypt.encryptor").build().encrypt(value) + ")";
    }

    @Test
    public void encryptedEnvironmentVariableIsDecryptedForRelaxedLookupsAndPlaceholders() throws Exception {
        String encrypted = encryptDefault("passphrase", "mypassword");
        new EnvironmentVariables("MY_PWD", encrypted).execute(() -> {
            try (ConfigurableApplicationContext context = new SpringApplicationBuilder(TestConfig.class)
                    .environment(new StandardEncryptableEnvironment())
                    .web(WebApplicationType.NONE)
                    .run("--spring.config.name=none",
                            "--jasypt.encryptor.password=passphrase",
                            "--my.url=http://my-user:${my.pwd}@my-app:8080/foo/")) {
                ConfigurableEnvironment environment = context.getEnvironment();

                assertThat(environment.getProperty("MY_PWD")).isEqualTo("mypassword");
                assertThat(environment.getProperty("my.pwd")).isEqualTo("mypassword");
                assertThat(environment.getProperty("my.url")).isEqualTo("http://my-user:mypassword@my-app:8080/foo/");
                assertThat(Binder.get(environment).bind("my.pwd", String.class).get()).isEqualTo("mypassword");
            }
        });
    }

    @Configuration
    static class TestConfig {
    }
}
