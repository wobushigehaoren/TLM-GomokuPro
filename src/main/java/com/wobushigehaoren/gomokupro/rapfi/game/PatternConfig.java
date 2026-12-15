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

package com.wobushigehaoren.gomokupro.rapfi.game;

import com.wobushigehaoren.gomokupro.rapfi.core.Types;

/**
 * Pattern lookup tables ported from {@code Rapfi/game/pattern.h} and
 * {@code Rapfi/game/pattern.cpp}.
 *
 * <p>Only the FREESTYLE tables are generated (half line length 4, key count
 * {@code 1 << 16}), because this port implements the no-forbidden (freestyle) rule
 * with the classical weights only. The generation algorithms are otherwise identical,
 * including the dynamic-programming pattern recognition and the canonical (sorted)
 * pattern-code ranking.
 */
public final class PatternConfig
{
    private PatternConfig() {}

    /** Half length of a line that determines a pattern (freestyle: 4). */
    public static final int HALF_LINE_LEN = 4;
    /** Length of the line used in pattern recognition: OOOO_OOOO. */
    public static final int LINE_LEN = HALF_LINE_LEN * 2 + 1;
    /** Key length in bits (4 directions x 4 cells x 2 bits). */
    public static final int KEY_LEN = HALF_LINE_LEN * 4;
    /** Number of keys of the pattern LUT. */
    public static final int KEY_CNT = 1 << KEY_LEN;

    /** Pattern2x table: low 4 bits = black pattern, high 4 bits = white pattern. */
    public static final byte[] PATTERN2X = new byte[KEY_CNT];
    /** Pattern code LUT indexed by [p0][p1][p2][p3] (flattened, canonical sorted code). */
    public static final int[] PCODE =
        new int[Types.PATTERN_NB * Types.PATTERN_NB * Types.PATTERN_NB * Types.PATTERN_NB];
    /** Defence move mask LUT: [key * 2 + attacker]. */
    public static final byte[] DEFENCE = new byte[KEY_CNT * 2];

    private static boolean initialized = false;

    public static synchronized void init()
    {
        if (initialized)
            return;

        fillPatternCodeLUT();
        fillPattern2xLUT();
        fillDefenceLUT();

        initialized = true;
    }

    // -------------------------------------------------
    // Line representation used by the pattern recognition

    /** ColorFlag represents one of the three states in a cell. */
    private static final byte SELF = 0;
    private static final byte OPPO = 1;
    private static final byte EMPT = 2;

    /** Memorandum for (Line -> Pattern) table used in dynamic programming. */
    private static final byte NIL_PAT   = (byte)0xff;
    private static final int  MEMO_SIZE = 19683;  // 3^9

    private static final class PatternMemo
    {
        final byte[] table = new byte[MEMO_SIZE];

        PatternMemo() { java.util.Arrays.fill(table, NIL_PAT); }

        int get(byte[] line)
        {
            int code = 0;
            for (int i = 0; i < LINE_LEN; i++)
                code = code * 3 + line[i];
            return code;
        }
    }

    /** Construct a line from 64bit key and self color. */
    private static void makeLine(long key, int self, byte[] line)
    {
        final int Mid = HALF_LINE_LEN;

        for (int i = 0; i < LINE_LEN; i++) {
            int cBlack = 0, cWhite = 0;
            if (i < Mid) {
                cBlack = (int)((key >>> (2 * i)) & (0x1 + Types.BLACK));
                cWhite = (int)((key >>> (2 * i)) & (0x1 + Types.WHITE));
            }
            else if (i > Mid) {
                cBlack = (int)((key >>> (2 * (i - 1))) & (0x1 + Types.BLACK));
                cWhite = (int)((key >>> (2 * (i - 1))) & (0x1 + Types.WHITE));
            }

            if (i == Mid)
                line[i] = SELF;
            else if (cBlack != 0 && cWhite != 0)
                line[i] = EMPT;
            else if ((self == Types.BLACK ? cWhite : cBlack) != 0)
                line[i] = SELF;
            else
                line[i] = OPPO;
        }
    }

