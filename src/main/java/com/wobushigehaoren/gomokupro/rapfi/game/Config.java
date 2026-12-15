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

import com.wobushigehaoren.gomokupro.rapfi.core.Lz4Frame;
import com.wobushigehaoren.gomokupro.rapfi.core.Types;

import java.io.IOException;
import java.io.InputStream;

/**
 * Model configuration ported from {@code Rapfi/config.h} / {@code config.cpp}.
 *
 * <p>Holds the classical evaluation tables loaded from a binary model
 * ({@code Config::loadModel}): a scaling factor, {@code EVALS}, {@code EVALS_THREAT}
 * and the per-pattern4 {@code P4SCORES} table. The model file is an LZ4 frame with
 * exactly the layout written by {@code Config::exportModel}:
 *
 * <pre>
 *   double scalingFactor;
 *   Eval   EVALS[RULE_NB + 1][PCODE_NB];        // int16
 *   Eval   EVALS_THREAT[RULE_NB + 1][THREAT_NB];// int16
 *   for (rule = 0; rule &lt; RULE_NB + 1; rule++)
 *       Score scores[PCODE_NB][2];              // int16 self, int16 oppo
 * </pre>
 *
 * <p>{@code P4SCORES} packs the same bit layout as {@code Pattern4Score}:
 * bits [0,14) scoreSelf, bits [14,28) scoreOppo, bits [28,32) pattern4.
 */
public final class Config
{
    private Config() {}

    // -------------------------------------------------
    // Model configs

    /** Total count of patterncode (pattern combination for 4 directions). */
    public static final int PCODE_NB = 2380;  // combineNumber(PATTERN_NB = 14, 4)
    public static final int THREAT_NB = 1 << 11;

    public static double scalingFactor    = 200.0;
    public static double invScalingFactor = 1.0 / 200.0;

    public static final short[][] EVALS        = new short[Types.RULE_NB + 1][PCODE_NB];
    public static final short[][] EVALS_THREAT = new short[Types.RULE_NB + 1][THREAT_NB];
    public static final int[][]   P4SCORES     = new int[Types.RULE_NB + 1][PCODE_NB];

    static {
        // Pattern tables must exist before the model can be applied: the model file only
        // carries the pattern4 scores, while the pattern4 field itself is computed here
        // (Rapfi does the same in a static initializer of pattern.cpp).
        PatternConfig.init();
        PatternConfig.fillPattern4LUT(P4SCORES[Types.FREESTYLE]);
        PatternConfig.fillPattern4LUT(P4SCORES[Types.STANDARD]);
        PatternConfig.fillPattern4LUT(P4SCORES[Types.RENJU + Types.BLACK]);
        PatternConfig.fillPattern4LUT(P4SCORES[Types.RENJU + Types.WHITE]);
    }

    /** Set a new eval scaling factor. Only use this function to change scaling factor. */
    public static void setScalingFactor(double sf)
    {
        scalingFactor    = sf;
        invScalingFactor = 1.0 / sf;
    }

    // -------------------------------------------------
    // General options

    public static int defaultCandidateRange = Types.CAND_SQUARE3_LINE4;

    // -------------------------------------------------
    // Search options

    public static boolean aspirationWindow                  = true;
    public static boolean filterSymmetryRootMoves           = true;
    public static int     numIterationAfterMate             = 6;
    public static int     numIterationAfterSingularRoot     = 4;
    public static int     maxSearchDepth                    = 99;

    // Time management options
    public static int   turnTimeReserved              = 30;
    public static float matchSpace                    = 22.0f;
    public static float matchSpaceMin                 = 7.0f;
    public static float averageBranchFactor           = 1.7f;
    public static float advancedStopRatio             = 0.9f;
    public static int   moveHorizon                   = 64;
    public static float timeDivisorBias               = 1.25f;
    public static float timeDivisorScale              = 0.02f;
    public static float timeDivisorDepthPow           = 1.4f;
    public static float fallingFactorScale            = 0.0032f;
    public static float fallingFactorBias             = 0.544f;
    public static float bestmoveStableReductionScale  = 0.0125f;
    public static float bestmoveStablePrevReductionPow = 0.528f;

    // -------------------------------------------------
    // Eval/Score/Pattern4 Query

    /** Get table index for rule and color. */
    public static int tableIndex(int r, int c) { return r + (r == Types.RENJU ? c : 0); }

