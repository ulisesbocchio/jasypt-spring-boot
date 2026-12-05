package demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

/**
 * Runs after the encrypt goal: the application must read back what the plugin wrote.
 */
@SpringBootTest(properties = "jasypt.encryptor.password=it-password")
class DemoApplicationTest {

    @Autowired
    Environment environment;

    @Test
    void theFileWasEncryptedByThePlugin() throws Exception {
        String file = new String(Files.readAllBytes(Paths.get("src/main/resources/application.properties")), StandardCharsets.UTF_8);

        assertThat(file).doesNotContain("DEC(").doesNotContain("s3cret-db-pass").contains("app.db.password=ENC(");
    }

    @Test
    void theApplicationDecryptsWhatThePluginEncrypted() {
        assertThat(environment.getProperty("app.db.username")).isEqualTo("demo");
        assertThat(environment.getProperty("app.db.password")).isEqualTo("s3cret-db-pass");
        assertThat(environment.getProperty("app.api.key")).isEqualTo("key with spaces & symbols $1 = : #!");
        assertThat(environment.getProperty("app.suffix.in.value")).isEqualTo("aaa)bbb");
    }
}
