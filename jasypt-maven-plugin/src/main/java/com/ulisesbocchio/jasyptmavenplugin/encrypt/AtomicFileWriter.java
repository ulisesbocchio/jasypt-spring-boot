package com.ulisesbocchio.jasyptmavenplugin.encrypt;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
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
        writeInternal(path, contents, charset, false);
    }

    /**
     * Atomically writes sensitive secret material (such as symmetric or private keys) to {@code path}, restricting
     * the sibling temporary file to the file owner before any secret bytes are written and never inheriting broader
     * permissions from any pre-existing target file:
     * <ul>
     *   <li>On POSIX filesystems: creates the temporary file atomically with {@code rw-------} ({@code 0600}) permissions.</li>
     *   <li>On non-POSIX filesystems (such as Windows NTFS): restricts the empty temporary file via
     *       {@link AclFileAttributeView} to the file owner (falling back to {@link File#setReadable(boolean, boolean)} /
     *       {@link File#setWritable(boolean, boolean)}) before writing any secret bytes.</li>
     * </ul>
     *
     * @param path     the target file path
     * @param contents the secret contents to encode and write
     * @param charset  the character encoding to use
     * @throws IOException if the target is a symbolic link, encoding fails, or the write/move fails
     * @since 7.2.0
     */
    public static void writeOwnerOnly(final Path path, final String contents, final Charset charset) throws IOException {
        writeInternal(path, contents, charset, true);
    }

    /**
     * Atomically writes a public/private key pair, validating both destinations (symlink refusal and distinct-path
     * check) and staging both sibling temporary files (with owner-only permissions on the private key from the first
     * byte written) before replacing either target file.
     *
     * @param publicPath     public key output path
     * @param publicContent  public key PEM content
     * @param privatePath    private key output path
     * @param privateContent private key PEM content
     * @param charset        character encoding
     * @throws IOException if either path is a symlink, paths collide, staging fails, or replacement fails
     * @since 7.2.0
     */
    public static void writeKeyPair(final Path publicPath, final String publicContent,
                                    final Path privatePath, final String privateContent,
                                    final Charset charset) throws IOException {
        if (Files.isSymbolicLink(publicPath)) {
            throw new IOException("Refusing to write key through symbolic link " + publicPath);
        }
        if (Files.isSymbolicLink(privatePath)) {
            throw new IOException("Refusing to write key through symbolic link " + privatePath);
        }
        if (isSameOutputPath(publicPath, privatePath)) {
            throw new IOException("Public and private key output paths must refer to different files");
        }
        byte[] pubBytes = encodeStrict(publicContent, charset);
        byte[] privBytes = encodeStrict(privateContent, charset);
        Path absPub = publicPath.toAbsolutePath();
        Path absPriv = privatePath.toAbsolutePath();
        Path pubParent = absPub.getParent();
        Path privParent = absPriv.getParent();
        if (pubParent == null || privParent == null) {
            java.util.Arrays.fill(privBytes, (byte) 0);
            throw new IOException("Target path has no parent directory");
        }
        Files.createDirectories(pubParent);
        Files.createDirectories(privParent);

        Path pubTemp = null;
        Path privTemp = null;
        boolean pubMoved = false;
        boolean privMoved = false;
        try {
            pubTemp = stageTempFile(absPub, pubParent, pubBytes, false);
            privTemp = stageTempFile(absPriv, privParent, privBytes, true);
            // Both temp files are fully written and validated before touching either destination.
            moveReplace(privTemp, absPriv);
            privMoved = true;
            moveReplace(pubTemp, absPub);
            pubMoved = true;
        } finally {
            java.util.Arrays.fill(privBytes, (byte) 0);
            if (privTemp != null && !privMoved) {
                deleteQuietly(privTemp);
            }
            if (pubTemp != null && !pubMoved) {
                deleteQuietly(pubTemp);
            }
        }
    }

    private static byte[] encodeStrict(final String contents, final Charset charset) throws IOException {
        ByteBuffer encoded = charset.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .encode(CharBuffer.wrap(contents));
        byte[] bytes = new byte[encoded.remaining()];
        encoded.get(bytes);
        return bytes;
    }

    private static Path stageTempFile(final Path absoluteTarget, final Path parent,
                                      final byte[] bytes, final boolean ownerOnly) throws IOException {
        Set<PosixFilePermission> ownerOnlyPerms = PosixFilePermissions.fromString("rw-------");
        Set<PosixFilePermission> existingPermissions = null;
        if (!ownerOnly && Files.exists(absoluteTarget)) {
            try {
                existingPermissions = Files.getPosixFilePermissions(absoluteTarget);
            } catch (UnsupportedOperationException | IOException ignored) {
                // Non-POSIX filesystem or permissions unavailable
            }
        }
        Path tempFile;
        boolean posixOwnerApplied = false;
        if (ownerOnly) {
            try {
                tempFile = Files.createTempFile(parent, ".jasypt-", ".tmp",
                        PosixFilePermissions.asFileAttribute(ownerOnlyPerms));
                posixOwnerApplied = true;
            } catch (UnsupportedOperationException ignored) {
                tempFile = Files.createTempFile(parent, ".jasypt-", ".tmp");
            }
        } else {
            tempFile = Files.createTempFile(parent, ".jasypt-", ".tmp");
        }
        boolean ok = false;
        try {
            if (ownerOnly) {
                if (posixOwnerApplied) {
                    Files.setPosixFilePermissions(tempFile, ownerOnlyPerms);
                } else {
                    restrictNonPosixOwnerOnly(tempFile);
                }
            } else if (existingPermissions != null) {
                try {
                    Files.setPosixFilePermissions(tempFile, existingPermissions);
                } catch (UnsupportedOperationException | IOException ignored) {
                    // Best effort on POSIX filesystems
                }
            }
            Files.write(tempFile, bytes);
            ok = true;
            return tempFile;
        } finally {
            if (!ok) {
                deleteQuietly(tempFile);
            }
        }
    }

    private static void moveReplace(final Path tempFile, final Path absoluteTarget) throws IOException {
        try {
            Files.move(tempFile, absoluteTarget, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tempFile, absoluteTarget, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteQuietly(final Path tempFile) {
        try {
            Files.deleteIfExists(tempFile);
        } catch (IOException ignored) {
            // Preserve original exception
        }
    }

    private static void writeInternal(final Path path, final String contents, final Charset charset, final boolean ownerOnly) throws IOException {
        if (Files.isSymbolicLink(path)) {
            throw new IOException("Refusing to write through symbolic link " + path);
        }
        byte[] bytes = encodeStrict(contents, charset);
        Path absoluteTarget = path.toAbsolutePath();
        Path parent = absoluteTarget.getParent();
        if (parent == null) {
            java.util.Arrays.fill(bytes, (byte) 0);
            throw new IOException("Target path has no parent directory: " + path);
        }
        Path tempFile = null;
        boolean moved = false;
        try {
            tempFile = stageTempFile(absoluteTarget, parent, bytes, ownerOnly);
            moveReplace(tempFile, absoluteTarget);
            moved = true;
        } finally {
            java.util.Arrays.fill(bytes, (byte) 0);
            if (tempFile != null && !moved) {
                deleteQuietly(tempFile);
            }
        }
    }

    /**
     * Returns {@code true} when {@code a} and {@code b} refer to the same destination path, resolving any existing
     * intermediate symbolic links before processing {@code ..} segments so symlinked parent directories never trigger
     * false-positive collisions.
     *
     * @param a first output path
     * @param b second output path
     * @return {@code true} if both paths identify the same output file
     * @since 7.2.0
     */
    public static boolean isSameOutputPath(final Path a, final Path b) {
        Path canonA = canonicalizePreservingSymlinks(a);
        Path canonB = canonicalizePreservingSymlinks(b);
        if (canonA.equals(canonB)) {
            return true;
        }
        if (Files.exists(canonA) && Files.exists(canonB)) {
            try {
                return Files.isSameFile(canonA, canonB);
            } catch (IOException ignored) {
                return false;
            }
        }
        return false;
    }

    private static Path canonicalizePreservingSymlinks(final Path path) {
        Path abs = path.toAbsolutePath();
        Path cur = abs.getRoot();
        if (cur == null) {
            return abs.normalize();
        }
        for (Path part : abs) {
            String name = part.toString();
            if (".".equals(name)) {
                continue;
            }
            if ("..".equals(name)) {
                Path parent = cur.getParent();
                cur = parent != null ? parent : cur;
            } else {
                cur = cur.resolve(part);
            }
            if (Files.exists(cur)) {
                try {
                    cur = cur.toRealPath();
                } catch (IOException ignored) {
                    // Keep best-effort resolved path
                }
            }
        }
        return cur;
    }

    private static void restrictNonPosixOwnerOnly(final Path tempFile) throws IOException {
        AclFileAttributeView aclView = Files.getFileAttributeView(tempFile, AclFileAttributeView.class);
        if (aclView != null) {
            UserPrincipal owner = Files.getOwner(tempFile);
            AclEntry ownerEntry = AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(owner)
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                    .build();
            aclView.setAcl(List.of(ownerEntry));
            return;
        }
        File file = tempFile.toFile();
        file.setReadable(false, false);
        file.setWritable(false, false);
        file.setExecutable(false, false);
        file.setReadable(true, true);
        file.setWritable(true, true);
    }
}
