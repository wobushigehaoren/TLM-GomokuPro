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
import com.wobushigehaoren.gomokupro.rapfi.game.Board;

import java.util.ArrayList;

/**
 * Thread pool ported from {@code Rapfi/search/searchthread.h} / {@code searchthread.cpp}.
 *
 * <p>Reduced to a single main search thread (see docs/JAVA_PORT_NOTES.md). The
 * {@code startThinking} sequence (clear, clone board, expand candidate area, generate root
 * moves, filter symmetric root moves, start searching) is a direct port.
 */
public final class ThreadPool
{
    private final SearchThread mainThread = new SearchThread(this, true);
    private final ABSearcher  searcher    = new ABSearcher();
    private volatile boolean  terminate   = false;

    public ThreadPool() {}

    public int           size() { return 1; }
    public SearchThread  main() { return mainThread; }
    public ABSearcher    searcher() { return searcher; }

    public void waitForIdle() {}

    public void stopThinking() { terminate = true; }

    public boolean isTerminating() { return terminate; }

    public long nodesSearched() { return mainThread.numNodes; }

    /** Clear all threads state, searcher state and thread pool state for a new game. */
    public void clear(boolean clearAllMemory)
    {
        waitForIdle();

        searcher.clear(this, clearAllMemory);

        mainThread.clear();

        terminate = false;
    }

    /**
     * Start thinking for the given position. This is a blocking call; the GUI runs it on a
     * worker thread. (Rapfi's version is non-blocking because it wakes up its thread pool.)
     */
    public void startThinking(Board board, SearchOptions options)
    {
        waitForIdle();

        // Clear and init all threads state
        mainThread.clear();
        mainThread.inPonder      = false;
        copyOptions(options, mainThread.searchOptions);
        terminate = false;

        // Clone input board to main thread
        mainThread.board = new Board(board, mainThread);

        // Expand board candidate if needed
        Opening.expandCandidate(mainThread.board);

        // Generate root moves for main search thread
        MovePicker movePicker = new MovePicker(mainThread.board);
        int        move;
        while ((move = movePicker.next()) != Pos.NONE)
            mainThread.rootMoves.add(new RootMove(move));

        // Filter root moves with symmetry
        if (mainThread.rootMoves.size() > 1) {
            ArrayList<Integer> rootMoveList = new ArrayList<>(mainThread.rootMoves.size());
            for (int i = 0; i < mainThread.rootMoves.size(); i++)
                rootMoveList.add(mainThread.rootMoves.get(i).pv.get(0));

            Opening.filterSymmetryMoves(mainThread.board, rootMoveList);

            if (rootMoveList.size() < mainThread.rootMoves.size()) {
                // Remove root moves that are not in the filtered list
                RootMove.RootMoves filtered = new RootMove.RootMoves();
                for (int i = 0; i < mainThread.rootMoves.size(); i++) {
                    RootMove rm = mainThread.rootMoves.get(i);
                    if (rootMoveList.contains(rm.pv.get(0)))
                        filtered.add(rm);
                }
                mainThread.rootMoves.clear();
                for (int i = 0; i < filtered.size(); i++)
                    mainThread.rootMoves.add(filtered.get(i));
            }
        }

        mainThread.search();
    }

    private static void copyOptions(SearchOptions src, SearchOptions dst)
    {
        dst.rule              = src.rule;
        dst.disableOpeningQuery = src.disableOpeningQuery;
        dst.timeLimit         = src.timeLimit;
        dst.turnTime          = src.turnTime;
        dst.matchTime         = src.matchTime;
        dst.timeLeft          = src.timeLeft;
        dst.maxNodes          = src.maxNodes;
        dst.maxDepth          = src.maxDepth;
        dst.startDepth        = src.startDepth;
        dst.multiPV           = src.multiPV;
        dst.maxMoves          = src.maxMoves;
        dst.drawResult        = src.drawResult;
    }
}
