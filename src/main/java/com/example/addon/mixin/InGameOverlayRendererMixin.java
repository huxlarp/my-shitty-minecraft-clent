package com.example.addon.mixin;

import com.example.addon.modules.DemonTotem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.hud.InGameOverlayRenderer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InGameOverlayRenderer.class)
public abstract class InGameOverlayRendererMixin {
    @Shadow private MinecraftClient client;
    @Shadow private VertexConsumerProvider vertexConsumers;
    @Shadow private ItemStack floatingItem;

    @Inject(method = "renderFloatingItem(Lnet/minecraft/client/util/math/MatrixStack;F)V", at = @At("HEAD"), cancellable = true)
    private void hux$demonTotemActivationPush(MatrixStack matrices, float tickProgress, CallbackInfo ci) {
        if (floatingItem != null && floatingItem.isOf(Items.TOTEM_OF_UNDYING) && DemonTotem.shouldRenderDirectActivationPop()) {
            DemonTotem.renderDirectActivationPop(matrices, vertexConsumers, client.getWindow().getScaledWidth(), client.getWindow().getScaledHeight());
            ci.cancel();
            return;
        }

        if (floatingItem == null || !floatingItem.isOf(Items.TOTEM_OF_UNDYING) || !DemonTotem.shouldTransformActivationPop()) return;

        matrices.push();
        DemonTotem.applyActivationPop(matrices);
    }

    @Inject(method = "renderFloatingItem(Lnet/minecraft/client/util/math/MatrixStack;F)V", at = @At("RETURN"))
    private void hux$demonTotemActivationPop(MatrixStack matrices, float tickProgress, CallbackInfo ci) {
        if (floatingItem == null || !floatingItem.isOf(Items.TOTEM_OF_UNDYING) || DemonTotem.shouldRenderDirectActivationPop() || !DemonTotem.shouldTransformActivationPop()) return;

        matrices.pop();
    }
}
