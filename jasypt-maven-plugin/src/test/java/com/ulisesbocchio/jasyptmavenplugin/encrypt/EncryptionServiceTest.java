package com.ulisesbocchio.jasyptmavenplugin.encrypt;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
import org.jasypt.encryption.StringEncryptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EncryptionServiceTest {

    private final StringEncryptor encryptor = TestEncryptors.reversible("k1");
    private final EncryptionService service = new EncryptionService(encryptor);

    private String encrypt(String input) {
        return service.encrypt(input, "ENC(", ")", "DEC(", ")");
    }

    private String decrypt(String input) {
        return service.decrypt(input, "ENC(", ")", "DEC(", ")");
    }

    private String enc(String value) {
        return "ENC(" + encryptor.encrypt(value) + ")";
    }

    @Test
    void encryptsEveryPlaceholderAndNothingElse() {
        String input = "# a comment (with parentheses)\n"
                + "user=demo\n"
                + "password=DEC(s3cret)\n"
                + "\n"
                + "api.key = DEC(key with spaces)\n"
                + "plain=value\n";

        assertThat(encrypt(input)).isEqualTo("# a comment (with parentheses)\n"
                + "user=demo\n"
                + "password=" + enc("s3cret") + "\n"
                + "\n"
                + "api.key = " + enc("key with spaces") + "\n"
                + "plain=value\n");
    }

    @Test
    void decryptsEveryPlaceholderAndNothingElse() {
        String input = "user=demo\npassword=" + enc("s3cret") + "\nother=" + enc("x") + "\nplain=(value)\n";

        assertThat(decrypt(input)).isEqualTo("user=demo\npassword=DEC(s3cret)\nother=DEC(x)\nplain=(value)\n");
    }

    @Test
    void leavesTextWithoutPlaceholdersUntouched() {
        String input = "a=1\nb=(2)\nc=ENC\nd=DEC\n";

        assertThat(encrypt(input)).isEqualTo(input);
        assertThat(decrypt(input)).isEqualTo(input);
    }

    @Test
    void encryptLeavesEncryptedPlaceholdersAlone() {
        String input = "a=" + enc("already") + "\nb=DEC(new)\n";

        assertThat(encrypt(input)).isEqualTo("a=" + enc("already") + "\nb=" + enc("new") + "\n");
    }

    @Test
    void roundTripRestoresTheOriginalText() {
        String input = "spring:\n  datasource:\n    password: DEC(p@ss w0rd)\n    url: jdbc:h2:mem:test\n";

        assertThat(decrypt(encrypt(input))).isEqualTo(input);
    }

    @ParameterizedTest
    @ValueSource(strings = {"$1", "a$b", "back\\slash", "\\$", "${placeholder}", "a=b:c#d!e", "tab\there", "ünï©ödé 密码"})
    void valuesAreTakenLiterally(String value) {
        String encrypted = encrypt("k=DEC(" + value + ")\n");

        assertThat(encrypted).isEqualTo("k=" + enc(value) + "\n");
        assertThat(decrypt(encrypted)).isEqualTo("k=DEC(" + value + ")\n");
    }

    @Test
    void emptyPlaceholderIsEncryptedAsEmptyValue() {
        assertThat(encrypt("k=DEC()\n")).isEqualTo("k=" + enc("") + "\n");
    }

    @Test
    void severalPlaceholdersOnOneLineAreSeparateValues() {
        assertThat(encrypt("tokens: [DEC(alpha), DEC(beta)]\n"))
                .isEqualTo("tokens: [" + enc("alpha") + ", " + enc("beta") + "]\n");
        assertThat(encrypt("{\"user\":\"DEC(u)\",\"password\":\"DEC(p)\"}"))
                .isEqualTo("{\"user\":\"" + enc("u") + "\",\"password\":\"" + enc("p") + "\"}");
        assertThat(encrypt("url=jdbc:x://DEC(user):DEC(pass)@host/db\n"))
                .isEqualTo("url=jdbc:x://" + enc("user") + ":" + enc("pass") + "@host/db\n");
        assertThat(encrypt("a=DEC(one) b=DEC(two)\n"))
                .isEqualTo("a=" + enc("one") + " b=" + enc("two") + "\n");
        assertThat(encrypt("a=DEC(one) b=" + enc("two") + "\n"))
                .isEqualTo("a=" + enc("one") + " b=" + enc("two") + "\n");
    }

    @Test
    void placeholderMaySpanSeveralLines() {
        String input = "key: DEC(line one\n  line two\n  line three)\nnext: value\n";

        assertThat(encrypt(input)).isEqualTo("key: " + enc("line one\n  line two\n  line three") + "\nnext: value\n");
    }

    /**
     * https://github.com/ulisesbocchio/jasypt-spring-boot/issues/324
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "password=DEC(aaa)bbb)        | aaa)bbb",
            "password=DEC(a)b)c)          | a)b)c",
            "password=DEC())              | )",
            "password=DEC(f(x) = (y))     | f(x) = (y)",
            "password: DEC(aaa)bbb)       | aaa)bbb",
            "`password: DEC(aaa)bbb)   `  | aaa)bbb",
            "password: \"DEC(aaa)bbb)\"   | aaa)bbb",
            "password: 'DEC(aaa)bbb)'     | aaa)bbb",
            "password: DEC(aaa)bbb) # why | aaa)bbb",
    })
    void valueMayContainTheSuffixWhenThePlaceholderClosesItsLine(String line, String expectedValue) {
        String encrypted = encrypt("first=1\n" + line + "\nlast=(9)\n");

        assertThat(TestEncryptors.encryptedValues(encrypted)).containsExactly(encryptor.encrypt(expectedValue));
        assertThat(encrypted).doesNotContain("DEC(").startsWith("first=1\n").endsWith("\nlast=(9)\n");
        assertThat(decrypt(encrypted)).isEqualTo("first=1\n" + line + "\nlast=(9)\n");
    }

    @Test
    void valueMayContainTheSuffixOnTheLastLineWithoutLineBreak() {
        assertThat(encrypt("password=DEC(aaa)bbb)")).isEqualTo("password=" + enc("aaa)bbb"));
    }

    @Test
    void valueMayContainTheSuffixWithWindowsLineEndings() {
        assertThat(encrypt("a=DEC(aaa)bbb)\r\nb=DEC(c)\r\n")).isEqualTo("a=" + enc("aaa)bbb") + "\r\nb=" + enc("c") + "\r\n");
    }

    @Test
    void trailingCommentIsNotPartOfTheValue() {
        assertThat(encrypt("password: DEC(secret) # rotate (monthly)\n"))
                .isEqualTo("password: " + enc("secret") + " # rotate (monthly)\n");
    }

    @Test
    void placeholderInTheMiddleOfALineEndsAtTheFirstSuffix() {
        assertThat(encrypt("a=DEC(one) and (two) more\n")).isEqualTo("a=" + enc("one") + " and (two) more\n");
        assertThat(encrypt("list: [DEC(a)b), other]\n")).isEqualTo("list: [" + enc("a") + "b), other]\n");
    }

    @Test
    void customPrefixesAndSuffixesAreTakenLiterally() {
        String input = "a=PLAIN[top secret]\nb=DEC(untouched)\nc=${x}.*\n";

        String encrypted = service.encrypt(input, "CIPHER{", "}", "PLAIN[", "]");

        assertThat(encrypted).isEqualTo("a=CIPHER{" + encryptor.encrypt("top secret") + "}\nb=DEC(untouched)\nc=${x}.*\n");
        assertThat(service.decrypt(encrypted, "CIPHER{", "}", "PLAIN[", "]")).isEqualTo(input);
    }

    @Test
    void customSuffixMayAppearInAValueThatClosesItsLine() {
        assertThat(service.encrypt("a=<<x>>y>>\n", "{{", "}}", "<<", ">>"))
                .isEqualTo("a={{" + encryptor.encrypt("x>>y") + "}}\n");
        assertThat(service.encrypt("a=DEC('it's')\n", "ENC('", "')", "DEC('", "')"))
                .isEqualTo("a=ENC('" + encryptor.encrypt("it's") + "')\n");
    }

    @Test
    void encryptValueAndDecryptValueUseTheEncryptor() {
        assertThat(service.encryptValue("v")).isEqualTo(encryptor.encrypt("v"));
        assertThat(service.decryptValue(encryptor.encrypt("v"))).isEqualTo("v");
    }

    @Test
    void decryptFailureSaysWhichValueAndWhatToCheck() {
        String foreign = TestEncryptors.reversible("other").encrypt("v");

        assertThatThrownBy(() -> decrypt("a=ENC(" + foreign + ")\n"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(foreign)
                .hasMessageContaining("jasypt.encryptor.*")
                .hasCauseInstanceOf(org.jasypt.exceptions.EncryptionOperationNotPossibleException.class);
        assertThatThrownBy(() -> service.decryptValue(foreign)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void decryptFailureMessageAbbreviatesLongValues() {
        String foreign = TestEncryptors.reversible("other").encrypt("a rather long value that makes a long ciphertext");

        assertThatThrownBy(() -> service.decryptValue(foreign))
                .hasMessageContaining(foreign.substring(0, 40) + "...")
                .hasMessageNotContaining(foreign);
    }

    @Test
    void reencryptMovesEncryptedValuesFromTheOldEncryptorToTheNewOne() {
        StringEncryptor oldEncryptor = TestEncryptors.reversible("old");
        String input = "a=ENC(" + oldEncryptor.encrypt("one") + ")\nb=plain\nc: [ENC(" + oldEncryptor.encrypt("two)2") + "), x]\nd=DEC(pending)\n";

        String reencrypted = service.reencrypt(input, new EncryptionService(oldEncryptor), "ENC(", ")");

        assertThat(reencrypted).isEqualTo("a=" + enc("one") + "\nb=plain\nc: [" + enc("two)2") + ", x]\nd=DEC(pending)\n");
    }

    @Test
    void reencryptFailsWhenTheOldEncryptorCannotDecrypt() {
        String input = "a=" + enc("one") + "\n";

        assertThatThrownBy(() -> service.reencrypt(input, new EncryptionService(TestEncryptors.reversible("old")), "ENC(", ")"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void worksWithARealEncryptor() {
        EncryptionService real = new EncryptionService(TestEncryptors.withPassword("test-password"));
        String input = "password=DEC(aaa)bbb)\nother: DEC(s3cret)\n";

        String encrypted = real.encrypt(input, "ENC(", ")", "DEC(", ")");

        assertThat(encrypted).doesNotContain("DEC(").doesNotContain("s3cret");
        assertThat(TestEncryptors.encryptedValues(encrypted)).hasSize(2);
        assertThat(real.decrypt(encrypted, "ENC(", ")", "DEC(", ")")).isEqualTo(input);
        assertThat(real.getEncryptableProperties()).isNotNull();
    }
}
