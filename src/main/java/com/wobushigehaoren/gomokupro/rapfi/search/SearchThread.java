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

/**
 * Search thread ported from {@code Rapfi/search/searchthread.h} (single thread variant).
 *
 * <p>The lazy-SMP thread pool is reduced to exactly one (main) thread: the port is
 * deterministic and single threaded. The fields, the {@code clear()} sequence and the exit
 * condition check are the same as in Rapfi's {@code MainSearchThread}.
 */
public final class SearchThread
{
    /** Search data of the alpha-beta searcher ({@code Search::AB::ABSearchData}). */
    public static final class SearchDataAB
    {
        public int     multiPv   = 1;
        public int     pvIdx     = 0;
        public int     rootDepth = 0;
        public int     rootDelta = 0;
        public int     rootAlpha = 0;
        public boolean singularRoot = false;
        public int     completedDepth = 0;
        public int     bestMoveChanges = 0;

        public void clearData()
        {
            multiPv         = 1;
            pvIdx           = 0;
            rootDepth       = 0;
            completedDepth  = 0;
            bestMoveChanges = 0;
            singularRoot    = false;
            History.initMainHistory(0);
            History.initCounterMoveHistory(Pos.NONE, Types.P4_NONE);
        }
    }

    public final int        id = 0;
    public final ThreadPool threads;

    public Board          board;
    public SearchDataAB   searchData = new SearchDataAB();
    public final RootMove.RootMoves rootMoves = new RootMove.RootMoves();
    public long           numNodes = 0;
    public int            selDepth = 0;

    /** Current search options (owned by the main thread in Rapfi). */
    public final SearchOptions searchOptions = new SearchOptions();

    // Search result (MainSearchThread)
    public int     resultAction       = ActionType.MOVE;
    public int     bestMove           = Pos.NONE;
    public int     previousPlyBestMove = Pos.NONE;
    public int     callsCnt           = 0;
    public boolean inPonder           = false;

    /** Receives iterative deepening progress (replaces Rapfi's SearchPrinter). */
    public SearchListener listener = SearchListener.NONE;

    public SearchThread(ThreadPool threads, boolean main)
    {
        this.threads = threads;
    }

    public SearchOptions options() { return searchOptions; }

    /** Clear the thread state between two search. */
    public void clear()
    {
        searchData.clearData();
        rootMoves.clear();
        numNodes = 0;
        selDepth = 0;

        resultAction          = ActionType.MOVE;
        bestMove              = Pos.NONE;
        previousPlyBestMove   = Pos.NONE;
        callsCnt              = 0;
        inPonder              = false;
    }

    /** Search entry point. */
    public void search() { threads.searcher().searchMain(this); }

    /** Value of the best root move (VALUE_NONE if nothing was searched yet). */
    public int bestValue()
    {
        return rootMoves.isEmpty() ? Types.VALUE_NONE : rootMoves.get(0).value;
    }

    /** Selective depth of the best root move. */
    public int bestSelDepth() { return rootMoves.isEmpty() ? 0 : rootMoves.get(0).selDepth; }

    public int rootMoveCount() { return rootMoves.size(); }

    /** Check exit condition (time/nodes) and set ThreadPool's terminate flag. */
    public void checkExit()
    {
        // We only check exit condition after a number of calls.
        // This is to avoid expensive calculation in timeup condition checking.
        if (callsCnt-- > 0)
            return;

        // Resets callsCnt
        if (searchOptions.maxNodes != 0)
            callsCnt = Math.min(1024, (int)(searchOptions.maxNodes / 1024));
        else
            callsCnt = 1024;

        // Do not stop searching in pondering mode
        if (inPonder)
            return;

        // Check if we have reached node/time limits
        if ((searchOptions.maxNodes != 0 && threads.nodesSearched() >= searchOptions.maxNodes)
            || (searchOptions.timeLimit && threads.searcher().checkTimeupCondition()))
            threads.stopThinking();
    }
}
