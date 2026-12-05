package com.ulisesbocchio.jasyptspringbootstarter;

import com.ulisesbocchio.jasyptspringboot.annotation.EnableEncryptableProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.jupiter.SystemStub;
import uk.org.webcompere.systemstubs.jupiter.SystemStubsExtension;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Environment variables that hold encrypted values, read through the starter with the default environment.
 * Spring Boot resolves names such as {@code foo.bar} against the map behind the system environment property source
 * rather than through {@code getProperty}, so both the exact and the relaxed form have to be covered.
 */
@ExtendWith(SystemStubsExtension.class)
@SpringBootTest(classes = EncryptedEnvironmentVariablesTest.TestConfig.class)
public class EncryptedEnvironmentVariablesTest {

    // "mypassword" encrypted with the password and algorithm in the test application.properties
    private static final String ENCRYPTED = "ENC(pCRvr+EmDC1DjSjRisfBpPOHWBEBLMiDtcO9KIhZeKOcfYkn2wdPz4TwdE1zlxTl)";

    @SystemStub
    private final EnvironmentVariables environmentVariables = new EnvironmentVariables(
            "FOO_BAR", ENCRYPTED,
            "FOO_APIKEY", ENCRYPTED,
            "FOO_PLAIN", "plain");

    @Autowired
    private Environment environment;

    @Autowired
    private FooProperties fooProperties;

    @Value("${FOO_BAR}")
    private String exactName;

    @Value("${foo.bar}")
    private String relaxedName;

    @Value("http://user:${foo.bar}@host/")
    private String embedded;

    @Test
    public void exactNameIsDecrypted() {
        assertThat(environment.getProperty("FOO_BAR")).isEqualTo("mypassword");
        assertThat(exactName).isEqualTo("mypassword");
    }

    @Test
    public void relaxedNameIsDecrypted() {
        assertThat(environment.getProperty("foo.bar")).isEqualTo("mypassword");
        assertThat(environment.getProperty("foo.api-key")).isEqualTo("mypassword");
        assertThat(relaxedName).isEqualTo("mypassword");
        assertThat(embedded).isEqualTo("http://user:mypassword@host/");
    }

    @Test
    public void configurationPropertiesAreBoundDecrypted() {
        assertThat(fooProperties.getBar()).isEqualTo("mypassword");
        assertThat(fooProperties.getApiKey()).isEqualTo("mypassword");
        assertThat(fooProperties.getPlain()).isEqualTo("plain");
        assertThat(Binder.get(environment).bind("foo.bar", String.class).get()).isEqualTo("mypassword");
    }

    @EnableEncryptableProperties
    @EnableConfigurationProperties(FooProperties.class)
    public static class TestConfig {
    }

    @ConfigurationProperties(prefix = "foo")
    static class FooProperties {

        private String bar;
        private String apiKey;
        private String plain;

        public String getBar() {
            return bar;
        }

        public void setBar(String bar) {
            this.bar = bar;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getPlain() {
            return plain;
        }

        public void setPlain(String plain) {
            this.plain = plain;
        }
    }
}
