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

import com.wobushigehaoren.gomokupro.rapfi.core.Hash;
import com.wobushigehaoren.gomokupro.rapfi.core.Pos;
import com.wobushigehaoren.gomokupro.rapfi.core.Types;
import com.wobushigehaoren.gomokupro.rapfi.eval.Evaluation;
import com.wobushigehaoren.gomokupro.rapfi.game.Board;
import com.wobushigehaoren.gomokupro.rapfi.game.Config;
import com.wobushigehaoren.gomokupro.rapfi.game.WinCheck;

/**
 * Alpha-beta searcher ported from {@code Rapfi/search/ab/search.cpp},
 * {@code Rapfi/search/ab/parameter.h} and {@code Rapfi/search/ab/searcher.h}.
 *
 * <p>Every search parameter, margin and pruning condition is a direct port. What is not
 * ported (and therefore cannot influence the result): the database client, the opening book,
 * the skill/random move picker, the balance move mode and the multi-threaded lazy SMP voting.
 * See docs/JAVA_PORT_NOTES.md.
 */
public final class ABSearcher
{
    // -------------------------------------------------
    // Search limits / constants (Search::AB::parameter.h)

    public static final int   MAX_DEPTH       = 200;
    public static final int   MAX_PLY         = 256;
    public static final int   MARGIN_INFINITE = 32767;
    public static final float ASPIRATION_DEPTH     = 5.0f;
    public static final float IID_DEPTH            = 15.3f;
    public static final float IIR_REDUCTION        = 0.7f;
    public static final float IIR_REDUCTION_PV     = 0.32f;
    public static final float IIR_REDUCTION_TT     = 0.337f;
    public static final float IIR_REDUCTION_TT_MAX = 3.6f;
    public static final float SE_DEPTH             = 7.2f;
    public static final float SE_TTE_DEPTH         = 1.95f;
    public static final float TRIVIAL_PRUN_DEPTH   = 4.7f;
    public static final float SE_EXTRA_MAX_DEPTH   = 12.0f;
    public static final float LMR_EXTRA_MAX_DEPTH  = 5.0f;

    // Node types
    public static final int ROOT  = 0;
    public static final int PV    = 1;
    public static final int NONPV = 2;

    /** Global shared transposition table (Rapfi: {@code Search::TT}, 16MB default). */
    public static final HashTable TT = new HashTable(16 * 1024);

    /** Time controller. */
    public final TimeControl timectl = new TimeControl();

    // Time management information (kept for one game)
    public float previousTimeReduction = 1.0f;
    public int   previousBestValue     = Types.VALUE_NONE;

    /** Lookup tables used for reduction/pruning, where index is depth or moveCount. */
    public final float[][] reductions = new float[Types.RULE_NB][Pos.MAX_MOVES + 1];

    private static final int[] FUTILITY_MC = new int[Pos.MAX_MOVES + 1];

    static {
        for (int i = 1; i < FUTILITY_MC.length; i++)
            FUTILITY_MC[i] = 3 + (int)Math.pow(i, 1.33);
    }

    private final HashTable.ProbeResult probeRes          = new HashTable.ProbeResult();
    private final float[]               timeReductionOut  = new float[1];

    public ABSearcher() { initReductionLUT(reductions, 1); }

    // -------------------------------------------------
    // Reduction / margin functions (parameter.h)

    private static int nextAspirationWindowDelta(int prevValue, int prevDelta)
    {
        return prevDelta != 0 ? prevDelta * (3 + Math.abs(prevValue) / 1024) / 4 + 6 : 16;
    }

    private static int razorMargin(float d)
    {
        return d < 2.7f ? Math.max((int)(0.18f * d * d + 17 * d) + 18, 0) : MARGIN_INFINITE;
    }

    private static int futilityMargin(float d, boolean noTTCutNode, boolean improving)
    {
        final int FutilityScale = 63;  // RULE_NB = {63, 69, 73}, freestyle
        return Math.max((int)((FutilityScale - (noTTCutNode ? 13 : 0)) * (d - (improving ? 1 : 0))),
                        0);
    }

    private static int nullMoveMargin(float d)
    {
        final int NMMBias  = 585;
        final int NMMScale = 27;
        return d >= 10 ? NMMBias - Math.min(NMMScale * (int)d, 315) : MARGIN_INFINITE;
    }

    private static float nullMoveReduction(float d)
    {
        final float NMRBias  = 3.67f;
        final float NMRScale = 0.135f;
        return NMRBias + NMRScale * d;
    }

    private static float iidDepthReduction(float d)
    {
        final float IDRBias  = 7.6f;
        final float IDRScale = 0.67f;
        return IDRBias + IDRScale * d;
    }

    private static int failHighMargin(float d, boolean oppo4)
    {
        final int FHBias  = -10;
        final int FHScale = 18;
        return FHBias + FHScale * (int)d + (oppo4 ? 88 : 0);
    }

    private static int failLowMargin(float d)
    {
        final int FLBias  = 89;
        final int FLScale = 58;
        return FLBias + (int)(FLScale * d);
    }

    private static int futilityMoveCount(float d, boolean improving)
    {
        return FUTILITY_MC[Math.max((int)d, 0)] / (2 - (improving ? 1 : 0));
    }

    private static int singularMargin(float d, boolean formerPv)
    {
        return (int)((0.91f + (formerPv ? 1 : 0)) * d);
    }

    private static float singularReduction(float d, boolean formerPv)
    {
        return d * 0.515f - (formerPv ? 1 : 0);
    }

    private static int doubleSEMargin(float d)
    {
        return 29 - Math.min((int)(d * 0.56f), 9);
    }

    private static int qvcfDeltaMargin(float d)  // note: d <= 0
    {
        return Math.max(2086 + 60 * (int)d, 768);
    }

    private static int lateMoveCount(float d, boolean improving)
    {
        final float[] LMC = {0.82f, 1.48f};  // RULE_NB[freestyle]
        return 1 + 2 * (improving ? 1 : 0) + (int)(LMC[improving ? 1 : 0] * d);
    }

    private static int lmrExtension(float newDepth, float searchedDepth, int value, int alpha,
                                    int bestValue)
    {
        final int LMRExt1Bias = 37;
        final int LMRExt2Bias = 349;

        boolean doDeeperSearch =
            value > (alpha + LMRExt1Bias + (int)(12 * (newDepth - searchedDepth)));
        boolean doEvenDeeperSearch =
            value > (alpha + LMRExt2Bias + (int)(32 * (newDepth - searchedDepth)));
        boolean doShallowerSearch = value < bestValue + (int)newDepth;
        return (doDeeperSearch ? 1 : 0) + (doEvenDeeperSearch ? 1 : 0)
               - (doShallowerSearch ? 1 : 0);
    }

