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

package com.wobushigehaoren.gomokupro.rapfi.core;

/**
 * Zobrist keys ported from {@code Rapfi/core/hash.h} / {@code hash.cpp}.
 *
 * <p>Java's {@code long} is 64-bit two's complement and wraps exactly like {@code uint64_t},
 * so the SplitMix64 generator produces the identical key sequence.
 */
public final class Hash
{
    private Hash() {}

    private static final long ZOBRISH_SEED = 0xa52ca39782739747L;

    public static final long[][] zobrist     = new long[Types.SIDE_NB][Pos.FULL_BOARD_CELL_COUNT];
    public static final long[]   zobristSide = new long[Types.SIDE_NB];

    /** Fast Pseudo Random Number Generator, based on SplitMix64. */
    public static final class PRNG
    {
        private long x;

        public PRNG(long seed) { x = seed; }

        public long next()
        {
            long z = (x += 0x9e3779b97f4a7c15L);
            z      = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
            z      = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
            return z ^ (z >>> 31);
        }
    }

    /** Linear congruential hash. */
    public static long LCHash(long x) { return x * 6364136223846793005L + 1442695040888963407L; }

    static {
        PRNG prng = new PRNG(ZOBRISH_SEED);

        for (int i = 0; i < Pos.FULL_BOARD_CELL_COUNT; i++) {
            zobrist[Types.BLACK][i] = prng.next();
            zobrist[Types.WHITE][i] = prng.next();
        }

        zobristSide[Types.BLACK] = prng.next();
        zobristSide[Types.WHITE] = prng.next();
    }
}
