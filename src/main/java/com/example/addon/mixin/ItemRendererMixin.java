package com.example.addon.mixin;

import com.example.addon.modules.DemonTotem;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemDisplayContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemRenderer.class)
public abstract class ItemRendererMixin {
    @Inject(method = "renderItem(Lnet/minecraft/item/ItemStack;Lnet/minecraft/item/ItemDisplayContext;IILnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;Lnet/minecraft/world/World;I)V", at = @At("HEAD"), cancellable = true)
    private void hux$demonTotemPush(ItemStack stack, ItemDisplayContext renderMode, int light, int overlay, MatrixStack matrices, VertexConsumerProvider vertexConsumers, World world, int seed, CallbackInfo ci) {
        if (stack.isOf(Items.TOTEM_OF_UNDYING) && DemonTotem.shouldRenderDirect(renderMode)) {
            DemonTotem.renderDirectItem(matrices, vertexConsumers, light, renderMode);
            ci.cancel();
            return;
        }

        if (!stack.isOf(Items.TOTEM_OF_UNDYING) || !DemonTotem.shouldTransform(renderMode)) return;

        matrices.push();
        DemonTotem.apply(matrices, renderMode);
    }

    @Inject(method = "renderItem(Lnet/minecraft/item/ItemStack;Lnet/minecraft/item/ItemDisplayContext;IILnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;Lnet/minecraft/world/World;I)V", at = @At("RETURN"))
    private void hux$demonTotemPop(ItemStack stack, ItemDisplayContext renderMode, int light, int overlay, MatrixStack matrices, VertexConsumerProvider vertexConsumers, World world, int seed, CallbackInfo ci) {
        if (!stack.isOf(Items.TOTEM_OF_UNDYING) || DemonTotem.shouldRenderDirect(renderMode) || !DemonTotem.shouldTransform(renderMode)) return;

        matrices.pop();
    }
}
