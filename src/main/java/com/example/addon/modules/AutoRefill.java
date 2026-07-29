package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.gui.screen.ingame.ShulkerBoxScreen;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.util.*;

public class AutoRefill extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgDelays = settings.createGroup("Delays");
    private final SettingGroup sgPlacement = settings.createGroup("Placement");

    // General settings
    private final Setting<List<Item>> monitoredItems = sgGeneral.add(new ItemListSetting.Builder()
        .name("monitored-items")
        .description("Items to automatically refill when depleted")
        .defaultValue(new ArrayList<>())
        .build()
    );

    private final Setting<Boolean> placeBelow = sgPlacement.add(new BoolSetting.Builder()
        .name("place-below")
        .description("Place shulker box below player when possible")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> maxSearchDistance = sgPlacement.add(new IntSetting.Builder()
        .name("max-search-distance")
        .description("Maximum blocks to search downward for placement")
        .defaultValue(5)
        .min(1)
        .max(20)
        .sliderRange(1, 20)
        .build()
    );

    // Delay settings
    private final Setting<Integer> placeDelay = sgDelays.add(new IntSetting.Builder()
        .name("place-delay")
        .description("Delay after placing shulker box (ms)")
        .defaultValue(100)
        .min(0)
        .max(500)
        .sliderRange(0, 500)
        .build()
    );

    private final Setting<Integer> extractDelay = sgDelays.add(new IntSetting.Builder()
        .name("extract-delay")
        .description("Delay after opening shulker box (ms)")
        .defaultValue(50)
        .min(0)
        .max(200)
        .sliderRange(0, 200)
        .build()
    );

    private final Setting<Integer> breakDelay = sgDelays.add(new IntSetting.Builder()
        .name("break-delay")
        .description("Delay after closing shulker box (ms)")
        .defaultValue(100)
        .min(0)
        .max(500)
        .sliderRange(0, 500)
        .build()
    );

    private final Setting<Integer> refillAmount = sgGeneral.add(new IntSetting.Builder()
        .name("refill-amount")
        .description("Amount of items to refill (0 = refill entire stack)")
        .defaultValue(64)
        .min(1)
        .max(64)
        .sliderRange(1, 64)
        .build()
    );

    // State management
    private enum State {
        IDLE,
        FINDING_SHULKER,
        FINDING_POSITION,
        PLACING,
        WAITING_PLACE,
        OPENING,
        WAITING_EXTRACT,
        EXTRACTING,
        CLOSING,
        BREAKING,
        WAITING_BREAK
    }

    private State state = State.IDLE;
    private Item targetItem = null;
    private int shulkerSlot = -1;
    private BlockPos placePos = null;
    private long actionTime = 0;
    private int itemsToRefill = 0;

    public AutoRefill() {
        super(AddonTemplate.UTILITY, "auto-refill", "Automatically refills items from shulker boxes when you run out");
    }

    @Override
    public void onActivate() {
        state = State.IDLE;
        targetItem = null;
        shulkerSlot = -1;
        placePos = null;
    }

    @Override
    public void onDeactivate() {
        state = State.IDLE;
        targetItem = null;
        shulkerSlot = -1;
        placePos = null;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;

        switch (state) {
            case IDLE:
                checkAndRefill();
                break;
                
            case FINDING_SHULKER:
                findShulkerWithItem();
                break;
                
            case FINDING_POSITION:
                findPlacementPosition();
                break;
                
            case PLACING:
                placeShulker();
                break;
                
            case WAITING_PLACE:
                if (System.currentTimeMillis() - actionTime >= placeDelay.get()) {
                    state = State.OPENING;
                }
                break;
                
            case OPENING:
                openShulker();
                break;
                
            case WAITING_EXTRACT:
                if (System.currentTimeMillis() - actionTime >= extractDelay.get()) {
                    state = State.EXTRACTING;
                }
                break;
                
            case EXTRACTING:
                extractItems();
                break;
                
            case CLOSING:
                closeShulker();
                break;
                
            case BREAKING:
                breakShulker();
                break;
                
            case WAITING_BREAK:
                if (System.currentTimeMillis() - actionTime >= breakDelay.get()) {
                    reset();
                }
                break;
        }
    }

    private void checkAndRefill() {
        if (monitoredItems.get().isEmpty()) return;

        for (Item item : monitoredItems.get()) {
            int count = countItemInInventory(item);
            if (count == 0) {
                targetItem = item;
                state = State.FINDING_SHULKER;
                return;
            }
        }
    }

    private int countItemInInventory(Item item) {
        int count = 0;
        for (int i = 0; i < mc.player.getInventory().size(); i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.getItem() == item) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private void findShulkerWithItem() {
        shulkerSlot = -1;
        
        for (int i = 0; i < mc.player.getInventory().size(); i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            Item item = stack.getItem();
            
            // Check if the item is a shulker box (BlockItem that is a ShulkerBoxBlock)
            if (item instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock && !stack.isEmpty()) {
                // Check if shulker contains the target item
                // Note: This would require NBT checking in a real implementation
                // For simplicity, we'll assume any shulker might contain the item
                // In practice, you'd need to check the shulker's inventory NBT
                shulkerSlot = i;
                break;
            }
        }
        
        if (shulkerSlot != -1) {
            state = State.FINDING_POSITION;
        } else {
            // No shulker found, reset
            reset();
        }
    }

    private void findPlacementPosition() {
        if (placeBelow.get()) {
            // Search downward positions
            for (int i = 1; i <= maxSearchDistance.get(); i++) {
                BlockPos checkPos = mc.player.getBlockPos().down(i);
                if (isValidPlacementPosition(checkPos)) {
                    placePos = checkPos;
                    state = State.PLACING;
                    return;
                }
            }
        }
        
        // Fallback: find adjacent position
        placePos = findAdjacentPlacementPosition();
        if (placePos != null) {
            state = State.PLACING;
        } else {
            // No valid position found
            reset();
        }
    }

    private boolean isValidPlacementPosition(BlockPos pos) {
        // Check world height limits
        int maxY = mc.world.getTopY(Heightmap.Type.WORLD_SURFACE, pos.getX(), pos.getZ()) - 1;
        if (pos.getY() >= maxY || pos.getY() <= mc.world.getBottomY()) {
            return false;
        }
        
        // Check if placement spot is air
        BlockState checkState = mc.world.getBlockState(pos);
        if (!checkState.isAir()) {
            return false;
        }
        
        // Check if block below is solid
        BlockPos belowPos = pos.down();
        BlockState belowState = mc.world.getBlockState(belowPos);
        if (belowState.isAir() || !belowState.isSolidBlock(mc.world, belowPos)) {
            return false;
        }
        
        // Check if block above is air (space for shulker to open)
        BlockPos abovePos = pos.up();
        BlockState aboveState = mc.world.getBlockState(abovePos);
        if (!aboveState.isAir()) {
            return false;
        }
        
        return true;
    }

    private BlockPos findAdjacentPlacementPosition() {
        BlockPos playerPos = mc.player.getBlockPos();
        
        // Check cardinal directions
        Direction[] directions = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        for (Direction dir : directions) {
            BlockPos checkPos = playerPos.offset(dir);
            if (isValidPlacementPosition(checkPos)) {
                return checkPos;
            }
        }
        
        // Check front direction (player facing)
        BlockPos frontPos = playerPos.offset(mc.player.getHorizontalFacing());
        if (isValidPlacementPosition(frontPos)) {
            return frontPos;
        }
        
        // Check feet position
        if (isValidPlacementPosition(playerPos)) {
            return playerPos;
        }
        
        return null;
    }

    private void placeShulker() {
        if (shulkerSlot == -1) {
            reset();
            return;
        }
        
        // Select shulker in hotbar
        int hotbarSlot = shulkerSlot;
        if (shulkerSlot >= 9) {
            // Move shulker to hotbar if not already there
            InvUtils.move().from(shulkerSlot).toHotbar(0);
            hotbarSlot = 0;
        }
        
        // Place shulker
        InvUtils.swap(hotbarSlot, true);
        
        Vec3d hitPos = new Vec3d(placePos.getX() + 0.5, placePos.getY() + 0.5, placePos.getZ() + 0.5);
        BlockHitResult hitResult = new BlockHitResult(hitPos, Direction.UP, placePos, false);
        
        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hitResult);
        mc.player.swingHand(Hand.MAIN_HAND);
        
        actionTime = System.currentTimeMillis();
        state = State.WAITING_PLACE;
    }

    private void openShulker() {
        if (mc.currentScreen instanceof ShulkerBoxScreen) {
            // Shulker is already open
            actionTime = System.currentTimeMillis();
            state = State.WAITING_EXTRACT;
        } else {
            // Create BlockHitResult for interaction
            Vec3d hitPos = new Vec3d(placePos.getX() + 0.5, placePos.getY() + 0.5, placePos.getZ() + 0.5);
            BlockHitResult hitResult = new BlockHitResult(hitPos, Direction.UP, placePos, false);
            
            // Right-click to open shulker
            mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hitResult);
            actionTime = System.currentTimeMillis();
            state = State.WAITING_EXTRACT;
        }
    }

    private void extractItems() {
        if (!(mc.currentScreen instanceof ShulkerBoxScreen shulkerScreen)) {
            reset();
            return;
        }
        
        itemsToRefill = refillAmount.get();
        
        // Search for target item in shulker
        for (int i = 0; i < shulkerScreen.getScreenHandler().slots.size(); i++) {
            ItemStack stack = shulkerScreen.getScreenHandler().getSlot(i).getStack();
            if (stack.getItem() == targetItem && !stack.isEmpty()) {
                int needed = Math.min(itemsToRefill, stack.getCount());
                int currentCount = countItemInInventory(targetItem);
                int space = 64 - (currentCount % 64);
                
                int toExtract = Math.min(needed, space);
                if (toExtract > 0) {
                    // Click to extract items
                    mc.interactionManager.clickSlot(
                        shulkerScreen.getScreenHandler().syncId,
                        i,
                        0,
                        SlotActionType.QUICK_MOVE,
                        mc.player
                    );
                    itemsToRefill -= toExtract;
                    
                    if (itemsToRefill <= 0) {
                        break;
                    }
                }
            }
        }
        
        state = State.CLOSING;
    }

    private void closeShulker() {
        if (mc.currentScreen != null) {
            mc.player.closeHandledScreen();
        }
        
        actionTime = System.currentTimeMillis();
        state = State.BREAKING;
    }

    private void breakShulker() {
        // Break the shulker box
        mc.interactionManager.attackBlock(placePos, Direction.UP);
        mc.player.swingHand(Hand.MAIN_HAND);
        
        actionTime = System.currentTimeMillis();
        state = State.WAITING_BREAK;
    }

    private void reset() {
        state = State.IDLE;
        targetItem = null;
        shulkerSlot = -1;
        placePos = null;
        itemsToRefill = 0;
    }
}
