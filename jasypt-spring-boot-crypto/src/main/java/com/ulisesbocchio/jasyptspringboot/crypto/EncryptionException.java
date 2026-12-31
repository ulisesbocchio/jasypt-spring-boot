package com.ulisesbocchio.jasyptspringboot.crypto;

/**
 * Unchecked exception thrown when an encryption or decryption operation fails.
 * @since 6.2.0
 */
public class EncryptionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception with no detail message.
     */
    public EncryptionException() {
        super();
    }

    /**
     * Creates an exception with the given detail message.
     *
     * @param message detail message
     */
    public EncryptionException(String message) {
        super(message);
    }

    /**
     * Creates an exception with the given detail message and cause.
     *
     * @param message detail message
     * @param cause underlying failure
     */
    public EncryptionException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * Creates an exception wrapping the given cause.
     *
     * @param cause underlying failure
     */
    public EncryptionException(Throwable cause) {
        super(cause);
    }
}
