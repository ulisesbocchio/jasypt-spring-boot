package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.exception.IncompatibleEncryptorBeanException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.diagnostics.FailureAnalysis;

import static org.assertj.core.api.Assertions.assertThat;

class IncompatibleEncryptorBeanFailureAnalyzerTest {

    @Test
    void analyzesLegacyJasyptEncryptorBeanWithActionableMigrationGuidance() {
        IncompatibleEncryptorBeanException cause = new IncompatibleEncryptorBeanException(
                "jasyptStringEncryptor", "com.example.MyLegacyEncryptor", true);

        FailureAnalysis analysis = new IncompatibleEncryptorBeanFailureAnalyzer().analyze(cause);

        assertThat(analysis).isNotNull();
        assertThat(analysis.getDescription())
                .contains("jasyptStringEncryptor")
                .contains("com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor")
                .contains("7.0");
        assertThat(analysis.getAction())
                .contains("com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor")
                .contains("jasypt-spring-boot-jasypt-compat");
    }

    @Test
    void analyzesNonJasyptIncompatibleBean() {
        IncompatibleEncryptorBeanException cause = new IncompatibleEncryptorBeanException(
                "customBean", "java.lang.String", false);

        FailureAnalysis analysis = new IncompatibleEncryptorBeanFailureAnalyzer().analyze(cause);

        assertThat(analysis).isNotNull();
        assertThat(analysis.getDescription()).contains("customBean").contains("java.lang.String");
        assertThat(analysis.getAction()).contains("jasypt.encryptor.bean");
    }
}
