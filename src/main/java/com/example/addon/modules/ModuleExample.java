package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.List;

public class ModuleExample extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgBlocks = settings.createGroup("Blocks");

    // General settings
    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("rotate")
        .description("Rotate when placing/opening containers.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Integer> minCount = sgGeneral.add(new IntSetting.Builder()
        .name("min-count")
        .description("If any selected block in inventory is below this, auto-refill starts.")
        .defaultValue(64)
        .range(1, 9999)
        .sliderRange(1, 256)
        .build()
    );

    private final Setting<Integer> shulkerPlaceDown = sgGeneral.add(new IntSetting.Builder()
        .name("shulker-place-down")
        .description("How many blocks below you to place the shulker.")
        .defaultValue(2)
        .range(1, 10)
        .sliderRange(1, 6)
        .build()
    );

    private final Setting<Integer> eChestPlaceDown = sgGeneral.add(new IntSetting.Builder()
        .name("enderchest-place-down")
        .description("How many blocks below you to place the ender chest.")
        .defaultValue(4)
        .range(1, 16)
        .sliderRange(1, 8)
        .build()
    );

    private final Setting<Integer> takeShulkersFromEChest = sgGeneral.add(new IntSetting.Builder()
        .name("take-shulkers")
        .description("How many shulker boxes to take from the ender chest when you have none in inventory.")
        .defaultValue(2)
        .range(1, 27)
        .sliderRange(1, 9)
        .build()
    );

    private final Setting<Boolean> doubleEChest = sgGeneral.add(new BoolSetting.Builder()
        .name("double-echest")
        .description("Place 2 ender chests (one below, then one to your left) before opening.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Integer> doubleEChestWaitTicks = sgGeneral.add(new IntSetting.Builder()
        .name("double-echest-wait")
        .description("Ticks to wait after placing the 2nd ender chest before opening.")
        .defaultValue(10)
        .range(0, 60)
        .sliderRange(0, 20)
        .build()
    );

    // Block selection settings
    private final Setting<List<Item>> blocksToRefill = sgBlocks.add(new ItemListSetting.Builder()
        .name("blocks-to-refill")
        .description("Blocks to automatically refill from shulkers.")
        .defaultValue(List.of(
            Items.OBSIDIAN,
            Items.CRYING_OBSIDIAN,
            Items.ANCIENT_DEBRIS,
            Items.NETHERITE_INGOT
        ))
        .filter(item -> item instanceof BlockItem)
        .build()
    );

    private final Setting<Boolean> allBlocksAboveMin = sgBlocks.add(new BoolSetting.Builder()
        .name("all-blocks-above-min")
        .description("Require ALL selected blocks to be above minimum count before stopping.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> useCustomAmounts = sgBlocks.add(new BoolSetting.Builder()
        .name("custom-amounts")
        .description("Set custom minimum amounts for each block.")
        .defaultValue(false)
        .build()
    );

    private final Setting<String> customAmounts = sgBlocks.add(new StringSetting.Builder()
        .name("block-amounts")
        .description("Format: block1:amount,block2:amount (e.g., obsidian:64,crying_obsidian:32)")
        .defaultValue("obsidian:64,crying_obsidian:32")
        .visible(useCustomAmounts::get)
        .build()
    );

    private enum Phase {
        Idle,
        SelectShulker,
        PlaceShulker,
        OpenShulker,
        LootShulker,
        SelectEChest,
        PlaceEChest,
        PlaceEChest2,
        WaitEChest2,
        OpenEChest,
        TakeShulkers
    }

    private Phase phase;
    private boolean[] triedShulkers;
    private boolean shulkerAttempted;
    private int chosenInvSlot = -1;
    private int chosenHotbarSlot = -1;
    private BlockPos placedPos = null;
    private int delay = 0;
    private boolean isProcessing = false; // Flag to prevent interference with scaffold
    
    private java.util.Map<Item, Integer> customBlockAmounts = new java.util.HashMap<>();

    public ModuleExample() {
        super(AddonTemplate.SERVER_6B6T, "block-auto-refill", "Auto-refills selected blocks from shulkers. If none/empty, pulls shulkers from ender chest.");
    }

    @Override
    public void onActivate() {
        if (mc.player == null || mc.world == null) return;

        resetRuntimeState();
        triedShulkers = new boolean[mc.player.getInventory().size()];
        parseCustomAmounts();
    }

    @Override
    public void onDeactivate() {
        resetRuntimeState();
    }

    private void resetRuntimeState() {
        phase = Phase.Idle;
        chosenInvSlot = -1;
        chosenHotbarSlot = -1;
        placedPos = null;
        delay = 0;
        isProcessing = false;
        shulkerAttempted = false;
    }

    private void parseCustomAmounts() {
        customBlockAmounts.clear();
        if (!useCustomAmounts.get()) return;
        
        String[] entries = customAmounts.get().split(",");
        for (String entry : entries) {
            String[] parts = entry.trim().split(":");
            if (parts.length == 2) {
                try {
                    String blockName = parts[0].trim();
                    int amount = Integer.parseInt(parts[1].trim());
                    
                    Identifier id;
                    if (blockName.contains(":")) {
                        String[] idParts = blockName.split(":", 2);
                        id = Identifier.of(idParts[0], idParts[1]);
                    } else {
                        id = Identifier.of("minecraft", blockName);
                    }
                    
                    Item item = Registries.ITEM.get(id);
                    if (item != Items.AIR && item instanceof BlockItem) {
                        customBlockAmounts.put(item, amount);
                    }
                } catch (Exception e) {
                    // Ignore malformed entries
                }
            }
        }
    }

    private int invSize() {
        return mc.player.getInventory().size();
    }

    private int getMinCountForBlock(Item block) {
        if (useCustomAmounts.get() && customBlockAmounts.containsKey(block)) {
            return customBlockAmounts.get(block);
        }
        return minCount.get();
    }

    private boolean needsRefill() {
        // Don't check if we're already processing to avoid overhead
        if (isProcessing) return true;
        
        List<Item> blocks = blocksToRefill.get();
        if (blocks.isEmpty()) return false;
        
        if (allBlocksAboveMin.get()) {
            for (Item block : blocks) {
                if (countBlock(block) < getMinCountForBlock(block)) {
                    return true;
                }
            }
            return false;
        } else {
            for (Item block : blocks) {
                if (countBlock(block) < getMinCountForBlock(block)) {
                    return true;
                }
            }
            return false;
        }
    }

    private boolean allBlocksSufficient() {
        List<Item> blocks = blocksToRefill.get();
        if (blocks.isEmpty()) return true;
        
        if (allBlocksAboveMin.get()) {
            for (Item block : blocks) {
                if (countBlock(block) < getMinCountForBlock(block)) {
                    return false;
                }
            }
            return true;
        } else {
            for (Item block : blocks) {
                if (countBlock(block) >= getMinCountForBlock(block)) {
                    return true;
                }
            }
            return false;
        }
    }

    private int countBlock(Item blockItem) {
        int count = 0;
        int size = invSize();
        for (int i = 0; i < size; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (!stack.isEmpty() && stack.getItem() == blockItem) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private boolean isShulker(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem bi)) return false;
        return bi.getBlock() instanceof ShulkerBoxBlock;
    }

    private int findNextShulkerSlot() {
        int size = invSize();

        for (int i = 0; i < Math.min(9, size); i++) {
            if (!triedShulkers[i] && isShulker(mc.player.getInventory().getStack(i))) return i;
        }
        for (int i = 9; i < size; i++) {
            if (!triedShulkers[i] && isShulker(mc.player.getInventory().getStack(i))) return i;
        }

        return -1;
    }

    private boolean hasAnyShulkerInInventory() {
        int size = invSize();
        for (int i = 0; i < size; i++) {
            if (isShulker(mc.player.getInventory().getStack(i))) return true;
        }
        return false;
    }

    private int findEnderChestSlot() {
        int size = invSize();

        for (int i = 0; i < Math.min(9, size); i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (!s.isEmpty() && s.getItem() == Items.ENDER_CHEST) return i;
        }
        for (int i = 9; i < size; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (!s.isEmpty() && s.getItem() == Items.ENDER_CHEST) return i;
        }

        return -1;
    }

    private int ensureInHotbar(int invSlot) {
        if (invSlot >= 0 && invSlot < 9) return invSlot;

        int target = -1;
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getStack(i).isEmpty()) {
                target = i;
                break;
            }
        }
        if (target == -1) return -1;

        InvUtils.move().from(invSlot).toHotbar(target);
        InvUtils.dropHand();
        return target;
    }

    private void interactBlock(BlockPos pos) {
        BlockHitResult bhr = new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false);

        if (rotate.get()) {
            Rotations.rotate(Rotations.getYaw(pos), Rotations.getPitch(pos), () ->
                mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, bhr)
            );
        } else {
            mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, bhr);
        }
    }

    private boolean placeBlock(BlockPos pos, int hotbarSlot) {
        if (rotate.get()) {
            final boolean[] ok = {false};
            Rotations.rotate(Rotations.getYaw(pos), Rotations.getPitch(pos), () -> {
                ok[0] = BlockUtils.place(pos, Hand.MAIN_HAND, hotbarSlot, true, 0, true, true, false);
            });
            return ok[0];
        }

        return BlockUtils.place(pos, Hand.MAIN_HAND, hotbarSlot, false, 0, true, true, false);
    }

    private void resetTriedShulkers() {
        triedShulkers = new boolean[invSize()];
        shulkerAttempted = false;
    }

    private BlockPos[] candidatesAround(BlockPos base) {
        return new BlockPos[] {
            base,
            base.north(),
            base.south(),
            base.east(),
            base.west(),
            base.north().east(),
            base.north().west(),
            base.south().east(),
            base.south().west(),
            base.up(),
            base.down()
        };
    }

    private BlockPos findPlaceSpot(BlockPos preferred) {
        for (BlockPos p : candidatesAround(preferred)) {
            if (BlockUtils.canPlace(p)) return p;
        }
        return null;
    }

    private Direction leftOfFacing() {
        Direction facing = mc.player.getHorizontalFacing();
        return facing.rotateYCounterclockwise();
    }

    private boolean isBlockToRefill(Item item) {
        return blocksToRefill.get().contains(item);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;

        // Let the scaffold do its thing if we're not processing
        if (!isProcessing && phase == Phase.Idle) {
            // Quick check if we need to refill
            if (needsRefill()) {
                isProcessing = true;
                resetTriedShulkers();
                phase = Phase.SelectShulker;
            }
            return;
        }

        // If we're processing, handle delays
        if (delay > 0) {
            delay--;
            return;
        }

        // Process current phase - do everything quickly when it's our turn
        switch (phase) {
            case SelectShulker -> {
                if (shulkerAttempted) {
                    phase = Phase.SelectEChest;
                    return;
                }

                int slot = findNextShulkerSlot();
                if (slot == -1) {
                    phase = Phase.SelectEChest;
                    return;
                }

                shulkerAttempted = true;
                chosenInvSlot = slot;
                triedShulkers[slot] = true;

                chosenHotbarSlot = ensureInHotbar(chosenInvSlot);
                if (chosenHotbarSlot == -1) {
                    error("No free hotbar slot to move shulker into.");
                    toggle();
                    isProcessing = false;
                    return;
                }

                phase = Phase.PlaceShulker;
                delay = 1;
            }

            case PlaceShulker -> {
                BlockPos preferred = mc.player.getBlockPos().down(shulkerPlaceDown.get());
                BlockPos spot = findPlaceSpot(preferred);

                if (spot == null) {
                    error("Couldn't find a place spot for shulker.");
                    toggle();
                    isProcessing = false;
                    return;
                }

                InvUtils.swap(chosenHotbarSlot, false);

                if (!placeBlock(spot, chosenHotbarSlot)) {
                    BlockPos retry = findPlaceSpot(preferred);
                    if (retry == null || !placeBlock(retry, chosenHotbarSlot)) {
                        delay = 2;
                        return;
                    }
                    spot = retry;
                }

                placedPos = spot;
                phase = Phase.OpenShulker;
                delay = 1;
            }

            case OpenShulker -> {
                interactBlock(placedPos);
                phase = Phase.LootShulker;
                delay = 1;
            }

            case LootShulker -> {
                if (mc.player.currentScreenHandler instanceof ShulkerBoxScreenHandler sh) {
                    // MOVE EVERYTHING IN ONE GO
                    int sync = sh.syncId;
                    
                    // Loop through all slots and move matching items
                    for (int i = 0; i < 27; i++) {
                        ItemStack stack = sh.getSlot(i).getStack();
                        if (!stack.isEmpty() && isBlockToRefill(stack.getItem())) {
                            mc.interactionManager.clickSlot(sync, i, 0, SlotActionType.QUICK_MOVE, mc.player);
                        }
                    }
                    
                    // Close the shulker immediately
                    mc.player.closeHandledScreen();
                    
                    // Check if we need more
                    if (!allBlocksSufficient()) {
                        phase = Phase.SelectShulker;
                        delay = 1;
                    } else {
                        phase = Phase.Idle;
                        isProcessing = false;
                    }
                } else {
                    phase = Phase.OpenShulker;
                    delay = 1;
                }
            }

            case SelectEChest -> {
                int ecSlot = findEnderChestSlot();
                if (ecSlot == -1) {
                    error("Low blocks, no usable shulker, and no ender chest in inventory.");
                    toggle();
                    isProcessing = false;
                    return;
                }

                chosenInvSlot = ecSlot;
                chosenHotbarSlot = ensureInHotbar(chosenInvSlot);
                if (chosenHotbarSlot == -1) {
                    error("No free hotbar slot to move ender chest into.");
                    toggle();
                    isProcessing = false;
                    return;
                }

                phase = Phase.PlaceEChest;
            }

            case PlaceEChest -> {
                BlockPos preferred = mc.player.getBlockPos().down(eChestPlaceDown.get());
                BlockPos spot = findPlaceSpot(preferred);

                if (spot == null) {
                    error("Couldn't find a place spot for ender chest.");
                    toggle();
                    isProcessing = false;
                    return;
                }

                InvUtils.swap(chosenHotbarSlot, false);

                if (!placeBlock(spot, chosenHotbarSlot)) {
                    BlockPos retry = findPlaceSpot(preferred);
                    if (retry == null || !placeBlock(retry, chosenHotbarSlot)) {
                        delay = 2;
                        return;
                    }
                    spot = retry;
                }

                placedPos = spot;

                if (doubleEChest.get()) {
                    phase = Phase.PlaceEChest2;
                    delay = 1;
                } else {
                    phase = Phase.OpenEChest;
                    delay = 1;
                }
            }

            case PlaceEChest2 -> {
                Direction left = leftOfFacing();
                BlockPos preferred2 = placedPos.offset(left);
                BlockPos spot2 = findPlaceSpot(preferred2);

                if (spot2 == null) {
                    spot2 = findPlaceSpot(mc.player.getBlockPos().down(eChestPlaceDown.get()).offset(left));
                }

                if (spot2 == null) {
                    phase = Phase.OpenEChest;
                    delay = 1;
                    return;
                }

                InvUtils.swap(chosenHotbarSlot, false);

                if (!placeBlock(spot2, chosenHotbarSlot)) {
                    BlockPos retry2 = findPlaceSpot(preferred2);
                    if (retry2 != null) placeBlock(retry2, chosenHotbarSlot);
                    spot2 = retry2;
                }
                phase = Phase.WaitEChest2;
                delay = doubleEChestWaitTicks.get();
            }

            case WaitEChest2 -> {
                phase = Phase.OpenEChest;
            }

            case OpenEChest -> {
                interactBlock(placedPos);
                phase = Phase.TakeShulkers;
                delay = 1;
            }

            case TakeShulkers -> {
                if (mc.player.currentScreenHandler instanceof GenericContainerScreenHandler gen) {
                    int sync = gen.syncId;
                    int taken = 0;
                    
                    // Take all shulkers at once
                    for (int i = 0; i < 27 && taken < takeShulkersFromEChest.get(); i++) {
                        ItemStack s = gen.getSlot(i).getStack();
                        if (!s.isEmpty() && isShulker(s)) {
                            mc.interactionManager.clickSlot(sync, i, 0, SlotActionType.QUICK_MOVE, mc.player);
                            taken++;
                        }
                    }
                    
                    mc.player.closeHandledScreen();
                    
                    if (taken == 0 && !hasAnyShulkerInInventory()) {
                        error("No more shulkers in ender chest or inventory. Stopping.");
                        toggle();
                        isProcessing = false;
                        return;
                    }
                    
                    resetTriedShulkers();
                    phase = Phase.SelectShulker;
                    delay = 1;
                } else {
                    phase = Phase.OpenEChest;
                    delay = 1;
                }
            }

            default -> {}
        }
        
        // Reset processing flag when idle
        if (phase == Phase.Idle) {
            isProcessing = false;
        }
    }
}
