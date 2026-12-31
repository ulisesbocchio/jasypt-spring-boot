package com.ulisesbocchio.jasyptspringboot;

import org.springframework.core.env.PropertySource;

/**
 * An interface to resolve property values that may be encrypted.
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 * @since 2.0.0
 */
public interface EncryptablePropertyResolver {

    /**
     * Returns the unencrypted version of the value provided free on any prefixes/suffixes or any other metadata
     * surrounding the encrypted value. Or the actual same String if no encryption was detected.
     *
     * @param value the property value
     * @return either the same value if the value is not encrypted, or the decrypted version.
     */
    String resolvePropertyValue(String value);

    /**
     * Tells whether a property of a property source is overridden by a property source of higher precedence.
     * <p>
     * The environment never returns the value of an overridden property, so an overridden value that cannot be
     * decrypted is left as it is stored instead of failing the code that reads the property source directly, such
     * as a Spring Cloud refresh. A profile that has its own encryptor password and overrides encrypted properties
     * of {@code application.yml} is the usual case.
     *
     * @param source the property source being read
     * @param name   the name of the property
     * @return true when a property source of higher precedence has a property of the same name. False by default,
     * in which case a value that cannot be decrypted always fails.
     */
    default boolean isOverridden(PropertySource<?> source, String name) {
        return false;
    }
}