    private static void initReductionLUT(float[][] lut, int numThreads)
    {
        final double Factor   = 1.0;  // RULE_NB = {1.0, 0.97, 0.90}, freestyle
        double       threadBias = 0.1 * Math.log(numThreads);
        lut[0][0]             = 0.0f;
        for (int i = 1; i < lut[0].length; i++)
            lut[0][i] = (float)(Factor * (Math.log(i) + threadBias));
    }

    private static float reduction(float[][] lut, float d, int moveCount, int improvement,
                                   int delta, int rootDelta, boolean pvNode)
    {
        float r = lut[0][(int)d] * lut[0][moveCount];
        if (pvNode)
            return Math.max(r - (float)delta / (float)rootDelta, 0.0f);
        else
            return r + ((improvement <= 0 && r > 1.0f) ? 1.0f : 0.0f);
    }

    private static float complexityReduction(boolean trivialMove, boolean importantMove,
                                             boolean distract)
    {
        final float CR1 = 0.0968f;
        final float CR2 = 0.0385f;
        final float CR3 = 0.0222f;
        final float CR4 = 0.0055f;
        return trivialMove ? (distract ? CR1 : CR2) : (!importantMove ? CR3 : CR4);
    }

    // -------------------------------------------------
    // Search entry points

    /** Clear main thread states (and TT) between different games. */
    public void clear(ThreadPool pool, boolean clearAllMemory)
    {
        previousTimeReduction = 1.0f;
        previousBestValue     = Types.VALUE_NONE;

        initReductionLUT(reductions, pool.size());

        if (clearAllMemory)
            TT.clear();
    }

    /** Checks if current search reaches timeup condition. */
    public boolean checkTimeupCondition() { return timectl.elapsed() >= timectl.maximum(); }

    /**
     * The thinking entry point. Runs the iterative deepening search and records the best move
     * in {@code th.bestMove}.
     */
    public void searchMain(SearchThread th)
    {
        SearchOptions opts = th.options();

        // Check for immediate/forced move (eg. opponent five)
        if (th.rootMoves.isEmpty()) {
            if (th.board.movesLeft() == 0)
                return;  // abnormal case: GUI might have a bug

            // If there is no stones on board, the opponent may have played a pass move at the
            // start of one game. We just choose the center location to play.
            if (th.board.nonPassMoveCount() == 0) {
                th.bestMove = th.board.centerPos();
                return;
            }

            // Return the first empty position if we might find a forced forbidden
            // point mate in Renju, or all legal points have been blocked.
            for (int y = 0; y < th.board.size(); y++)
                for (int x = 0; x < th.board.size(); x++) {
                    int pos = Pos.of(x, y);
                    if (th.board.isEmpty(pos)) {
                        th.bestMove = pos;
                        return;
                    }
                }
            return;
        }
        // If there is only one forced move, return directly
        else if (th.rootMoves.size() == 1 && !th.inPonder) {
            int onlyMove = th.rootMoves.get(0).pv.get(0);
            if (th.board.pattern4Of(onlyMove, th.board.sideToMove()) == Types.A_FIVE) {
                th.rootMoves.get(0).value = Types.mateIn(1);
                th.bestMove               = onlyMove;
                return;
            }
        }

        // Init time management and transposition table
        timectl.init(opts.turnTime, opts.matchTime, opts.timeLeft, th.board.ply(),
                     th.board.movesLeft());
        TT.incGeneration();

        search(th);

        // Stop all threads if not already stopped
        th.threads.stopThinking();

        RootMove best = th.rootMoves.get(0);
        th.listener.onSearchEnd(best.pv.get(0), best.value, th.searchData.completedDepth,
                                best.selDepth, th.threads.nodesSearched(), timectl.elapsed(),
                                best.pv.raw(), best.pv.size());

        if (th.inPonder)
            return;

        // Record best move
        th.bestMove = best.pv.get(0);
    }

    /** The main iterative deepening search loop. */
    public void search(SearchThread th)
    {
        SearchThread.SearchDataAB  sd          = th.searchData;
        SearchOptions options     = th.options();
        int           initValue   = Evaluation.evaluate(th.board, options.rule);
        StackArray    stackArray  = new StackArray(MAX_PLY, initValue);
        int           bestValue   = -Types.VALUE_INFINITE;
        int           lastBestMove        = Pos.NONE;
        int           lastMoveChangeDepth = 0;
        float         totalBestMoveChanges = 0.0f;
        int           firstMateDepth = 0, firstSingularDepth = 0;

        timeReductionOut[0] = 1.0f;

        // Init search depth range
        int maxDepth = Math.min(options.maxDepth,
                                Math.max(2, Math.min(Config.maxSearchDepth, MAX_DEPTH)));
        int startDepth = Math.max(1, Math.min(options.startDepth, maxDepth));

        sd.multiPv = Math.max(1, options.multiPV);

        // Limit multiPV to the size of root moves
        sd.multiPv = Math.min(sd.multiPv, th.rootMoves.size());

        for (sd.rootDepth = startDepth;
             sd.rootDepth <= maxDepth && !th.threads.isTerminating();
             sd.rootDepth++) {

            // Age out PV variability metric when depth increases
            totalBestMoveChanges *= 0.5;

            // Save the last iteration's values and PVs before first PV line is searched
            // and all the move values except the (new) PV are set to VALUE_NONE.
            for (int i = 0; i < th.rootMoves.size(); i++) {
                RootMove rm      = th.rootMoves.get(i);
                rm.previousValue = rm.value;
                rm.previousPv.copyFrom(rm.pv);
            }
            th.previousPlyBestMove = th.rootMoves.get(0).pv.get(0);

            // MultiPV loop. We perform a full root search for each PV line
            for (sd.pvIdx = 0; sd.pvIdx < sd.multiPv && !th.threads.isTerminating(); ++sd.pvIdx) {
                // Reset selDepth for each depth and each PV line
                th.selDepth = 0;

                // Do (aspiration window) search using previous value of current pv
                aspirationSearch(th, stackArray, stackArray.rootIndex(),
                                 th.rootMoves.get(sd.pvIdx).previousValue, sd.rootDepth);

                // Send out various infomation to GUI
                RootMove rm = th.rootMoves.get(sd.pvIdx);
                th.listener.onPvComplete(sd.rootDepth, rm.selDepth, rm.value,
                                         th.threads.nodesSearched(), timectl.elapsed(),
                                         rm.pv.raw(), rm.pv.size());

                // Sort the PV lines searched so far.
                th.rootMoves.stableSort(0, sd.pvIdx + 1);
            }

            // If search is complete, update completed depth.
            if (!th.threads.isTerminating())
                sd.completedDepth = sd.rootDepth;

            // Update the best eval and best move.
            bestValue = th.rootMoves.get(0).value;
            {
                int rootBestMove = th.rootMoves.get(0).pv.get(0);
                if (rootBestMove != lastBestMove) {
                    lastBestMove        = rootBestMove;
                    lastMoveChangeDepth = sd.rootDepth;
                }
            }

            // Check if we have won or lost, or having only one legal move.
            boolean isMate = Math.abs(th.rootMoves.get(0).value) >= Types.VALUE_MATE_IN_MAX_PLY;
            if (isMate && firstMateDepth == 0)
                firstMateDepth = sd.rootDepth;
            if (sd.singularRoot && firstSingularDepth == 0)
                firstSingularDepth = sd.rootDepth;

            // Stop thinking if we are not in analysis mode
            if (!options.isAnalysisMode() && !th.inPonder) {
                if (isMate && sd.rootDepth - firstMateDepth >= Config.numIterationAfterMate)
                    th.threads.stopThinking();
                else if (sd.singularRoot
                         && sd.rootDepth - firstSingularDepth
                                >= Config.numIterationAfterSingularRoot)
                    th.threads.stopThinking();
            }

            // Send out search result of this depth
            th.listener.onDepthComplete(sd.completedDepth, th.rootMoves.get(0).selDepth,
                                        th.rootMoves.get(0).value, th.threads.nodesSearched(),
                                        timectl.elapsed());

            // Check do we have time for the next iteration?
            if (options.timeLimit && !th.threads.isTerminating()) {
                // Accumulate all best move changes across threads
                totalBestMoveChanges += sd.bestMoveChanges;
                sd.bestMoveChanges = 0;

                // Stop the search if exceeds time limit
                if (timectl.checkStop(sd.rootDepth, lastMoveChangeDepth, bestValue,
                                      previousBestValue, previousTimeReduction,
                                      totalBestMoveChanges, timeReductionOut)
                    && !th.inPonder)
                    th.threads.stopThinking();
            }
        }

        // Save time adjustment infomation for next search
        previousBestValue     = bestValue;
        previousTimeReduction = timeReductionOut[0];
    }

