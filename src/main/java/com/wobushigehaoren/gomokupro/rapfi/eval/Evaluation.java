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

package com.wobushigehaoren.gomokupro.rapfi.eval;

import com.wobushigehaoren.gomokupro.rapfi.core.Types;
import com.wobushigehaoren.gomokupro.rapfi.game.Board;
import com.wobushigehaoren.gomokupro.rapfi.game.Config;

/**
 * Classical (pattern based) evaluation ported from {@code Rapfi/eval/eval.cpp}.
 *
 * <p>This port uses the classical weights only, i.e. there is no external
 * {@code Evaluator} (NNUE) bound to the board, therefore the evaluator branch of
 * {@code Evaluation::evaluate} is not reachable and has been omitted together with the
 * win/loss-rate adjustment that belongs to it.
 */
public final class Evaluation
{
    private Evaluation() {}

    /** Makes threat mask according current pattern4 counts on board. */
    private static int makeThreatMask(Board.StateInfo st, int self)
    {
        int oppo = Types.oppo(self);

        boolean oppoFive      = st.p4Count(oppo, Types.A_FIVE) != 0;
        boolean selfFlexFour  = st.p4Count(self, Types.B_FLEX4) != 0;
        boolean oppoFlexFour  = st.p4Count(oppo, Types.B_FLEX4) != 0;
        boolean selfFourPlus  = st.p4Count(self, Types.D_BLOCK4_PLUS) + st.p4Count(self, Types.C_BLOCK4_FLEX3) != 0;
        boolean selfFour      = st.p4Count(self, Types.E_BLOCK4) != 0;
        boolean selfThreePlus = st.p4Count(self, Types.G_FLEX3_PLUS) + st.p4Count(self, Types.F_FLEX3_2X) != 0;
        boolean selfThree     = st.p4Count(self, Types.H_FLEX3) != 0;
        boolean oppoFourPlus  = st.p4Count(oppo, Types.D_BLOCK4_PLUS) + st.p4Count(oppo, Types.C_BLOCK4_FLEX3) != 0;
        boolean oppoFour      = st.p4Count(oppo, Types.E_BLOCK4) != 0;
        boolean oppoThreePlus = st.p4Count(oppo, Types.G_FLEX3_PLUS) + st.p4Count(oppo, Types.F_FLEX3_2X) != 0;
        boolean oppoThree     = st.p4Count(oppo, Types.H_FLEX3) != 0;

        int mask = 0;
        mask |= 0b1 & -(oppoFive ? 1 : 0);
        mask |= 0b10 & -(selfFlexFour ? 1 : 0);
        mask |= 0b100 & -(oppoFlexFour ? 1 : 0);
        mask |= 0b1000 & -(selfFourPlus ? 1 : 0);
        mask |= 0b10000 & -(selfFour ? 1 : 0);
        mask |= 0b100000 & -(selfThreePlus ? 1 : 0);
        mask |= 0b1000000 & -(selfThree ? 1 : 0);
        mask |= 0b10000000 & -(oppoFourPlus ? 1 : 0);
        mask |= 0b100000000 & -(oppoFour ? 1 : 0);
        mask |= 0b1000000000 & -(oppoThreePlus ? 1 : 0);
        mask |= 0b10000000000 & -(oppoThree ? 1 : 0);

        return mask;
    }

    /** Evaluates threats. */
    private static int evaluateThreat(Board.StateInfo st, int self)
    {
        return Config.EVALS_THREAT[Config.tableIndex(Types.FREESTYLE, self)][makeThreatMask(st, self)];
    }

    /** Evaluates basic patterns on board. */
    private static int evaluateBasic(Board.StateInfo st, int self)
    {
        return self == Types.BLACK ? st.valueBlack : -st.valueBlack;
    }

    /**
     * Calculates the final evaluation of a board (template version of
     * {@code Evaluation::evaluate}, no evaluator attached).
     *
     * @note Board must have at least one stone placed ({@code ply() > 0}).
     */
    public static int evaluate(Board board, int alpha, int beta)
    {
        int              self = board.sideToMove();
        Board.StateInfo  st0  = board.stateInfo();
        Board.StateInfo  st1  = board.stateInfo(1);

        int basicEval  = (evaluateBasic(st0, self) + evaluateBasic(st1, self)) / 2;
        int threatEval = evaluateThreat(st0, self);
        return clamp(basicEval + threatEval, Types.VALUE_EVAL_MIN, Types.VALUE_EVAL_MAX);
    }

    /** A safe but slower version of evaluate(), can be called for all board states. */
    public static int evaluate(Board board, int rule)
    {
        if (board.ply() > 0)
            return evaluate(board, -Types.VALUE_INFINITE, Types.VALUE_INFINITE);

        int             self = board.sideToMove();
        Board.StateInfo st   = board.stateInfo();

        int basicEval  = evaluateBasic(st, self);
        int threatEval = evaluateThreat(st, self);
        int eval       = basicEval + threatEval;

        return clamp(eval, Types.VALUE_EVAL_MIN, Types.VALUE_EVAL_MAX);
    }

    private static int clamp(int v, int min, int max) { return v < min ? min : (v > max ? max : v); }
}
