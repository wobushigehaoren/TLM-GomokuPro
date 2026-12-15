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

import com.wobushigehaoren.gomokupro.rapfi.core.Pos;
import com.wobushigehaoren.gomokupro.rapfi.core.Types;

/**
 * Move generation ported from {@code Rapfi/game/movegen.cpp}.
 *
 * <p>C++ uses template parameters for {@code GenType} and returns a move cursor; in Java the
 * generation type is a runtime argument (or a dedicated method) and the move list carries its
 * own size. Only the FREESTYLE rule branches are kept.
 */
public final class MoveGen
{
    private MoveGen() {}

    // GenType flags (same values as movegen.h)
    public static final int RULE_ALL       = 0;
    public static final int RULE_FREESTYLE = 1;
    public static final int COMB           = 4;
    public static final int WINNING        = 8;
    public static final int VCF            = 16;
    public static final int VCT            = 32;
    public static final int VC2            = 64;
    public static final int TRIVIAL        = 128;
    public static final int DEFEND_FIVE    = 256;
    public static final int DEFEND_FOUR    = 512;
    public static final int DEFEND_B4F3    = 1024;
    public static final int DEFEND         = DEFEND_FIVE | DEFEND_FOUR | DEFEND_B4F3;
    public static final int ALL            = WINNING | VCF | VCT | VC2 | TRIVIAL;

    /** Max distance to find a pos in a line. */
    private static final int MaxFindDist = 4;

    /** Find the first found pos that has the given pattern4. */
    public static int findFirstPattern4Pos(Board board, int side, int p4)
    {
        Board.StateInfo st = board.stateInfo();
        for (int yy = st.candArea.y0; yy <= st.candArea.y1; yy++)
            for (int xx = st.candArea.x0, pos = Pos.of(xx, yy); xx <= st.candArea.x1; xx++, pos++)
                if (board.isEmpty(pos) && board.isCandidate(pos) && board.pattern4Of(pos, side) == p4)
                    return pos;

        return Pos.NONE;
    }

    /** Find all pseudo defence pos of FOUR pattern4. */
    private static void findAllPseudoFourDefendPos(Board board, int side, MoveList list)
    {
        Board.StateInfo st = board.stateInfo();
        for (int yy = st.candArea.y0; yy <= st.candArea.y1; yy++)
            for (int xx = st.candArea.x0, pos = Pos.of(xx, yy); xx <= st.candArea.x1; xx++, pos++) {
                if (!board.isEmpty(pos) || !board.isCandidate(pos))
                    continue;

                if (board.pattern4Of(pos, side) >= Types.E_BLOCK4)
                    list.add(pos);
                // A FORBID pattern4 can not happen in freestyle; Rapfi handles it for renju.
            }
    }

    // -------------------------------------------------
    // Four defence

    private static void addDefences(MoveList list, int a, int b, int c)
    {
        list.add(a);
        if (b != Pos.NONE)
            list.add(b);
        if (c != Pos.NONE)
            list.add(c);
    }

    /**
     * Find all defend pos for an F3 attack line pattern (_*OOO*_, X*OOO**X, _*O*OO*_,
     * _O*O*O*O_).
     *
     * <p>Rapfi writes up to three entries into fixed slots; in two corner cases the third
     * (or even the second) slot is read back without ever being written. The Java port keeps
     * only the entries that Rapfi actually wrote, which yields the same move set for every
     * reachable position, minus the uninitialized entries. See docs/JAVA_PORT_NOTES.md.
     */
    private static int findF3LineDefence(Board board, int oppo, int f4Pos, int dir, MoveList list,
                                         int size)
    {
        int first  = Pos.NONE;
        int second = Pos.NONE;

        int pos = f4Pos;
        for (int i = 0; i < MaxFindDist; i++) {
            pos -= Pos.DIRECTION[dir];

            if (board.get(pos) == oppo)
                continue;
            else if (board.isEmpty(pos)) {
                if (board.pattern(pos, oppo, dir) == Types.F4) {
                    list.add(f4Pos);
                    list.add(pos);
                    return list.size;
                }
                first = pos;
            }
            break;
        }
        pos = f4Pos;
        for (int i = 0; i < MaxFindDist; i++) {
            pos += Pos.DIRECTION[dir];

            if (board.get(pos) == oppo)
                continue;
            else if (board.isEmpty(pos)) {
                if (board.pattern(pos, oppo, dir) == Types.F4) {
                    list.add(f4Pos);
                    list.add(pos);
                    return list.size;
                }
                second = pos;
            }
            break;
        }

        addDefences(list, f4Pos, first, second);
        return list.size;
    }

