package com.ulisesbocchio.jasyptspringboot.crypto.jsb3;

import java.util.Arrays;

/**
 * Pure-JDK 17 clean-room implementation of RFC 9106 {@code Argon2id} (version {@code 0x13}, type {@code 2})
 * with zero third-party runtime dependencies and full working-memory zeroization.
 * <p>
 * Default OWASP 2024–2026 interactive/startup parameters: {@code m = 19456 KiB} (19 MiB), {@code t = 2},
 * {@code p = 1}. Enforces configurable decryption DoS bounds before allocating working memory.
 *
 * @since 7.2.0
 */
public final class Argon2id {

    /** Argon2 version 1.3 ({@code 0x13}). */
    public static final int VERSION = 0x13;
    /** Argon2id type identifier ({@code 2}). */
    public static final int TYPE_ARGON2ID = 2;

    /** Recommended default memory cost in KiB (19 MiB, per OWASP Password Storage Cheat Sheet). */
    public static final int DEFAULT_MEMORY_KIB = 19_456;
    /** Recommended default time cost (iterations). */
    public static final int DEFAULT_ITERATIONS = 2;
    /** Recommended default parallelism (lanes). */
    public static final int DEFAULT_PARALLELISM = 1;

    /** Default maximum memory cost in KiB accepted from untrusted ciphertext headers (64 MiB). */
    public static final int DEFAULT_MAX_MEMORY_KIB = 65_536;
    /** Default maximum iteration count accepted from untrusted ciphertext headers. */
    public static final int DEFAULT_MAX_ITERATIONS = 10;
    /** Default maximum parallelism accepted from untrusted ciphertext headers. */
    public static final int DEFAULT_MAX_PARALLELISM = 4;

    private static final int BLOCK_QWORDS = 128; // 1024 bytes = 128 * 8 bytes
    private static final int BLOCK_BYTES = 1024;
    private static final int SYNC_POINTS = 4;

    private Argon2id() {
    }

    /**
     * Derives a key using RFC 9106 {@code Argon2id} with empty secret and associated data.
     *
     * @param password    UTF-8 password bytes
     * @param salt        salt bytes (recommended 16 bytes, minimum 8 bytes)
     * @param memoryKiB   memory cost in KiB (at least {@code 8 * parallelism})
     * @param iterations  time cost ({@code >= 1})
     * @param parallelism lanes ({@code >= 1})
     * @param tagLength   output key length in bytes ({@code >= 4})
     * @return derived key bytes
     */
    public static byte[] deriveKey(byte[] password, byte[] salt,
                                   int memoryKiB, int iterations, int parallelism, int tagLength) {
        return deriveKey(password, salt, null, null, memoryKiB, iterations, parallelism, tagLength);
    }

