package com.ulisesbocchio.jasyptspringboot.crypto;

import java.security.Provider;
import java.util.Arrays;

/**
 * Configuration for {@link JasyptCompatiblePBEByteEncryptor} and {@link JasyptCompatiblePBEStringEncryptor}.
 * @since 6.2.0
 */
public class JasyptCompatiblePBEConfig {

    /** Default PBE algorithm matching Jasypt Spring Boot 3.x–6.x. */
    public static final String DEFAULT_ALGORITHM = "PBEWITHHMACSHA512ANDAES_256";
    /** Default PBKDF2 iteration count for HMAC-SHA512 PBE algorithms. */
    public static final int DEFAULT_KEY_OBTENTION_ITERATIONS = 210_000;
    /** Default string output encoding. */
    public static final String DEFAULT_STRING_OUTPUT_TYPE = "base64";

    private char[] password;
    private String algorithm = DEFAULT_ALGORITHM;
    private int keyObtentionIterations = DEFAULT_KEY_OBTENTION_ITERATIONS;
    private SaltGenerator saltGenerator;
    private String saltGeneratorClassName = RandomSaltGenerator.class.getName();
    private IvGenerator ivGenerator;
    private String ivGeneratorClassName = RandomIvGenerator.class.getName();
    private Provider provider;
    private String providerName;
    private String providerClassName;
    private String stringOutputType = DEFAULT_STRING_OUTPUT_TYPE;

    /**
     * Returns a defensive copy of the configured password characters, or {@code null} if unset.
     *
     * @return password characters or {@code null}
     */
    public char[] getPasswordCharArray() {
        return password == null ? null : password.clone();
    }

    /**
     * Sets the password from a character array (defensively copied).
     *
     * @param password password characters
     */
    public void setPasswordCharArray(char[] password) {
        clearPassword();
        this.password = password == null ? null : password.clone();
    }

    /**
     * Sets the password from a string.
     *
     * @param password password string
     */
    public void setPassword(String password) {
        clearPassword();
        this.password = password == null ? null : password.toCharArray();
    }

    /**
     * Zeroes out and clears the stored password characters.
     */
    public void clearPassword() {
        if (this.password != null) {
            Arrays.fill(this.password, '\0');
            this.password = null;
        }
    }

    public String getAlgorithm() {
        return algorithm;
    }

    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }

    public int getKeyObtentionIterations() {
        return keyObtentionIterations;
    }

    public void setKeyObtentionIterations(int keyObtentionIterations) {
        this.keyObtentionIterations = keyObtentionIterations;
    }

    public SaltGenerator getSaltGenerator() {
        return saltGenerator;
    }

    public void setSaltGenerator(SaltGenerator saltGenerator) {
        this.saltGenerator = saltGenerator;
    }

    public String getSaltGeneratorClassName() {
        return saltGeneratorClassName;
    }

    public void setSaltGeneratorClassName(String saltGeneratorClassName) {
        this.saltGeneratorClassName = saltGeneratorClassName;
    }

    public IvGenerator getIvGenerator() {
        return ivGenerator;
    }

    public void setIvGenerator(IvGenerator ivGenerator) {
        this.ivGenerator = ivGenerator;
    }

    public String getIvGeneratorClassName() {
        return ivGeneratorClassName;
    }

    public void setIvGeneratorClassName(String ivGeneratorClassName) {
        this.ivGeneratorClassName = ivGeneratorClassName;
    }

    public Provider getProvider() {
        return provider;
    }

    public void setProvider(Provider provider) {
        this.provider = provider;
    }

    public String getProviderName() {
        return providerName;
    }

    public void setProviderName(String providerName) {
        this.providerName = providerName;
    }

    public String getProviderClassName() {
        return providerClassName;
    }

    public void setProviderClassName(String providerClassName) {
        this.providerClassName = providerClassName;
    }

    public String getStringOutputType() {
        return stringOutputType;
    }

    public void setStringOutputType(String stringOutputType) {
        this.stringOutputType = stringOutputType;
    }
}
