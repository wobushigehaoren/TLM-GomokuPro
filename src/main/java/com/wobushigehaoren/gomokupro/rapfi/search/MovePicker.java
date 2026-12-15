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
import com.wobushigehaoren.gomokupro.rapfi.game.MoveGen;
import com.wobushigehaoren.gomokupro.rapfi.game.MoveList;

/**
 * Move picker ported from {@code Rapfi/search/movepick.cpp}.
 *
 * <p>The policy network score table (used by the NNUE evaluator only) is not ported: with the
 * classical weights there is no evaluator, therefore {@code hasPolicy} is always false and the
 * policy based pruning in the search is inert, exactly as in Rapfi when no evaluator is loaded.
 */
public final class MovePicker
{
    // Move picking stages. Usual procedure: X_TT -> X_MOVES -> ALLMOVES.
    private static final int MAIN_TT        = 0;
    private static final int MAIN_MOVES     = 1;
    private static final int DEFENDFIVE_TT  = 2;
    private static final int DEFENDFIVE_MOVES = 3;
    private static final int DEFENDFOUR_TT  = 4;
    private static final int DEFENDFOUR_MOVES = 5;
    private static final int DEFENDB4F3_TT  = 6;
    private static final int DEFENDB4F3_MOVES = 7;
    private static final int QVCF_TT        = 8;
    private static final int QVCF_MOVES     = 9;
    private static final int ALLMOVES       = 10;

    private final Board    board;
    private final MoveList moves = new MoveList();

    private int     stage;
    private int     ttMove;
    private boolean allowPlainB4InVCF;
    private boolean hasPolicy;
    private int     curScore, curPolicyScore, maxPolicyScore;

    private int curMove;  // index into moves
    private int endMove;

    // -------------------------------------------------
    // Constructors

    /** MovePicker constructor at the root node. Generates all legal moves. */
    public MovePicker(Board board)
    {
        this.board   = board;
        this.stage   = ALLMOVES;
        this.ttMove  = Pos.NONE;
        this.hasPolicy = false;

        int self = board.sideToMove(), oppo = Types.oppo(self);
        curMove  = 0;

        if (board.p4Count(self, Types.A_FIVE) != 0)
            MoveGen.generateWinning(board, moves);
        else if (board.p4Count(oppo, Types.A_FIVE) != 0)
            MoveGen.generateDefendFive(board, moves);
        else if (board.p4Count(self, Types.B_FLEX4) != 0)
            MoveGen.generateWinning(board, moves);
        else if (board.p4Count(oppo, Types.B_FLEX4) != 0) {
            MoveGen.generateDefendFour(board, moves, true);
            MoveGen.generateVcf(board, moves, moves.size);
        }
        else if (board.p4Count(oppo, Types.C_BLOCK4_FLEX3) != 0) {
            // (rule != RENJU || validateOpponentCMove(board)) - always true for freestyle
            int before = moves.size;
            MoveGen.generateB4F3DefenceMove(board, moves);
            if (moves.size == before)
                MoveGen.generateAll(board, moves);
            else
                MoveGen.generateVcf(board, moves, moves.size);
        }
        else
            MoveGen.generateAll(board, moves);

        endMove = moves.size;
    }

    /** MovePicker constructor for the main search. */
    public MovePicker(Board board, int ttMove)
    {
        this.board    = board;
        this.hasPolicy = false;
        this.ttMove   = Pos.NONE;

        int  oppo = Types.oppo(board.sideToMove());
        boolean ttmValid;

        if (board.p4Count(oppo, Types.A_FIVE) != 0) {
            stage    = DEFENDFIVE_TT;
            ttmValid = board.pattern4Of(ttMove, oppo) == Types.A_FIVE;
        }
        else if (board.p4Count(oppo, Types.B_FLEX4) != 0) {
            stage    = DEFENDFOUR_TT;
            ttmValid = board.pattern4Of(ttMove, Types.BLACK) >= Types.E_BLOCK4
                       || board.pattern4Of(ttMove, Types.WHITE) >= Types.E_BLOCK4;
        }
        else if (board.p4Count(oppo, Types.C_BLOCK4_FLEX3) != 0) {
            stage    = DEFENDB4F3_TT;
            ttmValid = true;
        }
        else {
            stage    = MAIN_TT;
            ttmValid = true;
        }

        // check legality for defence ttmove
        ttmValid = ttmValid && board.isEmpty(ttMove);

        stage += ttmValid ? 0 : 1;
        this.ttMove = ttmValid ? ttMove : Pos.NONE;
    }