    /**
     * Count a line's SELF length, start/end position.
     *
     * @return {realLen, fullLen, start, end}
     */
    private static int[] countLine(byte[] line)
    {
        final int Mid = LINE_LEN / 2;

        int realLen = 1, fullLen = 1;
        int realLenInc = 1;
        int start = Mid, end = Mid;

        for (int i = Mid - 1; i >= 0; i--) {
            if (line[i] == SELF)
                realLen += realLenInc;
            else if (line[i] == OPPO)
                break;
            else
                realLenInc = 0;

            fullLen++;
            start = i;
        }

        realLenInc = 1;

        for (int i = Mid + 1; i < LINE_LEN; i++) {
            if (line[i] == SELF)
                realLen += realLenInc;
            else if (line[i] == OPPO)
                break;
            else
                realLenInc = 0;

            fullLen++;
            end = i;
        }

        return new int[] {realLen, fullLen, start, end};
    }

    /** Shift a line to where i is the middle stone (i' = 4). */
    private static byte[] shiftLine(byte[] line, int i)
    {
        final int Len = LINE_LEN;
        byte[]    out = new byte[Len];

        for (int j = 0; j < Len; j++) {
            int idx  = j + i - Len / 2;
            out[j]   = idx >= 0 && idx < Len ? line[idx] : OPPO;
        }
        return out;
    }

    /**
     * Calculate line pattern (using dynamic programming).
     *
     * <p>In order to calcuate a line's pattern, we can use a dynamic programming solution:
     * continue to put stones at EMPT position, and recursively see what's the next pattern,
     * until it reaches trivial state (i.e. OL[realLen &gt;= 6] or F5[realLen &gt;= 5] or
     * DEAD[fullLen &lt; 5]). Then by tracing back which max pattern we got we can infer
     * current line's pattern.
     */
    private static int getPattern(PatternMemo memo, byte[] line)
    {
        int code = memo.get(line);
        int mem  = memo.table[code];
        if (mem != NIL_PAT)
            return mem;

        int[] counted  = countLine(line);
        int   realLen  = counted[0];
        int   fullLen  = counted[1];
        int   start    = counted[2];
        int   end      = counted[3];
        int   p        = Types.DEAD;
        // Freestyle rule never checks overline (CheckOverline == R == STANDARD ||
        // (R == RENJU && Side == BLACK) in pattern.cpp).
        boolean checkOverline = false;

        if (checkOverline && realLen >= 6)
            p = Types.OL;
        else if (realLen >= 5)
            p = Types.F5;
        else if (fullLen < 5)
            p = Types.DEAD;
        else {
            int[] patCnt = new int[Types.PATTERN_NB];
            int[] f5Idx  = new int[2];

            for (int i = start; i <= end; i++) {
                if (line[i] == EMPT) {
                    byte[] sl = shiftLine(line, i);
                    sl[LINE_LEN / 2] = SELF;

                    int slp = getPattern(memo, sl);
                    if (slp == Types.F5 && patCnt[Types.F5] < f5Idx.length)
                        f5Idx[patCnt[Types.F5]] = i;
                    patCnt[slp]++;
                }
            }

            if (patCnt[Types.F5] >= 2)
                p = Types.F4;
            else if (patCnt[Types.F5] != 0)
                p = Types.B4;
            else if (patCnt[Types.F4] >= 2)
                p = Types.F3S;
            else if (patCnt[Types.F4] != 0)
                p = Types.F3;
            else if (patCnt[Types.B4] != 0)
                p = Types.B3;
            else if (patCnt[Types.F3S] + patCnt[Types.F3] >= 4)
                p = Types.F2B;
            else if (patCnt[Types.F3S] + patCnt[Types.F3] >= 3)
                p = Types.F2A;
            else if (patCnt[Types.F3S] + patCnt[Types.F3] != 0)
                p = Types.F2;
            else if (patCnt[Types.B3] != 0)
                p = Types.B2;
            else if (patCnt[Types.F2] + patCnt[Types.F2A] + patCnt[Types.F2B] != 0)
                p = Types.F1;
            else if (patCnt[Types.B2] != 0)
                p = Types.B1;
        }

        memo.table[code] = (byte)p;
        return p;
    }