    /**
     * Full RFC 9106 {@code Argon2id} derivation supporting optional secret key {@code K} and associated data {@code X}.
     */
    public static byte[] deriveKey(byte[] password, byte[] salt, byte[] secret, byte[] associatedData,
                                   int memoryKiB, int iterations, int parallelism, int tagLength) {
        if (password == null) {
            throw new IllegalArgumentException("Argon2id password must not be null");
        }
        if (salt == null || salt.length < 8) {
            throw new IllegalArgumentException("Argon2id salt must be at least 8 bytes");
        }
        if (parallelism < 1 || parallelism > 16_777_215) {
            throw new IllegalArgumentException("Argon2id parallelism out of range: " + parallelism);
        }
        if (iterations < 1) {
            throw new IllegalArgumentException("Argon2id iterations must be >= 1: " + iterations);
        }
        if (memoryKiB < 8 * parallelism) {
            throw new IllegalArgumentException("Argon2id memoryKiB must be >= 8 * parallelism (" + (8 * parallelism) + "), got " + memoryKiB);
        }
        if (tagLength < 4) {
            throw new IllegalArgumentException("Argon2id tagLength must be >= 4: " + tagLength);
        }

        byte[] effSecret = secret == null ? new byte[0] : secret;
        byte[] effAd = associatedData == null ? new byte[0] : associatedData;

        // 1. Compute H0 (64 bytes)
        byte[] h0 = computeH0(password, salt, effSecret, effAd, memoryKiB, iterations, parallelism, tagLength);

        // 2. Compute memory geometry
        int memoryBlocks = memoryKiB;
        int segmentLength = memoryBlocks / (parallelism * SYNC_POINTS);
        int laneLength = segmentLength * SYNC_POINTS;
        int totalBlocks = laneLength * parallelism;

        long[][] memory = new long[totalBlocks][BLOCK_QWORDS];
        long[] tmp1 = new long[BLOCK_QWORDS];
        long[] tmp2 = new long[BLOCK_QWORDS];
        long[] addressBlock = new long[BLOCK_QWORDS];
        long[] inputBlock = new long[BLOCK_QWORDS];
        long[] zeroBlock = new long[BLOCK_QWORDS];
        byte[] h0WithCoords = new byte[72];

        try {
            // 3. Initialize first two blocks in each lane: B[i][0] = H'(H0 || 0 || i), B[i][1] = H'(H0 || 1 || i)
            System.arraycopy(h0, 0, h0WithCoords, 0, 64);
            for (int lane = 0; lane < parallelism; lane++) {
                putLe32(0, h0WithCoords, 64);
                putLe32(lane, h0WithCoords, 68);
                fillBlockFromBytes(memory[lane * laneLength], variableLengthHash(h0WithCoords, BLOCK_BYTES));

                putLe32(1, h0WithCoords, 64);
                putLe32(lane, h0WithCoords, 68);
                fillBlockFromBytes(memory[lane * laneLength + 1], variableLengthHash(h0WithCoords, BLOCK_BYTES));
            }

            // 4. Fill passes and slices
            for (int pass = 0; pass < iterations; pass++) {
                for (int slice = 0; slice < SYNC_POINTS; slice++) {
                    for (int lane = 0; lane < parallelism; lane++) {
                        boolean dataIndependent = (pass == 0 && slice < 2);
                        int startIndex = (pass == 0 && slice == 0) ? 2 : 0;

                        if (dataIndependent) {
                            Arrays.fill(inputBlock, 0L);
                            inputBlock[0] = pass;
                            inputBlock[1] = lane;
                            inputBlock[2] = slice;
                            inputBlock[3] = totalBlocks;
                            inputBlock[4] = iterations;
                            inputBlock[5] = TYPE_ARGON2ID;
                            inputBlock[6] = 0L;
                            if (startIndex == 2) {
                                nextAddresses(zeroBlock, inputBlock, addressBlock, tmp1, tmp2);
                            }
                        }

                        int currOffset = lane * laneLength + slice * segmentLength + startIndex;
                        int prevOffset = (currOffset % laneLength == 0)
                                ? (currOffset + laneLength - 1)
                                : (currOffset - 1);

                        for (int idx = startIndex; idx < segmentLength; idx++, currOffset++, prevOffset++) {
                            if (currOffset % laneLength == 1) {
                                prevOffset = currOffset - 1;
                            }
                            long pseudoRand;
                            if (dataIndependent) {
                                if (idx % BLOCK_QWORDS == 0) {
                                    nextAddresses(zeroBlock, inputBlock, addressBlock, tmp1, tmp2);
                                }
                                pseudoRand = addressBlock[idx % BLOCK_QWORDS];
                            } else {
                                pseudoRand = memory[prevOffset][0];
                            }

                            int refLane = (int) (Long.remainderUnsigned(pseudoRand >>> 32, parallelism));
                            if (pass == 0 && slice == 0) {
                                refLane = lane;
                            }
                            int refIndex = indexAlpha(pass, slice, idx, laneLength, segmentLength,
                                    (int) pseudoRand, refLane == lane);
                            long[] refBlock = memory[refLane * laneLength + refIndex];
                            long[] prevBlock = memory[prevOffset];
                            long[] currBlock = memory[currOffset];

                            compress(prevBlock, refBlock, currBlock, pass > 0, tmp1, tmp2);
                        }
                    }
                }
            }

            // 5. Finalize: XOR last block of every lane, then apply H'(C, tagLength)
            long[] finalBlock = new long[BLOCK_QWORDS];
            byte[] finalBytes = new byte[BLOCK_BYTES];
            try {
                System.arraycopy(memory[laneLength - 1], 0, finalBlock, 0, BLOCK_QWORDS);
                for (int lane = 1; lane < parallelism; lane++) {
                    long[] laneLast = memory[lane * laneLength + laneLength - 1];
                    for (int i = 0; i < BLOCK_QWORDS; i++) {
                        finalBlock[i] ^= laneLast[i];
                    }
                }
                for (int i = 0; i < BLOCK_QWORDS; i++) {
                    Blake2b.storeLe64(finalBlock[i], finalBytes, i << 3);
                }
                return variableLengthHash(finalBytes, tagLength);
            } finally {
                Arrays.fill(finalBlock, 0L);
                Arrays.fill(finalBytes, (byte) 0);
            }
        } finally {
            Arrays.fill(h0, (byte) 0);
            Arrays.fill(h0WithCoords, (byte) 0);
            Arrays.fill(tmp1, 0L);
            Arrays.fill(tmp2, 0L);
            Arrays.fill(addressBlock, 0L);
            Arrays.fill(inputBlock, 0L);
            for (long[] block : memory) {
                Arrays.fill(block, 0L);
            }
        }
    }

