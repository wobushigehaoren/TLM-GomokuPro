package com.wobushigehaoren.gomokupro.mixin;

import com.github.tartaricacid.touhoulittlemaid.api.game.gomoku.Point;
import com.github.tartaricacid.touhoulittlemaid.tileentity.TileEntityGomoku;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TileEntityGomoku.class)
public abstract class TileEntityGomokuMixin {

    // 给 TileEntity 强行塞一个私有变量，专门用来记录当前是不是 AI 先手
    @Unique
    private boolean gomokuPro$isAiFirst = false;

    // 在清空棋盘之前拦截，判断是否要切换状态
    @Inject(method = "reset", at = @At("HEAD"))
    private void beforeReset(CallbackInfo ci) {
        TileEntityGomoku self = (TileEntityGomoku) (Object) this;

        // 如果当前棋盘上棋子数量 <= 1（说明玩家根本没开始下，或者上一局只有 AI 塞的那颗）
        if (self.getChessCounter() <= 1) {
            // 切换先后手状态
            this.gomokuPro$isAiFirst = !this.gomokuPro$isAiFirst;
        } else {
            // 如果下到一半点了清空，说明要重开，直接恢复成玩家先手
            this.gomokuPro$isAiFirst = false;
        }
    }

    // 在清空棋盘之后拦截，根据状态决定要不要塞黑子
    @Inject(method = "reset", at = @At("TAIL"))
    private void afterReset(CallbackInfo ci) {
        TileEntityGomoku self = (TileEntityGomoku) (Object) this;

        if (this.gomokuPro$isAiFirst) {
            // 塞入天元黑子，玩家下白棋
            self.setChessData(7, 7, Point.BLACK);
            self.setPlayerTurn(true);
        }
    }
}