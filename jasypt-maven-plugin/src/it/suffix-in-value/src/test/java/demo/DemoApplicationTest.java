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
 * Runs after the encrypt goal: the application must read back the whole of each value, including what follows the
 * first ')'.
 */
@SpringBootTest(properties = "jasypt.encryptor.password=it-password")
class DemoApplicationTest {

    @Autowired
    Environment environment;

    @Test
    void nothingOfAValueWasLeftInPlainText() throws Exception {
        String file = new String(Files.readAllBytes(Paths.get("src/main/resources/application.yml")), StandardCharsets.UTF_8);

        String encrypted = "ENC\\([A-Za-z0-9+/=]+\\)";
        assertThat(file).doesNotContain("DEC(").matches("(?s).*\n"
                + "  quoted: \"" + encrypted + "\"   # the secret is aaa\\)bbb in both files\n"
                + "  single: '" + encrypted + "' # single quotes \\(too\\)\n"
                + "  bare: " + encrypted + " # rotate \\(monthly\\)\n"
                + "  plain: " + encrypted + "\n"
                + "  list: \\[\"" + encrypted + "\", \"" + encrypted + "\"]\n");
    }

    @Test
    void theApplicationDecryptsTheWholeValues() {
        assertThat(environment.getProperty("app.user")).isEqualTo("demo");
        assertThat(environment.getProperty("app.quoted")).isEqualTo("aaa)bbb");
        assertThat(environment.getProperty("app.single")).isEqualTo("ccc)ddd");
        assertThat(environment.getProperty("app.bare")).isEqualTo("eee)fff");
        assertThat(environment.getProperty("app.plain")).isEqualTo("ggg)hhh");
        assertThat(environment.getProperty("app.list[0]")).isEqualTo("i)j");
        assertThat(environment.getProperty("app.list[1]")).isEqualTo("k)l");
    }
}
