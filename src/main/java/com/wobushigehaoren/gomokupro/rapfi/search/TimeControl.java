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

import com.wobushigehaoren.gomokupro.rapfi.game.Config;

/**
 * Time controller ported from {@code Rapfi/search/timecontrol.cpp}.
 *
 * <p>The formula is a verbatim port; every constant is a {@link Config} option with the same
 * default value as in Rapfi. There is no clamp of the caller supplied turn time.
 */
public final class TimeControl
{
    private long startTime;
    private long optimumTime;
    private long maximumTime;

    /**
     * Whether the match time is much longer than the turn time that we will never
     * spend all the match time even if we spend all turn time at each turn.
     */
    private boolean ampleMatchTime;

    public long optimum() { return optimumTime; }
    public long maximum() { return maximumTime; }
    public long elapsed() { return now() - startTime; }

    /** The current time in milliseconds (Rapfi {@code now()}). */
    public static long now() { return System.nanoTime() / 1_000_000L; }

    private static float moveImportance(int ply)
    {
        final float XScale = 8;
        final float XShift = 50;
        final float Skew   = 0.08f;
        final float OCoeff = 0.1f;
        final float OScale = 0.04f;

        float basic        = (float)Math.pow(1 + Math.exp((ply - XShift) / XScale), -Skew);
        float openingBonus = OCoeff * (float)Math.exp(-OScale * ply);

        return Math.max(basic + openingBonus, 0.01f);
    }

    /**
     * Divisor for max turn time. We generally risk less time on higher depth as search
     * time grows exponentially with the serach depth.
     */
    private static float timeDivisor(int depth)
    {
        return Config.timeDivisorBias
               + Config.timeDivisorScale * (float)Math.pow(depth, Config.timeDivisorDepthPow);
    }

    /**
     * Compute the optimal and maximum turn time at the beginning of a search.
     *
     * @param turnTime      Max turn time from search options.
     * @param matchTime     Max match time from search options (0 for unlimited).
     * @param matchTimeLeft Current match time left from search options.
     * @param ply           Current game ply.
     * @param movesLeft     Moves left on board.
     */
    public void init(long turnTime, long matchTime, long matchTimeLeft, int ply, int movesLeft)
    {
        startTime = now();
        if (matchTime == 0)  // unlimited match time
            matchTimeLeft = Long.MAX_VALUE / 4;

        float movesToGo = Math.max(movesLeft, 1);
        maximumTime     = (long)(matchTimeLeft / Math.min(Config.matchSpaceMin, movesToGo));
        maximumTime     = Math.max(Math.min(turnTime, maximumTime) - Config.turnTimeReserved, 0L);
        ampleMatchTime  = turnTime * Math.min(movesLeft, Config.moveHorizon) < matchTimeLeft;
        optimumTime     = (long)(maximumTime * Config.advancedStopRatio);

        if (!ampleMatchTime) {
            long match = (long)(matchTimeLeft / Math.min(Config.matchSpace, movesToGo));
            long turn =
                (long)(maximumTime / Config.averageBranchFactor * moveImportance(ply));
            optimumTime = Math.min(optimumTime, Math.min(turn, match));
        }
    }

    /**
     * Check if we need to stop iterating deepening at this depth.
     *
     * @param timeReduction out parameter: records how much time is saved in the last move
     *     (single element array, to mimic the C++ reference argument).
     * @return true if we should stop the search.
     */
    public boolean checkStop(int depth, int lastBestMoveChangeDepth, int bestValue,
                             int prevBestValue, float prevTimeReduction,
                             float averageBestMoveChanges, float[] timeReduction)
    {
        // If given ample match time, just see if we have used all optimum time
        if (ampleMatchTime)
            return elapsed() >= optimum();

        // Calculate a optimum turn time scale factor based on bestmove changes,
        // bestmove stability and eval oscillation
        float valueDropped  = prevBestValue - bestValue;
        float fallingFactor = Config.fallingFactorScale * valueDropped + Config.fallingFactorBias;
        fallingFactor       = Math.max(0.5f, Math.min(fallingFactor, 1.5f));

        // If the bestMove is stable over several iterations, reduce time accordingly
        int   bestMoveStablePly = depth - lastBestMoveChangeDepth;
        float reductionScale    = 1.0f + Config.bestmoveStableReductionScale * bestMoveStablePly;
        timeReduction[0]        = reductionScale;
        float reduction = (float)Math.pow(prevTimeReduction, Config.bestmoveStablePrevReductionPow)
                          / reductionScale;

        // Use part of the gained time from a previous stable move for the current move
        float bestMoveInstability = 1 + 2 * averageBestMoveChanges;

        // Calculate tweaked max turn time and optimum turn time
        long maxTurn  = (long)(maximum() / timeDivisor(depth));
        long optiTurn = (long)(optimum() * bestMoveInstability * reduction * fallingFactor);
        long turnTime = Math.min(optiTurn, maxTurn);

        return elapsed() >= turnTime;
    }
}
