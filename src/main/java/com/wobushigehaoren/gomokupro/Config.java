package com.wobushigehaoren.gomokupro;

import net.neoforged.neoforge.common.ModConfigSpec;

public class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    // 1. 思考时间
    public static final ModConfigSpec.IntValue THINK_TIME_MS = BUILDER
            .comment("AI 思考时间 (毫秒)。1~60,000")
            .defineInRange("thinkTimeMs", 1000, 1, 60000);

    // 2. 置换表选项（下拉菜单，完美限制为 2^n）
    public enum HashSize {
        DISABLED(0), MB_4(4), MB_8(8),
        MB_16(16), MB_32(32), MB_64(64);

        public final int mb;
        HashSize(int mb) { this.mb = mb; }

        @Override
        public String toString() {
            // 用 Minecraft 自带的本地化翻译，去读 zh_cn.json 里的键值
            return net.minecraft.network.chat.Component.translatable("tlm_gomoku_pro.configuration.hashSize." + this.name()).getString();
        }
    }

    public static final ModConfigSpec.EnumValue<HashSize> HASH_SIZE = BUILDER
            .comment("置换表大小 (MB)。")
            .defineEnum("hashSize", HashSize.MB_16);

    // 3. AI 最大搜索深度（保留）
    public static final ModConfigSpec.IntValue MAX_DEPTH = BUILDER
            .comment("AI 最大搜索深度。")
            .defineInRange("maxDepth", 64, 1, 128);

    static final ModConfigSpec SPEC = BUILDER.build();
}