    /**
     * Validates untrusted Argon2id parameters from a ciphertext header against configured DoS ceilings.
     */
    public static void validateBounds(int memoryKiB, int iterations, int parallelism,
                                      int maxMemoryKiB, int maxIterations, int maxParallelism) {
        if (parallelism < 1 || parallelism > maxParallelism) {
            throw new IllegalArgumentException("Argon2id parallelism " + parallelism
                    + " outside allowed bounds [1, " + maxParallelism + "]");
        }
        if (iterations < 1 || iterations > maxIterations) {
            throw new IllegalArgumentException("Argon2id iterations " + iterations
                    + " outside allowed bounds [1, " + maxIterations + "]");
        }
        if (memoryKiB < 8 * parallelism || memoryKiB > maxMemoryKiB) {
            throw new IllegalArgumentException("Argon2id memoryKiB " + memoryKiB
                    + " outside allowed bounds [" + (8 * parallelism) + ", " + maxMemoryKiB + "]");
        }
    }

    private static byte[] computeH0(byte[] password, byte[] salt, byte[] secret, byte[] ad,
                                    int memoryKiB, int iterations, int parallelism, int tagLength) {
        Blake2b blake2b = new Blake2b(64);
        blake2b.updateLittleEndianInt(parallelism);
        blake2b.updateLittleEndianInt(tagLength);
        blake2b.updateLittleEndianInt(memoryKiB);
        blake2b.updateLittleEndianInt(iterations);
        blake2b.updateLittleEndianInt(VERSION);
        blake2b.updateLittleEndianInt(TYPE_ARGON2ID);
        blake2b.updateLittleEndianInt(password.length);
        blake2b.update(password);
        blake2b.updateLittleEndianInt(salt.length);
        blake2b.update(salt);
        blake2b.updateLittleEndianInt(secret.length);
        blake2b.update(secret);
        blake2b.updateLittleEndianInt(ad.length);
        blake2b.update(ad);
        return blake2b.doFinal();
    }

    private static byte[] variableLengthHash(byte[] input, int outLen) {
        if (outLen <= 64) {
            Blake2b b = new Blake2b(outLen);
            b.updateLittleEndianInt(outLen);
            b.update(input);
            return b.doFinal();
        }
        byte[] out = new byte[outLen];
        Blake2b first = new Blake2b(64);
        first.updateLittleEndianInt(outLen);
        first.update(input);
        byte[] v = first.doFinal();
        try {
            System.arraycopy(v, 0, out, 0, 32);
            int offset = 32;
            int remaining = outLen - 32;
            while (remaining > 64) {
                byte[] next = Blake2b.digest(v, 64);
                Arrays.fill(v, (byte) 0);
                v = next;
                System.arraycopy(v, 0, out, offset, 32);
                offset += 32;
                remaining -= 32;
            }
            byte[] last = Blake2b.digest(v, remaining);
            try {
                System.arraycopy(last, 0, out, offset, remaining);
            } finally {
                Arrays.fill(last, (byte) 0);
            }
            return out;
        } finally {
            Arrays.fill(v, (byte) 0);
        }
    }

    private static void nextAddresses(long[] zeroBlock, long[] inputBlock, long[] addressBlock,
                                      long[] tmp1, long[] tmp2) {
        inputBlock[6]++;
        compress(zeroBlock, inputBlock, addressBlock, false, tmp1, tmp2);
        compress(zeroBlock, addressBlock, addressBlock, false, tmp1, tmp2);
    }

