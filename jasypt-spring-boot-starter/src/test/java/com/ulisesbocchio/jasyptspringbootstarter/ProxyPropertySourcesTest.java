package com.ulisesbocchio.jasyptspringbootstarter;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #369: a plain web application with the starter and {@code jasypt.encryptor.proxy-property-sources=true}
 * did not start. With that setting the property sources keep their class and are proxied to decrypt, where the
 * default replaces them with wrappers.
 */
public class ProxyPropertySourcesTest {

    // "mypassword" encrypted with the password and algorithm in the test application.properties
    private static final String ENCRYPTED = "ENC(pCRvr+EmDC1DjSjRisfBpPOHWBEBLMiDtcO9KIhZeKOcfYkn2wdPz4TwdE1zlxTl)";

    @Test
    public void webApplicationStartsAndDecryptsWithProxiedPropertySources() throws Exception {
        new EnvironmentVariables("MY_PWD", ENCRYPTED).execute(() -> {
            try (ConfigurableApplicationContext context = new SpringApplicationBuilder(TestConfig.class)
                    .web(WebApplicationType.SERVLET)
                    .run("--jasypt.encryptor.proxy-property-sources=true", "--server.port=0",
                            "--my.url=http://my-user:${my.pwd}@my-app:8080/foo/")) {
                ConfigurableEnvironment environment = context.getEnvironment();

                PropertySource<?> systemProperties = environment.getPropertySources().get(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
                assertThat(AopUtils.isAopProxy(systemProperties)).isTrue();
                assertThat(systemProperties).isInstanceOf(PropertiesPropertySource.class).isInstanceOf(EncryptablePropertySource.class);
                PropertySource<?> systemEnvironment = environment.getPropertySources().get(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                assertThat(AopUtils.isAopProxy(systemEnvironment)).isTrue();
                assertThat(systemEnvironment).isInstanceOf(SystemEnvironmentPropertySource.class).isInstanceOf(EncryptablePropertySource.class);

                assertThat(context.isRunning()).isTrue();
                assertThat(environment.getProperty("my-secret")).isEqualTo("mypassword");
                assertThat(Binder.get(environment).bind("my-secret", String.class).get()).isEqualTo("mypassword");
                // Environment variables: by their own name, by a relaxed name and through a placeholder
                assertThat(environment.getProperty("MY_PWD")).isEqualTo("mypassword");
                assertThat(environment.getProperty("my.pwd")).isEqualTo("mypassword");
                assertThat(environment.getProperty("my.url")).isEqualTo("http://my-user:mypassword@my-app:8080/foo/");
                assertThat(Binder.get(environment).bind("my.pwd", String.class).get()).isEqualTo("mypassword");
            }
        });
    }

    @Configuration
    @EnableAutoConfiguration
    static class TestConfig {
    }
}
