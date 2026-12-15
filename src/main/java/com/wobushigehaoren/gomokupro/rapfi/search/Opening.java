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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Opening helpers ported from {@code Rapfi/search/opening.cpp}.
 *
 * <p>Only {@code expandCandidate}, {@code isBoardSymmetry} and {@code filterSymmetryMoves} are
 * ported: the opening book / opening generator require the balance move mode and the full
 * search thread pool and are not needed by this engine (see docs/JAVA_PORT_NOTES.md).
 */
public final class Opening
{
    private Opening() {}

    /** Check if a move is near border by some distance. */
    private static boolean isNearBorder(Board board, int pos, int dist)
    {
        int x = Pos.x(pos), y = Pos.y(pos);
        int min = dist, max = board.size() - 1 - dist;
        return x <= min || y <= min || x >= max || y >= max;
    }

    /** Check if there are any moves near border and expands board candidate area. */
    public static void expandCandidate(Board board)
    {
        for (int i = 0; i < board.ply(); i++) {
            int pos = board.getHistoryMove(i);

            if (isNearBorder(board, pos, 0))
                board.expandCandArea(pos, 4, 0);
            else if (isNearBorder(board, pos, 2))
                board.expandCandArea(pos, 3, 0);
            else
                break;
        }
    }

    /** Check if the board is symmetry under the given transform. */
    public static boolean isBoardSymmetry(Board board, int symTrans)
    {
        for (int y = 0; y < board.size(); y++)
            for (int x = 0; x < board.size(); x++) {
                int pos = Pos.of(x, y);
                if (board.isEmpty(pos))
                    continue;

                int transformedPos = Pos.applyTransform(pos, board.size(), symTrans);
                if (board.get(pos) != board.get(transformedPos))
                    return false;
            }

        return true;
    }

    /** Remove redundant symmetry moves from move list. */
    public static void filterSymmetryMoves(Board board, ArrayList<Integer> moveList)
    {
        Map<Integer, Integer> posToIndexMap = new HashMap<>();
        Map<Integer, Integer> indexToPosMap = new HashMap<>();
        int                   index         = 0;
        for (int y = 0; y < board.size(); y++)
            for (int x = 0; x < board.size(); x++) {
                int pos = Pos.of(x, y);
                if (board.isEmpty(pos)) {
                    posToIndexMap.put(pos, index);
                    indexToPosMap.put(index, pos);
                    index++;
                }
            }

        int[] root = new int[index];
        int[] size = new int[index];
        for (int i = 0; i < index; i++) {
            root[i] = i;
            size[i] = 1;
        }

        // IndexDisjointSet with union by size, exactly like Rapfi's implementation
        for (int t = 0; t < Pos.TRANS_NB; t++) {
            int trans = t;

            if (!isBoardSymmetry(board, trans))
                continue;

            for (int y = 0; y < board.size(); y++)
                for (int x = 0; x < board.size(); x++) {
                    int pos = Pos.of(x, y);
                    if (!board.isEmpty(pos))
                        continue;

                    int transformedPos = Pos.applyTransform(pos, board.size(), trans);
                    Integer a          = posToIndexMap.get(pos);
                    Integer b          = posToIndexMap.get(transformedPos);
                    if (a == null || b == null)
                        continue;

                    int ra = find(root, a), rb = find(root, b);
                    if (ra == rb)
                        continue;
                    if (size[ra] < size[rb]) {
                        int tmp = ra;
                        ra      = rb;
                        rb      = tmp;
                    }
                    root[rb] = ra;
                    size[ra] += size[rb];
                }
        }

        // Remove all redundant symmetry moves (which is not root in ds)
        ArrayList<Integer> filtered = new ArrayList<>(moveList.size());
        for (int move : moveList) {
            Integer idx = posToIndexMap.get(move);
            if (idx == null)
                continue;
            if (find(root, idx) == idx)
                filtered.add(move);
        }
        moveList.clear();
        moveList.addAll(filtered);
    }

    private static int find(int[] root, int x)
    {
        while (root[x] != x) {
            root[x] = root[root[x]];
            x       = root[x];
        }
        return x;
    }
}