    /** Initialize a (64bit key -&gt; pattern2x) LUT. */
    private static void fillPattern2xLUT()
    {
        PatternMemo memoBlack = new PatternMemo();
        PatternMemo memoWhite = new PatternMemo();
        byte[]      line      = new byte[LINE_LEN];

        for (int key = 0; key < KEY_CNT; key++) {
            makeLine(key, Types.BLACK, line);
            int patBlack = getPattern(memoBlack, line);

            makeLine(key, Types.WHITE, line);
            int patWhite = getPattern(memoWhite, line);

            PATTERN2X[key] = (byte)(patBlack | (patWhite << 4));
        }
    }

    /**
     * Initialize the pattern4 field of a (pattern code -&gt; pattern4 + score) LUT.
     * The score fields are left untouched (they are filled from the model file).
     */
    public static void fillPattern4LUT(int[] p4Scores)
    {
        final int N = Types.PATTERN_NB;
        for (int i = 0; i < N; i++)
            for (int j = 0; j < N; j++)
                for (int m = 0; m < N; m++)
                    for (int n = 0; n < N; n++) {
                        int pcode = PCODE[((i * N + j) * N + m) * N + n];
                        int p4    = getPattern4(false, i, j, m, n);
                        // Keep the score fields, only overwrite the pattern4 field.
                        p4Scores[pcode] = (p4Scores[pcode] & 0x0FFFFFFF) | (p4 << 28);
                    }
    }

    /**
     * Get pattern4 from four line pattern.
     *
     * @param forbid Whether to mark forbidden point (for renju).
     */
    public static int getPattern4(boolean forbid, int p1, int p2, int p3, int p4)
    {
        int[] n = new int[Types.PATTERN_NB];
        n[p1]++;
        n[p2]++;
        n[p3]++;
        n[p4]++;

        if (n[Types.F5] >= 1)
            return Types.A_FIVE;  // OOOO_

        // Forbid check for Renju rule
        if (forbid) {
            if (n[Types.OL] >= 1)
                return Types.FORBID;  // XOOO_OOX, O_O_O_O
            if (n[Types.F4] + n[Types.B4] >= 2)
                return Types.FORBID;  // XOOO_ * _OOOX
            if (n[Types.F3] + n[Types.F3S] >= 2)
                return Types.FORBID;  // _OO * _OO
        }

        if (n[Types.B4] >= 2)
            return Types.B_FLEX4;  // XOOO_ * _OOOX
        if (n[Types.F4] >= 1)
            return Types.B_FLEX4;  // OOO_, OO_O
        if (n[Types.B4] >= 1) {
            if (n[Types.F3] >= 1 || n[Types.F3S] >= 1)
                return Types.C_BLOCK4_FLEX3;  // XOOO_ * _OO
            if (n[Types.B3] >= 1)
                return Types.D_BLOCK4_PLUS;  // XOOO_ * _OOX
            if (n[Types.F2] + n[Types.F2A] + n[Types.F2B] >= 1)
                return Types.D_BLOCK4_PLUS;  // XOOO_ * _O
            else
                return Types.E_BLOCK4;  // XOOO_
        }
        if (n[Types.F3] >= 1 || n[Types.F3S] >= 1) {
            if (n[Types.F3] + n[Types.F3S] >= 2)
                return Types.F_FLEX3_2X;  // OO_ * _OO
            if (n[Types.B3] >= 1)
                return Types.G_FLEX3_PLUS;  // OO_ * _OOX
            if (n[Types.F2] + n[Types.F2A] + n[Types.F2B] >= 1)
                return Types.G_FLEX3_PLUS;  // OO_ * _O
            else
                return Types.H_FLEX3;  // OO_
        }
        if (n[Types.B3] >= 1) {
            if (n[Types.B3] >= 2)
                return Types.I_BLOCK3_PLUS;  // XOO_ * XOO_
            if (n[Types.F2] + n[Types.F2A] + n[Types.F2B] >= 1)
                return Types.I_BLOCK3_PLUS;  // XOO_ * O_
        }
        if (n[Types.F2] + n[Types.F2A] + n[Types.F2B] >= 2)
            return Types.J_FLEX2_2X;  // O_ * O_
        if (n[Types.B3] >= 1)
            return Types.K_BLOCK3;  // XOO_
        if (n[Types.F2] + n[Types.F2A] + n[Types.F2B] >= 1)
            return Types.L_FLEX2;  // O_

        return Types.P4_NONE;
    }

