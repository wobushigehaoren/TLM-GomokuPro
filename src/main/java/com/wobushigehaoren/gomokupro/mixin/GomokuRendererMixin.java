package com.wobushigehaoren.gomokupro.mixin;

import com.github.tartaricacid.touhoulittlemaid.client.renderer.tileentity.TileEntityGomokuRenderer;
import com.github.tartaricacid.touhoulittlemaid.tileentity.TileEntityGomoku;
import com.github.tartaricacid.touhoulittlemaid.api.game.gomoku.Point;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(TileEntityGomokuRenderer.class)
public class GomokuRendererMixin {

    private static final ResourceLocation BLACK_BOARD = ResourceLocation.parse("touhou_little_maid:textures/bedrock/block/gomoku_black.png");
    private static final ResourceLocation WHITE_BOARD = ResourceLocation.parse("touhou_little_maid:textures/bedrock/block/gomoku_white.png");

    @Redirect(
            method = "renderChessboard",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderType;entityCutoutNoCull(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/client/renderer/RenderType;")
    )
    private RenderType redirectBoardTexture(ResourceLocation originalTexture, TileEntityGomoku gomoku) {

        byte[][] data = gomoku.getChessData();
        int blackCount = 0;
        int whiteCount = 0;

        // 统计棋盘上黑子和白子的数量
        for (int i = 0; i < 15; i++) {
            for (int j = 0; j < 15; j++) {
                if (data[i][j] == Point.BLACK) blackCount++;
                else if (data[i][j] == Point.WHITE) whiteCount++;
            }
        }

        boolean isPlayerBlack;

        if (blackCount == 0 && whiteCount == 0) {
            // 如果是空棋盘，默认玩家先手（黑盒）
            isPlayerBlack = true;
        } else if (blackCount == whiteCount) {
            // 黑子数量等于白子数量，说明接下来该黑棋下了
            // 如果轮到玩家下，玩家就是黑方；如果轮到 AI 下，玩家就是白方
            isPlayerBlack = gomoku.isPlayerTurn();
        } else {
            // 黑子数量等于白子+1，说明接下来该白棋下了
            // 如果轮到玩家下，玩家就是白方；如果轮到 AI 下，玩家就是黑方
            isPlayerBlack = !gomoku.isPlayerTurn();
        }

        // 根据推导结果返回对应颜色的贴图
        if (isPlayerBlack) {
            return RenderType.entityCutoutNoCull(BLACK_BOARD);
        } else {
            return RenderType.entityCutoutNoCull(WHITE_BOARD);
        }
    }
}