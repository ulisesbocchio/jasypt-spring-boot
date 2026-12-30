package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "cli.test.custom-encryptor", havingValue = "true")
public class CliCustomEncryptorConfiguration {
    @Bean
    StringEncryptor cliTestEncryptor(Environment environment) {
        String password = environment.getProperty("jasypt.encryptor.password");
        return new StringEncryptor() {
            @Override
            public String encrypt(String message) {
                return "custom-" + ("custom-${missing:fallback}".equals(password) ? "literal" : "incorrect");
            }

            @Override
            public String decrypt(String encryptedMessage) {
                return encryptedMessage;
            }
        };
    }
}