    /** Lookup eval table with color and pcode of rule R. */
    public static int getValueBlack(int rule, int pcodeBlack, int pcodeWhite)
    {
        int valueBlack = EVALS[tableIndex(rule, Types.BLACK)][pcodeBlack];
        int valueWhite = EVALS[tableIndex(rule, Types.WHITE)][pcodeWhite];
        return valueBlack - valueWhite;
    }

    /** Lookup pattern4 &amp; score table with color and pcode of rule R. */
    public static int getP4Score(int rule, int color, int pcode)
    {
        return P4SCORES[tableIndex(rule, color)][pcode];
    }

    /** Extract the pattern4 field of a P4SCORES entry. */
    public static int p4Of(int p4Score) { return (p4Score >>> 28) & 0xF; }
    /** Extract the scoreSelf field (signed 14 bit) of a P4SCORES entry. */
    public static int scoreSelfOf(int p4Score) { return (p4Score << 18) >> 18; }
    /** Extract the scoreOppo field (signed 14 bit) of a P4SCORES entry. */
    public static int scoreOppoOf(int p4Score) { return (p4Score << 4) >> 18; }

    /** Converts a evaluation value to winning rate (in [0, 1]) using current ScalingFactor. */
    public static double valueToWinRate(int eval)
    {
        if (eval >= Types.VALUE_MATE_IN_MAX_PLY)
            return 1.0;
        if (eval <= Types.VALUE_MATED_IN_MAX_PLY)
            return 0.0;
        return 1.0 / (1.0 + Math.exp(-eval * invScalingFactor));
    }

    // -------------------------------------------------
    // Config loading

    /**
     * Load a LZ4 compressed classical model from a binary stream.
     *
     * @return true if loaded successfully, otherwise false.
     */
    public static boolean loadModel(InputStream inStream) throws IOException
    {
        byte[] raw = Lz4Frame.decompress(inStream);

        // Rapfi reads by direct struct copy; use a little-endian reader for the same layout.
        LittleEndianReader in = new LittleEndianReader(raw);

        double sf = in.readDouble();
        setScalingFactor(sf);

        for (int r = 0; r <= Types.RULE_NB; r++)
            for (int p = 0; p < PCODE_NB; p++)
                EVALS[r][p] = (short)in.readShort();

        for (int r = 0; r <= Types.RULE_NB; r++)
            for (int p = 0; p < THREAT_NB; p++)
                EVALS_THREAT[r][p] = (short)in.readShort();

        for (int rule = 0; rule <= Types.RULE_NB; rule++) {
            for (int pcode = 0; pcode < PCODE_NB; pcode++) {
                int scoreSelf = in.readShort();
                int scoreOppo = in.readShort();

                // P4SCORES[rule][pcode][0/1] = scoreSelf/scoreOppo, keeping the pattern4
                // field filled by the PatternConfig LUT.
                int entry = P4SCORES[rule][pcode] & 0xF0000000;
                P4SCORES[rule][pcode] = entry | (scoreSelf & 0x3FFF) | ((scoreOppo & 0x3FFF) << 14);
            }
        }

        return in.atEnd();
    }

    /** Little-endian view over a byte array, used to read the model layout. */
    private static final class LittleEndianReader
    {
        private final byte[] data;
        private int          pos;

        LittleEndianReader(byte[] data) { this.data = data; }

        int readShort()
        {
            int v = (data[pos] & 0xFF) | ((data[pos + 1] & 0xFF) << 8);
            pos += 2;
            // sign extend
            return (short)v;
        }

        double readDouble()
        {
            long v = 0;
            for (int i = 0; i < 8; i++)
                v |= (long)(data[pos + i] & 0xFF) << (8 * i);
            pos += 8;
            return Double.longBitsToDouble(v);
        }

        boolean atEnd() { return pos == data.length; }
    }

    /** Load the bundled default model (resources//assets/tlm_gomoku_pro/ai/model210901.bin). */
    public static void loadDefaultModel() throws IOException
    {
        try (InputStream in = Config.class.getResourceAsStream("/assets/tlm_gomoku_pro/ai/model210901.bin")) {
            if (in == null)
                throw new IOException("bundled model not found: /assets/tlm_gomoku_pro/ai/model210901.bin");
            if (!loadModel(in))
                throw new IOException("bundled model has trailing data / wrong size");
        }
    }

}