    /** Find all defend pos for double B3 attack line pattern (XOOO**_ + XOOO**_). */
    private static int findB3Defence(Board board, int oppo, int f4Pos, int dir, MoveList list,
                                     int size)
    {
        list.add(f4Pos);

        for (int d = 0; d < 4; d++) {
            int i, j;
            int pos = f4Pos;
            for (i = 0; i < MaxFindDist; i++) {
                pos -= Pos.DIRECTION[d];

                if (board.get(pos) == oppo)
                    continue;
                else if (board.isEmpty(pos) && board.pattern(pos, oppo, d) >= Types.B4)
                    list.add(pos);
                break;
            }
            pos = f4Pos;
            for (j = MaxFindDist - i; j > 0; j--) {
                pos += Pos.DIRECTION[d];

                if (board.get(pos) == oppo)
                    continue;
                else if (board.isEmpty(pos) && board.pattern(pos, oppo, d) >= Types.B4)
                    list.add(pos);
                break;
            }
        }

        return list.size;
    }

    /**
     * Find all exact defence pos of opponent FOUR pattern4.
     *
     * @return the new move list size
     */
    private static int findFourDefence(Board board, MoveList list, int start,
                                       boolean includeLosingMoves)
    {
        int oppo = Types.oppo(board.sideToMove());
        int size = start;

        // Try to find the last opponent attack move that caused flex4 pattern,
        // then its pos can be used to find the resulted flex4 moves.
        int lastFlex4AttackPos = board.stateInfo().lastFlex4AttackMove[oppo];
        if (lastFlex4AttackPos != Pos.NONE) {
            // Cell's pattern is not updated after stone is placed there,
            // so we can look up the pattern before placement
            for (int dir = 0; dir < 4; dir++) {
                int lastMovePattern = board.pattern(lastFlex4AttackPos, oppo, dir);
                if (lastMovePattern != Types.F3 && lastMovePattern != Types.F3S)
                    continue;

                boolean found = false;
                int     pos   = lastFlex4AttackPos;
                for (int i = 0; i < MaxFindDist; i++) {
                    pos -= Pos.DIRECTION[dir];

                    if (board.get(pos) == oppo)
                        continue;
                    else if (board.isEmpty(pos)) {
                        if (board.pattern(pos, oppo, dir) == Types.F4
                            && board.pattern4Of(pos, oppo) == Types.B_FLEX4) {
                            // If there has already a F3 line, the second F3 line
                            // means double F3 pattern which can not be defended.
                            if (!includeLosingMoves && size > start)
                                return size;

                            size  = findF3LineDefence(board, oppo, pos, dir, list, size);
                            found = true;
                        }
                        continue;
                    }
                    break;
                }
                if (found)
                    continue;

                pos = lastFlex4AttackPos;
                for (int i = 0; i < MaxFindDist; i++) {
                    pos += Pos.DIRECTION[dir];

                    if (board.get(pos) == oppo)
                        continue;
                    else if (board.isEmpty(pos)) {
                        if (board.pattern(pos, oppo, dir) == Types.F4
                            && board.pattern4Of(pos, oppo) == Types.B_FLEX4) {
                            // If there has already a F3 line, the second F3 line
                            // means double F3 pattern which can not be defended.
                            if (!includeLosingMoves && size > start)
                                return size;

                            size  = findF3LineDefence(board, oppo, pos, dir, list, size);
                            found = true;
                        }
                        continue;
                    }
                    break;
                }
            }

            if (size > start)
                return size;

            // If patterns in all directions are not F3, then the B_FLEX4 must
            // be formed by double B3 (in two direction or one direction).
            for (int dir = 0; dir < 4; dir++) {
                if (board.pattern(lastFlex4AttackPos, oppo, dir) != Types.B3)
                    continue;

                int pos = lastFlex4AttackPos;
                int i, empty;
                for (i = 0, empty = 0; i < MaxFindDist; i++) {
                    pos -= Pos.DIRECTION[dir];

                    if (board.get(pos) == oppo)
                        continue;
                    else if (board.isEmpty(pos)) {
                        if (board.pattern4Of(pos, oppo) >= Types.B_FLEX4) {
                            int pattern = board.pattern(pos, oppo, dir);
                            if (pattern == Types.F4) {
                                size = findF3LineDefence(board, oppo, pos, dir, list, size);
                                return size;
                            }
                            else if (pattern == Types.B4) {
                                size = findB3Defence(board, oppo, pos, dir, list, size);
                                return size;
                            }
                        }
                        if (++empty >= 2)
                            break;
                        continue;
                    }
                    break;
                }
                pos = lastFlex4AttackPos;
                for (int j = MaxFindDist - i; j > 0; j--) {
                    pos += Pos.DIRECTION[dir];

                    if (board.get(pos) == oppo)
                        continue;
                    else if (board.isEmpty(pos)) {
                        if (board.pattern4Of(pos, oppo) >= Types.B_FLEX4) {
                            int pattern = board.pattern(pos, oppo, dir);
                            if (pattern == Types.F4) {
                                size = findF3LineDefence(board, oppo, pos, dir, list, size);
                                return size;
                            }
                            else if (pattern == Types.B4) {
                                size = findB3Defence(board, oppo, pos, dir, list, size);
                                return size;
                            }
                        }
                        continue;
                    }
                    break;
                }
            }
        }

        // Some pattern which is impossible in normal game may appear in analysis mode
        findAllPseudoFourDefendPos(board, oppo, list);
        return list.size;
    }

