package com.wobushigehaoren.gomokupro.ai;

import com.github.tartaricacid.touhoulittlemaid.api.game.gomoku.Point;
import com.github.tartaricacid.touhoulittlemaid.api.game.gomoku.ZhiZhangAIService;
import com.wobushigehaoren.gomokupro.Config;
import com.wobushigehaoren.gomokupro.TouhouLittleMaidGomokuPro;
import com.wobushigehaoren.gomokupro.rapfi.core.Pos;
import com.wobushigehaoren.gomokupro.rapfi.core.Types;
import com.wobushigehaoren.gomokupro.rapfi.game.Board;
import com.wobushigehaoren.gomokupro.rapfi.search.ABSearcher;
import com.wobushigehaoren.gomokupro.rapfi.search.SearchListener;
import com.wobushigehaoren.gomokupro.rapfi.search.SearchOptions;
import com.wobushigehaoren.gomokupro.rapfi.search.SearchThread;
import com.wobushigehaoren.gomokupro.rapfi.search.ThreadPool;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class GomokuProAIService extends ZhiZhangAIService {

    private static final int BOARD_SIZE = 15;

    // 引擎（单线程）
    private static volatile ThreadPool THREAD_POOL;
    private static volatile boolean MODEL_LOADED = false;
    private static volatile boolean MODEL_LOAD_FAILED = false;
    private static int CURRENT_HASH_KB = -1;

    public GomokuProAIService() {
        this(new AIConfig(4, 10, false, 0, 4));
    }

    public GomokuProAIService(AIConfig aiConfig) {
        super(aiConfig);
    }

    /**
     * 懒加载引擎：先加载模型（只加载一次），再按当前配置的置换表大小初始化 ThreadPool。
     */
    private static synchronized ThreadPool getThreadPool(int hashMB) {
        if (!MODEL_LOADED && !MODEL_LOAD_FAILED) {
            try {
                com.wobushigehaoren.gomokupro.rapfi.game.Config.loadDefaultModel();
                MODEL_LOADED = true;
                TouhouLittleMaidGomokuPro.LOGGER.info("[GomokuPro] 模型加载成功");
            } catch (IOException e) {
                MODEL_LOAD_FAILED = true;
                TouhouLittleMaidGomokuPro.LOGGER.error("[GomokuPro] 模型加载失败，将使用兜底策略", e);
            }
        }
        if (!MODEL_LOADED) {
            return null;
        }

        int hashKB = Math.max(hashMB, 1) * 1024;
        if (THREAD_POOL == null || hashKB != CURRENT_HASH_KB) {
            // TT 是静态共享的，resize 会在内部重新分配数组
            ABSearcher.TT.resize(hashKB);
            THREAD_POOL = new ThreadPool();
            THREAD_POOL.clear(true); // 清理 TT、历史表、搜索器状态
            CURRENT_HASH_KB = hashKB;
            TouhouLittleMaidGomokuPro.LOGGER.info("[GomokuPro] 引擎初始化完成 hash={}MB", hashMB);
        }
        return THREAD_POOL;
    }

    @Override
    public Point getPoint(byte[][] chessData, Point point) {
        // 遵守底层规则：AI 永远下跟玩家相反的颜色
        int aiType = 3 - point.type;
        int aiSide = aiType - 1; // 内部颜色：0=BLACK, 1=WHITE

        TouhouLittleMaidGomokuPro.LOGGER.info("[GomokuPro] 引擎开始思考，对手落子：{}", point);

        if (isBoardEmpty(chessData)) {
            return new Point(7, 7, aiType);
        }

        // 读枚举的 mb 值
        int hash = Config.HASH_SIZE.get().mb;
        // 如果玩家选了禁用(0)，为了引擎不崩溃，给个 1MB 的极小值。
        // (Rapfi 的置换表极快，其实 1MB 对单步计算也够用了)
        if (hash == 0) {
            hash = 1;
        }
        int time = Config.THINK_TIME_MS.get();
        int depth = Config.MAX_DEPTH.get();
        // vcf 配置在新 API 中不单独开关：MovePicker 会自动按对手 flex4 进入 VCF

        ThreadPool pool = getThreadPool(hash);
        if (pool == null) {
            return getFallbackPoint(chessData, aiType);
        }

        try {
            Board board = buildBoard(chessData, aiSide);
            if (board == null) {
                return getFallbackPoint(chessData, aiType);
            }

            SearchOptions options = new SearchOptions();
            options.rule = Types.FREESTYLE;
            options.maxDepth = Math.max(1, depth);
            options.startDepth = Math.min(2, options.maxDepth);
            options.multiPV = 1;
            if (time > 0) {
                // 单步思考时间限制（回合制，无全局剩余时间）
                options.setTimeControl(time, 0);
            } else {
                // 无限时，靠 maxDepth 截断
                options.setTimeControl(0, 0);
            }

            // 搜索结束后 listener 会填充这些字段
            final int[] endDepthValue = {0, Types.VALUE_NONE};   // [0]=depth, [1]=value
            final long[] endNodesElapsed = {0L, 0L};              // [0]=nodes, [1]=elapsed

            SearchThread main = pool.main();
            main.listener = new SearchListener() {
                @Override
                public void onPvComplete(int depth, int selDepth, int value, long nodes,
                                         long elapsed, int[] pv, int pvLen) {
                }

                @Override
                public void onDepthComplete(int depth, int selDepth, int value, long nodes,
                                            long elapsed) {
                }

                @Override
                public void onSearchEnd(int bestMove, int value, int depth, int selDepth,
                                        long nodes, long elapsed, int[] pv, int pvLen) {
                    endDepthValue[0] = depth;
                    endDepthValue[1] = value;
                    endNodesElapsed[0] = nodes;
                    endNodesElapsed[1] = elapsed;
                }
            };

            long start = System.currentTimeMillis();
            pool.startThinking(board, options); // 同步执行
            long wallElapsed = System.currentTimeMillis() - start;

            int bestMove = main.bestMove;
            if (bestMove == Pos.NONE) {
                TouhouLittleMaidGomokuPro.LOGGER.warn("[GomokuPro] 引擎未返回落子");
                return getFallbackPoint(chessData, aiType);
            }

            int bestX = Pos.x(bestMove);
            int bestY = Pos.y(bestMove);

            int searchDepth = endDepthValue[0];
            int searchValue = endDepthValue[1];
            long nodes = endNodesElapsed[0];
            long elapsed = endNodesElapsed[1] > 0 ? endNodesElapsed[1] : wallElapsed;
            long nps = elapsed > 0 ? nodes * 1000L / elapsed : 0L;

            TouhouLittleMaidGomokuPro.LOGGER.info(
                    "[GomokuPro] 决策完成：({}, {})，速度：{} nps，深度：{}，思考时间：{}ms，评分：{}，节点数：{}",
                    bestX, bestY, nps, searchDepth, elapsed, formatValue(searchValue), nodes);

            return new Point(bestX, bestY, aiType);
        } catch (Exception e) {
            TouhouLittleMaidGomokuPro.LOGGER.error("[GomokuPro] AI 引擎计算崩溃，使用兜底逻辑", e);
            return getFallbackPoint(chessData, aiType);
        }
    }

    /**
     * 把 {@code chessData} 同步到 Rapfi 的 {@link Board} 上。
     *
     * <p>思路：先按 {@code (x, y)} 扫描把黑/白子分别收集起来，再以「黑、白、黑、白…」
     * 的顺序重放，这样 {@link Board#move(int)} 翻转 currentSide 的节奏就与正常对局一致，
     * 最终 {@link Board#sideToMove()} 会自动落在正确的一方。若极少数情况下不匹配，
     * 调用 {@link Board#flipSide()} 兜底。
     */
    private Board buildBoard(byte[][] chessData, int aiSide) {
        Board board = new Board(BOARD_SIZE, Types.CAND_SQUARE3_LINE4);
        board.newGame();

        List<Integer> blackStones = new ArrayList<>();
        List<Integer> whiteStones = new ArrayList<>();
        for (int x = 0; x < BOARD_SIZE; x++) {
            for (int y = 0; y < BOARD_SIZE; y++) {
                byte v = chessData[x][y];
                if (v == 0) {
                    continue;
                }
                int pos = Pos.of(x, y);
                // chessData: 1/2 分别对应黑/白（与 Point.type 一致）
                if (v == 1) {
                    blackStones.add(pos);
                } else if (v == 2) {
                    whiteStones.add(pos);
                }
            }
        }

        // 按黑、白交替顺序落子（首子从黑方开始），确保 sideToMove 自然正确
        int bi = 0, wi = 0;
        while (bi < blackStones.size() || wi < whiteStones.size()) {
            if (bi < blackStones.size()) {
                board.move(blackStones.get(bi++));
            }
            if (wi < whiteStones.size()) {
                board.move(whiteStones.get(wi++));
            }
        }

        // 极少数情况下侧方会与预期不一致（例如 AI 先手且为玩家 2），做一次兜底修正
        if (board.sideToMove() != aiSide) {
            TouhouLittleMaidGomokuPro.LOGGER.warn(
                    "[GomokuPro] 走子方校正：期望={}, 实际={}", aiSide, board.sideToMove());
            board.flipSide();
        }
        return board;
    }

    private boolean isBoardEmpty(byte[][] chessData) {
        for (int x = 0; x < BOARD_SIZE; x++) {
            for (int y = 0; y < BOARD_SIZE; y++) {
                if (chessData[x][y] != 0) {
                    return false;
                }
            }
        }
        return true;
    }

    private Point getFallbackPoint(byte[][] chessData, int aiType) {
        for (int x = 0; x < BOARD_SIZE; x++) {
            for (int y = 0; y < BOARD_SIZE; y++) {
                if (chessData[x][y] == 0) {
                    return new Point(x, y, aiType);
                }
            }
        }
        return Point.NULL;
    }

    /**
     * 与 MainFrame.formatValue 一致：
     *   - 必胜：+M&lt;剩余步数&gt;
     *   - 必败：-M&lt;剩余步数&gt;
     *   - 普通评估：带符号整数
     */
    private static String formatValue(int value) {
        if (value == Types.VALUE_NONE) {
            return "-";
        }
        if (value > Types.VALUE_MATE_IN_MAX_PLY) {
            return "+M" + (Types.VALUE_MATE - value);
        }
        if (value < Types.VALUE_MATED_IN_MAX_PLY) {
            return "-M" + (Types.VALUE_MATE + value);
        }
        return (value > 0 ? "+" : "") + value;
    }
}