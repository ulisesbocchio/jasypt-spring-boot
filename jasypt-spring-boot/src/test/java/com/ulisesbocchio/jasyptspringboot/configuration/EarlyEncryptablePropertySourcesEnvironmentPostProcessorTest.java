package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EarlyEncryptablePropertySourcesEnvironmentPostProcessorTest {

    @Test
    void wrapsAndDecryptsPropertySourcesWhenOptedIn() {
        StandardEnvironment environment = environment(true);
        String encrypted = new DefaultLazyEncryptor(environment).encrypt("secret");
        environment.getPropertySources().addFirst(new MapPropertySource("remote", Map.of("credential", "ENC(" + encrypted + ")")));

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertThat(environment.getPropertySources().get("remote")).isInstanceOf(EncryptablePropertySource.class);
        assertThat(environment.getProperty("credential")).isEqualTo("secret");
    }

    @Test
    void leavesPropertySourcesAloneByDefault() {
        StandardEnvironment environment = environment(false);
        String encrypted = new DefaultLazyEncryptor(environment).encrypt("secret");
        environment.getPropertySources().addFirst(new MapPropertySource("remote", Map.of("credential", "ENC(" + encrypted + ")")));

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertThat(environment.getPropertySources().get("remote")).isNotInstanceOf(EncryptablePropertySource.class);
        assertThat(environment.getProperty("credential")).isEqualTo("ENC(" + encrypted + ")");
    }

    private StandardEnvironment environment(boolean early) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("settings", Map.of(
                "jasypt.encryptor.password", "password",
                "jasypt.encryptor.early", early)));
        return environment;
    }
}
