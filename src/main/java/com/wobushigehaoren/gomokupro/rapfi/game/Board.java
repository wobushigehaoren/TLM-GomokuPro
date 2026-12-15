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

import com.wobushigehaoren.gomokupro.rapfi.core.Hash;
import com.wobushigehaoren.gomokupro.rapfi.core.Pos;
import com.wobushigehaoren.gomokupro.rapfi.core.Types;

/**
 * Board state ported from {@code Rapfi/game/board.h} and {@code board.cpp}.
 *
 * <p>The {@code Cell} struct of C++ is stored as parallel primitive arrays indexed by the
 * packed {@code Pos} value (the same trick the C++ code uses for cache efficiency; arrays of
 * objects would be far slower in Java). The incremental update logic (pattern2x / pattern4 /
 * score / valueBlack / candidate counters / p4Count) is a line-by-line port of
 * {@code Board::move} and {@code Board::undo}.
 *
 * <p>Only the FREESTYLE rule is implemented ({@code HalfLineLen == 4}); {@code Rule} is kept
 * as a parameter of the model tables (see {@link Config}) but the board itself is rule
 * agnostic apart from the pattern half line length.
 */
public class Board
{
    // -------------------------------------------------
    // CandArea: a rectangle area on board considered as move candidate

    public static final class CandArea
    {
        public int x0, y0, x1, y1;

        public CandArea() { clear(); }

        public void clear()
        {
            x0 = Byte.MAX_VALUE;
            y0 = Byte.MAX_VALUE;
            x1 = Byte.MIN_VALUE;
            y1 = Byte.MIN_VALUE;
        }

        public void copyFrom(CandArea o)
        {
            x0 = o.x0;
            y0 = o.y0;
            x1 = o.x1;
            y1 = o.y1;
        }

        /** Expand candidate area at pos with a range of square with length 'dist'. */
        public void expand(int pos, int boardSize, int dist)
        {
            int x = Pos.x(pos), y = Pos.y(pos);

            x0 = Math.min(x0, Math.max(x - dist, 0));
            y0 = Math.min(y0, Math.max(y - dist, 0));
            x1 = Math.max(x1, Math.min(x + dist, boardSize - 1));
            y1 = Math.max(y1, Math.min(y + dist, boardSize - 1));
        }
    }

    /** StateInfo records all incremental board information used in one ply. */
    public static final class StateInfo
    {
        public final CandArea candArea = new CandArea();
        public int              lastMove;
        /** [SIDE_NB] */
        public final int[]      lastFlex4AttackMove = new int[Types.SIDE_NB];
        /** [SIDE_NB][3] for pattern4 in [C_BLOCK4_FLEX3, A_FIVE] */
        public final int[]      lastPattern4Move = new int[Types.SIDE_NB * 3];
        /** [SIDE_NB][PATTERN4_NB] */
        public final int[]      p4Count = new int[Types.SIDE_NB * Types.PATTERN4_NB];
        public int              valueBlack;

        public void copyFrom(StateInfo o)
        {
            candArea.copyFrom(o.candArea);
            lastMove = o.lastMove;
            System.arraycopy(o.lastFlex4AttackMove, 0, lastFlex4AttackMove, 0,
                             lastFlex4AttackMove.length);
            System.arraycopy(o.lastPattern4Move, 0, lastPattern4Move, 0, lastPattern4Move.length);
            System.arraycopy(o.p4Count, 0, p4Count, 0, p4Count.length);
            valueBlack = o.valueBlack;
        }

        public void clear()
        {
            candArea.clear();
            lastMove = Pos.NONE;
            java.util.Arrays.fill(lastFlex4AttackMove, Pos.NONE);
            java.util.Arrays.fill(lastPattern4Move, Pos.NONE);
            java.util.Arrays.fill(p4Count, 0);
            valueBlack = 0;
        }

        /** Query the last emerged pattern4 pos (p4 in [C_BLOCK4_FLEX3, A_FIVE]). */
        public int lastPattern4(int side, int p4)
        {
            return lastPattern4Move[side * 3 + (p4 - Types.C_BLOCK4_FLEX3)];
        }

        public int p4Count(int side, int p4) { return p4Count[side * Types.PATTERN4_NB + p4]; }
    }

    // -------------------------------------------------
    // Cell arrays

