package com.ulisesbocchio.jasyptmavenplugin.mojo;

import org.apache.maven.plugin.Mojo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Runs the goals the way Maven does, minus Maven: the mojo is created, its parameters are set on its fields and
 * {@link Mojo#execute()} is called, which starts the real Spring application. The encryptor settings come from
 * system properties, as they do with <code>mvn -Djasypt.encryptor.password=...</code>.
 */
abstract class MojoTestSupport {

    static final String PASSWORD = "unit-test-password";

    @TempDir
    Path dir;

    private final Map<String, String> originalSystemProperties = new HashMap<>();

    @BeforeEach
    void encryptorPassword() {
        systemProperty("jasypt.encryptor.password", PASSWORD);
    }

    @AfterEach
    void restoreSystemProperties() {
        originalSystemProperties.forEach((key, value) -> {
            if (value == null) {
                System.clearProperty(key);
            } else {
                System.setProperty(key, value);
            }
        });
    }

    void systemProperty(String key, String value) {
        originalSystemProperties.putIfAbsent(key, System.getProperty(key));
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    /** Sets a mojo parameter, the way Maven injects it. */
    static <T extends Mojo> T set(T mojo, String parameter, Object value) {
        for (Class<?> type = mojo.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(parameter);
                field.setAccessible(true);
                field.set(mojo, value);
                return mojo;
            } catch (NoSuchFieldException e) {
                // look in the superclass
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        throw new IllegalArgumentException("No parameter '" + parameter + "' in " + mojo.getClass());
    }

    /** Executes the goal and returns everything it logged or printed. */
    static String execute(Mojo mojo) throws Exception {
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        PrintStream stream = new PrintStream(captured, true, "UTF-8");
        System.setOut(stream);
        System.setErr(stream);
        try {
            mojo.execute();
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
            originalOut.print(captured.toString("UTF-8"));
        }
        return captured.toString("UTF-8");
    }

    Path file(String name, String contents) throws IOException {
        Path file = dir.resolve(name);
        Files.createDirectories(file.getParent());
        Files.write(file, contents.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    static String contents(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    /** The value for the <code>jasypt.plugin.path</code> parameter. */
    static String location(Path file) {
        return "file:" + file.toAbsolutePath();
    }
}
