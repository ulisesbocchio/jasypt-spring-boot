package com.ulisesbocchio.jasyptspringboot.crypto;

/**
 * {@link IvGenerator} that produces no IV bytes, for legacy PBES1 algorithms such as {@code PBEWithMD5AndDES}.
 * @since 6.2.0
 */
public final class NoIvGenerator implements IvGenerator {

    private static final byte[] EMPTY = new byte[0];

    @Override
    public byte[] generateIv(int lengthBytes) {
        return EMPTY;
    }

    @Override
    public boolean includePlainIvInEncryptionResults() {
        return false;
    }
}
