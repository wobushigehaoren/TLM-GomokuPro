package com.wobushigehaoren.gomokupro.mixin;

import com.github.tartaricacid.touhoulittlemaid.api.game.gomoku.AIService;
import com.github.tartaricacid.touhoulittlemaid.api.game.gomoku.ZhiZhangAIService;
import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.MaidGomokuAI;
import com.wobushigehaoren.gomokupro.ai.GomokuProAIService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(MaidGomokuAI.class)
public class MaidGomokuAIMixin {

    @Redirect(method = "<clinit>", at = @At(value = "NEW", target = "com/github/tartaricacid/touhoulittlemaid/api/game/gomoku/ZhiZhangAIService"))
    private static ZhiZhangAIService redirectAI(AIService.AIConfig config) {
        return new GomokuProAIService(config);
    }
}