    /** Generates defence moves for opponent B_FLEX4 pattern4 (our VCF moves are excluded). */
    private static int generateFourDefence(Board board, MoveList list, int start,
                                           boolean includeLosingMoves)
    {
        int size = findFourDefence(board, list, start, includeLosingMoves);

        sortByPos(list, start, size);
        size = uniqueByPos(list, start, size);

        // Only adds non-vcf moves
        int self = board.sideToMove();
        int out  = start;
        for (int i = start; i < size; i++) {
            int move = list.pos[i];
            if (board.pattern4Of(move, self) < Types.E_BLOCK4)
                list.pos[out++] = move;
        }
        list.size = out;
        return out;
    }

    /** Find all valid defence move for a F3 line through the defence LUT. */
    private static void findF3LineDefenceFromTable(Board board, int oppo, int f3Pos, int dir,
                                                   MoveList list)
    {
        long key         = board.getKeyAt(f3Pos, dir);
        int  defenceMask = PatternConfig.lookupDefenceTable(key, oppo);

        int pos = f3Pos;
        for (int i = 0; i < 4; i++) {
            pos -= Pos.DIRECTION[dir];

            if (((defenceMask >> (3 - i)) & 0x1) != 0)
                list.add(pos);
        }
        pos = f3Pos;
        for (int i = 0; i < 4; i++) {
            pos += Pos.DIRECTION[dir];
            if (((defenceMask >> (4 + i)) & 0x1) != 0)
                list.add(pos);
        }
    }

    /** Find the B4 pos in the line of a B4F3 pattern. */
    private static int findB4InLine(Board board, int oppo, int b4Pos, int dir)
    {
        int i;
        int pos = b4Pos;
        for (i = 0; i < MaxFindDist; i++) {
            pos -= Pos.DIRECTION[dir];

            if (board.get(pos) == oppo)
                continue;
            else if (board.isEmpty(pos) && board.pattern(pos, oppo, dir) == Types.B4)
                return pos;
            break;
        }
        pos = b4Pos;
        for (int j = MaxFindDist - i; j > 0; j--) {
            pos += Pos.DIRECTION[dir];

            if (board.get(pos) == oppo)
                continue;
            else if (board.isEmpty(pos) && board.pattern(pos, oppo, dir) == Types.B4)
                return pos;
            break;
        }

        // Rapfi asserts here; returning NONE keeps the engine robust in release builds.
        return Pos.NONE;
    }

