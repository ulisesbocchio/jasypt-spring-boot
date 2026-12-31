package com.ulisesbocchio.jasyptmavenplugin.mojo;

import com.ulisesbocchio.jasyptmavenplugin.encrypt.EncryptionService;
import lombok.extern.slf4j.Slf4j;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Parameter;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Abstract Mojo for value goals
 *
 * @author ubocchio
 * @version $Id: $Id
 */
@Slf4j
@SuppressWarnings({"FieldCanBeLocal", "FieldMayBeFinal"})
public abstract class AbstractValueJasyptMojo extends AbstractJasyptMojo {

    /**
     * The value to encrypt or decrypt
     */
    @Parameter(property = "jasypt.plugin.value")
    private String value = null;

    /**
     * Environment variable name containing the value to encrypt or decrypt (secret-safe alternative to
     * {@code -Djasypt.plugin.value=...}).
     *
     * @since 7.1.0
     */
    @Parameter(property = "jasypt.plugin.valueEnv")
    private String valueEnv = null;

    @Override
    void run(EncryptionService encryptionService, ConfigurableApplicationContext context, String encryptPrefix, String encryptSuffix, String decryptPrefix, String decryptSuffix)
            throws MojoExecutionException {
        boolean hasValue = value != null;
        boolean hasValueEnv = valueEnv != null && !valueEnv.isBlank();
        if (hasValue && hasValueEnv) {
            throw new MojoExecutionException("jasypt.plugin.value and jasypt.plugin.valueEnv cannot be used together");
        }
        String resolvedValue = hasValueEnv ? requireEnv(valueEnv, "jasypt.plugin.valueEnv") : value;
        if (resolvedValue == null) {
            throw new MojoExecutionException("No jasypt.plugin.value property provided");
        }
        run(encryptionService, resolvedValue, encryptPrefix, encryptSuffix, decryptPrefix, decryptSuffix);
    }

    /**
     * Run the encryption task.
     *
     * @param encryptionService the service for encryption
     * @param value             the value to operate on
     * @param encryptPrefix     encryption prefix
     * @param encryptSuffix     encryption suffix
     * @param decryptPrefix     decryption prefix
     * @param decryptSuffix     decryption suffix
     */
    abstract void run(EncryptionService encryptionService, String value, String encryptPrefix, String encryptSuffix, String decryptPrefix, String decryptSuffix)
            throws MojoExecutionException;
}
