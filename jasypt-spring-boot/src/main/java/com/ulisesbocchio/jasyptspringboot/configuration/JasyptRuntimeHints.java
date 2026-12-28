package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.crypto.NoIvGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.RandomIvGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.RandomSaltGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.ZeroSaltGenerator;
import com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator;
import com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator;
import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;

/**
 * Runtime reflection hints for classes instantiated from Jasypt configuration properties.
 */
public class JasyptRuntimeHints implements RuntimeHintsRegistrar {

    @Override
    public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
        hints.reflection()
                .registerType(RandomSaltGenerator.class, MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS)
                .registerType(ZeroSaltGenerator.class, MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS)
                .registerType(RandomIvGenerator.class, MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS)
                .registerType(NoIvGenerator.class, MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS)
                .registerType(SecureRandomSaltGenerator.class, MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS)
                .registerType(SecureRandomIvGenerator.class, MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS)
                .registerType(org.jasypt.salt.RandomSaltGenerator.class, MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS)
                .registerType(org.jasypt.iv.RandomIvGenerator.class, MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS)
                .registerType(org.jasypt.iv.NoIvGenerator.class, MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS)
                .registerType(java.text.Normalizer.class, MemberCategory.INVOKE_PUBLIC_METHODS)
                .registerType(java.text.Normalizer.Form.class)
                .registerType(org.jasypt.normalization.Normalizer.class, MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS, MemberCategory.INVOKE_PUBLIC_METHODS);
    }
}
