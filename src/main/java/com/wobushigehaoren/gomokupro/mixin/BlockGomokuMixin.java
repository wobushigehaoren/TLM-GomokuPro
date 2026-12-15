package com.wobushigehaoren.gomokupro.mixin;

import com.github.tartaricacid.touhoulittlemaid.api.game.gomoku.Point;
import com.github.tartaricacid.touhoulittlemaid.block.BlockGomoku;
import com.github.tartaricacid.touhoulittlemaid.block.properties.GomokuPart;
import com.github.tartaricacid.touhoulittlemaid.tileentity.TileEntityGomoku;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(BlockGomoku.class)
public class BlockGomokuMixin {

    @ModifyVariable(method = "useItemOn", at = @At(value = "STORE"), ordinal = 0)
    private Point modifyPlayerPoint(Point playerPoint, ItemStack itemStack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {

        // 只有当原版企图让玩家下黑棋时，我们才介入
        if (playerPoint.type == Point.BLACK) {
            GomokuPart part = state.getValue(BlockGomoku.PART);
            BlockPos centerPos = pos.subtract(new Vec3i(part.getPosX(), 0, part.getPosY()));
            BlockEntity te = level.getBlockEntity(centerPos);

            if (te instanceof TileEntityGomoku gomoku) {
                byte[][] chessData = gomoku.getChessData();
                int blackCount = 0;
                int whiteCount = 0;

                for (int x = 0; x < 15; x++) {
                    for (int y = 0; y < 15; y++) {
                        if (chessData[x][y] == Point.BLACK) blackCount++;
                        else if (chessData[x][y] == Point.WHITE) whiteCount++;
                    }
                }

                // 黑棋比白棋多，说明现在该下白棋！
                if (blackCount > whiteCount) {
                    return new Point(playerPoint.x, playerPoint.y, Point.WHITE);
                }
            }
        }
        return playerPoint;
    }
}