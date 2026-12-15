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

/**
 * Search progress listener, replacing Rapfi's text {@code SearchPrinter} output.
 *
 * <p>Rapfi prints {@code INFO} lines from {@code SearchPrinter::printPvCompletes} /
 * {@code printDepthCompletes} / {@code printSearchEnds}; the Java engine calls the callbacks
 * below at the very same points instead, so the GUI can update depth / nodes / time / PV.
 */
public interface SearchListener
{
    /**
     * Called after one PV line of one iteration completed.
     *
     * @param pv    the PV line (root move first), valid entries are [0, pvLen)
     * @param pvLen number of valid entries of {@code pv}
     */
    void onPvComplete(int depth, int selDepth, int value, long nodes, long elapsed, int[] pv,
                      int pvLen);

    /** Called after one iterative deepening iteration completed. */
    default void onDepthComplete(int depth, int selDepth, int value, long nodes, long elapsed) {}

    /** Called when the whole search finished. */
    default void onSearchEnd(int bestMove, int value, int depth, int selDepth, long nodes,
                             long elapsed, int[] pv, int pvLen)
    {
    }

    /** A listener that ignores everything. */
    SearchListener NONE = (depth, selDepth, value, nodes, elapsed, pv, pvLen) -> {};
}
