package com.example.addon.mixin;

import com.example.addon.modules.ClientWorldBorderBypass;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ClientPlayerInteractionManager.class)
public class ClientPlayerInteractionManagerMixin {
    @Redirect(
        method = "attackBlock",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/border/WorldBorder;contains(Lnet/minecraft/util/math/BlockPos;)Z")
    )
    private boolean hux$allowAttackPastClientBorder(WorldBorder border, BlockPos pos) {
        return ClientWorldBorderBypass.shouldBypassInteractions() || border.contains(pos);
    }

    @Redirect(
        method = "interactBlock",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/border/WorldBorder;contains(Lnet/minecraft/util/math/BlockPos;)Z")
    )
    private boolean hux$allowUsePastClientBorder(WorldBorder border, BlockPos pos) {
        return ClientWorldBorderBypass.shouldBypassInteractions() || border.contains(pos);
    }
}
