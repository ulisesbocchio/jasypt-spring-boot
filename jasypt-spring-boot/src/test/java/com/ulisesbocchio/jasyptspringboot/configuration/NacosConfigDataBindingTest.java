package com.ulisesbocchio.jasyptspringboot.configuration;

import com.alibaba.cloud.nacos.NacosConfigProperties;
import com.alibaba.cloud.nacos.configdata.NacosConfigDataLocationResolver;
import com.alibaba.cloud.nacos.configdata.NacosConfigDataLoadProperties;
import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.ConfigurableBootstrapContext;
import org.springframework.boot.context.config.ConfigDataLocationResolverContext;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

class NacosConfigDataBindingTest {

    @Test
    void nacosConfigDataResolverReceivesDecryptedCredentialsWhenOptedIn() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("settings", Map.of(
                "jasypt.encryptor.password", "password",
                "jasypt.encryptor.early", true,
                "spring.nacos.config.server-addr", "127.0.0.1:8848")));
        String encrypted = new DefaultLazyEncryptor(environment).encrypt("secret");
        environment.getPropertySources().addFirst(new MapPropertySource("application", Map.of(
                "spring.nacos.config.username", "ENC(" + encrypted + ")")));

        ConfigurableBootstrapContext bootstrapContext = Mockito.mock(ConfigurableBootstrapContext.class);
        when(bootstrapContext.isRegistered(NacosConfigDataLoadProperties.class)).thenReturn(false);
        when(bootstrapContext.getOrElse(eq(BindHandler.class), any())).thenReturn(new EarlyEncryptablePropertiesBindHandler());

        ConfigDataLocationResolverContext context = Mockito.mock(ConfigDataLocationResolverContext.class);
        when(context.getBinder()).thenReturn(Binder.get(environment));
        when(context.getBootstrapContext()).thenReturn(bootstrapContext);

        NacosConfigProperties properties = new Resolver().load(context);

        assertThat(properties.getUsername()).isEqualTo("secret");
    }

    private static class Resolver extends NacosConfigDataLocationResolver {

        Resolver() {
            super(java.util.function.Supplier::get);
        }

        NacosConfigProperties load(ConfigDataLocationResolverContext context) {
            return loadProperties(context);
        }
    }
}