    /** MovePicker constructor for quick vcf search. */
    public MovePicker(Board board, int ttMove, float depth, int prevSelfP4_0, int prevSelfP4_1)
    {
        this.board = board;
        this.hasPolicy = false;
        this.allowPlainB4InVCF =
            depth >= Types.DEPTH_QVCF_FULL
            || (prevSelfP4_0 >= Types.D_BLOCK4_PLUS && prevSelfP4_1 >= Types.D_BLOCK4_PLUS);

        int     self = board.sideToMove(), oppo = Types.oppo(self);
        boolean ttmValid;

        if (board.p4Count(oppo, Types.A_FIVE) != 0) {
            stage    = DEFENDFIVE_TT;
            ttmValid = board.pattern4Of(ttMove, oppo) == Types.A_FIVE;
        }
        else {
            stage    = QVCF_TT;
            ttmValid = board.pattern4Of(ttMove, self) >= Types.E_BLOCK4;
        }

        // check legality for defence ttmove
        ttmValid = ttmValid && board.isEmpty(ttMove);

        stage += ttmValid ? 0 : 1;
        this.ttMove = ttmValid ? ttMove : Pos.NONE;
    }

    // -------------------------------------------------

    public boolean hasPolicyScore() { return hasPolicy; }
    public int     maxMovePolicy() { return maxPolicyScore; }
    public int     curMovePolicy() { return curPolicyScore; }
    public int     curMoveScore() { return curScore; }
    public int     curMovePolicyDiff() { return maxPolicyScore - curPolicyScore; }
    public int     curMoveScoreDiff() { return maxPolicyScore - curScore; }

    /** Return the next move, or {@code Pos.NONE} if there is no move left. */
    public int next()
    {
        while (true) {
            switch (stage) {
            case MAIN_TT:
            case DEFENDFIVE_TT:
            case DEFENDFOUR_TT:
            case DEFENDB4F3_TT:
            case QVCF_TT:
                stage++;
                return ttMove;

            case MAIN_MOVES: {
                curMove = 0;
                moves.clear();
                MoveGen.generateAll(board, moves);
                endMove = moves.size;

                scoreMoves(true, true);
                fastPartialSort(curMove, endMove, 0);

                stage = ALLMOVES;
                continue;
            }

            case DEFENDFIVE_MOVES: {
                curMove = 0;
                moves.clear();
                if (ttMove == Pos.NONE)
                    MoveGen.generateDefendFive(board, moves);
                endMove = moves.size;

                stage = ALLMOVES;
                continue;
            }

            case DEFENDFOUR_MOVES: {
                curMove = 0;
                moves.clear();
                MoveGen.generateDefendFour(board, moves, false);
                MoveGen.generateVcf(board, moves, moves.size);
                endMove = moves.size;

                scoreMoves(true, false);
                fastPartialSort(curMove, endMove, 0);

                stage = ALLMOVES;
                continue;
            }

            case DEFENDB4F3_MOVES: {
                curMove = 0;
                moves.clear();
                int before = moves.size;
                MoveGen.generateB4F3DefenceMove(board, moves);

                if (moves.size == before) {
                    stage = MAIN_MOVES;
                    continue;
                }

                MoveGen.generateVcf(board, moves, moves.size);
                endMove = moves.size;

                scoreMoves(true, false);
                fastPartialSort(curMove, endMove, 0);

                stage = ALLMOVES;
                continue;
            }

            case QVCF_MOVES: {
                curMove = 0;
                moves.clear();
                int selfLast = board.getLastActualMoveOfSide(board.sideToMove());
                MoveGen.generateNeighborsVcf(board, moves, 0, selfLast, Pos.RANGE_SQUARE2_LINE4,
                                             !allowPlainB4InVCF);
                endMove = moves.size;

                scoreMoves(false, false);
                fastPartialSort(curMove, endMove, 0);

                stage = ALLMOVES;
                continue;
            }

            case ALLMOVES:
                return pickNextMove();

            default:
                return Pos.NONE;
            }
        }
    }

    /** Return the next move satisfying the filter. Never returns the TT move. */
    private int pickNextMove()
    {
        while (curMove < endMove) {
            if (moves.pos[curMove] != ttMove) {
                curScore       = moves.score[curMove];
                curPolicyScore = moves.rawScore[curMove];
                return moves.pos[curMove++];
            }

            curMove++;
        }

        return Pos.NONE;
    }

    // -------------------------------------------------

