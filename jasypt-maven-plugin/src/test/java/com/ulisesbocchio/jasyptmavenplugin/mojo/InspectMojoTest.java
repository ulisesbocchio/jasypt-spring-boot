package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor;
import org.apache.maven.plugin.MojoFailureException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricStringEncryptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InspectMojoTest {

    @TempDir
    Path tempDir;

    @Test
    void writesCycloneDxCbomAndFailsOnQuantumVulnerableFindings() throws Exception {
        SimpleGCMConfig gcmCfg = new SimpleGCMConfig();
        gcmCfg.setSecretKeyPassword("pw");
        gcmCfg.setSecretKeyIterations(210_000);
        String gcmVal = new SimpleGCMStringEncryptor(gcmCfg).encrypt("gcm-secret");

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        SimpleAsymmetricConfig rsaCfg = new SimpleAsymmetricConfig();
        rsaCfg.setPublicKey(Base64.getEncoder().encodeToString(kp.getPublic().getEncoded()));
        String rsaVal = new SimpleAsymmetricStringEncryptor(rsaCfg).encrypt("rsa-secret");

        Path props = tempDir.resolve("application.properties");
        Files.writeString(props,
                "db.password=ENC(" + gcmVal + ")\napi.token=ENC(" + rsaVal + ")\n",
                StandardCharsets.UTF_8);
        Path cbomOut = tempDir.resolve("target/cbom.json");

        InspectMojo mojo = new InspectMojo();
        setField(mojo, "path", props.toString());
        setField(mojo, "format", "cbom");
        setField(mojo, "outputFile", cbomOut.toString());
        mojo.execute();

        String cbom = Files.readString(cbomOut, StandardCharsets.UTF_8);
        assertThat(cbom)
                .contains("\"bomFormat\": \"CycloneDX\"")
                .contains("\"specVersion\": \"1.6\"")
                .contains("JSB_V2_AES_256_GCM")
                .contains("ASYMMETRIC_HYBRID_V2")
                .doesNotContain("gcm-secret")
                .doesNotContain("rsa-secret");

        // Fail-on policy gate throws MojoFailureException
        InspectMojo gated = new InspectMojo();
        setField(gated, "path", props.toString());
        setField(gated, "failOn", "quantum-vulnerable");
        assertThatThrownBy(gated::execute)
                .isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("failOn=quantum-vulnerable");

        // Explicitly supplied blank value is inspected as INVALID rather than falling back to default file
        InspectMojo blankValue = new InspectMojo();
        setField(blankValue, "value", "   ");
        setField(blankValue, "failOn", "invalid");
        assertThatThrownBy(blankValue::execute)
                .isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("failOn=invalid");
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