    private static int indexAlpha(int pass, int slice, int index, int laneLength, int segmentLength,
                                  int pseudoRand, boolean sameLane) {
        int referenceAreaSize;
        if (pass == 0) {
            if (slice == 0) {
                referenceAreaSize = index - 1;
            } else if (sameLane) {
                referenceAreaSize = slice * segmentLength + index - 1;
            } else {
                referenceAreaSize = slice * segmentLength + ((index == 0) ? -1 : 0);
            }
        } else {
            if (sameLane) {
                referenceAreaSize = laneLength - segmentLength + index - 1;
            } else {
                referenceAreaSize = laneLength - segmentLength + ((index == 0) ? -1 : 0);
            }
        }
        long relPos = pseudoRand & 0xFFFFFFFFL;
        relPos = (relPos * relPos) >>> 32;
        relPos = referenceAreaSize - 1 - ((referenceAreaSize * relPos) >>> 32);

        int startPosition = 0;
        if (pass != 0) {
            startPosition = (slice == SYNC_POINTS - 1) ? 0 : (slice + 1) * segmentLength;
        }
        return (int) ((startPosition + relPos) % laneLength);
    }

    private static void compress(long[] x, long[] y, long[] out, boolean xorWithOut,
                                 long[] r, long[] z) {
        for (int i = 0; i < BLOCK_QWORDS; i++) {
            r[i] = x[i] ^ y[i];
            z[i] = r[i];
        }
        // Apply permutation P row-wise (8 rows of 16 qwords)
        for (int row = 0; row < 8; row++) {
            int base = row * 16;
            roundP(z,
                    base, base + 1, base + 2, base + 3,
                    base + 4, base + 5, base + 6, base + 7,
                    base + 8, base + 9, base + 10, base + 11,
                    base + 12, base + 13, base + 14, base + 15);
        }
        // Apply permutation P column-wise (8 columns of 16 qwords)
        for (int col = 0; col < 8; col++) {
            int base = col * 2;
            roundP(z,
                    base, base + 1, base + 16, base + 17,
                    base + 32, base + 33, base + 48, base + 49,
                    base + 64, base + 65, base + 80, base + 81,
                    base + 96, base + 97, base + 112, base + 113);
        }
        if (xorWithOut) {
            for (int i = 0; i < BLOCK_QWORDS; i++) {
                out[i] ^= r[i] ^ z[i];
            }
        } else {
            for (int i = 0; i < BLOCK_QWORDS; i++) {
                out[i] = r[i] ^ z[i];
            }
        }
    }

    private static void roundP(long[] v,
                               int i0, int i1, int i2, int i3,
                               int i4, int i5, int i6, int i7,
                               int i8, int i9, int i10, int i11,
                               int i12, int i13, int i14, int i15) {
        gb(v, i0, i4, i8, i12);
        gb(v, i1, i5, i9, i13);
        gb(v, i2, i6, i10, i14);
        gb(v, i3, i7, i11, i15);

        gb(v, i0, i5, i10, i15);
        gb(v, i1, i6, i11, i12);
        gb(v, i2, i7, i8, i13);
        gb(v, i3, i4, i9, i14);
    }

    private static void gb(long[] v, int a, int b, int c, int d) {
        v[a] = fBlaMka(v[a], v[b]);
        v[d] = Long.rotateRight(v[d] ^ v[a], 32);
        v[c] = fBlaMka(v[c], v[d]);
        v[b] = Long.rotateRight(v[b] ^ v[c], 24);
        v[a] = fBlaMka(v[a], v[b]);
        v[d] = Long.rotateRight(v[d] ^ v[a], 16);
        v[c] = fBlaMka(v[c], v[d]);
        v[b] = Long.rotateRight(v[b] ^ v[c], 63);
    }

    private static long fBlaMka(long x, long y) {
        long xy = (x & 0xFFFFFFFFL) * (y & 0xFFFFFFFFL);
        return x + y + (xy << 1);
    }

    private static void fillBlockFromBytes(long[] block, byte[] bytes) {
        try {
            for (int i = 0; i < BLOCK_QWORDS; i++) {
                block[i] = Blake2b.loadLe64(bytes, i << 3);
            }
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static void putLe32(int v, byte[] buf, int off) {
        buf[off] = (byte) v;
        buf[off + 1] = (byte) (v >>> 8);
        buf[off + 2] = (byte) (v >>> 16);
        buf[off + 3] = (byte) (v >>> 24);
    }
}
