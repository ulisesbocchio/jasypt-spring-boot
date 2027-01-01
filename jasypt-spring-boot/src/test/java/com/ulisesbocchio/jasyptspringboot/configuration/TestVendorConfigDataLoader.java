package com.ulisesbocchio.jasyptspringboot.configuration;

import org.springframework.boot.context.config.ConfigData;
import org.springframework.boot.context.config.ConfigDataLoader;
import org.springframework.boot.context.config.ConfigDataLoaderContext;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Test-only {@link ConfigDataLoader} exposing properties resolved by {@link TestVendorConfigDataLocationResolver}.
 */
public class TestVendorConfigDataLoader
        implements ConfigDataLoader<TestVendorConfigDataLocationResolver.TestVendorConfigDataResource> {

    @Override
    public ConfigData load(ConfigDataLoaderContext context,
                           TestVendorConfigDataLocationResolver.TestVendorConfigDataResource resource) {
        Map<String, Object> loaded = new LinkedHashMap<>();
        if (resource.getResolvedPassword() != null) {
            loaded.put("test.vendor.loaded.password", resource.getResolvedPassword());
        }
        if (resource.getResolvedPort() != null) {
            loaded.put("test.vendor.loaded.port", resource.getResolvedPort());
        }
        if (resource.getResolvedTimeout() != null) {
            loaded.put("test.vendor.loaded.timeout", resource.getResolvedTimeout().toString());
        }
        return new ConfigData(List.of(new MapPropertySource("jasypt-test-vendor-" + resource.getId(), loaded)));
    }
}