    private final byte[]  piece        = new byte[Pos.FULL_BOARD_CELL_COUNT];
    private final byte[]  cand         = new byte[Pos.FULL_BOARD_CELL_COUNT];
    /** [pos * SIDE_NB + side] */
    private final byte[]  pattern4     = new byte[Pos.FULL_BOARD_CELL_COUNT * Types.SIDE_NB];
    /** [pos * SIDE_NB + side] */
    private final short[] score        = new short[Pos.FULL_BOARD_CELL_COUNT * Types.SIDE_NB];
    /** [pos] */
    private final int[]   valueBlackOf = new int[Pos.FULL_BOARD_CELL_COUNT];
    /** [dir * FULL_BOARD_CELL_COUNT + pos], low nibble = black pattern, high = white */
    private final byte[]  pattern2x    = new byte[4 * Pos.FULL_BOARD_CELL_COUNT];

    // Bitkeys of 4 directions, used as key to index pattern update.
    private final long[] bitKey0 = new long[Pos.FULL_BOARD_SIZE];          // [RIGHT(MSB)-LEFT(LSB)]
    private final long[] bitKey1 = new long[Pos.FULL_BOARD_SIZE];          // [DOWN(MSB)-UP(LSB)]
    private final long[] bitKey2 = new long[Pos.FULL_BOARD_SIZE * 2 - 1];  // [UP_RIGHT-DOWN_LEFT]
    private final long[] bitKey3 = new long[Pos.FULL_BOARD_SIZE * 2 - 1];  // [DOWN_RIGHT-UP_LEFT]

    // -------------------------------------------------
    // SingleCellUpdateCache, used to roll back move()

    private static final int UPDATE_CACHE_SIZE = 40;

    /** [moveCount][slot * SIDE_NB + side] */
    private final byte[][]  updPattern4;
    /** [moveCount][slot * SIDE_NB + side] */
    private final short[][] updScore;
    /** [moveCount][slot] */
    private final int[][]   updValueBlack;

    // -------------------------------------------------

    private final int   boardSize;
    private final int   boardCellCount;
    private int         moveCount;
    private final int[] passCount = new int[Types.SIDE_NB];
    private int         currentSide;
    private long        currentZobristKey;
    private final StateInfo[] stateInfos;
    private final int[]       candidateRange;
    private final int         candidateRangeSize;
    private final int         candAreaExpandDist;

    /** External search thread pointer (null when not bound). */
    private Object thisThread_;

    /** Creates a board with board size and condidate range. */
    public Board(int boardSize, int candRange)
    {
        if (!(0 < boardSize && boardSize <= Pos.ACTUAL_BOARD_SIZE))
            throw new IllegalArgumentException("board size out of range: " + boardSize);

        this.boardSize      = boardSize;
        boardCellCount      = boardSize * boardSize;
        moveCount           = 0;
        currentSide         = Types.BLACK;
        currentZobristKey   = 0;

        int stateCount = 1 + boardCellCount * 2;
        stateInfos     = new StateInfo[stateCount];
        for (int i = 0; i < stateCount; i++)
            stateInfos[i] = new StateInfo();
        updPattern4   = new byte[stateCount][];
        updScore      = new short[stateCount][];
        updValueBlack = new int[stateCount][];
        for (int i = 0; i < stateCount; i++) {
            updPattern4[i]   = new byte[UPDATE_CACHE_SIZE * Types.SIDE_NB];
            updScore[i]      = new short[UPDATE_CACHE_SIZE * Types.SIDE_NB];
            updValueBlack[i] = new int[UPDATE_CACHE_SIZE];
        }

        // Set candidate range of the board
        switch (candRange) {
        case Types.CAND_SQUARE2:
            candidateRange     = Pos.RANGE_SQUARE2;
            candAreaExpandDist = 2;
            break;
        case Types.CAND_SQUARE2_LINE3:
            candidateRange     = Pos.RANGE_SQUARE2_LINE3;
            candAreaExpandDist = 3;
            break;
        case Types.CAND_SQUARE3:
            candidateRange     = Pos.RANGE_SQUARE3;
            candAreaExpandDist = 3;
            break;
        case Types.CAND_SQUARE4:
            candidateRange     = Pos.RANGE_SQUARE4;
            candAreaExpandDist = 4;
            break;
        case Types.CAND_SQUARE3_LINE4:
            candidateRange     = Pos.RANGE_SQUARE3_LINE4;
            candAreaExpandDist = 3;
            break;
        default:  // Full board condidate
            candidateRange     = null;
            candAreaExpandDist = 0;
            break;
        }
        candidateRangeSize = candidateRange == null ? 0 : candidateRange.length;
    }

