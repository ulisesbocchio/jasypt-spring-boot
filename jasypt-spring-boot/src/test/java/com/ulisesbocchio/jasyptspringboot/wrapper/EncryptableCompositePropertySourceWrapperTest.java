package com.ulisesbocchio.jasyptspringboot.wrapper;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.MapPropertySource;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The wrapper for sources that other libraries look into (issue #293): it decrypts like every other wrapper and
 * still shows what it is made of.
 */
class EncryptableCompositePropertySourceWrapperTest {

    private static final EncryptablePropertyFilter FILTER = (source, name) -> true;

    private final AtomicInteger decryptions = new AtomicInteger();
    private final EncryptablePropertyResolver resolver = value -> {
        if (value.startsWith("ENC(")) {
            decryptions.incrementAndGet();
            return "decrypted " + value.substring(4, value.length() - 1);
        }
        return value;
    };

    @Test
    void decryptsAndKeepsTheNestedSourcesAsTheyAre() {
        MapPropertySource first = new MapPropertySource("first", Map.of("secret", "ENC(one)", "plain", "value"));
        MapPropertySource second = new MapPropertySource("second", Map.of("secret", "ENC(hidden)", "other", "ENC(two)"));
        CompositePropertySource composite = new CompositePropertySource("composite");
        composite.addPropertySource(first);
        composite.addPropertySource(second);

        EncryptableCompositePropertySourceWrapper wrapper = new EncryptableCompositePropertySourceWrapper(composite, resolver, FILTER);

        assertThat(wrapper.getName()).isEqualTo("composite");
        assertThat(wrapper.getProperty("secret")).isEqualTo("decrypted one");
        assertThat(wrapper.getProperty("other")).isEqualTo("decrypted two");
        assertThat(wrapper.getProperty("plain")).isEqualTo("value");
        assertThat(wrapper.getProperty("missing")).isNull();
        assertThat(wrapper.containsProperty("other")).isTrue();
        assertThat(wrapper.containsProperty("missing")).isFalse();
        assertThat(wrapper.getPropertyNames()).containsExactlyInAnyOrder("secret", "plain", "other");
        assertThat(wrapper.getPropertySources()).containsExactly(first, second);
        assertThat(second.getProperty("other")).isEqualTo("ENC(two)");
    }

    @Test
    void sourcesAddedLaterGoToTheWrappedComposite() {
        CompositePropertySource composite = new CompositePropertySource("composite");
        EncryptableCompositePropertySourceWrapper wrapper = new EncryptableCompositePropertySourceWrapper(composite, resolver, FILTER);
        MapPropertySource last = new MapPropertySource("last", Map.of("secret", "ENC(last)"));
        MapPropertySource first = new MapPropertySource("first", Map.of("secret", "ENC(first)"));

        wrapper.addPropertySource(last);
        wrapper.addFirstPropertySource(first);

        assertThat(composite.getPropertySources()).containsExactly(first, last);
        assertThat(wrapper.getPropertySources()).containsExactly(first, last);
        assertThat(wrapper.getProperty("secret")).isEqualTo("decrypted first");
    }

    @Test
    void sourceThatIsNotACompositeIsItsOwnNestedSource() {
        MapPropertySource source = new MapPropertySource("source", Map.of("secret", "ENC(one)"));

        EncryptableCompositePropertySourceWrapper wrapper = new EncryptableCompositePropertySourceWrapper(source, resolver, FILTER);

        assertThat(wrapper.getProperty("secret")).isEqualTo("decrypted one");
        assertThat(wrapper.getPropertyNames()).containsExactly("secret");
        assertThat(wrapper.getPropertySources()).containsExactly(source);
        assertThatThrownBy(() -> wrapper.addPropertySource(new MapPropertySource("more", Map.of())))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> wrapper.addFirstPropertySource(new MapPropertySource("more", Map.of())))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void cachesDecryptedValuesUntilRefreshed() {
        Map<String, Object> properties = new HashMap<>();
        properties.put("secret", "ENC(one)");
        CompositePropertySource composite = new CompositePropertySource("composite");
        composite.addPropertySource(new MapPropertySource("nested", properties));
        EncryptableCompositePropertySourceWrapper wrapper = new EncryptableCompositePropertySourceWrapper(composite, resolver, FILTER);

        wrapper.getProperty("secret");
        wrapper.getProperty("secret");
        assertThat(decryptions).hasValue(1);

        wrapper.refresh();
        wrapper.getProperty("secret");
        assertThat(decryptions).hasValue(2);

        assertThat(((EncryptablePropertySource<?>) wrapper.getDelegate()).getDelegate()).isSameAs(composite);
    }
}
