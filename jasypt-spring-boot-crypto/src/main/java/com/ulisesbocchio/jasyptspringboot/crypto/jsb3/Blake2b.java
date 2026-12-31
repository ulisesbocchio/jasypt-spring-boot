package com.ulisesbocchio.jasyptspringboot.crypto.jsb3;

import java.util.Arrays;

/**
 * Pure-JDK 17 RFC 7693 BLAKE2b cryptographic hash (unkeyed, 1..64 byte digest), used internally by {@link Argon2id}.
 *
 * @since 7.2.0
 */
public final class Blake2b {

    private static final long[] IV = {
            0x6a09e667f3bcc908L, 0xbb67ae8584caa73bL,
            0x3c6ef372fe94f82bL, 0xa54ff53a5f1d36f1L,
            0x510e527fade682d1L, 0x9b05688c2b3e6c1fL,
            0x1f83d9abfb41bd6bL, 0x5be0cd19137e2179L
    };

    private static final byte[][] SIGMA = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15},
            {14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3},
            {11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4},
            {7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8},
            {9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13},
            {2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9},
            {12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11},
            {13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10},
            {6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5},
            {10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0}
    };

    private final long[] h = new long[8];
    private final byte[] buffer = new byte[128];
    private final int digestLength;
    private int bufferPos = 0;
    private long t0 = 0L;
    private long t1 = 0L;

    /**
     * Creates an unkeyed BLAKE2b digest instance.
     *
     * @param digestLength output length in bytes (1..64)
     */
    public Blake2b(int digestLength) {
        if (digestLength < 1 || digestLength > 64) {
            throw new IllegalArgumentException("BLAKE2b digest length must be in [1, 64]: " + digestLength);
        }
        this.digestLength = digestLength;
        System.arraycopy(IV, 0, h, 0, 8);
        h[0] ^= 0x01010000L ^ (digestLength & 0xFFL);
    }

    /**
     * Computes a one-shot unkeyed BLAKE2b digest.
     *
     * @param input        input bytes
     * @param digestLength output length in bytes (1..64)
     * @return digest bytes
     */
    public static byte[] digest(byte[] input, int digestLength) {
        Blake2b blake2b = new Blake2b(digestLength);
        blake2b.update(input, 0, input.length);
        return blake2b.doFinal();
    }

    /** Updates the digest with a single 32-bit little-endian integer. */
    public void updateLittleEndianInt(int v) {
        byte[] tmp = {
                (byte) v,
                (byte) (v >>> 8),
                (byte) (v >>> 16),
                (byte) (v >>> 24)
        };
        update(tmp, 0, 4);
    }

    /** Updates the digest with {@code data}. */
    public void update(byte[] data) {
        update(data, 0, data.length);
    }

    /** Updates the digest with a slice of {@code data}. */
    public void update(byte[] data, int offset, int length) {
        if (length == 0) {
            return;
        }
        int remaining = length;
        int pos = offset;
        while (remaining > 0) {
            if (bufferPos == 128) {
                incrementCounter(128);
                compress(buffer, 0, false);
                bufferPos = 0;
            }
            int take = Math.min(128 - bufferPos, remaining);
            System.arraycopy(data, pos, buffer, bufferPos, take);
            bufferPos += take;
            pos += take;
            remaining -= take;
        }
    }

    /** Finalizes the digest and clears internal state. */
    public byte[] doFinal() {
        incrementCounter(bufferPos);
        Arrays.fill(buffer, bufferPos, 128, (byte) 0);
        compress(buffer, 0, true);
        byte[] out = new byte[digestLength];
        for (int i = 0; i < digestLength; i++) {
            out[i] = (byte) (h[i >>> 3] >>> ((i & 7) << 3));
        }
        Arrays.fill(h, 0L);
        Arrays.fill(buffer, (byte) 0);
        bufferPos = 0;
        t0 = 0L;
        t1 = 0L;
        return out;
    }

    private void incrementCounter(int inc) {
        long prev = t0;
        t0 += inc;
        if (Long.compareUnsigned(t0, prev) < 0) {
            t1++;
        }
    }

    private void compress(byte[] block, int offset, boolean lastBlock) {
        long[] m = new long[16];
        for (int i = 0; i < 16; i++) {
            m[i] = loadLe64(block, offset + (i << 3));
        }
        long[] v = new long[16];
        System.arraycopy(h, 0, v, 0, 8);
        System.arraycopy(IV, 0, v, 8, 8);
        v[12] ^= t0;
        v[13] ^= t1;
        if (lastBlock) {
            v[14] = ~v[14];
        }

        for (int round = 0; round < 12; round++) {
            byte[] s = SIGMA[round % 10];
            g(v, 0, 4, 8, 12, m[s[0]], m[s[1]]);
            g(v, 1, 5, 9, 13, m[s[2]], m[s[3]]);
            g(v, 2, 6, 10, 14, m[s[4]], m[s[5]]);
            g(v, 3, 7, 11, 15, m[s[6]], m[s[7]]);

            g(v, 0, 5, 10, 15, m[s[8]], m[s[9]]);
            g(v, 1, 6, 11, 12, m[s[10]], m[s[11]]);
            g(v, 2, 7, 8, 13, m[s[12]], m[s[13]]);
            g(v, 3, 4, 9, 14, m[s[14]], m[s[15]]);
        }

        for (int i = 0; i < 8; i++) {
            h[i] ^= v[i] ^ v[i + 8];
        }
        Arrays.fill(m, 0L);
        Arrays.fill(v, 0L);
    }

    private static void g(long[] v, int a, int b, int c, int d, long x, long y) {
        v[a] = v[a] + v[b] + x;
        v[d] = Long.rotateRight(v[d] ^ v[a], 32);
        v[c] = v[c] + v[d];
        v[b] = Long.rotateRight(v[b] ^ v[c], 24);
        v[a] = v[a] + v[b] + y;
        v[d] = Long.rotateRight(v[d] ^ v[a], 16);
        v[c] = v[c] + v[d];
        v[b] = Long.rotateRight(v[b] ^ v[c], 63);
    }

    static long loadLe64(byte[] buf, int off) {
        return (buf[off] & 0xFFL)
                | ((buf[off + 1] & 0xFFL) << 8)
                | ((buf[off + 2] & 0xFFL) << 16)
                | ((buf[off + 3] & 0xFFL) << 24)
                | ((buf[off + 4] & 0xFFL) << 32)
                | ((buf[off + 5] & 0xFFL) << 40)
                | ((buf[off + 6] & 0xFFL) << 48)
                | ((buf[off + 7] & 0xFFL) << 56);
    }

    static void storeLe64(long v, byte[] buf, int off) {
        buf[off] = (byte) v;
        buf[off + 1] = (byte) (v >>> 8);
        buf[off + 2] = (byte) (v >>> 16);
        buf[off + 3] = (byte) (v >>> 24);
        buf[off + 4] = (byte) (v >>> 32);
        buf[off + 5] = (byte) (v >>> 40);
        buf[off + 6] = (byte) (v >>> 48);
        buf[off + 7] = (byte) (v >>> 56);
    }
}