    /** Find all B3 counter defence moves around a B4 pos. */
    private static void findAllB3CounterDefence(Board board, int oppo, int b4Pos, int dir,
                                                MoveList list)
    {
        int self = Types.oppo(oppo);

        int pos = b4Pos;
        for (int i = 0; i < MaxFindDist; i++) {
            pos -= Pos.DIRECTION[dir];

            if (board.get(pos) == self)
                continue;
            else if (board.isEmpty(pos) && board.pattern(pos, self, dir) >= Types.B3) {
                list.add(pos);
                continue;
            }
            break;
        }
        pos = b4Pos;
        for (int i = 0; i < MaxFindDist; i++) {
            pos += Pos.DIRECTION[dir];

            if (board.get(pos) == self)
                continue;
            else if (board.isEmpty(pos) && board.pattern(pos, self, dir) >= Types.B3) {
                list.add(pos);
                continue;
            }
            break;
        }
    }

    /** Find all exact defence pos of opponent B4F3 pattern4. */
    private static int findB4F3Defence(Board board, MoveList list, int start)
    {
        int oppo = Types.oppo(board.sideToMove());

        // Get opponent B4F3 pos from last memorized C type move.
        int B4F3Pos = board.stateInfo().lastPattern4(oppo, Types.C_BLOCK4_FLEX3);

        // Make sure we found the right B4F3 pos. If fast query failed in
        // some rare case, we find it by iterating all move candidates.
        if (board.get(B4F3Pos) != Types.EMPTY
            || board.pattern4Of(B4F3Pos, oppo) != Types.C_BLOCK4_FLEX3)
            B4F3Pos = findFirstPattern4Pos(board, oppo, Types.C_BLOCK4_FLEX3);

        if (B4F3Pos == Pos.NONE) {
            list.size = start;
            return start;
        }

        list.add(B4F3Pos);

        // Iterate all directions to find F3 pattern line and B4 pattern line.
        for (int dir = 0; dir < 4; dir++) {
            int pattern = board.pattern(B4F3Pos, oppo, dir);
            if (pattern == Types.F3 || pattern == Types.F3S)
                findF3LineDefenceFromTable(board, oppo, B4F3Pos, dir, list);
            else if (pattern == Types.B4) {
                int b4Pos = findB4InLine(board, oppo, B4F3Pos, dir);
                if (b4Pos == Pos.NONE)
                    continue;

                // If we have a B4 counter defence move, then direct defence
                // to the opponent move is unnecessary.
                if (board.pattern4Of(b4Pos, Types.oppo(oppo)) >= Types.E_BLOCK4) {
                    list.size = start;
                    return start;
                }

                list.add(b4Pos);

                for (int d = 0; d < 4; d++) {
                    if (d != dir)
                        findAllB3CounterDefence(board, oppo, b4Pos, d, list);
                }
            }
        }

        return list.size;
    }

    /** Generates defence moves for opponent C_BLOCK4_FLEX3 pattern4. */
    private static int generateB4F3Defence(Board board, MoveList list, int start)
    {
        int size = findB4F3Defence(board, list, start);

        // If direct defence is not needed, we simply return empty move list.
        if (size == start) {
            list.size = start;
            return start;
        }

        sortByPos(list, start, size);
        size = uniqueByPos(list, start, size);

        int self = board.sideToMove();
        int out  = start;
        for (int i = start; i < size; i++) {
            int move = list.pos[i];
            if (board.pattern4Of(move, self) < Types.E_BLOCK4)
                list.pos[out++] = move;
        }
        list.size = out;
        return out;
    }

    // -------------------------------------------------
    // Public generators

