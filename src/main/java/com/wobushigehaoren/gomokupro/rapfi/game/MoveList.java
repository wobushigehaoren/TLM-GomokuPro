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
 * Move list replacing the C++ {@code Move *moveList} cursor pair.
 * {@code score} / {@code rawScore} have the same meaning as in {@code struct Move}.
 */
public final class MoveList
{
    public static final int CAPACITY = Pos.MAX_MOVES;

    public final int[]   pos      = new int[CAPACITY];
    public final short[] score    = new short[CAPACITY];
    public final short[] rawScore = new short[CAPACITY];
    public int           size     = 0;

    public void clear() { size = 0; }

    public void add(int p)
    {
        pos[size]      = p;
        score[size]    = 0;
        rawScore[size] = 0;
        size++;
    }

    public void add(int p, int sc, int rawSc)
    {
        pos[size]      = p;
        score[size]    = (short)sc;
        rawScore[size] = (short)rawSc;
        size++;
    }
}