    // -------------------------------------------------
    // Aspiration window search

    private void aspirationSearch(SearchThread th, StackArray stack, int ss, int prevValue,
                                  float depth)
    {
        SearchThread.SearchDataAB sd          = th.searchData;
        int          failHighCnt = 0;
        int          delta, alpha, beta;

        // Reset aspiration window starting size if aspiration windows is enabled.
        if (depth >= ASPIRATION_DEPTH && Config.aspirationWindow) {
            delta = nextAspirationWindowDelta(prevValue, 0);
            alpha = Math.max(prevValue - delta, -Types.VALUE_INFINITE);
            beta  = Math.min(prevValue + delta, Types.VALUE_INFINITE);
        }
        else {
            alpha = delta = -Types.VALUE_INFINITE;
            beta          = Types.VALUE_INFINITE;
        }

        // Loop until we got a search value that lies in the aspiration window.
        while (true) {
            sd.rootAlpha = alpha;

            // Decrease search depth if multiple fail high occurs
            float adjustedDepth = Math.max(1.0f, depth - failHighCnt / 4);

            // Search at root node
            int value = search(th, stack, ss, alpha, beta, adjustedDepth, false, ROOT);

            // Bring the best move to the front. Stable sorting is used as all the value but
            // the first are set to -VALUE_INFINITE and we want to keep the same order for all
            // the moves except the new PV that goes to the front.
            th.rootMoves.stableSort(sd.pvIdx, th.rootMoves.size());

            // If search has been stopped, break immediately. Sorting result is safe to use.
            if (th.threads.isTerminating())
                break;

            // Update current move's sel depth
            th.rootMoves.get(sd.pvIdx).selDepth = th.selDepth;

            // In case of failing low/high increase aspiration window and re-search,
            // otherwise exit the loop.
            if (value <= alpha) {
                // Increase beta by 1% for each increase in depth
                int   completedDepth  = sd.completedDepth;
                float alphaPercentage = Math.min(0.5f + 0.01f * completedDepth, 0.99f);
                beta = (int)((double)alpha * alphaPercentage
                             + (double)beta * (1 - alphaPercentage));
                alpha       = Math.max(value - delta, -Types.VALUE_INFINITE);
                failHighCnt = 0;
            }
            else if (value >= beta) {
                beta = Math.min(value + delta, Types.VALUE_INFINITE);
                failHighCnt++;
            }
            else
                break;

            delta = nextAspirationWindowDelta(value, delta);
        }
    }

    // -------------------------------------------------
    // Main search

