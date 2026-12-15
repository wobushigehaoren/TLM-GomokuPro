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
import com.wobushigehaoren.gomokupro.rapfi.game.Board;
import com.wobushigehaoren.gomokupro.rapfi.game.Config;

/**
 * Move ordering history tables ported from {@code Rapfi/search/history.h} and
 * {@code Rapfi/search/ab/history.cpp}.
 *
 * <p>{@code HistTable<ValueT, Range, ...>::Entry::operator<<} is mapped to a static method
 * that applies the identical saturating update formula on a short[] slot.
 */
public final class History
{
    private History() {}

    public static final int HIST_ATTACK = 0;
    public static final int HIST_QUIET  = 1;
    public static final int MAIN_HIST_TYPE_NB = 2;

    /** Range of the main history table values ({@code HistTable<int16_t, 10692, ...>}). */
    public static final int MAIN_HIST_RANGE = 10692;

    /** MainHistory: [side][pos][type] */
    public static final short[] mainHistory =
        new short[Types.SIDE_NB * Pos.FULL_BOARD_CELL_COUNT * MAIN_HIST_TYPE_NB];

    public static int histIndex(int side, int pos, int type)
    {
        return (side * Pos.FULL_BOARD_CELL_COUNT + pos) * MAIN_HIST_TYPE_NB + type;
    }

    public static int mainHistory(int side, int pos, int type)
    {
        return mainHistory[histIndex(side, pos, type)];
    }

    /** {@code Entry::operator<<} of {@code HistTable}. */
    public static void update(short[] table, int idx, int bonus, int range)
    {
        int value = table[idx];
        value += bonus - value * Math.abs(bonus) / range;
        table[idx] = (short)value;
    }

    public static void updateMainHistory(int side, int pos, int type, int bonus)
    {
        update(mainHistory, histIndex(side, pos, type), bonus, MAIN_HIST_RANGE);
    }

    public static void initMainHistory(int fillValue)
    {
        java.util.Arrays.fill(mainHistory, (short)fillValue);
    }

    // -------------------------------------------------
    // CounterMoveHistory: [side][MAX_MOVES] -> (pos, pattern4)

    public static final int[] counterMovePos = new int[Types.SIDE_NB * Pos.MAX_MOVES];
    public static final byte[] counterMoveP4 = new byte[Types.SIDE_NB * Pos.MAX_MOVES];

    public static int counterMoveIndex(int side, int moveIndex)
    {
        return side * Pos.MAX_MOVES + moveIndex;
    }

    public static void setCounterMove(int side, int moveIndex, int pos, int p4)
    {
        int idx = counterMoveIndex(side, moveIndex);
        counterMovePos[idx] = pos;
        counterMoveP4[idx]  = (byte)p4;
    }

    public static void initCounterMoveHistory(int posFill, int p4Fill)
    {
        java.util.Arrays.fill(counterMovePos, posFill);
        java.util.Arrays.fill(counterMoveP4, (byte)p4Fill);
    }

    // -------------------------------------------------
    // HistoryTracker

    /** History and stats update bonus, based on depth. */
    public static int statBonus(float d) { return Math.min((int)(37 * d * d + 141 * d - 157), 10077); }

    /** HistoryTracker records all information needed to update move heruistics in one ply. */
    public static final class Tracker
    {
        private static final int MAX_ATTACKS = 48;
        private static final int MAX_QUIETS  = 192;

        private final Board    board;
        private       SearchThread.SearchDataAB searchData;
        private final SearchStack searchStack;
        private int    attackCount = 0, quietCount = 0;
        private final int[] attacksSearched = new int[MAX_ATTACKS];
        private final int[] quietsSearched  = new int[MAX_QUIETS];

        public Tracker(Board board, SearchStack ss)
        {
            this.board       = board;
            this.searchStack = ss;
            this.searchData  = ((SearchThread)board.thisThread()).searchData;
        }

        /** Add a searched move to heruistic records. */
        public void addSearchedMove(int move, int currentBestMove)
        {
            if (move == currentBestMove)
                return;

            int self  = board.sideToMove(), oppo = Types.oppo(self);
            boolean oppo4 = board.p4Count(oppo, Types.A_FIVE) != 0
                            || board.p4Count(oppo, Types.B_FLEX4) != 0;

            if (searchStack.moveP4[self] >= Types.H_FLEX3 && attackCount < MAX_ATTACKS)
                attacksSearched[attackCount++] = move;
            else if (!oppo4 && searchStack.moveP4[self] < Types.H_FLEX3
                     && quietCount < MAX_QUIETS)
                quietsSearched[quietCount++] = move;
        }

        /** Update move sorting heuristics when a best move is found. */
        public void updateBestmoveStats(float depth, int bestMove, int bestValue)
        {
            int self  = board.sideToMove(), oppo = Types.oppo(self);
            boolean oppo5 = board.p4Count(oppo, Types.A_FIVE) != 0;
            boolean oppo4 = oppo5 || board.p4Count(oppo, Types.B_FLEX4) != 0;
            int     selfP4 = board.pattern4Of(bestMove, self);
            int     bonus  = statBonus(depth);

            if (selfP4 >= Types.H_FLEX3)
                updateMainHistory(self, bestMove, HIST_ATTACK, bonus);
            else if (!oppo4 && selfP4 < Types.H_FLEX3) {
                updateQuietStats(bestMove, bonus);

                // Decrease stats for all the other played non-best quiet moves
                for (int i = 0; i < quietCount; i++)
                    updateMainHistory(self, quietsSearched[i], HIST_QUIET, -bonus);
            }

            // Decrease stats for all the other played non-best attack moves
            for (int i = 0; i < attackCount; i++)
                updateMainHistory(self, attacksSearched[i], HIST_ATTACK, -bonus);

            // Update counter move history if last move is valid (not a pass)
            // Only update if last opponent move is not a four
            int lastMove = board.getLastMove();
            if (!oppo5 && board.isInBoard(lastMove))
                setCounterMove(oppo, Pos.moveIndex(lastMove), bestMove, selfP4);
        }

        /** Update move sorting heuristics when return with a ttMove. */
        public void updateTTMoveStats(float depth, int ttMove, int ttValue, int beta)
        {
            if (Pos.valid(ttMove) && board.isEmpty(ttMove)) {
                int self  = board.sideToMove(), oppo = Types.oppo(self);
                boolean oppo5 = board.p4Count(oppo, Types.A_FIVE) != 0;
                boolean oppo4 = oppo5 || board.p4Count(oppo, Types.B_FLEX4) != 0;
                int     selfP4 = board.pattern4Of(ttMove, self);
                int     bonus  = statBonus(depth);

                if (!oppo4 && selfP4 < Types.H_FLEX3) {
                    // Bonus for a quiet ttMove that fails high
                    if (ttValue >= beta)
                        updateQuietStats(ttMove, bonus);
                    // Penalty for a quiet ttMove that fails low
                    else
                        updateMainHistory(self, ttMove, HIST_QUIET, -bonus);
                }
            }
        }

        /** Updates move sorting heuristics for a quiet best move. */
        public void updateQuietStats(int move, int bonus)
        {
            int self = board.sideToMove();
            updateMainHistory(self, move, HIST_QUIET, bonus);
            searchStack.setKiller(move);
        }
    }

    /** Placeholder to keep the Config import meaningful for tuning of the history range. */
    static int histRangeHint() { return Config.maxSearchDepth >= 0 ? MAIN_HIST_RANGE : 0; }
}
