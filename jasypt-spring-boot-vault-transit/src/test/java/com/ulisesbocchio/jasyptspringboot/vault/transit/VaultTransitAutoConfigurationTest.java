package com.ulisesbocchio.jasyptspringboot.vault.transit;

import com.sun.net.httpserver.HttpServer;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextFormat;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextInspector;
import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsEnvelopeEncryptor;
import com.ulisesbocchio.jasyptspringbootstarter.JasyptSpringBootAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VaultTransitAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JasyptSpringBootAutoConfiguration.class,
                    VaultTransitAutoConfiguration.class));

    @Test
    void endToEndLoopbackHttpVaultTransitEncryptAndSpringDecrypt() throws IOException {
        AtomicReference<String> seenToken = new AtomicReference<>();
        AtomicReference<String> seenNamespace = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/v1/transit/encrypt/app-key", exchange -> {
                seenToken.set(exchange.getRequestHeaders().getFirst("X-Vault-Token"));
                seenNamespace.set(exchange.getRequestHeaders().getFirst("X-Vault-Namespace"));
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String b64Plain = HttpVaultTransitClient.extractDataStringField("{\"data\":" + body + "}", "plaintext");
                byte[] raw = Base64.getDecoder().decode(b64Plain);
                String vaultCt = "vault:v1:" + Base64.getEncoder().encodeToString(xor(raw, (byte) 0x3C));
                byte[] resp = ("{\"data\":{\"ciphertext\":\"" + vaultCt + "\"}}").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, resp.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(resp);
                }
            });
            server.createContext("/v1/transit/decrypt/app-key", exchange -> {
                seenToken.set(exchange.getRequestHeaders().getFirst("X-Vault-Token"));
                seenNamespace.set(exchange.getRequestHeaders().getFirst("X-Vault-Namespace"));
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String vaultCt = HttpVaultTransitClient.extractDataStringField("{\"data\":" + body + "}", "ciphertext");
                String b64Cipher = vaultCt.substring("vault:v1:".length());
                byte[] raw = xor(Base64.getDecoder().decode(b64Cipher), (byte) 0x3C);
                String b64Plain = Base64.getEncoder().encodeToString(raw);
                byte[] resp = ("{\"data\":{\"plaintext\":\"" + b64Plain + "\"}}").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, resp.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(resp);
                }
            });
            server.start();
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

            VaultTransitProperties writerProps = new VaultTransitProperties();
            writerProps.setUri(baseUrl);
            writerProps.setToken("s.synthetic-test-token");
            writerProps.setNamespace("team-a");
            writerProps.setKeyName("app-key");

            KmsEnvelopeEncryptor writer = new KmsEnvelopeEncryptor(KmsEnvelopeEncryptor.Config
                    .builder(new VaultTransitKeyWrapper(new HttpVaultTransitClient(writerProps)))
                    .keyId("vault-k1")
                    .build());
            String encrypted = writer.encrypt("vault-transit-secret-value");

            assertThat(CiphertextInspector.inspect(encrypted).format()).isEqualTo(CiphertextFormat.JSB_V3_KMS_ENVELOPE);
            assertThat(CiphertextInspector.inspect(encrypted).algorithm()).isEqualTo("KMS-Envelope(vault-transit)+XAES-256-GCM");

            runner.withPropertyValues(
                            "jasypt.encryptor.kms.vault.uri=" + baseUrl,
                            "jasypt.encryptor.kms.vault.token=s.synthetic-test-token",
                            "jasypt.encryptor.kms.vault.namespace=team-a",
                            "jasypt.encryptor.kms.vault.key-name=app-key",
                            "jasypt.encryptor.kms.vault.key-alias-id=vault-k1",
                            "app.secret=ENC(" + encrypted + ")"
                    )
                    .run(ctx -> {
                        assertThat(ctx).hasBean("jasyptStringEncryptor");
                        assertThat(ctx.getEnvironment().getProperty("app.secret")).isEqualTo("vault-transit-secret-value");
                        assertThat(seenToken.get()).isEqualTo("s.synthetic-test-token");
                        assertThat(seenNamespace.get()).isEqualTo("team-a");
                    });
        } finally {
            server.stop(0);
        }
    }

    @Test
    void enforcesHttpsAndSafePathSegmentsAndRedactsTokenInToString() {
        assertThatThrownBy(() -> HttpVaultTransitClient.validateBaseUri("http://vault.example.com:8200", false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("plaintext HTTP");
        assertThat(HttpVaultTransitClient.validateBaseUri("https://vault.example.com:8200", false).getHost())
                .isEqualTo("vault.example.com");
        assertThat(HttpVaultTransitClient.validateBaseUri("http://127.0.0.1:8200", false).getHost())
                .isEqualTo("127.0.0.1");
        assertThatThrownBy(() -> HttpVaultTransitClient.validateMount("../secret"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> HttpVaultTransitClient.validateKeyName("key/../../evil"))
                .isInstanceOf(IllegalArgumentException.class);

        VaultTransitProperties props = new VaultTransitProperties();
        props.setToken("s.super-secret-token");
        assertThat(props.toString()).doesNotContain("super-secret-token").contains("[REDACTED]");
    }

    @Test
    void backsOffWhenUriOrKeyNameNotConfigured() {
        runner.run(ctx -> assertThat(ctx).doesNotHaveBean(VaultTransitAutoConfiguration.class));
    }

    private static byte[] xor(byte[] data, byte mask) {
        byte[] out = new byte[data.length];
        for (int i = 0; i < data.length; i++) {
            out[i] = (byte) (data[i] ^ mask);
        }
        return out;
    }
}
