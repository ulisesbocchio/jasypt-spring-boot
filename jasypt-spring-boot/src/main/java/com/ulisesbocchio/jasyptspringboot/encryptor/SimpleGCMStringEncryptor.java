package com.ulisesbocchio.jasyptspringboot.encryptor;

/**
 * {@link org.jasypt.encryption.StringEncryptor} version of {@link com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMByteEncryptor} that relies on
 * delegation from {@link com.ulisesbocchio.jasyptspringboot.encryptor.ByteEncryptorStringEncryptorDelegate} and provides a constructor for {@link com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig}.
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
public class SimpleGCMStringEncryptor extends ByteEncryptorStringEncryptorDelegate {

    /**
     * <p>Constructor for SimpleGCMStringEncryptor.</p>
     *
     * @param delegate a {@link com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMByteEncryptor} object
     */
    public SimpleGCMStringEncryptor(SimpleGCMByteEncryptor delegate) {
        super(delegate);
    }

    /**
     * <p>Deprecated constructor retained for binary compatibility.</p>
     *
     * @param delegate a {@link com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricByteEncryptor} object
     * @deprecated for asymmetric encryption, use
     * {@link SimpleAsymmetricStringEncryptor#SimpleAsymmetricStringEncryptor(SimpleAsymmetricByteEncryptor)} to
     * preserve compatibility with existing asymmetric ciphertext; for AES-GCM encryption, use
     * {@link #SimpleGCMStringEncryptor(SimpleGCMByteEncryptor)} instead
     */
    @Deprecated(since = "6.2.0", forRemoval = true)
    public SimpleGCMStringEncryptor(SimpleAsymmetricByteEncryptor delegate) {
        super(delegate);
    }

    /**
     * <p>Constructor for SimpleGCMStringEncryptor.</p>
     *
     * @param config a {@link com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig} object
     */
    public SimpleGCMStringEncryptor(SimpleGCMConfig config) {
        super(new SimpleGCMByteEncryptor(config));
    }
}
