package com.ulisesbocchio.jasyptspringboot.util;

import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

import java.util.Locale;

/**
 * Loads cryptographic key resources from locations while restricting URL schemes to local sources
 * ({@code classpath:} and {@code file:}, or bare relative paths) to prevent accidental remote key fetches or SSRF.
 */
public final class KeyResourceLocations {

    private KeyResourceLocations() {
    }

    /**
     * Resolves {@code location} via {@code resourceLoader} after rejecting remote/unsupported URL schemes.
     *
     * @param resourceLoader the loader used to open the local resource
     * @param location the configured resource location
     * @return the resolved Spring {@link Resource}
     * @throws IllegalArgumentException if {@code location} is blank or uses a disallowed URL scheme
     */
    public static Resource load(ResourceLoader resourceLoader, String location) {
        String trimmed = location == null ? "" : location.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Key resource location must not be blank");
        }
        int colon = trimmed.indexOf(':');
        if (colon == 0) {
            throw new IllegalArgumentException("Invalid key resource location: missing scheme before ':'");
        }
        if (colon > 1) {
            String scheme = trimmed.substring(0, colon).toLowerCase(Locale.ROOT);
            if (!"classpath".equals(scheme) && !"file".equals(scheme)) {
                throw new IllegalArgumentException(
                        "Unsupported key resource location scheme '" + scheme
                                + "': only 'classpath:' and 'file:' are allowed");
            }
            if ("file".equals(scheme)) {
                String remainder = trimmed.substring(colon + 1);
                if (remainder.startsWith("//")) {
                    String afterSlashes = remainder.substring(2);
                    int slash = afterSlashes.indexOf('/');
                    String authority = slash < 0 ? afterSlashes : afterSlashes.substring(0, slash);
                    if (!authority.isEmpty() && !"localhost".equalsIgnoreCase(authority)) {
                        throw new IllegalArgumentException(
                                "Remote host authority is not allowed in file key resource location");
                    }
                }
            }
        }
        return resourceLoader.getResource(trimmed);
    }
}
