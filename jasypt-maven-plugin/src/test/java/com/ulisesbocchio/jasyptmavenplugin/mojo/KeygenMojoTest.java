package com.ulisesbocchio.jasyptmavenplugin.mojo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class KeygenMojoTest {

    @TempDir
    Path tempDir;

    @Test
    void generatesSymmetricXaes256GcmKeyToFile() throws Exception {
        Path keyFile = tempDir.resolve("keys/xaes.key");
        KeygenMojo mojo = new KeygenMojo();
        setField(mojo, "suite", "xaes-256-gcm");
        setField(mojo, "out", keyFile.toString());
        mojo.execute();

        assertThat(keyFile).isRegularFile();
        assertThat(Base64.getDecoder().decode(Files.readString(keyFile).trim())).hasSize(32);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