    /** Clone a board object from other board and bind a search thread to it. */
    public Board(Board other, Object thread)
    {
        boardSize           = other.boardSize;
        boardCellCount      = other.boardCellCount;
        moveCount           = other.moveCount;
        passCount[0]        = other.passCount[0];
        passCount[1]        = other.passCount[1];
        currentSide         = other.currentSide;
        currentZobristKey   = other.currentZobristKey;
        candidateRange      = other.candidateRange;
        candidateRangeSize  = other.candidateRangeSize;
        candAreaExpandDist  = other.candAreaExpandDist;
        thisThread_         = thread;

        System.arraycopy(other.piece, 0, piece, 0, piece.length);
        System.arraycopy(other.cand, 0, cand, 0, cand.length);
        System.arraycopy(other.pattern4, 0, pattern4, 0, pattern4.length);
        System.arraycopy(other.score, 0, score, 0, score.length);
        System.arraycopy(other.valueBlackOf, 0, valueBlackOf, 0, valueBlackOf.length);
        System.arraycopy(other.pattern2x, 0, pattern2x, 0, pattern2x.length);
        System.arraycopy(other.bitKey0, 0, bitKey0, 0, bitKey0.length);
        System.arraycopy(other.bitKey1, 0, bitKey1, 0, bitKey1.length);
        System.arraycopy(other.bitKey2, 0, bitKey2, 0, bitKey2.length);
        System.arraycopy(other.bitKey3, 0, bitKey3, 0, bitKey3.length);

        int stateCount = 1 + boardCellCount * 2;
        stateInfos     = new StateInfo[stateCount];
        for (int i = 0; i < stateCount; i++)
            stateInfos[i] = new StateInfo();
        updPattern4   = new byte[stateCount][];
        updScore      = new short[stateCount][];
        updValueBlack = new int[stateCount][];
        for (int i = 0; i < stateCount; i++) {
            updPattern4[i]   = new byte[UPDATE_CACHE_SIZE * Types.SIDE_NB];
            updScore[i]      = new short[UPDATE_CACHE_SIZE * Types.SIDE_NB];
            updValueBlack[i] = new int[UPDATE_CACHE_SIZE];
        }

        // Only copy stateinfo in [0, moveCount]
        for (int i = 0; i <= moveCount; i++) {
            stateInfos[i].copyFrom(other.stateInfos[i]);
            System.arraycopy(other.updPattern4[i], 0, updPattern4[i], 0, updPattern4[i].length);
            System.arraycopy(other.updScore[i], 0, updScore[i], 0, updScore[i].length);
            System.arraycopy(other.updValueBlack[i], 0, updValueBlack[i], 0,
                             updValueBlack[i].length);
        }
    }

    // -------------------------------------------------
    // Board modifier

    /** Initialize the board to an empty board state (FREESTYLE rule). */
    public void newGame()
    {
        java.util.Arrays.fill(piece, (byte)0);
        java.util.Arrays.fill(cand, (byte)0);
        java.util.Arrays.fill(pattern4, (byte)0);
        java.util.Arrays.fill(score, (short)0);
        java.util.Arrays.fill(valueBlackOf, 0);
        java.util.Arrays.fill(pattern2x, (byte)0);
        java.util.Arrays.fill(bitKey0, 0L);
        java.util.Arrays.fill(bitKey1, 0L);
        java.util.Arrays.fill(bitKey2, 0L);
        java.util.Arrays.fill(bitKey3, 0L);

        moveCount         = 0;
        passCount[Types.BLACK] = 0;
        passCount[Types.WHITE] = 0;
        currentSide       = Types.BLACK;
        currentZobristKey = Hash.zobrist[Types.BLACK][Pos.FULL_BOARD_CELL_COUNT - 1];

        for (int i = 0; i < Pos.FULL_BOARD_CELL_COUNT; i++) {
            boolean inBoard = Pos.isInBoard(i, boardSize, boardSize);
            piece[i]        = (byte)(inBoard ? Types.EMPTY : Types.WALL);

            if (inBoard) {
                setBitKey(i, Types.BLACK);
                setBitKey(i, Types.WHITE);
            }
        }

        // Init state info of the first ply
        StateInfo st = stateInfos[moveCount];
        st.clear();

        int valueBlack = 0;
        for (int y = 0; y < boardSize; y++)
            for (int x = 0; x < boardSize; x++) {
                int pos = Pos.of(x, y);

                for (int dir = 0; dir < 4; dir++)
                    pattern2x[dir * Pos.FULL_BOARD_CELL_COUNT + pos] =
                        (byte)PatternConfig.lookupPattern2x(getKeyAt(pos, dir));

                int pcodeBlack = pcode(pos, Types.BLACK);
                int pcodeWhite = pcode(pos, Types.WHITE);
                updatePattern4AndScore(pos, pcodeBlack, pcodeWhite);

                st.p4Count[Types.BLACK * Types.PATTERN4_NB + pattern4Of(pos, Types.BLACK)]++;
                st.p4Count[Types.WHITE * Types.PATTERN4_NB + pattern4Of(pos, Types.WHITE)]++;
                valueBlack += valueBlackOf[pos] =
                    Config.getValueBlack(Types.FREESTYLE, pcodeBlack, pcodeWhite);
            }
        st.valueBlack = valueBlack;
        st.candArea.clear();

        // For full board candidate range, we manually set all empty cells to candidates.
        if (candidateRangeSize == 0)
            expandCandArea(centerPos(), size() / 2, 0);
    }

