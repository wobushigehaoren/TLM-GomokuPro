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

import java.util.ArrayList;

/** Minimal growable int list, replacing {@code std::vector<Pos>}. */
final class IntList
{
    private int[] data = new int[8];
    private int   size = 0;

    int size() { return size; }
    int get(int i) { return data[i]; }

    void clear() { size = 0; }

    void add(int v)
    {
        if (size == data.length)
            data = java.util.Arrays.copyOf(data, data.length * 2);
        data[size++] = v;
    }

    void set(int i, int v) { data[i] = v; }

    void copyFrom(IntList o)
    {
        if (data.length < o.size)
            data = new int[Math.max(o.size, 8)];
        System.arraycopy(o.data, 0, data, 0, o.size);
        size = o.size;
    }

    int[] raw() { return data; }
}

/**
 * Root moves ported from {@code Rapfi/search/searchcommon.h}.
 *
 * <p>The balance move mode ({@code Balance2Move}) of Rapfi's opening generator is not ported.
 */
final class RootMove
{
    int value         = Types.VALUE_NONE;
    int previousValue = Types.VALUE_NONE;
    int selDepth      = 0;
    long numNodes     = 0;

    final IntList pv         = new IntList();
    final IntList previousPv = new IntList();

    RootMove(int pos)
    {
        pv.add(pos);
        previousPv.add(pos);
    }

    /** Sort in descending order (std::stable_sort(th.rootMoves.begin(), ...)). */
    static final java.util.Comparator<RootMove> COMPARATOR =
        (a, b) -> a.value != b.value ? Integer.compare(b.value, a.value)
                                     : Integer.compare(b.previousValue, a.previousValue);

    /** RootMoves is a std::vector&lt;RootMove&gt;. */
    static final class RootMoves
    {
        final ArrayList<RootMove> list = new ArrayList<>();

        int size() { return list.size(); }
        RootMove get(int i) { return list.get(i); }
        void add(RootMove rm) { list.add(rm); }
        void clear() { list.clear(); }
        boolean isEmpty() { return list.isEmpty(); }

        /** std::stable_sort(begin + from, begin + to). */
        void stableSort(int from, int to)
        {
            if (to - from > 1)
                java.util.Collections.sort(list.subList(from, to), COMPARATOR);
        }

        /** Index of the root move with the given first move, or -1. */
        int indexOf(int pos)
        {
            for (int i = 0; i < list.size(); i++)
                if (list.get(i).pv.get(0) == pos)
                    return i;
            return -1;
        }
    }
}
