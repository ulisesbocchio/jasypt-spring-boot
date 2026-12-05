package com.ulisesbocchio.jasyptspringboot.encryptor;

/**
 * Values encrypted with the released jasypt-spring-boot 4.0.4 (jar from Maven Central, built with
 * {@code StringEncryptorBuilder} and the settings named by each constant). They stand for what users have in their
 * configuration when they upgrade.
 */
public final class LegacyValues {

    public static final String PASSWORD = "legacy-password";
    public static final String SALT = "HrqoFr44GtkAhhYN+jP8Ag==";
    public static final String GCM_KEY = "PNG5egJcwiBrd+E8go1tb9PdPvuRSmLSV3jjXBmWlIU=";
    public static final String PLAIN_TEXT = "legacy secret value";

    /** gcm-secret-key-password only: all-zero salt and 1000 iterations. */
    public static final String GCM_PASSWORD_DEFAULTS = "V26nDXH0fKdc5JSeQB1PTEHjiwrwFZZwFr/35mDjjaGTzH1LODRejLxw0UMPBZg=";
    /** gcm-secret-key-password and gcm-secret-key-salt, 1000 iterations. */
    public static final String GCM_PASSWORD_WITH_SALT = "Hr0VnuPUEzQYGoE8ZABup98CFKKrQwEj3FSa9SD8kT+Qk8arKD2cUVOq+hCydGY=";
    /** gcm-secret-key-password, gcm-secret-key-salt and key-obtention-iterations=5000. */
    public static final String GCM_PASSWORD_WITH_SALT_AND_5000_ITERATIONS = "3IHS6w27Pw4vDLepWOl3XL3QdZEUu1HhiA+baH5n7d1/a2qdU+x9ivIU/f5wpjo=";
    /** gcm-secret-key-password and key-obtention-iterations=5000, all-zero salt. */
    public static final String GCM_PASSWORD_WITH_5000_ITERATIONS = "HNQ2w4hH22hv5FqA/xbqKoNGFj8EPDGlsMAwfXHVdxtudo3RPbOvPrDvfBnjfAY=";
    /** gcm-secret-key-string, which does not derive a key. */
    public static final String GCM_KEY_VALUE = "FWc4ZhZKzfcDjSkPPvWCtPhDZSDJAfkx1LVmp5MvqgKV2j2ucLANpKCUYbXvpMs=";
    /** password only: PBEWITHHMACSHA512ANDAES_256 with 1000 iterations. */
    public static final String PBE_DEFAULTS = "C6tC9vpXqcuvX04bGNTE1qQK2FjAyCmFqPabbd1ZIAROoRDTR36MO0D+Te/Vw1FkpqV4vFB1+Ew9aLRDgISl9g==";

    private LegacyValues() {
    }
}