    /**
     * Make move and incremental update the board state (fully updated variant, i.e.
     * {@code MoveType::NORMAL} with no external evaluator bound).
     */
    public void move(int pos)
    {
        moveInternal(pos, true, true);
    }

    /** {@code MoveType::NO_EVAL}: cell, pattern and score are updated, eval is not. */
    public void moveNoEval(int pos)
    {
        moveInternal(pos, false, true);
    }

    /** {@code MoveType::NO_EVAL_MULTI}: as above, side to move is not swapped. */
    public void moveNoEvalMulti(int pos)
    {
        moveInternal(pos, false, false);
    }

    private void moveInternal(int pos, boolean updateEval, boolean flipSide)
    {
        final int L         = PatternConfig.HALF_LINE_LEN;
        final int FBC       = Pos.FULL_BOARD_CELL_COUNT;

        // Save the update cache slot of this move
        byte[]  up4   = updPattern4[moveCount];
        short[] upSc  = updScore[moveCount];
        int[]   upVal = updValueBlack[moveCount];

        StateInfo st = stateInfos[++moveCount];
        st.copyFrom(stateInfos[moveCount - 1]);
        st.lastMove = pos;
        st.candArea.expand(pos, boardSize, candAreaExpandDist);

        piece[pos] = (byte)currentSide;
        currentZobristKey ^= Hash.zobrist[currentSide][pos];
        flipBitKey(pos, currentSide);

        int deltaValueBlack  = 0;
        int f4CountBlackBefore = st.p4Count(Types.BLACK, Types.B_FLEX4);
        int f4CountWhiteBefore = st.p4Count(Types.WHITE, Types.B_FLEX4);
        int updateCacheIdx   = 0;

        int x = Pos.x(pos) + Pos.BOARD_BOUNDARY;
        int y = Pos.y(pos) + Pos.BOARD_BOUNDARY;
        long b0 = rightShift(bitKey0[y], 2 * (x - 2 * L));
        long b1 = rightShift(bitKey1[x], 2 * (y - 2 * L));
        long b2 = rightShift(bitKey2[x + y], 2 * (x - 2 * L));
        long b3 = rightShift(bitKey3[Pos.FULL_BOARD_SIZE - 1 - x + y], 2 * (x - 2 * L));

        for (int i = -L; i <= L; i += 1 + (i == -1 ? 1 : 0)) {
            for (int dir = 0; dir < 4; dir++) {
                int posi = pos + Pos.DIRECTION[dir] * i;
                if (piece[posi] != Types.EMPTY)
                    continue;

                if (updateEval)
                    deltaValueBlack -= valueBlackOf[posi];

                long key = dir == 0 ? b0 : dir == 1 ? b1 : dir == 2 ? b2 : b3;
                pattern2x[dir * FBC + posi] = (byte)PatternConfig.lookupPattern2x(key);

                up4[updateCacheIdx * 2 + Types.BLACK]     = (byte)pattern4Of(posi, Types.BLACK);
                up4[updateCacheIdx * 2 + Types.WHITE]     = (byte)pattern4Of(posi, Types.WHITE);
                upSc[updateCacheIdx * 2 + Types.BLACK]    = (short)scoreOf(posi, Types.BLACK);
                upSc[updateCacheIdx * 2 + Types.WHITE]    = (short)scoreOf(posi, Types.WHITE);
                if (updateEval)
                    upVal[updateCacheIdx] = valueBlackOf[posi];
                updateCacheIdx++;

                int pcodeBlack = pcode(posi, Types.BLACK);
                int pcodeWhite = pcode(posi, Types.WHITE);

                if (updateEval)
                    deltaValueBlack += valueBlackOf[posi] =
                        Config.getValueBlack(Types.FREESTYLE, pcodeBlack, pcodeWhite);

                st.p4Count[Types.BLACK * Types.PATTERN4_NB + pattern4Of(posi, Types.BLACK)]--;
                st.p4Count[Types.WHITE * Types.PATTERN4_NB + pattern4Of(posi, Types.WHITE)]--;
                updatePattern4AndScore(posi, pcodeBlack, pcodeWhite);
                int p4b = pattern4Of(posi, Types.BLACK);
                int p4w = pattern4Of(posi, Types.WHITE);
                st.p4Count[Types.BLACK * Types.PATTERN4_NB + p4b]++;
                st.p4Count[Types.WHITE * Types.PATTERN4_NB + p4w]++;

                if (p4b >= Types.C_BLOCK4_FLEX3)
                    st.lastPattern4Move[Types.BLACK * 3 + (p4b - Types.C_BLOCK4_FLEX3)] = posi;
                if (p4w >= Types.C_BLOCK4_FLEX3)
                    st.lastPattern4Move[Types.WHITE * 3 + (p4w - Types.C_BLOCK4_FLEX3)] = posi;
            }

            int shamt = 2 + 2 * (i == -1 ? 1 : 0);
            b0 >>>= shamt;
            b1 >>>= shamt;
            b2 >>>= shamt;
            b3 >>>= shamt;
        }

        if (updateEval)
            st.valueBlack += deltaValueBlack - valueBlackOf[pos];
        st.p4Count[Types.BLACK * Types.PATTERN4_NB + pattern4Of(pos, Types.BLACK)]--;
        st.p4Count[Types.WHITE * Types.PATTERN4_NB + pattern4Of(pos, Types.WHITE)]--;

        if (flipSide)
            currentSide = Types.oppo(currentSide);

        if (candidateRangeSize > 0)
            for (int i = 0; i < candidateRangeSize; i++)
                cand[pos + candidateRange[i]]++;

        if (st.p4Count(Types.BLACK, Types.B_FLEX4) != 0 && f4CountBlackBefore == 0)
            st.lastFlex4AttackMove[Types.BLACK] = pos;
        if (st.p4Count(Types.WHITE, Types.B_FLEX4) != 0 && f4CountWhiteBefore == 0)
            st.lastFlex4AttackMove[Types.WHITE] = pos;
    }

