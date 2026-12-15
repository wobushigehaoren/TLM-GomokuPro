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
 * Basic types ported from {@code Rapfi/core/types.h}.
 *
 * <p>C++ enums are mapped to {@code int} constants on purpose: the search relies on
 * ordered comparisons of {@code Pattern} and {@code Pattern4} values (e.g.
 * {@code p4 >= E_BLOCK4}) and on bit arithmetic, which is both faster and less error
 * prone with plain ints in Java. See docs/JAVA_PORT_NOTES.md.
 */
public final class Types
{
    private Types() {}

    // -------------------------------------------------
    // Common types (C++: typedef)

    public static final int SIDE_NB = 2;

    // -------------------------------------------------
    // Range of searching depth and bound

    /** Type of value bound of the alpha-beta search. */
    public static final int BOUND_NONE  = 0;
    public static final int BOUND_UPPER = 1;
    public static final int BOUND_LOWER = 2;
    public static final int BOUND_EXACT = BOUND_UPPER | BOUND_LOWER;

    public static final float DEPTH_QVCF_FULL   = -1.0f;
    public static final float DEPTH_QVCF        = -2.0f;
    public static final float DEPTH_NONE        = -3.0f;
    public static final float DEPTH_LOWER_BOUND = -20.0f;
    public static final float DEPTH_UPPER_BOUND = DEPTH_LOWER_BOUND + 255;

    // -------------------------------------------------
    // Color

    public static final int BLACK = 0;
    public static final int WHITE = 1;
    public static final int WALL  = 2;
    public static final int EMPTY = 3;
    public static final int COLOR_NB = 4;

    /** Returns the opposite of a color (Black &lt;-&gt; White, Wall &lt;-&gt; Empty). */
    public static int oppo(int p) { return p ^ 1; }

    // -------------------------------------------------
    // Pattern is the type of a single line at one cell

    public static final int DEAD = 0;  // X_.__X, can never make a five
    public static final int OL   = 1;  // OO.OOO, one step before overline
    public static final int B1   = 2;  // X.____, one step before B2
    public static final int F1   = 3;  // X_.___, one step before F2
    public static final int B2   = 4;  // XO.___, one step before B3
    public static final int F2   = 5;  // _O__._, one step before two F3
    public static final int F2A  = 6;  // _O_.__, one step before three F3
    public static final int F2B  = 7;  // _O.___, one step before four F3
    public static final int B3   = 8;  // XOO.__, one step before B4
    public static final int F3   = 9;  // _OO_._, one step before one F4
    public static final int F3S  = 10; // __OO.__, one step before two F4
    public static final int B4   = 11; // XOOO._X, one step before F5
    public static final int F4   = 12; // _OOO._X, one step before two F5
    public static final int F5   = 13; // XOO.OOX, making a five
    public static final int PATTERN_NB = 14;

    // -------------------------------------------------
    // Pattern4 is the combined type of 4 lines at one cell

    public static final int P4_NONE           = 0;  // Anything else
    public static final int FORBID           = 1;  // Forbidden point (for renju)
    public static final int L_FLEX2          = 2;  // F2+Any
    public static final int K_BLOCK3         = 3;  // B3+Any
    public static final int J_FLEX2_2X       = 4;  // F2x2
    public static final int I_BLOCK3_PLUS    = 5;  // B3x2 | B3+F2
    public static final int H_FLEX3          = 6;  // F3+Any
    public static final int G_FLEX3_PLUS     = 7;  // F3+F2 | F3+B3
    public static final int F_FLEX3_2X       = 8;  // F3x2
    public static final int E_BLOCK4         = 9;  // B4+Any
    public static final int D_BLOCK4_PLUS    = 10; // B4+F2 | B4+B3
    public static final int C_BLOCK4_FLEX3   = 11; // B4+F3
    public static final int B_FLEX4          = 12; // F4 | F4S | B4x2
    public static final int A_FIVE           = 13; // F5
    public static final int PATTERN4_NB      = 14;

    // -------------------------------------------------
    // Integer value that representing the result of a search

    public static final int VALUE_ZERO     = 0;
    public static final int VALUE_DRAW     = 0;
    public static final int VALUE_MATE     = 30000;
    public static final int VALUE_INFINITE = 30001;
    public static final int VALUE_NONE     = -30002;
    public static final int VALUE_BLOCKED  = -30003;

    public static final int VALUE_MATE_IN_MAX_PLY  = VALUE_MATE - 500;
    public static final int VALUE_MATED_IN_MAX_PLY = -VALUE_MATE + 500;
    public static final int VALUE_MATE_FROM_DATABASE  = VALUE_MATE_IN_MAX_PLY;
    public static final int VALUE_MATED_FROM_DATABASE = VALUE_MATED_IN_MAX_PLY;

    public static final int VALUE_EVAL_MAX = 20000;
    public static final int VALUE_EVAL_MIN = -20000;

    /** Construct a value for mate in N ply. */
    public static int mateIn(int ply) { return VALUE_MATE - ply; }

    /** Construct a value for being mated in N ply. */
    public static int matedIn(int ply) { return -VALUE_MATE + ply; }

    /** Get number of steps to mate from value and current ply. */
    public static int mateStep(int v, int ply) { return VALUE_MATE - ply - (v < 0 ? -v : v); }

    public static int searchValueToStoredValue(int value, int searchPly)
    {
        return value == VALUE_NONE              ? VALUE_NONE
               : value > VALUE_MATE_IN_MAX_PLY  ? value + searchPly
               : value < VALUE_MATED_IN_MAX_PLY ? value - searchPly
                                                : value;
    }

    public static int storedValueToSearchValue(int storedValue, int searchPly)
    {
        return storedValue == VALUE_NONE              ? VALUE_NONE
               : storedValue > VALUE_MATE_IN_MAX_PLY  ? storedValue - searchPly
               : storedValue < VALUE_MATED_IN_MAX_PLY ? storedValue + searchPly
                                                      : storedValue;
    }

    // -------------------------------------------------
    // Rule is the fundamental rule of the game

    public static final int FREESTYLE = 0;
    public static final int STANDARD  = 1;
    public static final int RENJU     = 2;
    public static final int RULE_NB   = 3;

    // -------------------------------------------------
    // CandidateRange represents the options for different range of move condidates.

    public static final int CAND_SQUARE2          = 0;
    public static final int CAND_SQUARE2_LINE3    = 1;
    public static final int CAND_SQUARE3          = 2;
    public static final int CAND_SQUARE3_LINE4    = 3;  // default (Config::DefaultCandidateRange)
    public static final int CAND_SQUARE4          = 4;
    public static final int CAND_FULL_BOARD       = 5;
    public static final int CAND_RANGE_NB         = 6;
}
