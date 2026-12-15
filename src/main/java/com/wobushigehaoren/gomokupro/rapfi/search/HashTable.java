// Ported from rapfi (https://github.com/dhbloo/rapfi) tag 230903, GPL-3.0.
// Original authors: dblue (dhbloo), sigmoid (hzyhhzy). Modifications: Java port.
/*
 *  Rapfi, a Gomoku/Renju playing engine supporting piskvork protocol.
 *  Copyright (C) 2022  Rapfi developers
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.wobushigehaoren.gomokupro.rapfi.search;

import com.wobushigehaoren.gomokupro.rapfi.core.Pos;
import com.wobushigehaoren.gomokupro.rapfi.core.Types;

/**
 * Transposition table ported from {@code Rapfi/search/hashtable.h} / {@code hashtable.cpp}.
 *
 * <p>The C++ {@code TTEntry} is a 12 byte packed struct with a self-validating key
 * ({@code key32 ^ data[0] ^ data[1]}). It is mapped to three parallel int arrays
 * ({@code key32}, {@code data0}, {@code data1}) so the exact xor scheme and the five-tier
 * bucket replacement are preserved without object allocation. The table is not atomic; the
 * Java port is single threaded (see docs/JAVA_PORT_NOTES.md).
 */
public final class HashTable
{
    private static final int ENTRIES_PER_BUCKET = 5;
    /** sizeof(Bucket) in the C++ implementation: 5 * 12 + 4 padding. */
    private static final int BUCKET_SIZE = 64;

    private int[] key32 = new int[0];
    private int[] data0 = new int[0];
    private int[] data1 = new int[0];
    private int   numBuckets;
    private int   generation;

    public HashTable(int hashSizeKB) { resize(hashSizeKB); }

    private int firstEntryIndex(long key)
    {
        // mulhi64(key, numBuckets): the high 64 bits of the unsigned product.
        long high = Math.unsignedMultiplyHigh(key, (long)numBuckets);
        return (int)high * ENTRIES_PER_BUCKET;
    }

    private int keyOf(int idx) { return key32[idx] ^ data0[idx] ^ data1[idx]; }

    /** Prefetch the cacheline at the address of a hash key (no-op in Java). */
    public void prefetch(long key) {}

    /** Increase the current generation (aging all entries in the table). */
    public void incGeneration() { generation = (generation + 1) & 0xFF; }

    /** Resize the tt table to the given hash size in KiB. */
    public void resize(int hashSizeKB)
    {
        int newNumBuckets = Math.max(hashSizeKB * (1024 / BUCKET_SIZE), 1);
        if (newNumBuckets == numBuckets)
            return;

        numBuckets = newNumBuckets;
        int entries = numBuckets * ENTRIES_PER_BUCKET;
        key32 = new int[entries];
        data0 = new int[entries];
        data1 = new int[entries];
    }

    /** Clear all hash entries. */
    public void clear()
    {
        java.util.Arrays.fill(key32, 0);
        java.util.Arrays.fill(data0, 0);
        java.util.Arrays.fill(data1, 0);
        generation = 0;
    }

    /** Result of a probe. */
    public static final class ProbeResult
    {
        public boolean hit;
        public int     value;
        public int     eval;
        public boolean isPv;
        public int     bound;
        public int     move;
        public int     depth;
    }

    /** Probe the transposition table for a hash key. */
    public boolean probe(long hashKey, ProbeResult res, int ply)
    {
        int base = firstEntryIndex(hashKey);
        int k32  = (int)hashKey;

        for (int i = 0; i < ENTRIES_PER_BUCKET; i++) {
            int idx = base + i;
            int d0  = data0[idx], d1 = data1[idx];
            if ((key32[idx] ^ d0 ^ d1) == k32) {
                // Update current entry's generation, as well as key32
                data1[idx] = (d1 & 0x00FFFFFF) | (generation << 24);
                key32[idx] ^= data1[idx] ^ d1;

                res.value = Types.storedValueToSearchValue((short)(d0 & 0xFFFF), ply);
                res.eval  = (short)((d0 >>> 16) & 0xFFFF);
                int pvBoundBest = d1 & 0xFFFF;
                res.isPv  = ((pvBoundBest >>> 15) & 1) != 0;
                res.bound = (pvBoundBest >>> 13) & 0x3;
                res.move  = pvBoundBest & 0x3FF;
                res.depth = ((d1 >>> 16) & 0xFF) + (int)Types.DEPTH_LOWER_BOUND;
                res.hit   = true;
                return true;
            }
        }

        res.hit = false;
        return false;
    }

    /** Store a new entry in the transposition table. */
    public void store(long hashKey, int value, int eval, boolean isPv, int bound, int move,
                      int depth, int ply)
    {
        int base    = firstEntryIndex(hashKey);
        int newKey  = (int)hashKey;
        int replace = base;

        // Iterate the bucket to find a matched entry or a least valuable entry for replacement
        for (int i = 0; i < ENTRIES_PER_BUCKET; i++) {
            int idx = base + i;
            if ((key32[idx] ^ data0[idx] ^ data1[idx]) == newKey) {
                replace = idx;
                break;
            }
            if (replaceValue(data1, idx, generation) < replaceValue(data1, replace, generation))
                replace = idx;
        }

        int oldKey = keyOf(replace);

        // We only overwrite the same position if the new record has an exact bound
        // or a depth that is nearly as deep as the last one
        if (bound != Types.BOUND_EXACT && newKey == oldKey
            && depth + 2 < ((data1[replace] >>> 16) & 0xFF) + (int)Types.DEPTH_LOWER_BOUND)
            return;

        // Use previous stored best move if we do not have a best move this time
        if (move == Pos.NONE && newKey == oldKey)
            move = (data1[replace] & 0xFFFF) & 0x3FF;

        int value16       = (short)Types.searchValueToStoredValue(value, ply);
        int eval16        = (short)eval;
        int pvBoundBest16 = (isPv ? 1 : 0) << 15 | (bound & 0x3) << 13 | (move & 0x3FF);
        int depth8        = (depth - (int)Types.DEPTH_LOWER_BOUND) & 0xFF;
        int generation8   = generation & 0xFF;

        int d0 = (value16 & 0xFFFF) | ((eval16 & 0xFFFF) << 16);
        int d1 = (pvBoundBest16 & 0xFFFF) | (depth8 << 16) | (generation8 << 24);
        data0[replace] = d0;
        data1[replace] = d1;
        key32[replace] = newKey ^ d0 ^ d1;
    }

    private static int replaceValue(int[] data1, int idx, int generation)
    {
        int depth8      = (data1[idx] >>> 16) & 0xFF;
        int generation8 = (data1[idx] >>> 24) & 0xFF;
        return depth8 - (generation - generation8);
    }

    /** Estimate the occupation ratio of the tt table during a search (per 1000). */
    public int hashUsage()
    {
        long cnt     = 0;
        long testCnt = numBuckets >> 10;
        if (testCnt == 0)
            testCnt = 1;

        for (int i = 0; i < testCnt; ++i) {
            int base = i * ENTRIES_PER_BUCKET;
            for (int j = 0; j < ENTRIES_PER_BUCKET; ++j) {
                int idx = base + j;
                if (((data1[idx] >>> 16) & 0xFF) != 0
                    && ((data1[idx] >>> 24) & 0xFF) == generation)
                    cnt++;
            }
        }

        return (int)(cnt * 1000 / (ENTRIES_PER_BUCKET * testCnt));
    }

    public int hashSizeKB() { return numBuckets * BUCKET_SIZE / 1024; }
}
