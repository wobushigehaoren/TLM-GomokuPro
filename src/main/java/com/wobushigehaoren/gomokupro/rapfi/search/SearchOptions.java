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

import com.wobushigehaoren.gomokupro.rapfi.core.Types;

/**
 * Search options ported from {@code Rapfi/search/searchcommon.h}.
 *
 * <p>Options that only exist for the piskvork/selfplay machinery (pondering, balance move
 * mode, strength handicap, blocked moves, database) are not ported; see
 * docs/JAVA_PORT_NOTES.md.
 */
public final class SearchOptions
{
    public static final int RES_DRAW      = 0;
    public static final int RES_BLACK_WIN = 1;
    public static final int RES_WHITE_WIN = 2;

    // Game rule
    public int rule = Types.FREESTYLE;

    /** Turn off opening book probing (the Java port has no opening book). */
    public boolean disableOpeningQuery = true;
    /** Enable time control information to terminate search. */
    public boolean timeLimit = false;

    // Time control
    public long turnTime  = 0;
    public long matchTime = 0;
    public long timeLeft  = 0;

    /** 0 means no limit. */
    public long maxNodes  = 0;
    public int  maxDepth  = 99;
    public int  startDepth = 2;

    /** MultiPV mode, normally set to 1. */
    public int multiPV = 1;

    /** Max game ply for the search tree to grow. */
    public int maxMoves = Integer.MAX_VALUE;

    /** The result returned after reaching the max game ply. */
    public int drawResult = RES_DRAW;

    /** Checks if we are in analysis mode. */
    public boolean isAnalysisMode() { return !timeLimit && maxNodes == 0; }

    /**
     * Set time control config according to the rule.
     *
     * <p>Note that there is no hard-coded minimum or maximum think time: whatever the caller
     * passes in is what the time manager works with (a value of 0 for both means unlimited).
     */
    public void setTimeControl(long turnTime, long matchTime)
    {
        if (turnTime <= 0 && matchTime <= 0) {  // Infinite time
            this.turnTime  = 0;
            this.matchTime = 0;
            this.timeLimit = false;
        }
        else if (turnTime > 0 && matchTime <= 0) {  // Turn time only
            this.turnTime  = turnTime;
            this.matchTime = 0;
            this.timeLimit = true;
        }
        else if (turnTime <= 0) {  // Match time only
            this.turnTime  = matchTime;
            this.matchTime = matchTime;
            this.timeLimit = true;
        }
        else {  // Match time + turn time
            this.turnTime  = turnTime;
            this.matchTime = matchTime;
            this.timeLimit = true;
        }

        this.timeLeft = this.matchTime;
    }
}