    /** Generate all candidate moves ({@code generate<ALL>}). */
    public static int generateAll(Board board, MoveList list)
    {
        Board.StateInfo st = board.stateInfo();
        for (int yy = st.candArea.y0; yy <= st.candArea.y1; yy++)
            for (int xx = st.candArea.x0, pos = Pos.of(xx, yy); xx <= st.candArea.x1; xx++, pos++)
                if (board.isEmpty(pos) && board.isCandidate(pos))
                    list.add(pos);

        return list.size;
    }

    /** Generate VCF moves ({@code generate<VCF>}). */
    public static int generateVcf(Board board, MoveList list, int start)
    {
        int self = board.sideToMove();

        Board.StateInfo st = board.stateInfo();
        for (int yy = st.candArea.y0; yy <= st.candArea.y1; yy++)
            for (int xx = st.candArea.x0, pos = Pos.of(xx, yy); xx <= st.candArea.x1; xx++, pos++)
                if (board.isEmpty(pos) && board.isCandidate(pos)
                    && board.pattern4Of(pos, self) >= Types.E_BLOCK4)
                    list.add(pos);

        return list.size;
    }

    /** Generate direct winning moves for current side to move. */
    public static int generateWinning(Board board, MoveList list)
    {
        int self = board.sideToMove();

        int move = Pos.NONE;
        if (board.p4Count(self, Types.A_FIVE) != 0)
            move = findFirstPattern4Pos(board, self, Types.A_FIVE);
        else if (board.p4Count(self, Types.B_FLEX4) != 0)
            move = findFirstPattern4Pos(board, self, Types.B_FLEX4);

        if (move != Pos.NONE)
            list.add(move);

        return list.size;
    }

    /** Generate the defence move for opponent A_FIVE pattern4. */
    public static int generateDefendFive(Board board, MoveList list)
    {
        int oppo = Types.oppo(board.sideToMove());
        list.add(board.stateInfo().lastPattern4(oppo, Types.A_FIVE));
        return list.size;
    }

    /** Generates defence moves for opponent B_FLEX4 pattern4. */
    public static int generateDefendFour(Board board, MoveList list, boolean includeLosingMoves)
    {
        return generateFourDefence(board, list, list.size, includeLosingMoves);
    }

    /** Generates defence moves for opponent C_BLOCK4_FLEX3 pattern4. */
    public static int generateB4F3DefenceMove(Board board, MoveList list)
    {
        return generateB4F3Defence(board, list, list.size);
    }

    /**
     * Generate moves satisfying VCF (optionally with COMB) among the neighbors of a center.
     *
     * @param comb whether to use the combination (COMB) variant of the pattern filter
     */
    public static int generateNeighborsVcf(Board board, MoveList list, int start, int center,
                                           int[] neighbors, boolean comb)
    {
        int self      = board.sideToMove();
        int threshold = comb ? Types.D_BLOCK4_PLUS : Types.E_BLOCK4;

        for (int i = 0; i < neighbors.length; i++) {
            int pos = center + neighbors[i];
            if (board.get(pos) == Types.EMPTY && board.isCandidate(pos)
                && board.pattern4Of(pos, self) >= threshold)
                list.add(pos);
        }

        return list.size;
    }

    /** Validate opponent C_BLOCK4_FLEX3 type move is real threat in Renju (always true). */
    public static boolean validateOpponentCMove(Board board) { return true; }

    // -------------------------------------------------
    // Helpers

    private static void sortByPos(MoveList list, int from, int to)
    {
        if (to - from > 12)
            java.util.Arrays.sort(list.pos, from, to);
        else {
            for (int i = from + 1; i < to; i++) {
                int key = list.pos[i];
                int j   = i - 1;
                while (j >= from && list.pos[j] > key) {
                    list.pos[j + 1] = list.pos[j];
                    j--;
                }
                list.pos[j + 1] = key;
            }
        }
    }

    private static int uniqueByPos(MoveList list, int from, int to)
    {
        if (to - from <= 1)
            return to;
        int out = from + 1;
        for (int i = from + 1; i < to; i++)
            if (list.pos[i] != list.pos[out - 1])
                list.pos[out++] = list.pos[i];
        return out;
    }
}
