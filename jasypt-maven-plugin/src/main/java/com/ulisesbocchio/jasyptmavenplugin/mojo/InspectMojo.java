package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.encrypt.AtomicFileWriter;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextFinding;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.CiphertextInspector;
import com.ulisesbocchio.jasyptspringboot.crypto.inspect.InspectedProperty;
import lombok.extern.slf4j.Slf4j;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Inspects {@code ENC(...)} wire formats across files, directories, or a single value without requiring any
 * encryption key and without ever decrypting plaintext. Supports text, JSON, and CycloneDX 1.6 CBOM output as well
 * as {@code failOn} CI policy gates.
 *
 * @since 7.1.0
 */
@Mojo(name = "inspect", defaultPhase = LifecyclePhase.VERIFY, requiresProject = false, threadSafe = true)
@Slf4j
public class InspectMojo extends AbstractMojo {

    private static final Set<String> IGNORED_DIRS = Set.of(
            ".git", "target", "build", "node_modules", ".gradle", ".idea"
    );

    @Parameter(property = "jasypt.plugin.path")
    private String path;

    @Parameter(property = "jasypt.plugin.dir")
    private String dir;

    @Parameter(property = "jasypt.plugin.value")
    private String value;

    @Parameter(property = "jasypt.plugin.format", defaultValue = "text")
    private String format = "text";

    @Parameter(property = "jasypt.plugin.failOn")
    private String failOn;

    @Parameter(property = "jasypt.plugin.outputFile")
    private String outputFile;

    @Parameter(property = "jasypt.plugin.encoding", defaultValue = "${project.build.sourceEncoding}")
    private String encoding = null;

    @Parameter(property = "jasypt.plugin.encrypt.prefix", defaultValue = "ENC(")
    private String encryptPrefix = "ENC(";

    @Parameter(property = "jasypt.plugin.encrypt.suffix", defaultValue = ")")
    private String encryptSuffix = ")";

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        String normalizedFormat = format == null ? "text" : format.trim().toLowerCase(Locale.ROOT);
        if (!"text".equals(normalizedFormat) && !"json".equals(normalizedFormat) && !"cbom".equals(normalizedFormat)) {
            throw new MojoExecutionException("jasypt.plugin.format must be text, json, or cbom");
        }
        Set<CiphertextFinding> failOnSet;
        try {
            failOnSet = CiphertextFinding.parseFailOn(failOn);
        } catch (IllegalArgumentException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        }
        Charset charset;
        if (encoding == null || encoding.trim().isEmpty()) {
            charset = StandardCharsets.UTF_8;
        } else {
            try {
                charset = Charset.forName(encoding.trim());
            } catch (IllegalArgumentException e) {
                throw new MojoExecutionException("Unknown jasypt.plugin.encoding '" + encoding + "'", e);
            }
        }

        List<InspectedProperty> inspected = new ArrayList<>();
        boolean hasExplicitValue = value != null;
        if (hasExplicitValue) {
            String trimmed = value.trim();
            String token = trimmed.startsWith(encryptPrefix) && trimmed.endsWith(encryptSuffix)
                    && trimmed.length() >= encryptPrefix.length() + encryptSuffix.length()
                    ? trimmed.substring(encryptPrefix.length(), trimmed.length() - encryptSuffix.length())
                    : trimmed;
            inspected.add(new InspectedProperty("<value>", 1, "", CiphertextInspector.inspect(token)));
        }
        if (dir != null && !dir.isBlank()) {
            Path root = Path.of(stripFilePrefix(dir));
            if (!Files.isDirectory(root)) {
                throw new MojoExecutionException("jasypt.plugin.dir is not a directory: " + dir);
            }
            for (Path candidate : collectConfigFiles(root)) {
                String label = root.relativize(candidate).toString().replace('\\', '/');
                inspected.addAll(CiphertextInspector.inspectText(label, readFile(candidate, charset), encryptPrefix, encryptSuffix));
            }
        }
        if (path != null && !path.isBlank()) {
            Path filePath = Path.of(stripFilePrefix(path));
            inspected.addAll(CiphertextInspector.inspectText(filePath.toString(), readFile(filePath, charset), encryptPrefix, encryptSuffix));
        } else if (!hasExplicitValue && (dir == null || dir.isBlank())) {
            Path defaultPath = Path.of("src/main/resources/application.properties");
            if (!Files.isRegularFile(defaultPath)) {
                throw new MojoExecutionException("Provide jasypt.plugin.path, jasypt.plugin.dir, or jasypt.plugin.value");
            }
            inspected.addAll(CiphertextInspector.inspectText(defaultPath.toString(), readFile(defaultPath, charset), encryptPrefix, encryptSuffix));
        }

        String toolVersion = resolvePluginVersion();
        String rendered = switch (normalizedFormat) {
            case "json" -> CiphertextInspector.formatJson(inspected);
            case "cbom" -> CiphertextInspector.formatCbomJson(inspected, toolVersion);
            default -> CiphertextInspector.formatText(inspected);
        };

        if (outputFile != null && !outputFile.isBlank()) {
            Path out = Path.of(outputFile);
            try {
                Path parent = out.toAbsolutePath().getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                AtomicFileWriter.write(out, rendered, StandardCharsets.UTF_8);
                log.info("Wrote jasypt inspect ({}) report to {}", normalizedFormat, out);
            } catch (IOException e) {
                throw new MojoExecutionException("Unable to write inspect output file " + out, e);
            }
        } else {
            log.info("\n{}", rendered);
        }

        if (CiphertextInspector.matchesFailOn(inspected, failOnSet)) {
            throw new MojoFailureException("Jasypt inspect policy check failed: one or more encrypted values matched jasypt.plugin.failOn=" + failOn);
        }
    }

    private static String stripFilePrefix(String raw) {
        String trimmed = raw.trim();
        return trimmed.startsWith("file:") ? trimmed.substring("file:".length()) : trimmed;
    }

    private static String readFile(Path file, Charset charset) throws MojoExecutionException {
        try {
            byte[] bytes = Files.readAllBytes(file);
            return charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new MojoExecutionException("Unable to decode " + file + " as " + charset.name(), e);
        } catch (IOException e) {
            throw new MojoExecutionException("Unable to read " + file, e);
        }
    }

    private static List<Path> collectConfigFiles(Path root) throws MojoExecutionException {
        List<Path> found = new ArrayList<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!dir.equals(root)) {
                        Path name = dir.getFileName();
                        if (name != null && IGNORED_DIRS.contains(name.toString())) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    Path name = file.getFileName();
                    if (name != null) {
                        String lower = name.toString().toLowerCase(Locale.ROOT);
                        if (lower.endsWith(".properties") || lower.endsWith(".yml") || lower.endsWith(".yaml")) {
                            found.add(file);
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new MojoExecutionException("Unable to scan directory " + root, e);
        }
        found.sort(Comparator.comparing(Path::toString));
        return found;
    }

    private static String resolvePluginVersion() {
        Package pkg = InspectMojo.class.getPackage();
        String v = pkg != null ? pkg.getImplementationVersion() : null;
        return (v != null && !v.isBlank()) ? v : "dev";
    }
}
