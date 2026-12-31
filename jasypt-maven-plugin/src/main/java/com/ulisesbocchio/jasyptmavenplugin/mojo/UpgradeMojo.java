package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.encrypt.UpgradePresets;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Re-encrypts a file that was encrypted with the defaults of an older major version, using the current configuration.
 * The old major version defaults to the last one whose defaults differ from the current ones.
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 * @since 6.0.0
 */
@Mojo(name = "upgrade", defaultPhase = LifecyclePhase.PROCESS_RESOURCES)
public class UpgradeMojo extends AbstractReencryptMojo {
    @Parameter(property = "jasypt.plugin.old.major-version", defaultValue = "6")
    private int oldMajorVersion = 6;

    /** {@inheritDoc} */
    @Override
    protected void configure(JasyptEncryptorConfigurationProperties properties) {
        UpgradePresets.configure(oldMajorVersion, (ConfigurableEnvironment) getEnvironment(), properties);
    }
}