    /** Undo move and rollback the board state (fully updated variant). */
    public void undo()
    {
        undoInternal(true, true);
    }

    /** {@code MoveType::NO_EVAL} variant of undo. */
    public void undoNoEval()
    {
        undoInternal(false, true);
    }

    /** {@code MoveType::NO_EVAL_MULTI} variant of undo. */
    public void undoNoEvalMulti()
    {
        undoInternal(false, false);
    }

    private void undoInternal(boolean updateEval, boolean flipSide)
    {
        final int L   = PatternConfig.HALF_LINE_LEN;
        final int FBC = Pos.FULL_BOARD_CELL_COUNT;

        int lastPos = getLastMove();

        if (flipSide)
            currentSide = Types.oppo(currentSide);

        flipBitKey(lastPos, currentSide);
        currentZobristKey ^= Hash.zobrist[currentSide][lastPos];
        piece[lastPos] = (byte)Types.EMPTY;

        moveCount--;
        byte[]  up4   = updPattern4[moveCount];
        short[] upSc  = updScore[moveCount];
        int[]   upVal = updValueBlack[moveCount];
        int     updateCacheIdx = 0;

        int x = Pos.x(lastPos) + Pos.BOARD_BOUNDARY;
        int y = Pos.y(lastPos) + Pos.BOARD_BOUNDARY;
        long b0 = rightShift(bitKey0[y], 2 * (x - 2 * L));
        long b1 = rightShift(bitKey1[x], 2 * (y - 2 * L));
        long b2 = rightShift(bitKey2[x + y], 2 * (x - 2 * L));
        long b3 = rightShift(bitKey3[Pos.FULL_BOARD_SIZE - 1 - x + y], 2 * (x - 2 * L));

        for (int i = -L; i <= L; i += 1 + (i == -1 ? 1 : 0)) {
            for (int dir = 0; dir < 4; dir++) {
                int posi = lastPos + Pos.DIRECTION[dir] * i;
                if (piece[posi] != Types.EMPTY)
                    continue;

                long key = dir == 0 ? b0 : dir == 1 ? b1 : dir == 2 ? b2 : b3;
                pattern2x[dir * FBC + posi] = (byte)PatternConfig.lookupPattern2x(key);
                pattern4[posi * 2 + Types.BLACK] = up4[updateCacheIdx * 2 + Types.BLACK];
                pattern4[posi * 2 + Types.WHITE] = up4[updateCacheIdx * 2 + Types.WHITE];
                score[posi * 2 + Types.BLACK]    = upSc[updateCacheIdx * 2 + Types.BLACK];
                score[posi * 2 + Types.WHITE]    = upSc[updateCacheIdx * 2 + Types.WHITE];
                if (updateEval)
                    valueBlackOf[posi] = upVal[updateCacheIdx];
                updateCacheIdx++;
            }

            int shamt = 2 + 2 * (i == -1 ? 1 : 0);
            b0 >>>= shamt;
            b1 >>>= shamt;
            b2 >>>= shamt;
            b3 >>>= shamt;
        }

        if (candidateRangeSize > 0)
            for (int i = 0; i < candidateRangeSize; i++)
                cand[lastPos + candidateRange[i]]--;
    }

