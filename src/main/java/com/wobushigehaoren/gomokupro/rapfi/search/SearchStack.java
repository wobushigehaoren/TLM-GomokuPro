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

/**
 * Search stack ported from {@code Rapfi/search/ab/searchstack.h}.
 *
 * <p>C++ uses {@code SearchStack *} pointer arithmetic ({@code ss + 1}, {@code ss - 2}); the
 * Java port uses the stack index instead, so every {@code (ss + k)->x} becomes
 * {@code stack[ss + k].x} and {@code ss->ply} is {@code stack[ss].ply}.
 */
public final class SearchStack
{
    public static final int MAX_PLY = 256;

    /** PV line of this ply, terminated by {@code Pos.NONE}. */
    public final int[] pv = new int[MAX_PLY + 2];
    public int         ply;

    public int   moveCount;
    /** cumulative extension depth that larger than one ply */
    public float extraExtension;
    public int   dbValueDepth;
    public int   statScore;
    public int   staticEval;
    public int   currentMove = Pos.NONE;
    public int   skipMove    = Pos.NONE;
    public final int[] killers = new int[2];
    public final int[] moveP4  = new int[Types.SIDE_NB];
    public boolean ttPv;

    public SearchStack(int ply)
    {
        this.ply    = ply;
        killers[0]  = Pos.NONE;
        killers[1]  = Pos.NONE;
        pv[0]       = Pos.NONE;
    }

    /** Append current move and to the end of child PV. */
    public void updatePv(int move, SearchStack child)
    {
        int[] thisPv  = this.pv;
        int[] childPv = child.pv;

        int i = 0;
        thisPv[i++] = move;
        for (int j = 0; childPv[j] != Pos.NONE && i < thisPv.length - 1; j++)
            thisPv[i++] = childPv[j];
        thisPv[i] = Pos.NONE;
    }

    /** Check whether a move is killer at this ply. */
    public boolean isKiller(int move) { return move == killers[0] || move == killers[1]; }

    /** Update killer heruistic move. */
    public void setKiller(int move)
    {
        if (killers[0] != move) {
            killers[1] = killers[0];
            killers[0] = move;
        }
    }
}
