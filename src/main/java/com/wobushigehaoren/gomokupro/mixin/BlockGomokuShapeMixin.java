package com.wobushigehaoren.gomokupro.mixin;

import com.github.tartaricacid.touhoulittlemaid.block.BlockGomoku;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockGomoku.class)
public class BlockGomokuShapeMixin {

    @Inject(method = "getShape", at = @At("RETURN"), cancellable = true)
    public void onGetShape(BlockState state, BlockGetter worldIn, BlockPos pos, CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
        VoxelShape shape = cir.getReturnValue();
        if (shape == null || shape.isEmpty()) return;

        // 3个像素 = 3/16 = 0.1875 格
        double p = 0.1875D;

        // 1. 左上角 (对应截图第1、2项: X=0.0, Z=-3.0)
        if (shape == BlockGomoku.LEFT_UP_WITH_BOX) {
            cir.setReturnValue(Shapes.or(
                    BlockGomoku.LEFT_UP,
                    Block.box(11, 0, 2, 16, 4, 7).move(0.0D, 0, -p)
            ));
        }
        // 2. 右下角 (对应截图第7、8项: X=0.0, Z=3.0)
        else if (shape == BlockGomoku.RIGHT_DOWN_WITH_BOX) {
            cir.setReturnValue(Shapes.or(
                    BlockGomoku.RIGHT_DOWN,
                    Block.box(0, 0, 9, 5, 4, 14).move(0.0D, 0, p)
            ));
        }
        // 3. 右上角 (对应截图第3、4项: X=3.0, Z=0.0)
        else if (shape == BlockGomoku.RIGHT_UP_WITH_BOX) {
            cir.setReturnValue(Shapes.or(
                    BlockGomoku.RIGHT_UP,
                    Block.box(9, 0, 11, 14, 4, 16).move(p, 0, 0.0D)
            ));
        }
        // 4. 左下角 (对应截图第5、6项: X=-3.0, Z=0.0)
        else if (shape == BlockGomoku.LEFT_DOWN_WITH_BOX) {
            cir.setReturnValue(Shapes.or(
                    BlockGomoku.LEFT_DOWN,
                    Block.box(2, 0, 0, 7, 4, 5).move(-p, 0, 0.0D)
            ));
        }
    }
}