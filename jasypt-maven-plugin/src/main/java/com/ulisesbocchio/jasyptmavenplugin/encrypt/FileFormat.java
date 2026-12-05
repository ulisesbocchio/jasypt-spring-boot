package com.ulisesbocchio.jasyptmavenplugin.encrypt;

import java.util.Locale;

/**
 * What a <code>#</code> after a value means in the file that is being encrypted. It matters only for a value that
 * contains the suffix, where the end of the value has to be worked out from what follows it.
 */
public enum FileFormat {
    /** Outside quotes, a <code>#</code> that follows a blank always starts a comment. */
    YAML,
    /**
     * A <code>#</code> that follows a blank may start a comment or be part of the value. A properties file is one of
     * these: it has no comments after a value, but people write them.
     */
    OTHER;

    /**
     * The format of a file, going by its name.
     *
     * @param fileName the file name or path
     * @return {@link #YAML} if the name ends in <code>.yml</code> or <code>.yaml</code>, else {@link #OTHER}
     */
    public static FileFormat of(final String fileName) {
        String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        return name.endsWith(".yml") || name.endsWith(".yaml") ? YAML : OTHER;
    }
}
