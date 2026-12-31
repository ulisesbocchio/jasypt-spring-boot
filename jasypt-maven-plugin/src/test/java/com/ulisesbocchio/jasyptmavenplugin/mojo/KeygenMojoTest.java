package com.ulisesbocchio.jasyptmavenplugin.mojo;

import org.apache.maven.plugin.MojoExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KeygenMojoTest {

    @TempDir
    Path tempDir;

    @Test
    void generatesSymmetricXaes256GcmKeyToFileWith0600EvenWhenOverwriting0644() throws Exception {
        Path keyFile = tempDir.resolve("keys/xaes.key");
        Files.createDirectories(keyFile.getParent());
        Files.writeString(keyFile, "old-placeholder");
        try {
            Files.setPosixFilePermissions(keyFile, PosixFilePermissions.fromString("rw-r--r--"));
        } catch (UnsupportedOperationException ignored) {
            // Non-POSIX
        }

        KeygenMojo mojo = new KeygenMojo();
        setField(mojo, "suite", "xaes-256-gcm");
        setField(mojo, "out", keyFile.toString());
        mojo.execute();

        assertThat(keyFile).isRegularFile();
        assertThat(Base64.getDecoder().decode(Files.readString(keyFile).trim())).hasSize(32);
        try {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(keyFile))).isEqualTo("rw-------");
        } catch (UnsupportedOperationException ignored) {
            // Non-POSIX
        }
    }

    @Test
    void refusesToLogSymmetricOrPqPrivateKeysWithoutOutputPath() throws Exception {
        KeygenMojo sym = new KeygenMojo();
        setField(sym, "suite", "xaes-256-gcm");
        assertThatThrownBy(sym::execute)
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("jasypt.plugin.out");

        KeygenMojo pq = new KeygenMojo();
        setField(pq, "suite", "p384-ml-kem-1024");
        assertThatThrownBy(pq::execute)
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("jasypt.plugin.privateOut");

        KeygenMojo pubOnly = new KeygenMojo();
        setField(pubOnly, "suite", "p384-ml-kem-1024");
        setField(pubOnly, "publicOut", tempDir.resolve("keys/only-pub.pem").toString());
        assertThatThrownBy(pubOnly::execute)
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("jasypt.plugin.privateOut");
        assertThat(tempDir.resolve("keys/only-pub.pem")).doesNotExist();

        KeygenMojo sameOut = new KeygenMojo();
        setField(sameOut, "suite", "p384-ml-kem-1024");
        setField(sameOut, "publicOut", tempDir.resolve("keys/key.pem").toString());
        setField(sameOut, "privateOut", tempDir.resolve("keys/./key.pem").toString());
        assertThatThrownBy(sameOut::execute)
                .isInstanceOf(MojoExecutionException.class)
                .hasMessageContaining("different files");

        // Distinct files across a symlinked parent + ".." must NOT be treated as colliding
        Path realParent = Files.createDirectories(tempDir.resolve("real/sub"));
        Path symlink = tempDir.resolve("link");
        try {
            Files.createSymbolicLink(symlink, realParent);
            Path viaLinkParent = symlink.resolve("../pub.pem"); // resolves to tempDir/real/pub.pem
            Path direct = tempDir.resolve("pub.pem");            // resolves to tempDir/pub.pem
            assertThat(com.ulisesbocchio.jasyptmavenplugin.encrypt.AtomicFileWriter.isSameOutputPath(viaLinkParent, direct))
                    .isFalse();
        } catch (UnsupportedOperationException | java.io.IOException ignored) {
            // Symlinks unavailable on this filesystem
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