    private int search(SearchThread th, StackArray stack, int ss, int alpha, int beta,
                       float depth, boolean cutNode, int nt)
    {
        Board board = th.board;

        final boolean PvNode   = nt != NONPV;
        final boolean RootNode = nt == ROOT;

        // Step 1. Initialize node
        SearchThread.SearchDataAB  searchData = th.searchData;
        SearchOptions options    = th.options();
        SearchStack[] st         = stack.stacks;
        SearchStack   s          = st[ss];
        th.numNodes++;

        int self  = board.sideToMove(), oppo = Types.oppo(self);
        int oppo5 = board.p4Count(oppo, Types.A_FIVE);           // opponent five
        int oppo4 = oppo5 + board.p4Count(oppo, Types.B_FLEX4);  // opponent straight four and five

        // Return eval directly or dive into vcf search when the depth reaches zero
        if (depth <= 0.0f) {
            return oppo5 != 0 ? vcfDefend(th, stack, ss, alpha, beta, 0.0f, nt)
                              : vcfSearch(th, stack, ss, alpha, beta, 0.0f, nt);
        }

        int  moveCount = 0, nonMatedCount = 0;
        int  bestValue = -Types.VALUE_INFINITE;
        int  value     = Types.VALUE_NONE;
        int  bestMove  = Pos.NONE;
        History.Tracker histTracker = new History.Tracker(board, s);

        // Update selDepth (selDepth counts from 1, ply from 0)
        if (PvNode && th.selDepth <= s.ply)
            th.selDepth = s.ply + 1;

        if (!RootNode) {
            // Step 2. Check for aborted search and immediate draw
            // Check if we reach the time limit
            th.checkExit();

            // Check if the board has been filled or we have reached the max game ply.
            if (board.movesLeft() == 0 || board.nonPassMoveCount() >= options.maxMoves)
                return getDrawValue(board, options, s.ply);

            // Check if we have reached the max ply
            if (s.ply >= MAX_PLY)
                return Evaluation.evaluate(board, alpha, beta);

            // Check for immediate winning
            if ((value = WinCheck.quickWinCheck(board, s.ply, beta)) != Types.VALUE_ZERO) {
                // Do not return mate that longer than maxMoves option
                if (board.nonPassMoveCount() + Types.mateStep(value, s.ply) > options.maxMoves)
                    value = getDrawValue(board, options, s.ply);

                return value;
            }

            // Step 3. Mate distance pruning.
            alpha = Math.max(Types.matedIn(s.ply), alpha);
            beta  = Math.min(Types.mateIn(s.ply + 1), beta);
            if (alpha >= beta)
                return alpha;

            // Initialize statScore to zero for the grandchildren of the current position.
            // So statScore is shared between all grandchildren and only the first grandchild
            // starts with statScore = 0.
            st[ss + 2].statScore = 0;
        }
        else
            searchData.rootDelta = beta - alpha;

        // Step 4. Transposition table lookup.
        // Use a different hash key in case of an skip move to avoid overriding full search result.
        int     skipMove = s.skipMove;
        long    posKey   = board.zobristKey() ^ (skipMove != Pos.NONE ? Hash.LCHash(skipMove) : 0);
        int     ttValue  = Types.VALUE_NONE;
        int     ttEval   = Types.VALUE_NONE;
        boolean ttIsPv   = false;
        int     ttBound  = Types.BOUND_NONE;
        int     ttMove   = Pos.NONE;
        int     ttDepth  = 0;
        boolean ttHit    = TT.probe(posKey, probeRes, s.ply);
        if (ttHit) {
            ttValue = probeRes.value;
            ttEval  = probeRes.eval;
            ttIsPv  = probeRes.isPv;
            ttBound = probeRes.bound;
            ttMove  = probeRes.move;
            ttDepth = probeRes.depth;
        }
        if (RootNode && searchData.completedDepth != 0)
            ttMove = th.rootMoves.get(0).pv.get(0);
        if (skipMove == Pos.NONE)
            s.ttPv = PvNode || (ttHit && ttIsPv);
        st[ss + 1].ttPv = false;

        // At non-PV nodes we check for an early TT cutoff
        if (!PvNode && ttHit && ttDepth >= depth
            && (ttValue >= beta ? (ttBound & Types.BOUND_LOWER) != 0
                                : (ttBound & Types.BOUND_UPPER) != 0)) {
            // Update move heruistics for ttMove
            histTracker.updateTTMoveStats(depth, ttMove, ttValue, beta);
            return ttValue;
        }

        // Step 5. Database query is not ported (no database client).

        // Step 6. Static evaluation
        int     eval            = Types.VALUE_NONE;
        int     improvement     = 0;  // Static eval change in the last two ply
        boolean skipToMovesLoop = false;

        // Reset killer of grand-children
        st[ss + 2].killers[0] = Pos.NONE;
        st[ss + 2].killers[1] = Pos.NONE;

        if (oppo4 != 0) {
            // Use static evaluation from previous ply if opponent makes a four/five attack
            s.staticEval = -st[ss - 1].staticEval;

            // Skip early pruning when we only have one possible move
            if (oppo5 != 0)
                skipToMovesLoop = true;
        }
        else if (!RootNode) {
            if (ttHit) {
                // Never assume anything about values stored in TT
                s.staticEval = eval = ttEval;
                if (eval == Types.VALUE_NONE)
                    s.staticEval = eval = Evaluation.evaluate(board, alpha, beta);

                // Try to use ttValue as a better eval estimation
                if (ttValue != Types.VALUE_NONE
                    && (ttBound & (ttValue > eval ? Types.BOUND_LOWER : Types.BOUND_UPPER)) != 0)
                    eval = ttValue;
            }
            else {
                s.staticEval = eval = Evaluation.evaluate(board, alpha, beta);

                // Save static evaluation into transposition table
                if (skipMove == Pos.NONE)
                    TT.store(posKey, Types.VALUE_NONE, s.staticEval, s.ttPv, Types.BOUND_NONE,
                             Pos.NONE, (int)Types.DEPTH_NONE, s.ply);
            }

            improvement = s.staticEval - st[ss - 2].staticEval;
        }

        if (!skipToMovesLoop) {
            // Step 7. Razoring with VCF (~55 elo)
            if (!PvNode && eval + razorMargin(depth) < alpha)
                return vcfSearch(th, stack, ss, alpha, alpha + 1, 0.0f, NONPV);

            // Step 8. Futility pruning: child node (~70 elo)
            if (!PvNode && eval < Types.VALUE_MATE_IN_MAX_PLY  // Do not return unproven wins
                && beta > Types.VALUE_MATED_IN_MAX_PLY         // Confirm non-losing move exists
                && eval - futilityMargin(depth - 1, cutNode && !ttHit, improvement > 0) >= beta
                && !(st[ss - 2].moveP4[self] >= Types.E_BLOCK4
                     && st[ss - 4].moveP4[self] >= Types.E_BLOCK4))
                return eval;

            // Step 9. Null move pruning (~35 elo)
            if (!PvNode && oppo4 == 0 && skipMove == Pos.NONE && eval >= beta
                && board.getLastMove() != Pos.PASS  // No consecutive pass moves
                && s.staticEval >= beta + nullMoveMargin(depth)) {
                float r = nullMoveReduction(depth);
                s.currentMove = Pos.PASS;

                board.doPassMove();
                value = -search(th, stack, ss + 1, -beta, -beta + 1, depth - r, !cutNode, NONPV);
                board.undoPassMove();

                if (value >= beta) {
                    // Do not return unproven mate scores
                    if (value >= Types.VALUE_MATE_IN_MAX_PLY)
                        value = beta;

                    if (Math.abs(beta) < Types.VALUE_MATE_IN_MAX_PLY)
                        return value;
                    else {
                        // Do verification search at high depths, with null move pruning disabled
                        int v = search(th, stack, ss, beta - 1, beta, depth - r, false, NONPV);
                        if (v >= beta)
                            return value;
                    }
                }
            }

            // Step 10. Internal iterative deepening (reduction)
            if (!RootNode && PvNode && ttMove == Pos.NONE)
                depth -= IIR_REDUCTION_PV;

            // Reduce for pv ttMove that has not been chosen for a few iterations
            if (PvNode && depth > 1 && ttMove != Pos.NONE)
                depth -= Math.max(0.0f, Math.min((depth - ttDepth) * IIR_REDUCTION_TT,
                                                 IIR_REDUCTION_TT_MAX));

            // Drop to vcfsearch if depth is below zero
            if (depth <= 0)
                return vcfSearch(th, stack, ss, alpha, beta, 0.0f, nt);

            if (depth >= IID_DEPTH && ttMove == Pos.NONE) {
                depth -= IIR_REDUCTION;

                // We only need best move from the iid search, so we just discard its result
                search(th, stack, ss, alpha, beta, depth - iidDepthReduction(depth), cutNode, nt);

                // Get best move from transposition table, which should be just written by the search.
                ttHit = TT.probe(posKey, probeRes, s.ply);
                if (ttHit) {
                    ttValue = probeRes.value;
                    ttMove  = probeRes.move;
                    ttDepth = probeRes.depth;
                }
            }
        }

        // When opponent is doing A_FIVE attack, search starts from here (moves_loop)

        // Calculate a complexity metric for current position
        int complexCount = 1;
        for (int pat4 = Types.L_FLEX2; pat4 <= Types.D_BLOCK4_PLUS; pat4++) {
            complexCount += board.p4Count(self, pat4);
            complexCount += board.p4Count(oppo, pat4);
        }
        float complexity = (float)Math.log(complexCount);

        // Fail-High reduction (~50 elo)
        boolean likelyFailHigh =
            !PvNode && cutNode && eval >= beta + failHighMargin(depth, oppo4 != 0);

        // Indicate PvNodes that will probably fail low
        boolean likelyFailLow = PvNode && ttHit && (ttBound & Types.BOUND_UPPER) != 0
                               && ttDepth >= depth && ttValue < alpha + failLowMargin(depth);

        MovePicker mp = new MovePicker(board, ttMove);

        // Step 11. Loop through all legal moves until no moves remain
        // or a beta cutoff occurs.
        int move;
        while ((move = mp.next()) != Pos.NONE) {
            // Skip excluded move when in Singular extension search
            if (!RootNode && move == skipMove)
                continue;

            if (RootNode) {
                // Skip moves not in root move list and PV moves that have been already searched
                if (!isInSearchedRootMoves(th, searchData.pvIdx, move))
                    continue;
            }

            // Initialize various heruistic information
            s.moveCount           = ++moveCount;
            s.moveP4[Types.BLACK] = board.pattern4Of(move, Types.BLACK);
            s.moveP4[Types.WHITE] = board.pattern4Of(move, Types.WHITE);

            // False forbidden move in Renju is considered as important move
            boolean importantMove = s.moveP4[self] >= Types.J_FLEX2_2X
                                    || s.moveP4[oppo] >= Types.H_FLEX3;
            boolean trivialMove = s.moveP4[Types.BLACK] == Types.P4_NONE
                                  && s.moveP4[Types.WHITE] == Types.P4_NONE;

            int     distOppo = Pos.distance(move, st[ss - 1].currentMove);
            int     distSelf = Pos.distance(move, st[ss - 2].currentMove);
            boolean distract = distSelf > 4 && distOppo > 4;

            // Step 12. Pruning at shallow depth
            // Do pruning only when we have non-losing moves, otherwise we may have a false mate.
            if (!RootNode && bestValue > Types.VALUE_MATED_IN_MAX_PLY) {
                // Move count pruning: skip move if movecount is above threshold (~155 elo)
                if (moveCount >= futilityMoveCount(depth, improvement > 0))
                    continue;

                // Skip trivial moves at lower depth (~10 elo)
                if (trivialMove && depth < TRIVIAL_PRUN_DEPTH)
                    continue;

                // (Policy based pruning is inert without an NNUE evaluator)

                // Prun distract defence move (which is likely to drastically delay a winning)
                if (oppo4 != 0 && depth < TRIVIAL_PRUN_DEPTH && s.moveP4[oppo] < Types.E_BLOCK4
                    && distract)
                    continue;
            }

            // Step 13. Extensions
            float extension = 0;

            // Singular response extension for opponent B4 attack
            if (oppo5 != 0)
                extension = 1.25f;

            // Singular extension: only one move fails high while other moves fails low on a
            // search of (alpha-s, beta-s), then this move is singular and should be extended.
            else if (!RootNode && depth >= SE_DEPTH && move == ttMove
                     && skipMove == Pos.NONE                             // No recursive singular search
                     && Math.abs(ttValue) < Types.VALUE_MATE_IN_MAX_PLY  // ttmove value is not a mate
                     && (ttBound & Types.BOUND_LOWER) != 0               // ttMove failed high last time
                     && ttDepth >= depth - SE_TTE_DEPTH) {               // ttEntry has enough depth
                boolean formerPv = !PvNode && s.ttPv;
                int     singularBeta = Math.max(ttValue - singularMargin(depth, formerPv),
                                                -Types.VALUE_MATE);

                // Exclude ttMove from the reduced depth search to see the value of second best move
                s.skipMove = move;
                value      = search(th, stack, ss, singularBeta - 1, singularBeta,
                               depth - singularReduction(depth, formerPv), cutNode, NONPV);
                s.skipMove = Pos.NONE;

                // Extend if only the ttMove fails high, while other moves fails low.
                if (value < singularBeta) {
                    // Extend two ply if current non-pv position is highly singular.
                    if (!PvNode && value < singularBeta - doubleSEMargin(depth)
                        && s.extraExtension < SE_EXTRA_MAX_DEPTH)
                        extension = 2.0f;
                    else
                        extension = 1.0f;
                }
                // Multi-cut pruning: we also failed high on a reduced search without ttMove.
                else if (singularBeta >= beta)
                    return beta;
                // Reduce if we are likely to fail high.
                else if (ttValue >= beta)
                    extension = -1.67f;
            }

            // Extension for ttmove without singular extension
            else if (move == ttMove) {
                // Extension for ttmove
                extension = PvNode ? 0.20f : 0.08f;

                // Additional extension for near B4 ttmove
                if (s.moveP4[self] >= Types.E_BLOCK4 && distSelf <= 6)
                    extension += (distSelf <= 4 ? 0.20f : 0.05f);
            }

            // Fail high reduction
            if (likelyFailHigh) {
                if (s.moveP4[self] >= Types.E_BLOCK4) {
                    // If we failed high for two continous E_BLOCK4 moves, extend rather than reduce
                    if (st[ss - 2].moveP4[self] >= Types.E_BLOCK4)
                        extension += 1.0f;
                }
                else
                    extension -= 1.0f;
            }

            // Calculate new depth for this move
            float newDepth   = depth - 1.0f + extension;
            s.currentMove    = move;
            s.extraExtension = st[ss - 1].extraExtension + Math.max(extension - 1.0f, 0.0f);

            // Step 14. Make the move
            board.move(move);

            boolean doFullDepthSearch;
            // Step 15. Late move reduction (LMR). Moves are searched with a reduced
            // depth and will be re-searched at full depth if fail high.
            if (depth > 2 && moveCount > 1 + 2 * (RootNode ? 1 : 0)
                && (!importantMove  // do LMR for non important move
                    || distract     // do LMR for distract move
                    || cutNode      // do LMR for all moves in cut node
                    || moveCount >= lateMoveCount(depth, improvement > 0))) {
                int   delta = beta - alpha;
                float r     = reduction(reductions, depth, moveCount, improvement, delta,
                                    searchData.rootDelta, PvNode);

                // Dynamic reduction based on complexity
                r += complexity * complexityReduction(trivialMove, importantMove, distract);

                // Decrease reduction if position is or has been on the PV and
                // the node is not likely to fail low.
                if (s.ttPv && !likelyFailLow)
                    r -= 1.0f;

                // Increase reduction for nodes that does not improve root alpha
                if (!RootNode && (s.ply & 1) != 0 && bestValue >= -searchData.rootAlpha)
                    r += 1.0f;

                // Increase reduction for cut nodes if is not killer moves
                if (cutNode
                    && !(oppo4 == 0 && s.isKiller(move) && s.moveP4[self] < Types.H_FLEX3))
                    r += 1.7f;

                // Increase reduction for useless defend move (~25 elo)
                if (oppo4 != 0 && s.moveP4[oppo] < Types.E_BLOCK4)
                    r += (distOppo > 4 ? 2 : 0) + (distSelf > 4 ? 1 : 0);

                // Decrease reduction for continous attack
                if (oppo4 == 0 && st[ss - 2].moveP4[self] >= Types.H_FLEX3
                    && (s.moveP4[self] >= Types.H_FLEX3
                        || (distSelf <= 4 && s.moveP4[self] >= Types.J_FLEX2_2X)))
                    r -= 0.75f;

                // Update statScore of this node
                s.statScore = History.mainHistory(self, move, History.HIST_ATTACK)
                              + History.mainHistory(self, move, History.HIST_QUIET) * 4 / 5 - 3391;

                // Decrease/increase reduction for moves with a good/bad history
                // Use less stat score at higher depths
                r -= s.statScore * (1.0f / (12633 + 4055 * (depth > 7 ? 1 : 0)));

                // Allow LMR to do deeper search in some circumstances
                int deeper = r < -1 && moveCount <= 4 ? 1 : 0;

                // Clamp the LMR depth to newDepth (no depth less than one)
                float d = Math.max(Math.min(newDepth - r, newDepth + deeper), 1.0f);

                value = -search(th, stack, ss + 1, -(alpha + 1), -alpha, d, true, NONPV);

                if (value > alpha && d < newDepth) {
                    int ext = lmrExtension(newDepth, d, value, alpha, bestValue);
                    // Do not allow more extension if extra extension is already high
                    if (s.extraExtension >= LMR_EXTRA_MAX_DEPTH)
                        ext = Math.min(ext, 1);
                    else
                        s.extraExtension += Math.max(ext - 1.0f, 0.0f);
                    newDepth += ext;
                }

                doFullDepthSearch = value > alpha && d < newDepth;
            }
            else
                doFullDepthSearch = !PvNode || moveCount > 1;

            // Step 16. Full depth search when LMR is skipped or fails high
            if (doFullDepthSearch)
                value = -search(th, stack, ss + 1, -(alpha + 1), -alpha, newDepth, !cutNode,
                                NONPV);

            // For PV nodes only, do a full PV search on the first move or after a fail
            // high (in the latter case search only if value < beta), otherwise let the
            // parent node fail low with value <= alpha and try another move.
            if (PvNode && (moveCount == 1 || (value > alpha && (RootNode || value < beta)))) {
                st[ss + 1].pv[0]        = Pos.NONE;
                st[ss + 1].dbValueDepth = Short.MIN_VALUE;  // Clear database value depth
                value = -search(th, stack, ss + 1, -beta, -alpha, newDepth, false, PV);
            }

            // Step 17. Undo move
            board.undo();

            // Step 18. Check for a new best move
            // Finished searching the move. If a stop occurred, the return value of the search
            // cannot be trusted, so we return immediately without updating best move, PV and TT.
            if (th.threads.isTerminating())
                return Types.VALUE_NONE;
            // This move is blocked from database record (not ported)
            if (value == Types.VALUE_BLOCKED)
                continue;

            if (RootNode) {
                RootMove rm = th.rootMoves.get(th.rootMoves.indexOf(move));

                // Check for PV move or new best move.
                rm.selDepth = th.selDepth;
                if (moveCount == 1 || value > alpha) {
                    rm.value = value;
                    rm.pv.clear();
                    rm.pv.add(move);

                    for (int i = 0; st[ss + 1].pv[i] != Pos.NONE; i++)
                        rm.pv.add(st[ss + 1].pv[i]);

                    // We record how often the best move has been changed in each iteration.
                    // When the best move changes frequently, we allocate some more time.
                    if (moveCount > 1)
                        searchData.bestMoveChanges++;
                }
                else {
                    // All other moves but PV are set to the lowest value: this is not a problem
                    // as the sort is stable and its rank in rootmoves is kept.
                    rm.value = Types.VALUE_NONE;
                }

                // We record how many moves is not mated at root, which can indicate singular root.
                if (value > Types.VALUE_MATED_IN_MAX_PLY)
                    nonMatedCount++;
            }

            // Update best value, best move and PV.
            if (value > bestValue) {
                bestValue = value;

                // Update database value depth of current move (kept for parity with Rapfi)
                if (PvNode)
                    s.dbValueDepth = st[ss + 1].dbValueDepth + 1;

                if (value > alpha) {
                    bestMove = move;  // Only update best move in pv or fail high node

                    if (PvNode && !RootNode)  // Update pv even in fail-high case
                        s.updatePv(move, st[ss + 1]);

                    if (PvNode && value < beta) {
                        alpha = value;  // Update alpha, make sure alpha < beta

                        if (RootNode)
                            searchData.rootAlpha = alpha;

                        // Reduce other moves if we have found at least one score improvement
                        if (depth > 2 && depth < 12 && beta < 2000 && value > -2000)
                            depth -= 1;
                    }
                    else {          // beta = alpha + 1 in NonPV node
                        break;      // Fail high
                    }
                }
            }

            // Record good moves that improved alpha bound for move heuristic.
            histTracker.addSearchedMove(move, bestMove);
        }

        // Set singularRoot flag to true if we have only one singular move
        if (RootNode && nonMatedCount == 1 && (moveCount > 1 || th.rootMoves.size() == 1))
            searchData.singularRoot = true;

        // Step 19. Check for mate
        // All legal moves have been searched and if there are no legal moves, it must be a mate
        // (in renju). If we are in a singular extension search then return a fail low score.
        if (moveCount == 0) {
            bestValue = skipMove != Pos.NONE
                            ? alpha
                            : (board.p4Count(oppo, Types.A_FIVE) != 0 ? Types.matedIn(s.ply + 2)
                                                                     : Types.matedIn(s.ply + 4));

            // Do not return mate that longer than maxMoves option
            if (Math.abs(bestValue) >= Types.VALUE_MATE_IN_MAX_PLY) {
                if (board.nonPassMoveCount() + Types.mateStep(bestValue, s.ply) > options.maxMoves)
                    bestValue = getDrawValue(board, options, s.ply);
            }

            if (RootNode) {
                // All remaining losing root moves are marked with this value
                for (int i = searchData.pvIdx; i < th.rootMoves.size(); i++)
                    th.rootMoves.get(i).value = bestValue;
            }
        }
        // If we have found a best move, update move heruistics
        else if (bestMove != Pos.NONE)
            histTracker.updateBestmoveStats(depth, bestMove, bestValue);

        // Step 20. Update database record is not ported (no database client).

        // Step 21. Save TT entry for this position
        // If no good move is found and the previous position was ttPv, then the previous
        // opponent move is probably good and the new position is added to the search tree.
        if (bestValue <= alpha)
            s.ttPv = s.ttPv || (st[ss - 1].ttPv && depth > 3);
        // Otherwise, a counter move has been found and if the position is the last leaf
        // in the search tree, remove the position from the search tree.
        else if (depth > 3)
            s.ttPv = s.ttPv && st[ss + 1].ttPv;

        // Don't save partial result in singular extension or multi pv at root.
        if (skipMove == Pos.NONE && !(RootNode && searchData.pvIdx != 0))
            TT.store(posKey, bestValue, s.staticEval, s.ttPv,
                     bestValue >= beta                     ? Types.BOUND_LOWER
                     : (PvNode && bestMove != Pos.NONE)    ? Types.BOUND_EXACT
                                                           : Types.BOUND_UPPER,
                     bestMove, (int)depth, s.ply);

        return bestValue;
    }

