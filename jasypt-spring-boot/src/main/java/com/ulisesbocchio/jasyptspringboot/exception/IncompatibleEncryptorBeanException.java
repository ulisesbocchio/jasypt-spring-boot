package com.ulisesbocchio.jasyptspringboot.exception;

/**
 * Thrown when a custom encryptor bean is registered under the configured encryptor bean name
 * (default {@code jasyptStringEncryptor}) with an incompatible type — most commonly a legacy
 * {@code org.jasypt.encryption.StringEncryptor} bean after upgrading to 7.0 without migrating
 * to {@link com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor} or adding
 * {@code jasypt-spring-boot-jasypt-compat}.
 * @since 7.0.0
 */
public class IncompatibleEncryptorBeanException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    private final String beanName;
    private final String actualTypeName;
    private final boolean legacyJasyptBean;

    public IncompatibleEncryptorBeanException(String beanName, String actualTypeName, boolean legacyJasyptBean) {
        super(buildMessage(beanName, actualTypeName, legacyJasyptBean));
        this.beanName = beanName;
        this.actualTypeName = actualTypeName;
        this.legacyJasyptBean = legacyJasyptBean;
    }

    private static String buildMessage(String beanName, String actualTypeName, boolean legacyJasyptBean) {
        if (legacyJasyptBean) {
            return String.format(
                    "Bean named '%s' (type '%s') implements legacy org.jasypt.encryption.StringEncryptor, "
                            + "which is no longer supported directly in jasypt-spring-boot 7.0. "
                            + "Either migrate the bean to implement com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor, "
                            + "or add the optional 'com.github.ulisesbocchio:jasypt-spring-boot-jasypt-compat' dependency.",
                    beanName, actualTypeName);
        }
        return String.format(
                "Bean named '%s' (type '%s') does not implement com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor.",
                beanName, actualTypeName);
    }

    public String getBeanName() {
        return beanName;
    }

    public String getActualTypeName() {
        return actualTypeName;
    }

    public boolean isLegacyJasyptBean() {
        return legacyJasyptBean;
    }
}
