package com.example.addon.utils;

import meteordevelopment.meteorclient.mixininterface.IClientPlayerInteractionManager;
import net.minecraft.block.Block;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/**
 * BlockInteractor — Meteor Client Addon Utility
 * Minecraft 1.21.1 Fabric
 *
 * Slot switching uses the exact same method Meteor's own InvUtils uses:
 *   mc.player.getInventory().setSelectedSlot(slot)
 *   ((IClientPlayerInteractionManager) mc.interactionManager).meteor$syncSelected()
 *
 * place(pos)                → held block, smart direction from player look
 * place(pos, dir)           → held block, explicit direction
 * place(pos, block)         → finds block in hotbar, smart direction
 * place(pos, dir, block)    → finds block in hotbar, explicit direction
 *
 * use()                     → uses held item
 * use(item)                 → finds item in hotbar, uses it
 *
 * mine(pos)                 → best tool, smart direction
 * mine(pos, dir)            → best tool, explicit direction
 */
public class BlockInteractor {

    private static final MinecraftClient mc = MinecraftClient.getInstance();

    // ── PLACE ────────────────────────────────────────────────────────────────

    public static void place(BlockPos pos) {
        if (invalid()) return;
        placeInternal(pos, smartDir(pos), -1);
    }

    public static void place(BlockPos pos, Direction dir) {
        if (invalid()) return;
        placeInternal(pos, dir, -1);
    }

    public static void place(BlockPos pos, Block block) {
        if (invalid()) return;
        int slot = findBlock(block);
        if (slot == -1) return;
        placeInternal(pos, smartDir(pos), slot);
    }

    public static void place(BlockPos pos, Direction dir, Block block) {
        if (invalid()) return;
        int slot = findBlock(block);
        if (slot == -1) return;
        placeInternal(pos, dir, slot);
    }

    // ── USE ──────────────────────────────────────────────────────────────────

    public static void use() {
        if (invalid()) return;
        mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
    }

    public static void use(Item item) {
        if (invalid()) return;
        int slot = findItem(item);
        if (slot == -1) return;
        int prev = mc.player.getInventory().getSelectedSlot();
        setSlot(slot);
        mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
        setSlot(prev);
    }

    // ── MINE ─────────────────────────────────────────────────────────────────

    public static void mine(BlockPos pos) {
        if (invalid()) return;
        if (mc.world.getBlockState(pos).isAir()) return;
        mineInternal(pos, smartDir(pos));
    }

    public static void mine(BlockPos pos, Direction dir) {
        if (invalid()) return;
        if (mc.world.getBlockState(pos).isAir()) return;
        mineInternal(pos, dir);
    }

    // ── INTERNAL ─────────────────────────────────────────────────────────────

    private static void placeInternal(BlockPos pos, Direction dir, int slot) {
        int prev = mc.player.getInventory().getSelectedSlot();
        if (slot != -1) setSlot(slot);

        Vec3d hitVec = Vec3d.ofCenter(pos).offset(dir, 0.5);
        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND,
            new BlockHitResult(hitVec, dir, pos, false));

        if (slot != -1) setSlot(prev);
    }

    private static void mineInternal(BlockPos pos, Direction dir) {
        var state = mc.world.getBlockState(pos);
        int bestSlot = -1;
        float bestSpeed = 1.0f;
        for (int i = 0; i < 9; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (s.isEmpty()) continue;
            float speed = s.getMiningSpeedMultiplier(state);
            if (speed > bestSpeed) { bestSpeed = speed; bestSlot = i; }
        }
        int prev = mc.player.getInventory().getSelectedSlot();
        if (bestSlot != -1) setSlot(bestSlot);
        mc.interactionManager.attackBlock(pos, dir);
        if (bestSlot != -1) setSlot(prev);
    }

    /**
     * The correct Meteor way to switch hotbar slots — same as InvUtils internally.
     * setSelectedSlot() is the public API, meteor$syncSelected() sends the packet.
     */
    private static void setSlot(int slot) {
        mc.player.getInventory().setSelectedSlot(slot);
        ((IClientPlayerInteractionManager) mc.interactionManager).meteor$syncSelected();
    }

    /**
     * Picks the best Direction to interact with a block at pos,
     * based on the vector from the player's eyes to the block center.
     */
    private static Direction smartDir(BlockPos pos) {
        Vec3d diff = Vec3d.ofCenter(pos).subtract(mc.player.getEyePos());
        double ax = Math.abs(diff.x), ay = Math.abs(diff.y), az = Math.abs(diff.z);
        if (ay > ax && ay > az) return diff.y > 0 ? Direction.DOWN : Direction.UP;
        if (ax > az)            return diff.x > 0 ? Direction.WEST : Direction.EAST;
        return diff.z > 0 ? Direction.NORTH : Direction.SOUTH;
    }

    private static int findBlock(Block block) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (!s.isEmpty() && s.getItem() instanceof BlockItem bi && bi.getBlock() == block) return i;
        }
        return -1;
    }

    private static int findItem(Item item) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (!s.isEmpty() && s.isOf(item)) return i;
        }
        return -1;
    }

    private static boolean invalid() {
        return mc.player == null || mc.world == null || mc.interactionManager == null;
    }
}
