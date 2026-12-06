package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import org.apache.dubbo.spring.boot.env.DubboDefaultPropertiesEnvironmentPostProcessor;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DubboEnvironmentPostProcessorTest {

    @Test
    void dubboReadsDecryptedApplicationNameWhenEarlyModeIsEnabled() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("settings", Map.of(
                "jasypt.encryptor.password", "password",
                "jasypt.encryptor.early", true)));
        String encrypted = new DefaultLazyEncryptor(environment).encrypt("dubbo-app");
        environment.getPropertySources().addFirst(new MapPropertySource("application", Map.of(
                "spring.application.name", "ENC(" + encrypted + ")")));

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(environment, null);
        new DubboDefaultPropertiesEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertThat(environment.getProperty("dubbo.application.name")).isEqualTo("dubbo-app");
    }
}