    // -------------------------------------------------
    // pass move & multi move

    /** Flip current side to move without recording in state info. */
    public void flipSide()
    {
        currentSide       = Types.oppo(currentSide);
        currentZobristKey = ~currentZobristKey;  // Invert zobrist key in case of tt conflict
    }

    /** Make a pass move. */
    public void doPassMove()
    {
        StateInfo st = stateInfos[++moveCount];
        st.copyFrom(stateInfos[moveCount - 1]);
        st.lastMove = Pos.PASS;

        passCount[currentSide]++;
        currentSide = Types.oppo(currentSide);
    }

    /** Undo a pass move. */
    public void undoPassMove()
    {
        currentSide = Types.oppo(currentSide);
        passCount[currentSide]--;
        moveCount--;
    }

    // -------------------------------------------------
    // pos-specific info queries

    public int get(int pos) { return piece[pos]; }

    public boolean isEmpty(int pos) { return piece[pos] == Types.EMPTY; }

    public boolean isInBoard(int pos) { return Pos.isInBoard(pos, boardSize, boardSize); }

    /** Get the line level pattern of this cell. */
    public int pattern(int pos, int color, int dir)
    {
        return (pattern2x[dir * Pos.FULL_BOARD_CELL_COUNT + pos] >> (4 * color)) & 0xF;
    }

    /** Get the pattern2x byte at pos for one direction. */
    public int pattern2x(int pos, int dir)
    {
        return pattern2x[dir * Pos.FULL_BOARD_CELL_COUNT + pos] & 0xFF;
    }

    public int pattern4Of(int pos, int side) { return pattern4[pos * 2 + side]; }
    public int scoreOf(int pos, int side) { return score[pos * 2 + side]; }
    public int valueBlackOf(int pos) { return valueBlackOf[pos]; }

    /** Check if this cell is a move candidate, which can be used in move generation. */
    public boolean isCandidate(int pos) { return (cand[pos] & 0xFF) != 0; }

    /** Get the complex pattern code at this cell for one side. */
    public int pcode(int pos, int side)
    {
        final int FBC = Pos.FULL_BOARD_CELL_COUNT;
        final int N   = Types.PATTERN_NB;
        int p0 = (pattern2x[0 * FBC + pos] >> (4 * side)) & 0xF;
        int p1 = (pattern2x[1 * FBC + pos] >> (4 * side)) & 0xF;
        int p2 = (pattern2x[2 * FBC + pos] >> (4 * side)) & 0xF;
        int p3 = (pattern2x[3 * FBC + pos] >> (4 * side)) & 0xF;
        return PatternConfig.PCODE[((p0 * N + p1) * N + p2) * N + p3];
    }

