package com.ulisesbocchio.jasyptspringboot.vault.transit;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure JDK 17 {@link HttpClient} implementation of {@link VaultTransitClient} with zero external dependencies.
 * <p>
 * Enforces {@code https://} for non-loopback hosts unless {@code allowInsecureHttp=true}, validates Vault
 * mount/key path segments against traversal, supports token files (e.g. Vault Agent sink) and {@code VAULT_TOKEN},
 * and avoids logging secret tokens or plaintext keys.
 *
 * @since 7.3.0
 */
public final class HttpVaultTransitClient implements VaultTransitClient {

    private static final Pattern SAFE_MOUNT_RE = Pattern.compile("^[A-Za-z0-9._-]+(?:/[A-Za-z0-9._-]+)*$");
    private static final Pattern SAFE_KEY_RE = Pattern.compile("^[A-Za-z0-9._-]+$");

    private final HttpClient httpClient;
    private final URI encryptUri;
    private final URI decryptUri;
    private final String token;
    private final String tokenFile;
    private final String namespace;
    private final String base64Context;
    private final Duration readTimeout;

    public HttpVaultTransitClient(VaultTransitProperties properties) {
        if (properties == null) {
            throw new IllegalArgumentException("VaultTransitProperties must not be null");
        }
        URI base = validateBaseUri(properties.getUri(), properties.isAllowInsecureHttp());
        String mount = validateMount(properties.getMount());
        String keyName = validateKeyName(properties.getKeyName());
        Duration connectTimeout = properties.getConnectTimeout() != null
                ? properties.getConnectTimeout()
                : Duration.ofSeconds(5);
        this.readTimeout = properties.getReadTimeout() != null
                ? properties.getReadTimeout()
                : Duration.ofSeconds(10);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        String normalizedBase = base.toString();
        if (normalizedBase.endsWith("/")) {
            normalizedBase = normalizedBase.substring(0, normalizedBase.length() - 1);
        }
        this.encryptUri = URI.create(normalizedBase + "/v1/" + mount + "/encrypt/" + keyName);
        this.decryptUri = URI.create(normalizedBase + "/v1/" + mount + "/decrypt/" + keyName);
        this.token = properties.getToken();
        this.tokenFile = properties.getTokenFile();
        this.namespace = (properties.getNamespace() != null && !properties.getNamespace().isBlank())
                ? properties.getNamespace().trim()
                : null;
        this.base64Context = (properties.getContext() != null && !properties.getContext().isEmpty())
                ? Base64.getEncoder().encodeToString(properties.getContext().getBytes(StandardCharsets.UTF_8))
                : null;
    }

    @Override
    public String encrypt(String base64Plaintext) {
        String body = buildPayload("plaintext", base64Plaintext);
        String responseJson = post(encryptUri, body);
        return extractDataStringField(responseJson, "ciphertext");
    }

    @Override
    public String decrypt(String vaultCiphertext) {
        String body = buildPayload("ciphertext", vaultCiphertext);
        String responseJson = post(decryptUri, body);
        return extractDataStringField(responseJson, "plaintext");
    }

    private String buildPayload(String field, String value) {
        StringBuilder sb = new StringBuilder(64 + value.length());
        sb.append("{\"").append(field).append("\":\"").append(escapeJson(value)).append('"');
        if (base64Context != null) {
            sb.append(",\"context\":\"").append(escapeJson(base64Context)).append('"');
        }
        sb.append('}');
        return sb.toString();
    }

    private String post(URI target, String jsonBody) {
        String resolvedToken = resolveToken();
        HttpRequest.Builder req = HttpRequest.newBuilder(target)
                .timeout(readTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("X-Vault-Token", resolvedToken)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        if (namespace != null) {
            req.header("X-Vault-Namespace", namespace);
        }
        try {
            HttpResponse<String> response = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                throw new EncryptionException("Vault Transit request failed with HTTP status " + status);
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EncryptionException("Vault Transit request interrupted", e);
        } catch (IOException e) {
            throw new EncryptionException("Vault Transit HTTP communication failed", e);
        }
    }

    private String resolveToken() {
        if (token != null && !token.isBlank()) {
            return token.trim();
        }
        if (tokenFile != null && !tokenFile.isBlank()) {
            try {
                String fromFile = Files.readString(Path.of(tokenFile.trim()), StandardCharsets.UTF_8).trim();
                if (!fromFile.isEmpty()) {
                    return fromFile;
                }
            } catch (IOException e) {
                throw new EncryptionException("Unable to read Vault token file: " + tokenFile, e);
            }
        }
        String envToken = System.getenv("VAULT_TOKEN");
        if (envToken != null && !envToken.isBlank()) {
            return envToken.trim();
        }
        throw new EncryptionException("Vault token not configured (set jasypt.encryptor.kms.vault.token, token-file, or VAULT_TOKEN)");
    }

    static URI validateBaseUri(String rawUri, boolean allowInsecureHttp) {
        if (rawUri == null || rawUri.isBlank()) {
            throw new IllegalArgumentException("Vault URI must not be blank");
        }
        URI uri = URI.create(rawUri.trim());
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"https".equals(scheme) && !"http".equals(scheme)) {
            throw new IllegalArgumentException("Vault URI scheme must be https (or http for loopback/explicit opt-in): " + scheme);
        }
        if (uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("Vault URI must not contain embedded userinfo credentials");
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("Vault URI must not contain query parameters or fragments");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Vault URI must specify a host");
        }
        if ("http".equals(scheme) && !allowInsecureHttp && !isLoopbackHost(host)) {
            throw new IllegalArgumentException(
                    "Refusing plaintext HTTP Vault URI for non-loopback host '" + host
                            + "'; use https:// or explicitly set jasypt.encryptor.kms.vault.allow-insecure-http=true");
        }
        return uri;
    }

    private static boolean isLoopbackHost(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        return "localhost".equals(lower) || "127.0.0.1".equals(lower) || "::1".equals(lower) || "[::1]".equals(lower);
    }

    static String validateMount(String mount) {
        String trimmed = (mount == null || mount.isBlank()) ? "transit" : mount.trim();
        while (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1);
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.isEmpty() || trimmed.contains("..") || !SAFE_MOUNT_RE.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("Invalid Vault Transit mount path: '" + mount + "'");
        }
        return trimmed;
    }

    static String validateKeyName(String keyName) {
        if (keyName == null || keyName.isBlank()) {
            throw new IllegalArgumentException("Vault Transit keyName must not be blank");
        }
        String trimmed = keyName.trim();
        if (trimmed.contains("..") || !SAFE_KEY_RE.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("Invalid Vault Transit key name: '" + keyName + "'");
        }
        return trimmed;
    }

    static String extractDataStringField(String json, String fieldName) {
        if (json == null || json.isBlank()) {
            throw new EncryptionException("Empty JSON response from Vault Transit");
        }
        // Locate "data" object first, then extract the string property value inside it.
        int dataIdx = json.indexOf("\"data\"");
        if (dataIdx < 0) {
            throw new EncryptionException("Vault Transit response missing 'data' object");
        }
        int braceStart = json.indexOf('{', dataIdx + 6);
        if (braceStart < 0) {
            throw new EncryptionException("Vault Transit response has malformed 'data' object");
        }
        String tail = json.substring(braceStart);
        Pattern fieldPattern = Pattern.compile("\"" + Pattern.quote(fieldName) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
        Matcher m = fieldPattern.matcher(tail);
        if (!m.find()) {
            throw new EncryptionException("Vault Transit response missing data." + fieldName);
        }
        return unescapeJson(m.group(1));
    }

    private static String escapeJson(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String unescapeJson(String s) {
        if (s.indexOf('\\') < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                switch (next) {
                    case '"', '\\', '/' -> sb.append(next);
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> {
                        if (i + 4 < s.length()) {
                            String hex = s.substring(i + 1, i + 5);
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                                i += 4;
                            } catch (NumberFormatException e) {
                                throw new EncryptionException("Malformed Unicode escape in Vault Transit JSON response", e);
                            }
                        }
                    }
                    default -> sb.append(next);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