    /** Score all remaining moves (BALANCED variant; policy score is unavailable). */
    private void scoreMoves(boolean useMainHistory, boolean useCounterMove)
    {
        int self = board.sideToMove(), oppo = Types.oppo(self);

        for (int i = 0; i < endMove; i++) {
            int pos = moves.pos[i];
            int sc  = board.scoreOf(pos, self);

            if (useMainHistory) {
                if (board.pattern4Of(pos, self) >= Types.H_FLEX3)
                    sc += History.mainHistory(self, pos, History.HIST_ATTACK) / 128;
                else
                    sc += History.mainHistory(self, pos, History.HIST_QUIET) / 256;
            }

            if (useCounterMove) {
                int lastMove = board.getLastMove();
                if (board.isInBoard(lastMove)) {
                    final int CounterMoveBonus = 21;
                    int idx  = History.counterMoveIndex(oppo, Pos.moveIndex(lastMove));
                    int cm   = History.counterMovePos[idx];
                    int cmP4 = History.counterMoveP4[idx] & 0xFF;
                    if (cm == pos && cmP4 <= board.pattern4Of(pos, self))
                        sc += CounterMoveBonus;
                }
            }

            moves.score[i]    = (short)sc;
            moves.rawScore[i] = (short)sc;
        }
    }

    /**
     * Partially sort the move list up to the score limit (descending).
     * Rapfi switches between insertion sort / std::sort / std::partial_sort depending on the
     * number of moves; this port uses insertion sort for small lists and a quicksort for big
     * ones, which yields the same ordering (ties may be ordered differently).
     */
    private void fastPartialSort(int from, int to, int limit)
    {
        final int nMoves = to - from;
        final int InsertionSortLimit = MoveList.CAPACITY / 4;

        if (nMoves <= InsertionSortLimit) {
            // Sorts moves in descending order up to and including a given limit.
            int sortedEnd = from;
            for (int p = from + 1; p < to; ++p)
                if (moves.score[p] >= limit) {
                    int tmpPos = moves.pos[p], tmpSc = moves.score[p], tmpRaw = moves.rawScore[p];
                    moves.pos[p]      = moves.pos[++sortedEnd];
                    moves.score[p]    = moves.score[sortedEnd];
                    moves.rawScore[p] = moves.rawScore[sortedEnd];
                    int q;
                    for (q = sortedEnd; q != from && moves.score[q - 1] < tmpSc; --q) {
                        moves.pos[q]      = moves.pos[q - 1];
                        moves.score[q]    = moves.score[q - 1];
                        moves.rawScore[q] = moves.rawScore[q - 1];
                    }
                    moves.pos[q]      = tmpPos;
                    moves.score[q]    = (short)tmpSc;
                    moves.rawScore[q] = (short)tmpRaw;
                }
        }
        else
            quickSortDesc(from, to);
    }

    private void quickSortDesc(int lo, int hi)
    {
        // Iterative quicksort on the parallel arrays (no allocation).
        int[] stackLo = new int[64];
        int[] stackHi = new int[64];
        int   top = 0;
        stackLo[top] = lo;
        stackHi[top] = hi - 1;
        top++;

        while (top > 0) {
            top--;
            int l = stackLo[top], r = stackHi[top];
            while (l < r) {
                if (r - l < 16) {
                    insertionSortDesc(l, r + 1);
                    break;
                }
                int mid   = (l + r) >>> 1;
                int pivot = moves.score[mid];
                int i = l, j = r;
                while (i <= j) {
                    while (moves.score[i] > pivot) i++;
                    while (moves.score[j] < pivot) j--;
                    if (i <= j) {
                        swap(i, j);
                        i++;
                        j--;
                    }
                }
                if (j - l > r - i) {
                    if (j + 1 < r) {
                        stackLo[top] = j + 1;
                        stackHi[top] = r;
                        top++;
                    }
                    r = j;
                }
                else {
                    if (l < i - 1) {
                        stackLo[top] = l;
                        stackHi[top] = i - 1;
                        top++;
                    }
                    l = i;
                }
            }
        }
    }

    private void insertionSortDesc(int from, int to)
    {
        for (int i = from + 1; i < to; i++) {
            int tmpPos = moves.pos[i], tmpSc = moves.score[i], tmpRaw = moves.rawScore[i];
            int j = i - 1;
            while (j >= from && moves.score[j] < tmpSc) {
                moves.pos[j + 1]      = moves.pos[j];
                moves.score[j + 1]    = moves.score[j];
                moves.rawScore[j + 1] = moves.rawScore[j];
                j--;
            }
            moves.pos[j + 1]      = tmpPos;
            moves.score[j + 1]    = (short)tmpSc;
            moves.rawScore[j + 1] = (short)tmpRaw;
        }
    }

    private void swap(int i, int j)
    {
        int p = moves.pos[i]; moves.pos[i] = moves.pos[j]; moves.pos[j] = p;
        short s = moves.score[i]; moves.score[i] = moves.score[j]; moves.score[j] = s;
        short r = moves.rawScore[i]; moves.rawScore[i] = moves.rawScore[j]; moves.rawScore[j] = r;
    }
}
