package com.ulisesbocchio.jasyptmavenplugin.encrypt;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

/**
 * Utility for safely writing configuration files with strict character encoding,
 * symbolic-link protection, and atomic sibling replacement.
 */
public final class AtomicFileWriter {

    private AtomicFileWriter() {
    }

    /**
     * Atomically writes {@code contents} to {@code path} using strict encoding, refusing to overwrite symbolic links.
     *
     * @param path     the target file path
     * @param contents the contents to encode and write
     * @param charset  the character encoding to use
     * @throws IOException if the target is a symbolic link, encoding fails, or the write/move fails
     */
    public static void write(final Path path, final String contents, final Charset charset) throws IOException {
        if (Files.isSymbolicLink(path)) {
            throw new IOException("Refusing to write through symbolic link " + path);
        }
        ByteBuffer encoded = charset.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .encode(CharBuffer.wrap(contents));
        byte[] bytes = new byte[encoded.remaining()];
        encoded.get(bytes);

        Path absoluteTarget = path.toAbsolutePath();
        Path parent = absoluteTarget.getParent();
        if (parent == null) {
            throw new IOException("Target path has no parent directory: " + path);
        }
        Set<PosixFilePermission> existingPermissions = null;
        if (Files.exists(absoluteTarget)) {
            try {
                existingPermissions = Files.getPosixFilePermissions(absoluteTarget);
            } catch (UnsupportedOperationException | IOException ignored) {
                // Non-POSIX filesystem or permissions unavailable
            }
        }
        Path tempFile = Files.createTempFile(parent, ".jasypt-", ".tmp");
        boolean moved = false;
        try {
            if (existingPermissions != null) {
                try {
                    Files.setPosixFilePermissions(tempFile, existingPermissions);
                } catch (UnsupportedOperationException | IOException ignored) {
                    // Best effort on POSIX filesystems
                }
            }
            Files.write(tempFile, bytes);
            try {
                Files.move(tempFile, absoluteTarget, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tempFile, absoluteTarget, StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } finally {
            if (!moved) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Preserve original exception
                }
            }
        }
    }
}
