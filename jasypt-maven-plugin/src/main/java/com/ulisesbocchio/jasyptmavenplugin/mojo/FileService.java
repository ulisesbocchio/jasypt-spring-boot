package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.encrypt.AtomicFileWriter;
import org.apache.maven.plugin.MojoExecutionException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * A service for operating on files.
 *
 * @author Rupert Madden-Abbott
 * @version $Id: $Id
 */
public class FileService {

    /**
     * The encoding used when none is given. It does not depend on the platform or on <code>file.encoding</code>.
     */
    public static final Charset DEFAULT_CHARSET = StandardCharsets.UTF_8;

    /**
     * Read a UTF-8 file.
     *
     * @param path the file path
     * @return the contents.
     * @throws org.apache.maven.plugin.MojoExecutionException if any.
     */
    public static String read(final Path path) throws MojoExecutionException {
        return read(path, DEFAULT_CHARSET);
    }

    /**
     * Read a file. Bytes that are not valid in the given encoding are an error rather than being replaced, because
     * the file is going to be written back.
     *
     * @param path    the file path
     * @param charset the encoding of the file
     * @return the contents.
     * @throws org.apache.maven.plugin.MojoExecutionException if any.
     */
    public static String read(final Path path, final Charset charset) throws MojoExecutionException {
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(path);
        } catch (IOException e) {
            throw new MojoExecutionException("Unable to read file " + path, e);
        }
        try {
            return charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new MojoExecutionException("Unable to read file " + path + " as " + charset.name()
                    + ". Set jasypt.plugin.encoding to the encoding of the file", e);
        }
    }

    /**
     * Write to a UTF-8 file.
     *
     * @param path     the file path
     * @param contents the contents to write
     * @throws org.apache.maven.plugin.MojoExecutionException if any.
     */
    public static void write(final Path path, final String contents) throws MojoExecutionException {
        write(path, contents, DEFAULT_CHARSET);
    }

    /**
     * Write to a file atomically with strict character encoding and symlink protection.
     *
     * @param path     the file path
     * @param contents the contents to write
     * @param charset  the encoding of the file
     * @throws org.apache.maven.plugin.MojoExecutionException if any.
     */
    public static void write(final Path path, final String contents, final Charset charset) throws MojoExecutionException {
        try {
            AtomicFileWriter.write(path, contents, charset);
        } catch (CharacterCodingException e) {
            throw new MojoExecutionException("Unable to write file " + path + " as " + charset.name()
                    + ". Characters cannot be encoded with the selected charset", e);
        } catch (IOException e) {
            throw new MojoExecutionException("Unable to write file " + path + ": " + e.getMessage(), e);
        }
    }

    /**
     * Load a file into properties.
     *
     * @param path       the path
     * @param properties the properties to mutate
     * @throws org.apache.maven.plugin.MojoExecutionException if any.
     */
    public static void load(final Path path, final Properties properties)
            throws MojoExecutionException {
        try (InputStream in = Files.newInputStream(path)) {
            properties.load(in);
        } catch (IOException e) {
            throw new MojoExecutionException("Unable to load file " + path, e);
        }
    }
}
