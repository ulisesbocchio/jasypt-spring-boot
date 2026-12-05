package com.ulisesbocchio.jasyptmavenplugin.mojo;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Parameter;

import java.nio.charset.Charset;
import java.nio.file.Path;

/**
 * Abstract Mojo for the goals that read a file as text and may write it back.
 */
@SuppressWarnings({"FieldCanBeLocal", "FieldMayBeFinal"})
public abstract class AbstractTextFileJasyptMojo extends AbstractFileJasyptMojo {

    /**
     * The character encoding of the file. Defaults to the project's source encoding, and to UTF-8 when the project
     * does not define one. The JVM default (<code>file.encoding</code>) is never used.
     */
    @Parameter(property = "jasypt.plugin.encoding", defaultValue = "${project.build.sourceEncoding}")
    private String encoding = null;

    /**
     * The encoding to read and write the file with.
     *
     * @return the configured encoding, or UTF-8 when none is configured
     * @throws org.apache.maven.plugin.MojoExecutionException if the configured encoding is not known to the JVM
     */
    protected Charset getCharset() throws MojoExecutionException {
        if (encoding == null || encoding.trim().isEmpty()) {
            return FileService.DEFAULT_CHARSET;
        }
        try {
            return Charset.forName(encoding.trim());
        } catch (IllegalArgumentException e) {
            throw new MojoExecutionException("Unknown jasypt.plugin.encoding '" + encoding + "'", e);
        }
    }

    /**
     * Read the file in the configured encoding.
     *
     * @param path the file path
     * @return the contents
     * @throws org.apache.maven.plugin.MojoExecutionException if the file cannot be read in that encoding
     */
    protected String readFile(final Path path) throws MojoExecutionException {
        return FileService.read(path, getCharset());
    }

    /**
     * Write the file in the configured encoding, unless that would not change it.
     *
     * @param path     the file path
     * @param original the contents the file has now
     * @param contents the contents to write
     * @return whether the file was written
     * @throws org.apache.maven.plugin.MojoExecutionException if the file cannot be written
     */
    protected boolean writeFileIfChanged(final Path path, final String original, final String contents) throws MojoExecutionException {
        if (original.equals(contents)) {
            return false;
        }
        FileService.write(path, contents, getCharset());
        return true;
    }
}
