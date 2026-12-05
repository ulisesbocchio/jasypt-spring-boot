package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
import com.ulisesbocchio.jasyptmavenplugin.encrypt.EncryptionService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The goals read the configuration of the project they run on, which is written for the project's application, not
 * for the one the plugin starts.
 */
class ProjectConfigurationTest extends MojoTestSupport {

    private static String lastLine(String log) {
        String[] lines = log.trim().split("\\R");
        return lines[lines.length - 1];
    }

    private void projectConfiguration(String contents) throws Exception {
        file("config/application.properties", contents);
        systemProperty("spring.config.location", "file:" + dir.resolve("config").toAbsolutePath() + "/");
    }

    @Test
    void readsTheEncryptorSettingsFromTheProjectConfiguration() throws Exception {
        systemProperty("jasypt.encryptor.password", null);
        projectConfiguration("jasypt.encryptor.password=password-from-the-project\n");

        String log = execute(set(new EncryptValueMojo(), "value", "s3cret"));

        assertThat(TestEncryptors.withPassword("password-from-the-project")
                .decrypt(TestEncryptors.encryptedValues(lastLine(log)).get(0))).isEqualTo("s3cret");
    }

    @Test
    void readsTheConfigurationOfTheActiveProfile() throws Exception {
        systemProperty("jasypt.encryptor.password", null);
        systemProperty("spring.profiles.active", "dev");
        projectConfiguration("some.property=value\n");
        file("config/application-dev.properties", "jasypt.encryptor.password=password-from-the-profile\n");

        String log = execute(set(new EncryptValueMojo(), "value", "s3cret"));

        assertThat(log).contains("Active Profiles: dev");
        assertThat(TestEncryptors.withPassword("password-from-the-profile")
                .decrypt(TestEncryptors.encryptedValues(lastLine(log)).get(0))).isEqualTo("s3cret");
    }

    /**
     * https://github.com/ulisesbocchio/jasypt-spring-boot/issues/346
     */
    @Test
    void springMainSettingsOfTheProjectAreNotApplied() throws Exception {
        projectConfiguration("spring.main.web-application-type=servlet\n"
                + "spring.main.sources=com.example.NotOnThePluginClassPath\n"
                + "spring.main.banner-mode=console\n"
                + "spring.main.allow-circular-references=true\n");

        String log = execute(set(new EncryptValueMojo(), "value", "s3cret"));

        assertThat(lastLine(log)).startsWith("ENC(");
        assertThat(log).doesNotContain("Spring Boot ::");
    }

    /**
     * https://github.com/ulisesbocchio/jasypt-spring-boot/issues/347
     */
    @Test
    void loggingSettingsOfTheProjectAreNotApplied() throws Exception {
        Path logFile = dir.resolve("project.log");
        projectConfiguration("logging.config=classpath:logback-of-the-project.xml\n"
                + "logging.file.name=" + logFile.toString().replace('\\', '/') + "\n"
                + "logging.level.root=OFF\n");
        int shutdownHandlersBefore = shutdownHandlerCount();

        String log = execute(set(new EncryptValueMojo(), "value", "s3cret"));

        assertThat(lastLine(log)).startsWith("ENC(");
        assertThat(Files.exists(logFile)).isFalse();
        assertThat(shutdownHandlerCount()).isEqualTo(shutdownHandlersBefore);
    }

    @Test
    void theApplicationIsClosedWhenTheGoalEnds() throws Exception {
        AtomicReference<ConfigurableApplicationContext> seen = new AtomicReference<>();
        AbstractJasyptMojo mojo = new AbstractJasyptMojo() {
            @Override
            void run(EncryptionService encryptionService, ConfigurableApplicationContext context, String encryptPrefix, String encryptSuffix, String decryptPrefix, String decryptSuffix) {
                assertThat(context.isActive()).isTrue();
                assertThat(context.getEnvironment()).isSameAs(getEnvironment());
                seen.set(context);
            }
        };

        execute(mojo);

        assertThat(seen.get()).isNotNull();
        assertThat(seen.get().isActive()).isFalse();
    }

    /**
     * What Spring Boot would run at JVM shutdown. Under Maven that is after the plugin's class loader is gone.
     */
    private static int shutdownHandlerCount() throws Exception {
        Object handlers = SpringApplication.getShutdownHandlers();
        for (java.lang.reflect.Field field : handlers.getClass().getDeclaredFields()) {
            if (java.util.Collection.class.isAssignableFrom(field.getType())) {
                field.setAccessible(true);
                return ((java.util.Collection<?>) field.get(handlers)).size();
            }
        }
        throw new IllegalStateException("No handler collection found in " + handlers.getClass());
    }
}