    /** Whether the move belongs to rootMoves[pvIdx, end). */
    private static boolean isInSearchedRootMoves(SearchThread th, int pvIdx, int move)
    {
        for (int i = pvIdx; i < th.rootMoves.size(); i++)
            if (th.rootMoves.get(i).pv.get(0) == move)
                return true;
        return false;
    }

    // -------------------------------------------------
    // VCF search

    /** The VCF search function only searches continuous VCF moves to avoid search explosion. */
    private int vcfSearch(SearchThread th, StackArray stack, int ss, int alpha, int beta,
                          float depth, int nt)
    {
        final boolean PvNode = nt != NONPV;

        Board         board      = th.board;
        SearchStack[] st         = stack.stacks;
        SearchStack   s          = st[ss];
        th.numNodes++;

        int self  = board.sideToMove(), oppo = Types.oppo(self);
        int moveCount = 0;
        int bestValue = -Types.VALUE_INFINITE, value;
        int oldAlpha  = alpha;  // Flag BOUND_EXACT when value above alpha in PVNode
        int bestMove  = Pos.NONE;

        // Update selDepth (selDepth counts from 1, ply from 0)
        if (PvNode && th.selDepth <= s.ply)
            th.selDepth = s.ply + 1;

        // Step 2. Check for immediate draw and winning
        // Check if we reach the time limit
        th.checkExit();

        // Check if the board has been filled or we have reached the max game ply.
        if (board.movesLeft() == 0 || board.nonPassMoveCount() >= th.options().maxMoves)
            return getDrawValue(board, th.options(), s.ply);

        // Check if we reached the max ply
        if (s.ply >= MAX_PLY)
            return Evaluation.evaluate(board, alpha, beta);

        // Check for immediate winning
        if ((value = WinCheck.quickWinCheck(board, s.ply, beta)) != Types.VALUE_ZERO) {
            // Do not return mate that longer than maxMoves option
            if (board.nonPassMoveCount() + Types.mateStep(value, s.ply) > th.options().maxMoves)
                value = getDrawValue(board, th.options(), s.ply);

            return value;
        }

        // Step 3. Mate distance pruning
        alpha = Math.max(Types.matedIn(s.ply), alpha);
        beta  = Math.min(Types.mateIn(s.ply + 1), beta);
        if (alpha >= beta)
            return alpha;

        // Step 4. Transposition table lookup
        long    posKey  = board.zobristKey();
        int     ttValue = Types.VALUE_NONE;
        int     ttEval  = Types.VALUE_NONE;
        boolean ttIsPv  = false;
        int     ttBound = Types.BOUND_NONE;
        int     ttMove  = Pos.NONE;
        int     ttDepth = (int)Types.DEPTH_LOWER_BOUND;
        boolean ttHit   = TT.probe(posKey, probeRes, s.ply);
        if (ttHit) {
            ttValue = probeRes.value;
            ttEval  = probeRes.eval;
            ttIsPv  = probeRes.isPv;
            ttBound = probeRes.bound;
            ttMove  = probeRes.move;
            ttDepth = probeRes.depth;
        }

        // Check for an early TT cutoff (for all types of nodes)
        if (ttHit && ttDepth >= depth) {
            if ((ttBound & Types.BOUND_LOWER) != 0)
                alpha = Math.max(alpha, ttValue);
            if ((ttBound & Types.BOUND_UPPER) != 0)
                beta = Math.min(beta, ttValue);
            if (alpha >= beta)
                return ttValue;
        }

        // Step 5. Static position evaluation
        if (ttHit) {
            // Never assume anything about values stored in TT
            bestValue = s.staticEval = ttEval;
            if (bestValue == Types.VALUE_NONE)
                bestValue = s.staticEval = Evaluation.evaluate(board, alpha, beta);

            // Try to use ttValue as a better eval estimation
            if (ttValue != Types.VALUE_NONE
                && (ttBound & (ttValue > s.staticEval ? Types.BOUND_LOWER : Types.BOUND_UPPER))
                       != 0)
                bestValue = ttValue;
        }
        else {
            // In case of null move search use previous static eval with a different sign
            bestValue = s.staticEval =
                st[ss - 1].currentMove == Pos.PASS ? -st[ss - 1].staticEval
                                                   : Evaluation.evaluate(board, alpha, beta);
        }

        // Stand pat. Return immediately if static value is at least beta
        if (bestValue >= beta) {
            // Save static evaluation into transposition table
            if (!ttHit)
                TT.store(posKey, bestValue, s.staticEval, false, Types.BOUND_LOWER, Pos.NONE,
                         (int)Types.DEPTH_NONE, s.ply);

            return bestValue;
        }
        // Keep improving alpha since we can stop anywhere in the move limited search.
        else if (PvNode && bestValue > alpha)
            alpha = bestValue;

        // Step 6. Delta pruning at non-PV node
        if (!PvNode && bestValue + qvcfDeltaMargin(depth) < alpha) {
            // Save static evaluation into transposition table
            if (!ttHit)
                TT.store(posKey, alpha, s.staticEval, false, Types.BOUND_UPPER, Pos.NONE,
                         (int)Types.DEPTH_NONE, s.ply);

            return alpha;
        }

        // Step 7. Loop through the moves until no moves remain or a beta cutoff occurs.
        MovePicker mp = new MovePicker(board, ttMove, depth, st[ss - 2].moveP4[self],
                                       st[ss - 4].moveP4[self]);

        int move;
        while ((move = mp.next()) != Pos.NONE) {
            s.currentMove         = move;
            s.moveCount           = ++moveCount;
            s.moveP4[Types.BLACK] = board.pattern4Of(move, Types.BLACK);
            s.moveP4[Types.WHITE] = board.pattern4Of(move, Types.WHITE);
            if (PvNode)
                st[ss + 1].pv[0] = Pos.NONE;

            // Step 8. Make and search the move
            board.move(move);

            // Call defence-side vcf search
            value = -vcfDefend(th, stack, ss + 1, -beta, -alpha, depth - 1, nt);

            board.undo();

            // Check if a stop occurred, we discard search result by returning none value
            if (th.threads.isTerminating())
                return Types.VALUE_NONE;

            // Step 9. Check for a new best move
            if (value > bestValue) {
                bestValue = value;

                if (value > alpha) {
                    bestMove = move;

                    if (PvNode)  // Update pv even in fail-high case
                        s.updatePv(move, st[ss + 1]);

                    if (PvNode && value < beta)  // Update alpha
                        alpha = value;
                    else  // Fail high
                        break;
                }
            }
        }

        // Step 10. Save TT entry for this position
        TT.store(posKey, bestValue, s.staticEval, PvNode,
                 bestValue >= beta                 ? Types.BOUND_LOWER
                 : (PvNode && bestValue > oldAlpha) ? Types.BOUND_EXACT
                                                    : Types.BOUND_UPPER,
                 bestMove, (int)Math.max(depth, Types.DEPTH_QVCF), s.ply);

        return bestValue;
    }

