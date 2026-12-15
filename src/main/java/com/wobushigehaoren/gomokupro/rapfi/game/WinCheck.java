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

/** Quick win/loss check ported from {@code Rapfi/game/wincheck.h} (freestyle rule). */
public final class WinCheck
{
    private WinCheck() {}

    /**
     * Quick check if current position is winning or lossing.
     *
     * @return VALUE_ZERO if no win/loss is found. Otherwise, a value larger or smaller than
     *     VALUE_MATE/-VALUE_MATE is returned, which also contains the number of plies to end
     *     the game.
     */
    public static int quickWinCheck(Board board, int ply, int beta)
    {
        int self = board.sideToMove(), oppo = Types.oppo(self);

        // We win at this move by five connection
        if (board.p4Count(self, Types.A_FIVE) != 0)
            return Types.mateIn(ply + 1);

        // Opponent has a five connection next move, we can defend it if there
        // is only one A_FIVE, while we lose if there are more than one A_FIVE.
        int oppoFive = board.p4Count(oppo, Types.A_FIVE);
        if (oppoFive == 1)
            return Types.VALUE_ZERO;
        else if (oppoFive > 1)
            return Types.matedIn(ply + 2);

        // If we have a B_FLEX4 this move, we win in 2 steps
        if (board.p4Count(self, Types.B_FLEX4) != 0)
            return Types.mateIn(ply + 3);

        int oppoBlock4 = block4Count(board, oppo);

        // Check C_BLOCK4_FLEX3 winning type
        int cCount = board.p4Count(self, Types.C_BLOCK4_FLEX3);
        if (cCount != 0) {
            // If opponent has not B4 move, we simply win in 4 steps
            if (oppoBlock4 == 0)
                return Types.mateIn(ply + 5);

            // Fast static check for opponent defence at C_BLOCK4_FLEX3 move
            Board.StateInfo st = board.stateInfo();
            int x0 = st.candArea.x0, y0 = st.candArea.y0;
            int x1 = st.candArea.x1, y1 = st.candArea.y1;
            boolean gotoFlex3 = false;

            for (int yy = y0; yy <= y1 && !gotoFlex3; yy++)
                for (int xx = x0, pos = Pos.of(xx, yy); xx <= x1; xx++, pos++) {
                    if (!board.isEmpty(pos) || !board.isCandidate(pos))
                        continue;
                    if (board.pattern4Of(pos, self) != Types.C_BLOCK4_FLEX3)
                        continue;

                    board.moveNoEval(pos);
                    int defendMove = board.stateInfo().lastPattern4(self, Types.A_FIVE);
                    int defendP4   = board.pattern4Of(defendMove, oppo);
                    board.undoNoEval();

                    // (isFakeCMove is only possible in renju)
                    if (defendP4 < Types.E_BLOCK4)
                        return Types.mateIn(ply + 5);

                    if (--cCount == 0) {
                        gotoFlex3 = true;
                        break;
                    }
                }
        }

        // check_flex3_2x
        // Check F_FLEX3_2X winning type
        if (board.p4Count(self, Types.F_FLEX3_2X) != 0) {
            if (board.p4Count(oppo, Types.B_FLEX4) + block4Count(board, oppo) == 0)
                return Types.mateIn(ply + 5);
        }

        return Types.VALUE_ZERO;
    }

    private static int block4Count(Board board, int side)
    {
        return board.p4Count(side, Types.C_BLOCK4_FLEX3) + board.p4Count(side, Types.D_BLOCK4_PLUS)
               + board.p4Count(side, Types.E_BLOCK4);
    }
}
