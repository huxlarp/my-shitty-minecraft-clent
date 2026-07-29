package com.example.addon.mixin;

import com.example.addon.modules.ClientWorldBorderBypass;
import net.minecraft.util.hit.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockHitResult.class)
public class BlockHitResultMixin {
    @Inject(method = "isAgainstWorldBorder", at = @At("HEAD"), cancellable = true)
    private void hux$ignoreAgainstWorldBorder(CallbackInfoReturnable<Boolean> cir) {
        if (ClientWorldBorderBypass.shouldBypassInteractions()) {
            cir.setReturnValue(false);
        }
    }
}
