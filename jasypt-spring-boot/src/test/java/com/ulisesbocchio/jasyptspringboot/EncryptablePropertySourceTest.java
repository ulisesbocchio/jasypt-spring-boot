package com.ulisesbocchio.jasyptspringboot;

import com.ulisesbocchio.jasyptspringboot.caching.CachingDelegateEncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.wrapper.EncryptableEnumerablePropertySourceWrapper;
import com.ulisesbocchio.jasyptspringboot.wrapper.EncryptableMapPropertySourceWrapper;
import com.ulisesbocchio.jasyptspringboot.wrapper.EncryptablePropertySourceWrapper;
import com.ulisesbocchio.jasyptspringboot.wrapper.EncryptableSystemEnvironmentPropertySourceWrapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.OriginTrackedMapPropertySource;
import org.springframework.boot.env.PropertySourceInfo;
import org.springframework.boot.origin.Origin;
import org.springframework.boot.origin.OriginLookup;
import org.springframework.boot.origin.OriginTrackedValue;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spring Boot 4 reads a property source's prefix and immutability through {@link PropertySourceInfo}. The
 * encryptable wrappers have to pass both through from the source they wrap, otherwise Spring Boot stops
 * caching immutable config data and ignores the environment prefix.
 */
class EncryptablePropertySourceTest {

    private static final EncryptablePropertyResolver RESOLVER = value -> "ENC(x)".equals(value) ? "decrypted" : value;
    private static final EncryptablePropertyFilter FILTER = (source, name) -> true;
    private static final Origin ORIGIN = new Origin() {
        @Override
        public String toString() {
            return "test origin";
        }
    };

    @Test
    void wrappersAreVisibleToSpringBootAsPropertySourceInfo() {
        assertThat(mapWrapper(new MapPropertySource("plain", Map.of("key", "value")))).isInstanceOf(PropertySourceInfo.class);
    }

    @Test
    void defaultsWhenTheDelegateCarriesNoInfo() {
        EncryptableMapPropertySourceWrapper wrapper = mapWrapper(new MapPropertySource("plain", Map.of("key", "value")));

        assertThat(wrapper.isImmutable()).isFalse();
        assertThat(wrapper.getPrefix()).isNull();
        assertThat(wrapper.getOrigin("key")).isNull();
    }

    @Test
    void mapWrapperDelegatesImmutabilityAndOrigin() {
        Map<String, Object> source = Map.of("key", OriginTrackedValue.of("ENC(x)", ORIGIN));

        EncryptableMapPropertySourceWrapper immutable = mapWrapper(new OriginTrackedMapPropertySource("config", source, true));
        EncryptableMapPropertySourceWrapper mutable = mapWrapper(new OriginTrackedMapPropertySource("config", source, false));

        assertThat(immutable.isImmutable()).isTrue();
        assertThat(mutable.isImmutable()).isFalse();
        assertThat(immutable.getOrigin("key")).isSameAs(ORIGIN);
        assertThat(immutable.getProperty("key")).isEqualTo("decrypted");
    }

    @Test
    void enumerableWrapperDelegatesImmutabilityAndPrefix() {
        EncryptableEnumerablePropertySourceWrapper<Map<String, Object>> wrapper =
                new EncryptableEnumerablePropertySourceWrapper<>(new InfoSource("info", Map.of("key", "ENC(x)")), RESOLVER, FILTER);

        assertThat(wrapper.isImmutable()).isTrue();
        assertThat(wrapper.getPrefix()).isEqualTo("my.prefix");
        assertThat(wrapper.getOrigin("key")).isSameAs(ORIGIN);
        assertThat(wrapper.getProperty("key")).isEqualTo("decrypted");
    }

    @Test
    void plainWrapperDelegatesImmutabilityAndPrefix() {
        EncryptablePropertySourceWrapper<Map<String, Object>> wrapper =
                new EncryptablePropertySourceWrapper<>(new InfoSource("info", Map.of("key", "ENC(x)")), RESOLVER, FILTER);

        assertThat(wrapper.isImmutable()).isTrue();
        assertThat(wrapper.getPrefix()).isEqualTo("my.prefix");
    }

    @Test
    void cachingDelegateDelegatesImmutabilityAndPrefix() {
        CachingDelegateEncryptablePropertySource<Map<String, Object>> wrapper =
                new CachingDelegateEncryptablePropertySource<>(new InfoSource("info", Map.of("key", "ENC(x)")), RESOLVER, FILTER);

        assertThat(wrapper.isImmutable()).isTrue();
        assertThat(wrapper.getPrefix()).isEqualTo("my.prefix");
    }

    @Test
    void systemEnvironmentWrapperDelegatesPrefix() {
        EncryptableSystemEnvironmentPropertySourceWrapper wrapper = new EncryptableSystemEnvironmentPropertySourceWrapper(
                new PrefixedSystemEnvironment("systemEnvironment", Map.of("MYAPP_KEY", "ENC(x)")), RESOLVER, FILTER);

        assertThat(wrapper.getPrefix()).isEqualTo("myapp");
        assertThat(wrapper.isImmutable()).isFalse();
        assertThat(wrapper.getProperty("MYAPP_KEY")).isEqualTo("decrypted");
        assertThat(wrapper.getOrigin("MYAPP_KEY")).isNotNull();
    }

    private static EncryptableMapPropertySourceWrapper mapWrapper(MapPropertySource delegate) {
        return new EncryptableMapPropertySourceWrapper(delegate, RESOLVER, FILTER);
    }

    private static class InfoSource extends MapPropertySource implements PropertySourceInfo, OriginLookup<String> {

        InfoSource(String name, Map<String, Object> source) {
            super(name, source);
        }

        @Override
        public boolean isImmutable() {
            return true;
        }

        @Override
        public String getPrefix() {
            return "my.prefix";
        }

        @Override
        public Origin getOrigin(String key) {
            return ORIGIN;
        }
    }

    private static class PrefixedSystemEnvironment extends SystemEnvironmentPropertySource implements PropertySourceInfo {

        PrefixedSystemEnvironment(String name, Map<String, Object> source) {
            super(name, source);
        }

        @Override
        public String getPrefix() {
            return "myapp";
        }
    }
}
