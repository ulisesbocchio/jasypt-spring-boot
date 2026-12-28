package com.ulisesbocchio.jasyptmavenplugin.encrypt;

import com.ulisesbocchio.jasyptmavenplugin.TestEncryptors;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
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
     * What version 4.0.4 wrote for these lines. A value ends at the first suffix, so quotes, comments and other text
     * after the placeholder stay as they are, also when they contain the suffix.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "i: \"DEC(aaa)\" # note (x)                | i: \"ENC(azE6YWFh)\" # note (x)",
            "j: DEC(aaa) (see docs)                    | j: ENC(azE6YWFh) (see docs)",
            "k: \"DEC(aaa)\"                           | k: \"ENC(azE6YWFh)\"",
            "k: \"DEC(aaa)\" # note                    | k: \"ENC(azE6YWFh)\" # note",
            "k: \"DEC(aaa)\"   # the (first) note      | k: \"ENC(azE6YWFh)\"   # the (first) note",
            "k: 'DEC(aaa)' # note (x)                  | k: 'ENC(azE6YWFh)' # note (x)",
            "k: DEC(aaa) # note (x)                    | k: ENC(azE6YWFh) # note (x)",
            "k=DEC(aaa) and (two) more                 | k=ENC(azE6YWFh) and (two) more",
            "k: [DEC(aaa), (other)]                    | k: [ENC(azE6YWFh), (other)]",
            "k: {\"a\": \"DEC(aaa)\", \"b\": \"(x)\"}     | k: {\"a\": \"ENC(azE6YWFh)\", \"b\": \"(x)\"}",
    })
    void valueEndsAtTheFirstSuffixWhateverFollows(String line, String expected) {
        assertThat(encryptor.encrypt("aaa")).isEqualTo("azE6YWFh");

        assertThat(encrypt("first=1\n" + line + "\nlast=(9)\n")).isEqualTo("first=1\n" + expected + "\nlast=(9)\n");
        assertThat(encrypt(line)).isEqualTo(expected);
        assertThat(encrypt(line + "\r\nnext=DEC(aaa)\r\n")).isEqualTo(expected + "\r\nnext=ENC(azE6YWFh)\r\n");
        assertThat(decrypt(expected + "\n")).isEqualTo(line + "\n");
    }

    /**
     * A value that contains the suffix is not supported: it is cut at the first suffix and the rest stays in the
     * file as it was. Open as https://github.com/ulisesbocchio/jasypt-spring-boot/issues/324; the way around it is a
     * prefix and suffix that do not occur in the value.
     */
    @Test
    void aValueThatContainsTheSuffixIsCutAtTheFirstSuffix() {
        assertThat(encrypt("password=DEC(aaa)bbb)\n")).isEqualTo("password=" + enc("aaa") + "bbb)\n");
        assertThat(encrypt("password: \"DEC(aaa)bbb)\" # note\n")).isEqualTo("password: \"" + enc("aaa") + "bbb)\" # note\n");
        assertThat(encrypt("list: [DEC(a)b), other]\n")).isEqualTo("list: [" + enc("a") + "b), other]\n");
        assertThat(service.encrypt("a=<<x>>y>>\n", "{{", "}}", "<<", ">>")).isEqualTo("a={{" + encryptor.encrypt("x") + "}}y>>\n");

        assertThat(service.encrypt("password=DEC[[aaa)bbb]]\n", "ENC(", ")", "DEC[[", "]]")).isEqualTo("password=" + enc("aaa)bbb") + "\n");
    }

    @Test
    void base64PlaintextMarkerAllowsAValueToContainTheSuffix() {
        assertThat(encrypt("password=DEC(base64:YWFhKWJiYg==)\n"))
                .isEqualTo("password=" + enc("aaa)bbb") + "\n");
    }

    @Test
    void invalidBase64PlaintextMarkerFailsClearly() {
        assertThatThrownBy(() -> encrypt("password=DEC(base64:not-base64)\n"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid base64 plaintext marker");
    }

    @Test
    void singleValueDecodesTheMarkerExactlyOnce() {
        assertThat(service.encryptValue("base64:YWFhKWJiYg==")).isEqualTo(encryptor.encrypt("aaa)bbb"));
        assertThat(service.encryptValue("base64:YmFzZTY0OllRPT0=")).isEqualTo(encryptor.encrypt("base64:YQ=="));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/w==", "wyg=", "4oI="})
    void markerRejectsMalformedUtf8(String encoded) {
        assertThatThrownBy(() -> service.encryptValue("base64:" + encoded))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid base64 plaintext marker");
        assertThatThrownBy(() -> encrypt("password=DEC(base64:" + encoded + ")\n"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid base64 plaintext marker");
    }

    @Test
    void reencryptDoesNotDecodeMarkersInExistingPlaintext() {
        String input = enc("base64:YWFhKWJiYg==");
        assertThat(service.reencrypt(input, service, "ENC(", ")")).isEqualTo(input);
    }

    /**
     * The whole of 4.0.4's placeholder handling, copied from its EncryptionService, as the reference for what
     * <code>encrypt</code> and <code>decrypt</code> have to produce.
     */
    private String asVersion404(String text, String sourcePrefix, String sourceSuffix, String targetPrefix, String targetSuffix,
                                java.util.function.Function<String, String> mutator) {
        String regExSpecialCharsRE = "<([{\\^-=$!|]})?*+.>".replaceAll(".", "\\\\$0");
        java.util.regex.Pattern reCharsREP = java.util.regex.Pattern.compile("[" + regExSpecialCharsRE + "]");
        String regex = reCharsREP.matcher(sourcePrefix).replaceAll("\\\\$0") + "(.*?)" + reCharsREP.matcher(sourceSuffix).replaceAll("\\\\$0");
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(regex, java.util.regex.Pattern.DOTALL).matcher(text);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            String replacement = targetPrefix + mutator.apply(matcher.group(1)) + targetSuffix;
            matcher.appendReplacement(result, "");
            result.append(replacement);
        }
        matcher.appendTail(result);
        return result.toString();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "ENC(    | )  | DEC(    | )",
            "CIPHER{ | }  | PLAIN[  | ]",
            "{{      | }} | <<      | >>",
            "ENC('   | ') | DEC('   | ')",
    })
    void encryptWritesWhatVersion404Wrote(String encryptPrefix, String encryptSuffix, String decryptPrefix, String decryptSuffix) {
        String[] values = {"aaa", "", "aaa" + decryptSuffix + "bbb", "f(x) = (y)", "it's", "two words", "line one\n  line two", "$1 \\ ${x}"};
        String[] before = {"k: ", "k=", "k: \"", "k: '", "k: [", "k = x "};
        String[] after = {"", "\"", "'", " # note (x)", "\" # note (x)", "\"   # the secret is in both files)", " (see docs)", "]", ", other]",
                decryptSuffix, " " + decryptSuffix + " ", "#" + decryptSuffix, " and " + decryptPrefix + "more" + decryptSuffix, " and " + encryptPrefix + "x" + encryptSuffix};
        StringBuilder all = new StringBuilder();
        int cases = 0;
        for (String value : values) {
            for (String head : before) {
                for (String tail : after) {
                    String line = head + decryptPrefix + value + decryptSuffix + tail;
                    for (String text : new String[]{line, "first=1\n" + line + "\nlast=(9)\n", line + "\r\n" + line + "\r\n"}) {
                        String encrypted = service.encrypt(text, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
                        assertThat(encrypted).as(text)
                                .isEqualTo(asVersion404(text, decryptPrefix, decryptSuffix, encryptPrefix, encryptSuffix, encryptor::encrypt));
                        cases++;
                    }
                    all.append(line).append('\n');
                }
            }
        }
        String file = all.toString();
        String encrypted = service.encrypt(file, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
        assertThat(encrypted).isEqualTo(asVersion404(file, decryptPrefix, decryptSuffix, encryptPrefix, encryptSuffix, encryptor::encrypt));
        assertThat(cases).isEqualTo(values.length * before.length * after.length * 3);
    }

    @Test
    void decryptWritesWhatVersion404Wrote() {
        String file = "a=" + enc("one") + "\nb: \"" + enc("aaa)bbb") + "\" # note (x)\nc: [" + enc("x") + ", " + enc("") + "] (see docs)\nd=DEC(pending)\n";

        assertThat(decrypt(file)).isEqualTo(asVersion404(file, "ENC(", ")", "DEC(", ")", encryptor::decrypt))
                .isEqualTo("a=DEC(one)\nb: \"DEC(aaa)bbb)\" # note (x)\nc: [DEC(x), DEC()] (see docs)\nd=DEC(pending)\n");
    }

    @Test
    void customPrefixesAndSuffixesAreTakenLiterally() {
        String input = "a=PLAIN[top secret]\nb=DEC(untouched)\nc=${x}.*\n";

        String encrypted = service.encrypt(input, "CIPHER{", "}", "PLAIN[", "]");

        assertThat(encrypted).isEqualTo("a=CIPHER{" + encryptor.encrypt("top secret") + "}\nb=DEC(untouched)\nc=${x}.*\n");
        assertThat(service.decrypt(encrypted, "CIPHER{", "}", "PLAIN[", "]")).isEqualTo(input);
    }

    @Test
    void encryptValueAndDecryptValueUseTheEncryptor() {
        assertThat(service.encryptValue("v")).isEqualTo(encryptor.encrypt("v"));
        assertThat(service.decryptValue(encryptor.encrypt("v"))).isEqualTo("v");
    }

    @Test
    void decryptFailureDoesNotExposeCiphertextAndSaysWhatToCheck() {
        String foreign = TestEncryptors.reversible("other").encrypt("v");

        assertThatThrownBy(() -> decrypt("a=ENC(" + foreign + ")\n"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining(foreign)
                .hasMessageContaining("jasypt.encryptor.*")
                .hasCauseInstanceOf(org.jasypt.exceptions.EncryptionOperationNotPossibleException.class);
        assertThatThrownBy(() -> service.decryptValue(foreign)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void decryptFailureMessageOmitsLongValuesCompletely() {
        String foreign = TestEncryptors.reversible("other").encrypt("a rather long value that makes a long ciphertext");

        assertThatThrownBy(() -> service.decryptValue(foreign))
                .hasMessageNotContaining(foreign.substring(0, 40))
                .hasMessageContaining("jasypt.encryptor.*");
    }

    @Test
    void decryptFailureDoesNotIncludeControlCharactersFromInput() {
        StringEncryptor rejecting = new StringEncryptor() {
            public String encrypt(String value) {
                return value;
            }

            public String decrypt(String value) {
                throw new EncryptionOperationNotPossibleException();
            }
        };
        String input = "synthetic-ciphertext\ninjected\u001b[31m";

        assertThatThrownBy(() -> new EncryptionService(rejecting).decryptValue(input))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("synthetic-ciphertext")
                .hasMessageNotContaining("\n")
                .hasMessageNotContaining("\u001b")
                .hasMessageContaining("jasypt.encryptor.*")
                .hasCauseInstanceOf(EncryptionOperationNotPossibleException.class);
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
        String input = "password=DEC(aaa-bbb)\nother: DEC(s3cret)\n";

        String encrypted = real.encrypt(input, "ENC(", ")", "DEC(", ")");

        assertThat(encrypted).doesNotContain("DEC(").doesNotContain("s3cret");
        assertThat(TestEncryptors.encryptedValues(encrypted)).hasSize(2);
        assertThat(real.decrypt(encrypted, "ENC(", ")", "DEC(", ")")).isEqualTo(input);
        assertThat(real.getEncryptableProperties()).isNotNull();
    }

    @Test
    void handlesManyUnclosedPrefixesInLinearTimeWithoutModifyingInput() {
        String unclosed = "DEC(".repeat(10_000) + "tail";
        long startNanos = System.nanoTime();
        String result = encrypt(unclosed);
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;

        assertThat(result).isSameAs(unclosed);
        assertThat(elapsedMs).isLessThan(1_000L);
    }
}