    /** The search function for defend node in VCF search. */
    private int vcfDefend(SearchThread th, StackArray stack, int ss, int alpha, int beta,
                          float depth, int nt)
    {
        final boolean PvNode = nt != NONPV;

        Board         board = th.board;
        SearchStack[] st    = stack.stacks;
        SearchStack   s     = st[ss];
        th.numNodes++;

        int self  = board.sideToMove(), oppo = Types.oppo(self);
        int oppo5 = board.p4Count(oppo, Types.A_FIVE);  // opponent five
        int value;

        // Update selDepth (selDepth counts from 1, ply from 0)
        if (PvNode && th.selDepth <= s.ply)
            th.selDepth = s.ply + 1;

        // Step 2. Check for immediate evaluation, draw and winning
        // Return evaluation immediately if there is no vcf threat
        if (oppo5 == 0)
            return Evaluation.evaluate(board, alpha, beta);

        // Check if the board has been filled or we have reached the max game ply.
        if (board.movesLeft() == 0 || board.nonPassMoveCount() >= th.options().maxMoves)
            return getDrawValue(board, th.options(), s.ply);

        // Check if we reached the max ply
        if (s.ply >= MAX_PLY)
            return Evaluation.evaluate(board, alpha, beta);

        // Step 3. Search the only defence move
        int move = board.stateInfo().lastPattern4(oppo, Types.A_FIVE);

        s.currentMove         = move;
        s.moveCount           = 1;
        s.moveP4[Types.BLACK] = board.pattern4Of(move, Types.BLACK);
        s.moveP4[Types.WHITE] = board.pattern4Of(move, Types.WHITE);
        if (PvNode)
            st[ss + 1].pv[0] = Pos.NONE;

        board.move(move);

        // Call attack-side vcf search
        // Note that we do not reduce depth for vcf defence move.
        value = -vcfSearch(th, stack, ss + 1, -beta, -alpha, depth, nt);

        board.undo();

        // Update pv in PV node
        if (PvNode)
            s.updatePv(move, st[ss + 1]);

        return value;
    }

