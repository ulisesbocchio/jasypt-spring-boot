package com.ulisesbocchio.jasyptspringboot.crypto.inspect;

import java.util.Objects;

/**
 * Links a metadata-only {@link CiphertextInspection} to its source file, 1-based line number, and optional property key.
 *
 * @param source      source file path or logical label (for example {@code "<value>"} or {@code "<stdin>"})
 * @param line        1-based line number within {@code source}
 * @param propertyKey safe property key name when identifiable, or empty string if anonymous
 * @param inspection  metadata-only inspection result
 * @since 7.1.0
 */
public record InspectedProperty(
        String source,
        int line,
        String propertyKey,
        CiphertextInspection inspection
) {
    public InspectedProperty {
        source = source == null ? "<unknown>" : source;
        propertyKey = propertyKey == null ? "" : propertyKey;
        Objects.requireNonNull(inspection, "inspection must not be null");
    }
}
