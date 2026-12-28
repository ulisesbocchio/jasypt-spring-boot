package com.ulisesbocchio.jasyptspringboot.filter;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import org.springframework.core.env.PropertySource;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Default Strategy for contemplating properties for decryption based on the following constructor args:
 * <p>
 * <b>includeSourceNames:</b> To include property sources by name, provide a list of regex. If set, property sources that don't match will be excluded
 * <b>includePropertyNames:</b> To include properties by name, provide a list of regex. If set, properties that don't match will be excluded
 * </p>
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
public class DefaultPropertyFilter implements EncryptablePropertyFilter {

    private final List<Pattern> includeSourcePatterns;
    private final List<Pattern> excludeSourcePatterns;
    private final List<Pattern> includePropertyPatterns;
    private final List<Pattern> excludePropertyPatterns;
    private final boolean includeUnset;
    private final boolean includeAll;

    /**
     * <p>Constructor for DefaultPropertyFilter.</p>
     */
    public DefaultPropertyFilter() {
        includeSourcePatterns = null;
        includePropertyPatterns = null;
        excludeSourcePatterns = null;
        excludePropertyPatterns = null;
        includeUnset = true;
        includeAll = true;
    }

    /**
     * <p>Constructor for DefaultPropertyFilter.</p>
     *
     * @param includeSourceNames a {@link java.util.List} object
     * @param excludeSourceNames a {@link java.util.List} object
     * @param includePropertyNames a {@link java.util.List} object
     * @param excludePropertyNames a {@link java.util.List} object
     */
    public DefaultPropertyFilter(List<String> includeSourceNames, List<String> excludeSourceNames, List<String> includePropertyNames, List<String> excludePropertyNames) {
        this.includeSourcePatterns = includeSourceNames == null ? null : includeSourceNames.stream().map(Pattern::compile).collect(Collectors.toList());
        this.excludeSourcePatterns = excludeSourceNames == null ? null : excludeSourceNames.stream().map(Pattern::compile).collect(Collectors.toList());
        this.includePropertyPatterns = includePropertyNames == null ? null : includePropertyNames.stream().map(Pattern::compile).collect(Collectors.toList());
        this.excludePropertyPatterns = excludePropertyNames == null ? null : excludePropertyNames.stream().map(Pattern::compile).collect(Collectors.toList());
        this.includeUnset = isEmpty(this.includeSourcePatterns) && isEmpty(this.includePropertyPatterns);
        this.includeAll = this.includeUnset && isEmpty(this.excludeSourcePatterns) && isEmpty(this.excludePropertyPatterns);
    }

    /** {@inheritDoc} */
    @Override
    public boolean shouldInclude(PropertySource<?> source, String name) {
        if (includeAll) {
            return true;
        }

        String sourceName = source.getName();
        if (isMatch(sourceName, excludeSourcePatterns) || isMatch(name, excludePropertyPatterns)) {
            return false;
        }

        return includeUnset || isMatch(sourceName, includeSourcePatterns) || isMatch(name, includePropertyPatterns);
    }

    private static boolean isEmpty(List<Pattern> patterns) {
        return patterns == null || patterns.isEmpty();
    }

    private static boolean isMatch(String name, List<Pattern> patterns) {
        if (name == null || patterns == null) {
            return false;
        }
        for (int i = 0, size = patterns.size(); i < size; i++) {
            if (patterns.get(i).matcher(name).matches()) {
                return true;
            }
        }
        return false;
    }
}