    /** Get the return value after reaching the max game ply. */
    private static int getDrawValue(Board board, SearchOptions options, int ply)
    {
        int pliesUntilMaxPly = Math.max(options.maxMoves - board.nonPassMoveCount(), 0);
        int matePly          = ply + pliesUntilMaxPly;

        switch (options.drawResult) {
        default: return Types.VALUE_DRAW;
        case SearchOptions.RES_BLACK_WIN:
            return board.sideToMove() == Types.BLACK ? Types.mateIn(matePly)
                                                     : Types.matedIn(matePly);
        case SearchOptions.RES_WHITE_WIN:
            return board.sideToMove() == Types.WHITE ? Types.mateIn(matePly)
                                                     : Types.matedIn(matePly);
        }
    }

    // -------------------------------------------------
    // StackArray (searchstack.h)

    /** StackArray allocates and inits the entire stacks up to max ply. */
    static final class StackArray
    {
        static final int PLY_BEFORE_ROOT = 4;
        static final int PLY_AFTER_MAX   = 2;

        final SearchStack[] stacks;

        StackArray(int maxPly, int initStaticEval)
        {
            int n = maxPly + PLY_BEFORE_ROOT + PLY_AFTER_MAX;
            stacks = new SearchStack[n];
            for (int i = 0; i < n; i++)
                stacks[i] = new SearchStack(i - PLY_BEFORE_ROOT);

            // Initialize static evaluation for plies before root
            for (int i = 0; i <= PLY_BEFORE_ROOT; i++)
                stacks[i].staticEval = initStaticEval;
        }

        int rootIndex() { return PLY_BEFORE_ROOT; }
    }
}
