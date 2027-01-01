package com.ulisesbocchio.jasyptspringboot.configuration;

import org.springframework.boot.context.config.ConfigDataLocation;
import org.springframework.boot.context.config.ConfigDataLocationResolver;
import org.springframework.boot.context.config.ConfigDataLocationResolverContext;
import org.springframework.boot.context.config.ConfigDataResource;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Test-only {@link ConfigDataLocationResolver} modelling vendor ConfigData integrations (such as Nacos,
 * Consul, or Vault) that consume {@link BindHandler} from Spring Boot's {@code BootstrapContext} before
 * {@code ApplicationEnvironmentPreparedEvent}.
 */
public class TestVendorConfigDataLocationResolver
        implements ConfigDataLocationResolver<TestVendorConfigDataLocationResolver.TestVendorConfigDataResource> {

    static final String PREFIX = "jasypt-test-vendor:";

    @Override
    public boolean isResolvable(ConfigDataLocationResolverContext context, ConfigDataLocation location) {
        return location.hasPrefix(PREFIX);
    }

    @Override
    public List<TestVendorConfigDataResource> resolve(ConfigDataLocationResolverContext context,
                                                      ConfigDataLocation location) {
        BindHandler bindHandler = context.getBootstrapContext().isRegistered(BindHandler.class)
                ? context.getBootstrapContext().get(BindHandler.class)
                : BindHandler.DEFAULT;
        VendorBootstrapProps bound = context.getBinder()
                .bind("test.vendor", Bindable.of(VendorBootstrapProps.class), bindHandler)
                .orElseGet(VendorBootstrapProps::new);
        return List.of(new TestVendorConfigDataResource(
                location.getNonPrefixedValue(PREFIX),
                bound.getPassword(),
                bound.getPort(),
                bound.getTimeout()));
    }

    public static final class VendorBootstrapProps {
        private String password;
        private Integer port;
        private Duration timeout;

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public Integer getPort() {
            return port;
        }

        public void setPort(Integer port) {
            this.port = port;
        }

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }
    }

    public static final class TestVendorConfigDataResource extends ConfigDataResource {
        private final String id;
        private final String resolvedPassword;
        private final Integer resolvedPort;
        private final Duration resolvedTimeout;

        TestVendorConfigDataResource(String id, String resolvedPassword, Integer resolvedPort, Duration resolvedTimeout) {
            this.id = id;
            this.resolvedPassword = resolvedPassword;
            this.resolvedPort = resolvedPort;
            this.resolvedTimeout = resolvedTimeout;
        }

        public String getId() {
            return id;
        }

        public String getResolvedPassword() {
            return resolvedPassword;
        }

        public Integer getResolvedPort() {
            return resolvedPort;
        }

        public Duration getResolvedTimeout() {
            return resolvedTimeout;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof TestVendorConfigDataResource that)) {
                return false;
            }
            return Objects.equals(id, that.id);
        }

        @Override
        public int hashCode() {
            return Objects.hash(id);
        }
    }
}