    /** Update the pattern4 and score with the new pattern code for both sides. */
    public void updatePattern4AndScore(int pos, int pcodeBlack, int pcodeWhite)
    {
        int p4ScoreBlack = Config.getP4Score(Types.FREESTYLE, Types.BLACK, pcodeBlack);
        int p4ScoreWhite = Config.getP4Score(Types.FREESTYLE, Types.WHITE, pcodeWhite);
        pattern4[pos * 2 + Types.BLACK] = (byte)Config.p4Of(p4ScoreBlack);
        pattern4[pos * 2 + Types.WHITE] = (byte)Config.p4Of(p4ScoreWhite);
        score[pos * 2 + Types.BLACK] =
            (short)(Config.scoreSelfOf(p4ScoreBlack) + Config.scoreOppoOf(p4ScoreWhite));
        score[pos * 2 + Types.WHITE] =
            (short)(Config.scoreSelfOf(p4ScoreWhite) + Config.scoreOppoOf(p4ScoreBlack));
    }

    /** Check if a pos on board is forbidden point (always false in freestyle rule). */
    public boolean checkForbiddenPoint(int pos) { return false; }

    /** Query the bitkey at the given pos and direction. */
    public long getKeyAt(int pos, int dir)
    {
        final int L = PatternConfig.HALF_LINE_LEN;
        int       x = Pos.x(pos) + Pos.BOARD_BOUNDARY;
        int       y = Pos.y(pos) + Pos.BOARD_BOUNDARY;

        switch (dir) {
        default:
        case 0: return rightShift(bitKey0[y], 2 * (x - L));
        case 1: return rightShift(bitKey1[x], 2 * (y - L));
        case 2: return rightShift(bitKey2[x + y], 2 * (x - L));
        case 3: return rightShift(bitKey3[Pos.FULL_BOARD_SIZE - 1 - x + y], 2 * (x - L));
        }
    }

    /** Portable replacement of the USE_ROTR-based rightShift() of platform.h. */
    public static long rightShift(long x, int shamt)
    {
        return shamt < 0 ? x << (-shamt) : x >>> shamt;
    }

    // -------------------------------------------------
    // general board info queries

    public int size() { return boardSize; }
    public int cellCount() { return boardCellCount; }
    public int centerPos() { return Pos.of(boardSize / 2, boardSize / 2); }
    public int startPos() { return Pos.of(0, 0); }
    public int endPos() { return Pos.of(boardSize - 1, boardSize - 1); }

    public Object thisThread() { return thisThread_; }
    public void   setThisThread(Object th) { thisThread_ = th; }

    // -------------------------------------------------
    // current board state queries

    public int ply() { return moveCount; }
    public int nonPassMoveCount() { return moveCount - passMoveCount(); }
    public int passMoveCount() { return passCount[Types.BLACK] + passCount[Types.WHITE]; }
    public int passMoveCountOfSide(int side) { return passCount[side]; }
    public int movesLeft() { return boardCellCount - nonPassMoveCount(); }
    public int sideToMove() { return currentSide; }

    /** Fetch the current board hash key. */
    public long zobristKey() { return currentZobristKey ^ Hash.zobristSide[currentSide]; }

    /** Fetch the next board hash key after a move of pos. */
    public long zobristKeyAfter(int pos)
    {
        return currentZobristKey ^ Hash.zobristSide[Types.oppo(currentSide)]
               ^ Hash.zobrist[currentSide][pos];
    }

    /** Get the current pattern4 accumulate counter for one side. */
    public int p4Count(int side, int p4) { return stateInfo().p4Count(side, p4); }

    // -------------------------------------------------
    // history board state queries

    public int getHistoryMove(int moveIndex) { return stateInfos[moveIndex + 1].lastMove; }

    public int getRecentMove(int reverseIndex)
    {
        int index = moveCount - reverseIndex;
        return index <= 0 ? Pos.NONE : stateInfos[index].lastMove;
    }

    public StateInfo stateInfo(int reverseIndex) { return stateInfos[moveCount - reverseIndex]; }

    public StateInfo stateInfo() { return stateInfos[moveCount]; }

    public int getLastMove() { return getRecentMove(0); }

    /** Get the last actual move (excluding null move) of one side. */
    public int getLastActualMoveOfSide(int side)
    {
        for (int reverseIdx = 0; reverseIdx < moveCount; reverseIdx++) {
            int move = getRecentMove(reverseIdx);
            if (move == Pos.PASS)
                continue;
            if (get(move) == side)
                return move;
        }

        return Pos.NONE;
    }

    // -------------------------------------------------
    // miscellaneous

    private void setBitKey(int pos, int c)
    {
        int x = Pos.x(pos) + Pos.BOARD_BOUNDARY;
        int y = Pos.y(pos) + Pos.BOARD_BOUNDARY;

        bitKey0[y] |= (long)(0x1 + c) << (2 * x);
        bitKey1[x] |= (long)(0x1 + c) << (2 * y);
        bitKey2[x + y] |= (long)(0x1 + c) << (2 * x);
        bitKey3[Pos.FULL_BOARD_SIZE - 1 - x + y] |= (long)(0x1 + c) << (2 * x);
    }

