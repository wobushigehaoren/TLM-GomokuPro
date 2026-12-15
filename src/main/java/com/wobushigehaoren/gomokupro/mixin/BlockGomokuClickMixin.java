package com.wobushigehaoren.gomokupro.mixin;

import com.github.tartaricacid.touhoulittlemaid.block.BlockGomoku;
import com.github.tartaricacid.touhoulittlemaid.block.properties.GomokuPart;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockGomoku.class)
public class BlockGomokuClickMixin {

    // 注入私有静态方法
    @Inject(method = "isClickChessBox", at = @At("HEAD"), cancellable = true)
    private static void onIsClickChessBox(double x, double z, GomokuPart part, Direction direction, CallbackInfoReturnable<Boolean> cir) {

        // 3个像素 = 3/16 = 0.1875
        double p = 0.1875D;

        if (direction.getAxis() == Direction.Axis.Z) {
            if (part == GomokuPart.RIGHT_UP) {
                // 对应 getShape 里的: move(p, 0, 0) -> X轴正向偏移
                cir.setReturnValue(0.5625 + p <= x && x <= 0.875 + p
                        && 0.6875 <= z && z <= 1);
                return;
            }
            if (part == GomokuPart.LEFT_DOWN) {
                // 对应 getShape 里的: move(-p, 0, 0) -> X轴负向偏移
                cir.setReturnValue(0.125 - p <= x && x <= 0.4375 - p
                        && 0 <= z && z <= 0.3125);
                return;
            }
        }

        if (direction.getAxis() == Direction.Axis.X) {
            if (part == GomokuPart.LEFT_UP) {
                // 对应 getShape 里的: move(0, 0, -p) -> Z轴负向偏移
                cir.setReturnValue(0.6875 <= x && x <= 1
                        && 0.125 - p <= z && z <= 0.4375 - p);
                return;
            }
            if (part == GomokuPart.RIGHT_DOWN) {
                // 对应 getShape 里的: move(0, 0, p) -> Z轴正向偏移
                cir.setReturnValue(0 <= x && x <= 0.3125
                        && 0.5625 + p <= z && z <= 0.875 + p);
                return;
            }
        }

        // 如果都不满足，返回原版的默认 false（必须写，否则 HEAD 截胡会崩游戏）
        cir.setReturnValue(false);
    }
}