    /** Initialize a (pattern x 4 -&gt; pattern code) LUT. */
    private static void fillPatternCodeLUT()
    {
        final int N  = Types.PATTERN_NB;
        final int N2 = N * N;
        final int N3 = N2 * N;
        final int N4 = N3 * N;
        int[]     v  = new int[N4];
        java.util.Arrays.fill(v, -1);

        int i = 0;
        for (int x = 0; x < N; x++)
            for (int y = 0; y < N; y++)
                for (int z = 0; z < N; z++)
                    for (int w = 0; w < N; w++) {
                        int a = x, b = y, c = z, d = w;
                        if (a > b) { int t = a; a = b; b = t; }
                        if (c > d) { int t = c; c = d; d = t; }
                        if (a > c) { int t = a; a = c; c = t; }
                        if (b > d) { int t = b; b = d; d = t; }
                        if (b > c) { int t = b; b = c; c = t; }

                        v[i++] = a * N3 + b * N2 + c * N + d;
                    }

        for (i = 0; i < N4; i++)
            if (v[i] > -1)
                for (int j = i + 1; j < N4; j++)
                    if (v[i] == v[j])
                        v[j] = -1;

        int count = 0;
        for (i = 0; i < N4; i++)
            if (v[i] > -1)
                v[i] = count++;

        for (i = 0; i < N; i++)
            for (int j = 0; j < N; j++)
                for (int m = 0; m < N; m++)
                    for (int n = 0; n < N; n++) {
                        int a = i, b = j, c = m, d = n;
                        if (a > b) { int t = a; a = b; b = t; }
                        if (c > d) { int t = c; c = d; d = t; }
                        if (a > c) { int t = a; a = c; c = t; }
                        if (b > d) { int t = b; b = d; d = t; }
                        if (b > c) { int t = b; b = c; c = t; }

                        PCODE[((i * N + j) * N + m) * N + n] = v[a * N3 + b * N2 + c * N + d];
                    }
    }

    /** Initialize a (64bit key -&gt; defence moves mask) LUT. */
    private static void fillDefenceLUT()
    {
        for (int key = 0; key < KEY_CNT; key++) {
            for (int attacker = Types.BLACK; attacker <= Types.WHITE; attacker++) {
                int defenceMask = 0;

                // Check if the defender need to make any defence
                // (attacker has attack moves above three)
                int attackPattern = (PATTERN2X[key] >> (4 * attacker)) & 0xF;
                if (attackPattern >= Types.F3) {
                    // For each empty cell, we place a block move and see if attacker can not
                    // impose any threat now. If so, we regard this move as a defence move.
                    for (int i = 0; i < 2 * HALF_LINE_LEN; i++) {
                        int moveMask = 0b11 << 2 * i;
                        if ((key & moveMask) == moveMask) {
                            int blockedKey = key & ~moveMask;
                            int blockedPat = (PATTERN2X[blockedKey] >> (4 * attacker)) & 0xF;
                            if (blockedPat < Types.F3)
                                defenceMask |= 1 << i;
                        }
                    }

                    // Make defence mask centered, as the outer one move is not defence move
                    // For Standard/Renju rule: |OOOOOXOOOOO| -> O|OOOOXOOOO|O
                    defenceMask = (defenceMask >> (HALF_LINE_LEN - 4)) & 0xff;
                }

                DEFENCE[key * 2 + attacker] = (byte)defenceMask;
            }
        }
    }

    // -------------------------------------------------
    // Inline lookups (ported from pattern.h)

    /** Remove the center cell in a key according to the rule. */
    public static int fuseKey(long key)
    {
        // Freestyle: HalfLineLen == 4, key = ((key >> 2) & 0xff00) | (key & 0x00ff)
        return (int)(((key >> 2) & 0xff00) | (key & 0x00ff));
    }

    /** Lookup the pattern2x byte (black in low nibble, white in high nibble). */
    public static int lookupPattern2x(long key) { return PATTERN2X[fuseKey(key)] & 0xFF; }

    /** Lookup the line pattern of one side from a 64bit bit key. */
    public static int lookupPattern(long key, int side)
    {
        return (PATTERN2X[fuseKey(key)] >> (4 * side)) & 0xF;
    }

    /** Lookup defence move mask from a 64bit bit key. */
    public static int lookupDefenceTable(long key, int attackSide)
    {
        return DEFENCE[fuseKey(key) * 2 + attackSide] & 0xFF;
    }
}