    private void flipBitKey(int pos, int c)
    {
        int x = Pos.x(pos) + Pos.BOARD_BOUNDARY;
        int y = Pos.y(pos) + Pos.BOARD_BOUNDARY;

        bitKey0[y] ^= (long)(0x1 + c) << (2 * x);
        bitKey1[x] ^= (long)(0x1 + c) << (2 * y);
        bitKey2[x + y] ^= (long)(0x1 + c) << (2 * x);
        bitKey3[Pos.FULL_BOARD_SIZE - 1 - x + y] ^= (long)(0x1 + c) << (2 * x);
    }

    /** Expand candidate area around the given pos. */
    public void expandCandArea(int pos, int fillDist, int lineDist)
    {
        CandArea area = stateInfos[moveCount].candArea;
        int      x = Pos.x(pos), y = Pos.y(pos);

        area.expand(pos, boardSize, Math.max(fillDist, lineDist));

        for (int i = Math.max(3, fillDist + 1); i <= lineDist; i++) {
            for (int d = 0; d < 4; d++) {
                int posi = pos + Pos.DIRECTION[d] * i;
                if (posi >= 0 && posi < Pos.FULL_BOARD_CELL_COUNT && isEmpty(posi)
                    && !isCandidate(posi))
                    cand[posi]++;
            }
        }
        for (int xi = -fillDist; xi <= fillDist; xi++) {
            for (int yi = -fillDist; yi <= fillDist; yi++) {
                int posi = Pos.of(x + xi, y + yi);
                if (posi >= 0 && posi < Pos.FULL_BOARD_CELL_COUNT && isEmpty(posi)
                    && !isCandidate(posi))
                    cand[posi]++;
            }
        }
    }

    /** Construct a position string from current board state. Example: {@code h8h7i7g9}. */
    public String positionString()
    {
        StringBuilder ss = new StringBuilder();
        for (int i = 0; i < ply(); i++) {
            int pos = getHistoryMove(i);
            if (pos == Pos.PASS)
                ss.append("--");
            else
                ss.append((char)('a' + Pos.x(pos))).append(1 + Pos.y(pos));
        }
        return ss.toString();
    }

    /** Trace the current board state (used for debugging). */
    public String trace()
    {
        StringBuilder ss = new StringBuilder();
        StateInfo     st = stateInfo();

        ss.append("Hash: ").append(Long.toHexString(zobristKey())).append('\n');
        ss.append("Ply: ").append(ply()).append('\n');
        ss.append("NonPassCount: ").append(nonPassMoveCount()).append('\n');
        ss.append("PassCount[Black]: ")
            .append(passMoveCountOfSide(Types.BLACK))
            .append("  PassCount[White]: ")
            .append(passMoveCountOfSide(Types.WHITE))
            .append('\n');
        ss.append("SideToMove: ").append(sideToMove()).append('\n');
        ss.append("LastPos: ").append(getLastMove()).append('\n');
        ss.append("Eval[Black]: ").append(st.valueBlack).append('\n');
        ss.append("LastP4[Black][A]: ")
            .append(st.lastPattern4(Types.BLACK, Types.A_FIVE))
            .append("  LastP4[White][A]: ")
            .append(st.lastPattern4(Types.WHITE, Types.A_FIVE))
            .append('\n');
        ss.append("LastF4[Black]: ")
            .append(st.lastFlex4AttackMove[Types.BLACK])
            .append("  LastF4[White]: ")
            .append(st.lastFlex4AttackMove[Types.WHITE])
            .append('\n');

        ss.append("----------------Board----------------\n");
        for (int y = 0; y < size(); y++) {
            for (int x = 0; x < size(); x++) {
                int pos = Pos.of(x, y);
                switch (get(pos)) {
                case Types.BLACK: ss.append('X'); break;
                case Types.WHITE: ss.append('O'); break;
                case Types.EMPTY: ss.append(isCandidate(pos) ? '*' : '.'); break;
                default: ss.append(' '); break;
                }
                ss.append(' ');
            }
            ss.append(' ').append(y + 1).append('\n');
        }
        for (int x = 0; x < size(); x++)
            ss.append((char)(x + 65)).append(' ');
        ss.append('\n');

        return ss.toString();
    }
}
