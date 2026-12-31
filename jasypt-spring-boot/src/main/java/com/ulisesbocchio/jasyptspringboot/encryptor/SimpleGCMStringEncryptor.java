package com.ulisesbocchio.jasyptspringboot.encryptor;

/**
 * {@link com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor} version of
 * {@link com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMByteEncryptor} that relies on delegation from
 * {@link com.ulisesbocchio.jasyptspringboot.encryptor.ByteEncryptorStringEncryptorDelegate} and provides a
 * constructor for {@link com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig}.
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 * @since 3.0.4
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
     * <p>Constructor for SimpleGCMStringEncryptor.</p>
     *
     * @param config a {@link com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig} object
     */
    public SimpleGCMStringEncryptor(SimpleGCMConfig config) {
        super(new SimpleGCMByteEncryptor(config));
    }
}
