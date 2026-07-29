package com.example.addon.modules;  // MUST be modules!

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
// Add this import at the top with other imports
import net.minecraft.block.ShulkerBoxBlock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

public class ItemFrameLoader extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgBurst = settings.createGroup("Burst Mode");
    private final SettingGroup sgAutoRefill = settings.createGroup("Auto Refill");
    private final SettingGroup sgFrameProtection = settings.createGroup("Frame Protection");
    private final SettingGroup sgHighlight = settings.createGroup("Highlight");
    private final SettingGroup sgChat = settings.createGroup("Chat");

    // General settings
    private final Setting<Integer> range = sgGeneral.add(new IntSetting.Builder()
        .name("range")
        .description("How far to scan for item frames")
        .defaultValue(5)
        .min(1)
        .max(10)
        .sliderMax(10)
        .build()
    );

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("rotate")
        .description("Rotate to face item frames when interacting")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> gameTickDelay = sgGeneral.add(new IntSetting.Builder()
        .name("game-tick-delay")
        .description("Delay between operations in GAME ticks (0 = no delay)")
        .defaultValue(0)
        .min(0)
        .max(10)
        .sliderMax(5)
        .build()
    );

    private final Setting<Boolean> safetyCheck = sgGeneral.add(new BoolSetting.Builder()
        .name("safety-check")
        .description("Extra validation to prevent frame breaking (recommended)")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> blockAttackPackets = sgGeneral.add(new BoolSetting.Builder()
        .name("block-attack-packets")
        .description("Block attack packets to prevent item frame breaking (interaction packets still work)")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> useInventory = sgGeneral.add(new BoolSetting.Builder()
        .name("use-inventory")
        .description("Use items from inventory (not just hotbar) when placing in frames")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> invScanDelay = sgGeneral.add(new IntSetting.Builder()
        .name("inventory-scan-delay")
        .description("Delay between inventory scans in ticks")
        .defaultValue(5)
        .min(1)
        .max(20)
        .sliderMax(10)
        .visible(() -> useInventory.get())
        .build()
    );

    // Burst Mode settings
    private final Setting<Mode> mode = sgBurst.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("How to handle item placement and removal")
        .defaultValue(Mode.RateLimited)
        .build()
    );

    private final Setting<Integer> burstDelay = sgBurst.add(new IntSetting.Builder()
        .name("burst-delay")
        .description("Delay between burst operations in game ticks (0 = no delay)")
        .defaultValue(0)
        .min(0)
        .max(20)
        .sliderMax(10)
        .visible(() -> mode.get() != Mode.SingleTick)
        .build()
    );

    private final Setting<Integer> operationsPerTick = sgBurst.add(new IntSetting.Builder()
        .name("operations-per-tick")
        .description("Maximum total operations (place + remove) per game tick. If set to 36, it will do up to 36 total actions per tick (mix of placing and removing)")
        .defaultValue(1)
        .min(1)
        .max(36)
        .sliderMax(36)
        .visible(() -> mode.get() == Mode.RateLimited)
        .build()
    );

    // Anti-Break settings
    private final Setting<Boolean> antiBreak = sgBurst.add(new BoolSetting.Builder()
        .name("anti-break")
        .description("Prevent frames from breaking at high speeds")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> safetyPause = sgBurst.add(new IntSetting.Builder()
        .name("safety-pause")
        .description("Pause every X cycles to prevent frame break (0 = disable)")
        .defaultValue(10)
        .min(0)
        .max(50)
        .sliderMax(50)
        .visible(() -> antiBreak.get())
        .build()
    );

    // Auto Refill settings
    private final Setting<Boolean> autoRefill = sgAutoRefill.add(new BoolSetting.Builder()
        .name("auto-refill")
        .description("Automatically refill hotbar from inventory when empty")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> refillPerTick = sgAutoRefill.add(new IntSetting.Builder()
        .name("refill-per-tick")
        .description("How many slots to refill per game tick")
        .defaultValue(1)
        .min(1)
        .max(36)
        .sliderMax(36)
        .visible(() -> autoRefill.get())
        .build()
    );

    private final Setting<Integer> refillDelay = sgAutoRefill.add(new IntSetting.Builder()
        .name("refill-delay")
        .description("Delay between refill operations in ticks (0 = no delay)")
        .defaultValue(0)
        .min(0)
        .max(10)
        .sliderMax(5)
        .visible(() -> autoRefill.get())
        .build()
    );

    private final Setting<RefillMode> refillMode = sgAutoRefill.add(new EnumSetting.Builder<RefillMode>()
        .name("refill-mode")
        .description("How to refill hotbar slots")
        .defaultValue(RefillMode.Sequential)
        .visible(() -> autoRefill.get())
        .build()
    );

    // Frame Protection settings
    private final Setting<Boolean> frameProtection = sgFrameProtection.add(new BoolSetting.Builder()
        .name("frame-protection")
        .description("Automatically detect and replace broken item frames")
        .defaultValue(true)
        .build()
    );


    private final Setting<Integer> frameCheckInterval = sgFrameProtection.add(new IntSetting.Builder()
        .name("check-interval")
        .description("How often to check for broken frames (in ticks)")
        .defaultValue(20)
        .min(1)
        .max(100)
        .sliderMax(50)
        .visible(() -> frameProtection.get())
        .build()
    );

    private final Setting<Integer> frameReplacePerTick = sgFrameProtection.add(new IntSetting.Builder()
        .name("replace-per-tick")
        .description("How many frames to replace per game tick")
        .defaultValue(1)
        .min(1)
        .max(5)
        .sliderMax(3)
        .visible(() -> frameProtection.get())
        .build()
    );

    private final Setting<Integer> frameReplaceDelay = sgFrameProtection.add(new IntSetting.Builder()
        .name("replace-delay")
        .description("Delay between frame replacements in ticks (0 = no delay)")
        .defaultValue(0)
        .min(0)
        .max(10)
        .sliderMax(5)
        .visible(() -> frameProtection.get())
        .build()
    );


    private final Setting<Boolean> autoRecordPositions = sgFrameProtection.add(new BoolSetting.Builder()
        .name("auto-record-positions")
        .description("Automatically record frame positions when first found")
        .defaultValue(true)
        .visible(() -> frameProtection.get())
        .build()
    );

    // Highlight settings
    private final Setting<Boolean> highlight = sgHighlight.add(new BoolSetting.Builder()
        .name("highlight")
        .description("Highlight frames that will be replaced")
        .defaultValue(true)
        .build()
    );

    private final Setting<SettingColor> highlightColor = sgHighlight.add(new ColorSetting.Builder()
        .name("highlight-color")
        .description("Color of the highlight")
        .defaultValue(new SettingColor(255, 0, 0, 75))
        .visible(() -> highlight.get())
        .build()
    );

    private final Setting<SettingColor> highlightBorder = sgHighlight.add(new ColorSetting.Builder()
        .name("highlight-border")
        .description("Border color of the highlight")
        .defaultValue(new SettingColor(255, 0, 0, 255))
        .visible(() -> highlight.get())
        .build()
    );

    private final Setting<ShapeMode> shapeMode = sgHighlight.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode")
        .description("How the shapes are rendered")
        .defaultValue(ShapeMode.Both)
        .visible(() -> highlight.get())
        .build()
    );

    // Chat settings
    private final Setting<Boolean> chatFeedback = sgChat.add(new BoolSetting.Builder()
        .name("chat-feedback")
        .description("Show messages in chat")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> infoOverlay = sgChat.add(new BoolSetting.Builder()
        .name("info-overlay")
        .description("Show info in module overlay")
        .defaultValue(true)
        .build()
    );

    private enum Mode {
        SingleTick("⚡ Single Tick - All in one"),
        SeparateTicks("↔️ Separate Ticks - Place then Remove"),
        RateLimited("⏱️ Rate Limited - Place and Remove per tick");

        private final String title;
        Mode(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    private enum State {
        SCANNING,
        PROCESSING,
        REFILLING,
        REPLACING_FRAMES,
        WAITING
    }

    private enum RefillMode {
        Sequential("Fill empty slots in order"),
        Smart("Fill slots with matching items");

        private final String title;
        RefillMode(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    // Class to store frame data with position and facing
    private static class FrameData {
        Direction facing;
        FrameData(BlockPos pos, Direction facing) {
            this.facing = facing;
        }
    }

    // Inventory management
    private static class InventoryItem {
        int slot;
        ItemStack stack;
        
        InventoryItem(int slot, ItemStack stack) {
            this.slot = slot;
            this.stack = stack;
        }
    }

    private State currentState = State.SCANNING;
    private List<ItemFrameEntity> emptyFrames = new ArrayList<>();
    private List<ItemFrameEntity> filledFrames = new ArrayList<>();
    private List<ItemFrameEntity> allFrames = new ArrayList<>();
    
    // Frame protection data
    private Map<BlockPos, FrameData> knownFramePositions = new HashMap<>();
    private List<BlockPos> framesToReplace = new ArrayList<>();
    private int frameCheckCounter = 0;
    private boolean positionsRecorded = false;
    
    private List<InventoryItem> availableItems = new ArrayList<>();
    private List<Integer> validHotbarSlots = new ArrayList<>();
    private int waitTicks = 0;
    private int placeIndex = 0;
    private int removeIndex = 0;
    private int replaceIndex = 0;
    private int invScanCounter = 0;
    private boolean singleTickModeActive = false;
    
    // Anti-break counters
    private int cycleCounter = 0;

    public ItemFrameLoader() {
        super(AddonTemplate.SERVER_6B6T, "item-frame-loader", "Item frame loader with frame protection and anti-break.");
    }

    @Override
    public void onActivate() {
        reset();
    }

    @Override
    public void onDeactivate() {
        reset();
    }

    private void reset() {
        currentState = State.SCANNING;
        emptyFrames.clear();
        filledFrames.clear();
        allFrames.clear();
        knownFramePositions.clear();
        framesToReplace.clear();
        availableItems.clear();
        validHotbarSlots.clear();
        waitTicks = 0;
        placeIndex = 0;
        removeIndex = 0;
        replaceIndex = 0;
        frameCheckCounter = 0;
        invScanCounter = 0;
        positionsRecorded = false;
        singleTickModeActive = false;
        cycleCounter = 0;
    }

    private void log(String message, Object... args) {
        if (chatFeedback.get()) {
            info(message, args);
        }
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;

        // Handle waiting between operations
        if (waitTicks > 0) {
            waitTicks--;
            return;
        }

        // Check for broken frames if protection is enabled
        if (frameProtection.get() && currentState != State.REPLACING_FRAMES) {
            frameCheckCounter++;
            if (frameCheckCounter >= frameCheckInterval.get()) {
                frameCheckCounter = 0;
                checkForBrokenFrames();
            }
        }

        // Scan inventory for items if enabled
        if (useInventory.get() && currentState != State.REFILLING) {
            invScanCounter++;
            if (invScanCounter >= invScanDelay.get()) {
                invScanCounter = 0;
                scanInventoryForItems();
            }
        }

        switch (currentState) {
            case SCANNING -> scanForFrames();
            case PROCESSING -> processFrames();
            case REFILLING -> performRefill();
            case REPLACING_FRAMES -> replaceBrokenFrames();
            case WAITING -> handleWaiting();
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!highlight.get() || framesToReplace.isEmpty() || mc.player == null) return;

        double playerX = mc.player.getX();
        double playerY = mc.player.getY();
        double playerZ = mc.player.getZ();
        Vec3d playerPos = new Vec3d(playerX, playerY, playerZ);

        for (BlockPos pos : framesToReplace) {
            if (pos.isWithinDistance(playerPos, range.get() + 5)) {
                event.renderer.box(
                    new Box(pos),
                    highlightColor.get(),
                    highlightBorder.get(),
                    shapeMode.get(),
                    0
                );
            }
        }
    }

    private void handleWaiting() {
        if (waitTicks <= 0) {
            currentState = State.SCANNING;
        }
    }

    private void scanInventoryForItems() {
        if (mc.player == null) return;
        
        availableItems.clear();
        
        // Scan entire inventory (including hotbar)
        for (int i = 0; i < mc.player.getInventory().size(); i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (!stack.isEmpty() && stack.getItem() != Items.ITEM_FRAME && stack.getItem() instanceof net.minecraft.item.BlockItem && ((net.minecraft.item.BlockItem) stack.getItem()).getBlock() instanceof ShulkerBoxBlock) {
                availableItems.add(new InventoryItem(i, stack));
            }
        }
        
        // Sort items by stack size (larger stacks first) to use them efficiently
        availableItems.sort((a, b) -> Integer.compare(b.stack.getCount(), a.stack.getCount()));
    }

    private void checkForBrokenFrames() {
        if (mc.world == null || knownFramePositions.isEmpty()) return;

        List<BlockPos> brokenPositions = new ArrayList<>();

        // Check each known frame position
        for (Map.Entry<BlockPos, FrameData> entry : knownFramePositions.entrySet()) {
            BlockPos pos = entry.getKey();
            
            // Look for item frame at this position
            List<ItemFrameEntity> framesAtPos = mc.world.getEntitiesByClass(
                ItemFrameEntity.class,
                new Box(pos),
                frame -> frame != null && frame.getBlockPos().equals(pos)
            );

            if (framesAtPos.isEmpty()) {
                // Frame is missing! Add to replacement list
                if (!framesToReplace.contains(pos)) {
                    brokenPositions.add(pos);
                    log("Detected broken frame at %s", pos.toShortString());
                }
            }
        }

        if (!brokenPositions.isEmpty()) {
            framesToReplace.addAll(brokenPositions);
            
            // If we have broken frames and we're not already replacing them, switch to replacement mode
            if (currentState != State.REPLACING_FRAMES && currentState != State.REFILLING) {
                log("Found %d broken frames, pausing operations to replace them", brokenPositions.size());
                currentState = State.REPLACING_FRAMES;
                waitTicks = 0;
                replaceIndex = 0;
            }
        }
    }

    private void scanForFrames() {
        if (mc.player == null || mc.world == null) return;

        // Clear previous lists
        emptyFrames.clear();
        filledFrames.clear();
        allFrames.clear();
        placeIndex = 0;
        removeIndex = 0;
        singleTickModeActive = false;

        // Get player position
        double playerX = mc.player.getX();
        double playerY = mc.player.getY();
        double playerZ = mc.player.getZ();

        // Scan for item frames within range
        Box searchBox = new Box(
            playerX - range.get(),
            playerY - range.get(),
            playerZ - range.get(),
            playerX + range.get(),
            playerY + range.get(),
            playerZ + range.get()
        );

        List<ItemFrameEntity> frames = mc.world.getEntitiesByClass(
            ItemFrameEntity.class,
            searchBox,
            frame -> frame != null && frame.isAlive() && 
                    Math.sqrt(frame.squaredDistanceTo(mc.player.getX(), mc.player.getY(), mc.player.getZ())) <= range.get()
        );

        if (frames.isEmpty()) {
            log("No item frames found within %d blocks", range.get());
            
            // If we have known frames but none are found, they might all be broken
            if (frameProtection.get() && !knownFramePositions.isEmpty()) {
                for (BlockPos pos : knownFramePositions.keySet()) {
                    if (!framesToReplace.contains(pos)) {
                        framesToReplace.add(pos);
                    }
                }
                
                if (!framesToReplace.isEmpty()) {
                    currentState = State.REPLACING_FRAMES;
                    waitTicks = 0;
                    log("No frames found, attempting to replace %d known frames", framesToReplace.size());
                    return;
                }
            }
            
            currentState = State.WAITING;
            waitTicks = 20;
            return;
        }

        // Sort frames by distance
        frames.sort(Comparator.comparingDouble(frame -> 
            frame.squaredDistanceTo(mc.player.getX(), mc.player.getY(), mc.player.getZ())));

        // Record frame positions if auto-record is enabled and we haven't recorded yet
        if (frameProtection.get() && autoRecordPositions.get() && !positionsRecorded && !frames.isEmpty()) {
            knownFramePositions.clear();
            for (ItemFrameEntity frame : frames) {
                BlockPos pos = frame.getBlockPos();
                Direction facing = frame.getHorizontalFacing();
                knownFramePositions.put(pos, new FrameData(pos, facing));
            }
            positionsRecorded = true;
            log("Recorded %d frame positions for protection", knownFramePositions.size());
        }

        // Categorize frames
        for (ItemFrameEntity frame : frames) {
            allFrames.add(frame);
            if (frame.getHeldItemStack().isEmpty()) {
                emptyFrames.add(frame);
            } else {
                filledFrames.add(frame);
            }
        }

        // Update valid hotbar slots and inventory items
        updateValidHotbarSlots();
        scanInventoryForItems();

        log("Found %d empty frames, %d filled frames", 
            emptyFrames.size(), filledFrames.size());

        // Check if we have broken frames to replace first
        if (!framesToReplace.isEmpty()) {
            currentState = State.REPLACING_FRAMES;
            waitTicks = 0;
            log("Starting frame replacement for %d broken frames", framesToReplace.size());
            return;
        }

        if (emptyFrames.isEmpty() && filledFrames.isEmpty()) {
            log("No frames to process");
            currentState = State.WAITING;
            waitTicks = 20;
            return;
        }

        // Check if we have items to place
        boolean hasItemsToPlace = !availableItems.isEmpty() || !validHotbarSlots.isEmpty();
        
        if (!emptyFrames.isEmpty() && !hasItemsToPlace) {
            if (autoRefill.get()) {
                currentState = State.REFILLING;
                waitTicks = 0;
                log("No items available, starting auto-refill...");
            } else {
                log("No items available to place in frames");
                currentState = State.WAITING;
                waitTicks = 20;
            }
        } else {
            currentState = State.PROCESSING;
            waitTicks = 0;
            log("Starting %s mode", mode.get().title);
        }
    }

    private void processFrames() {
        if (mc.player == null || mc.world == null) return;

        // Anti-break safety pause
        if (antiBreak.get() && safetyPause.get() > 0) {
            cycleCounter++;
            if (cycleCounter >= safetyPause.get()) {
                cycleCounter = 0;
                waitTicks = 2; // Short pause
                return;
            }
        }

        switch (mode.get()) {
            case SingleTick -> processSingleTick();
            case SeparateTicks -> processSeparateTicks();
            case RateLimited -> processRateLimited();
        }
    }

    private void processSingleTick() {
        if (singleTickModeActive) {
            singleTickModeActive = false;
            waitTicks = gameTickDelay.get();
            return;
        }

        int itemsRemoved = 0;
        int itemsPlaced = 0;

        // Remove ALL items from ALL filled frames
        if (!filledFrames.isEmpty()) {
            for (ItemFrameEntity frame : new ArrayList<>(filledFrames)) {
                if (validateFrameForRemove(frame)) {
                    attackFrame(frame);
                    itemsRemoved++;
                }
            }
            if (itemsRemoved > 0) log("Removed %d items", itemsRemoved);
        }

        // Place ALL items into ALL empty frames
        if (!emptyFrames.isEmpty()) {
            int itemsToPlace = Math.min(getAvailableItemCount(), emptyFrames.size());
            
            for (int i = 0; i < itemsToPlace; i++) {
                ItemFrameEntity frame = emptyFrames.get(i);
                
                if (validateFrame(frame)) {
                    if (getAndMoveItemToHand()) {
                        interactWithFrame(frame);
                        itemsPlaced++;
                    }
                }
            }
            if (itemsPlaced > 0) log("Placed %d items", itemsPlaced);
        }

        // Update frame states and available items
        updateFrameLists();
        scanInventoryForItems();

        // Check if we need to refill
        if (!emptyFrames.isEmpty() && getAvailableItemCount() == 0 && autoRefill.get()) {
            currentState = State.REFILLING;
            waitTicks = 0;
        } else {
            singleTickModeActive = true;
            waitTicks = 0;
        }
    }

    private void processSeparateTicks() {
        if (!filledFrames.isEmpty()) {
            int itemsRemoved = 0;
            Iterator<ItemFrameEntity> iterator = filledFrames.iterator();
            while (iterator.hasNext()) {
                ItemFrameEntity frame = iterator.next();
                if (validateFrameForRemove(frame)) {
                    attackFrame(frame);
                    itemsRemoved++;
                    iterator.remove();
                }
            }
            
            if (itemsRemoved > 0) log("Removed %d items", itemsRemoved);
            waitTicks = burstDelay.get();
            return;
        }
        
        if (!emptyFrames.isEmpty() && getAvailableItemCount() > 0) {
            int itemsPlaced = 0;
            int itemsToPlace = Math.min(getAvailableItemCount(), emptyFrames.size());
            
            for (int i = 0; i < itemsToPlace; i++) {
                ItemFrameEntity frame = emptyFrames.get(i);
                
                if (validateFrame(frame)) {
                    if (getAndMoveItemToHand()) {
                        interactWithFrame(frame);
                        itemsPlaced++;
                    }
                }
            }
            
            if (itemsPlaced > 0) log("Placed %d items", itemsPlaced);
            
            scanInventoryForItems();
            
            if (getAvailableItemCount() == 0 && autoRefill.get()) {
                currentState = State.REFILLING;
                waitTicks = 0;
            } else {
                waitTicks = burstDelay.get();
            }
        } else {
            currentState = State.SCANNING;
            waitTicks = 0;
        }
    }

    private void processRateLimited() {
        int operationsThisTick = 0;
        int maxOps = operationsPerTick.get(); // Maximum operations per tick total
        
        // Remove items first (up to maxOps)
        while (operationsThisTick < maxOps && removeIndex < filledFrames.size()) {
            ItemFrameEntity frame = filledFrames.get(removeIndex);
            if (validateFrameForRemove(frame)) {
                attackFrame(frame);
                operationsThisTick++;
                log("Removed item from frame at %s", frame.getBlockPos().toShortString());
            }
            removeIndex++;
            
            // Check if we've hit the max operations for this tick
            if (operationsThisTick >= maxOps) {
                break;
            }
        }
        
        // Then place items (if we haven't hit maxOps yet)
        while (operationsThisTick < maxOps && 
               placeIndex < emptyFrames.size() && 
               getAvailableItemCount() > 0) {
            
            ItemFrameEntity frame = emptyFrames.get(placeIndex);
            
            if (validateFrame(frame)) {
                if (getAndMoveItemToHand()) {
                    interactWithFrame(frame);
                    operationsThisTick++;
                    log("Placed item in frame at %s", frame.getBlockPos().toShortString());
                }
            }
            placeIndex++;
        }

        // Update frame lists after operations
        updateFrameLists();
        scanInventoryForItems();

        // Check if we've processed all frames or need to reset indices
        if (placeIndex >= emptyFrames.size() && removeIndex >= filledFrames.size()) {
            // All frames processed
            if (!emptyFrames.isEmpty() && getAvailableItemCount() == 0 && autoRefill.get()) {
                currentState = State.REFILLING;
                log("No items left, starting refill");
            } else {
                currentState = State.SCANNING;
                log("Completed cycle, rescanning frames");
            }
            waitTicks = gameTickDelay.get(); // Use game tick delay after completing cycle
            placeIndex = 0;
            removeIndex = 0;
        } else if (operationsThisTick > 0) {
            // Still have more frames to process, wait for next tick
            waitTicks = gameTickDelay.get();
        } else {
            // No operations performed this tick (no items or no frames), move to next tick
            waitTicks = gameTickDelay.get();
        }
    }

    private int getAvailableItemCount() {
        if (useInventory.get()) {
            return availableItems.size();
        } else {
            return validHotbarSlots.size();
        }
    }

    private boolean getAndMoveItemToHand() {
        if (useInventory.get()) {
            // Use items from inventory
            if (!availableItems.isEmpty()) {
                InventoryItem item = availableItems.get(0);
                
                // If item is not in hotbar, move it to hotbar first
                if (item.slot >= 9) {
                    // Find empty hotbar slot or use first slot
                    int targetSlot = 0;
                    for (int i = 0; i < 9; i++) {
                        if (mc.player.getInventory().getStack(i).isEmpty()) {
                            targetSlot = i;
                            break;
                        }
                    }
                    InvUtils.move().from(item.slot).to(targetSlot);
                    InvUtils.swap(targetSlot, true);
                } else {
                    // Item already in hotbar
                    InvUtils.swap(item.slot, true);
                }
                
                // Remove used item from available list
                availableItems.remove(0);
                return true;
            }
        } else {
            // Use only hotbar items
            if (!validHotbarSlots.isEmpty()) {
                int slot = validHotbarSlots.get(0);
                InvUtils.swap(slot, true);
                validHotbarSlots.remove(0);
                return true;
            }
        }
        return false;
    }

    private void updateFrameLists() {
        if (mc.world == null) return;
        
        Iterator<ItemFrameEntity> iterator = emptyFrames.iterator();
        while (iterator.hasNext()) {
            ItemFrameEntity frame = iterator.next();
            if (!frame.getHeldItemStack().isEmpty()) {
                filledFrames.add(frame);
                iterator.remove();
            }
        }

        iterator = filledFrames.iterator();
        while (iterator.hasNext()) {
            ItemFrameEntity frame = iterator.next();
            if (frame.getHeldItemStack().isEmpty()) {
                emptyFrames.add(frame);
                iterator.remove();
            }
        }
    }

    private void updateValidHotbarSlots() {
        validHotbarSlots.clear();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (!stack.isEmpty() && stack.getItem() != Items.ITEM_FRAME && stack.getItem() instanceof net.minecraft.item.BlockItem && ((net.minecraft.item.BlockItem) stack.getItem()).getBlock() instanceof ShulkerBoxBlock) {
                validHotbarSlots.add(i);
            }
        }
    }

    private boolean validateFrame(ItemFrameEntity frame) {
        if (!safetyCheck.get()) return true;
        
        return frame.getHeldItemStack().isEmpty() && 
               Math.sqrt(frame.squaredDistanceTo(mc.player.getX(), mc.player.getY(), mc.player.getZ())) <= range.get() &&
               frame.isAlive();
    }

    private boolean validateFrameForRemove(ItemFrameEntity frame) {
        if (!safetyCheck.get()) return true;
        
        return !frame.getHeldItemStack().isEmpty() && 
               Math.sqrt(frame.squaredDistanceTo(mc.player.getX(), mc.player.getY(), mc.player.getZ())) <= range.get() &&
               frame.isAlive();
    }

    private void performRefill() {
        if (mc.player == null || mc.world == null) return;

        int refilledThisTick = 0;

        for (int i = 0; i < 9 && refilledThisTick < refillPerTick.get(); i++) {
            if (mc.player.getInventory().getStack(i).isEmpty()) {
                int slotToFill = i;
                
                if (refillMode.get() == RefillMode.Smart) {
                    if (refillSlotSmart(slotToFill)) {
                        refilledThisTick++;
                    }
                } else {
                    if (refillSlotSequential(slotToFill)) {
                        refilledThisTick++;
                    }
                }
            }
        }

        if (refilledThisTick > 0) {
            log("Refilled %d hotbar slot(s)", refilledThisTick);
        }

        updateValidHotbarSlots();
        scanInventoryForItems();
        
        if (validHotbarSlots.isEmpty() && availableItems.isEmpty()) {
            if (isInventoryEmpty()) {
                log("Inventory is empty, cannot refill");
                
                // Check for broken frames while we're waiting
                if (frameProtection.get() && !knownFramePositions.isEmpty()) {
                    checkForBrokenFrames();
                }
                
                if (!framesToReplace.isEmpty()) {
                    currentState = State.REPLACING_FRAMES;
                    waitTicks = 0;
                } else {
                    currentState = State.WAITING;
                    waitTicks = 40;
                }
            } else {
                waitTicks = refillDelay.get();
            }
        } else {
            log("Hotbar refilled, resuming operations");
            currentState = State.PROCESSING;
            placeIndex = 0;
            removeIndex = 0;
            waitTicks = 0;
        }
    }

    private boolean refillSlotSequential(int slot) {
        for (int i = 9; i < mc.player.getInventory().size(); i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (!stack.isEmpty() && stack.getItem() != Items.ITEM_FRAME && stack.getItem() instanceof net.minecraft.item.BlockItem && ((net.minecraft.item.BlockItem) stack.getItem()).getBlock() instanceof ShulkerBoxBlock) {
                InvUtils.move().from(i).to(slot);
                return true;
            }
        }
        return false;
    }

    private boolean refillSlotSmart(int slot) {
        ItemStack currentStack = mc.player.getInventory().getStack(slot);
        
        if (!currentStack.isEmpty()) {
            for (int i = 9; i < mc.player.getInventory().size(); i++) {
                ItemStack stack = mc.player.getInventory().getStack(i);
                if (!stack.isEmpty() && stack.getItem() == currentStack.getItem() && 
                    stack.getItem() != Items.ITEM_FRAME) {
                    InvUtils.move().from(i).to(slot);
                    return true;
                }
            }
        } else {
            return refillSlotSequential(slot);
        }
        return false;
    }

    private boolean isInventoryEmpty() {
        for (int i = 9; i < mc.player.getInventory().size(); i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (!stack.isEmpty() && stack.getItem() != Items.ITEM_FRAME && stack.getItem() instanceof net.minecraft.item.BlockItem && ((net.minecraft.item.BlockItem) stack.getItem()).getBlock() instanceof ShulkerBoxBlock) {
                return false;
            }
        }
        return true;
    }

    private void replaceBrokenFrames() {
        if (mc.player == null || mc.world == null) return;

        // If no frames to replace, go back to scanning
        if (framesToReplace.isEmpty()) {
            log("No more frames to replace");
            currentState = State.SCANNING;
            waitTicks = 0;
            return;
        }

        int replacedThisTick = 0;

        while (replacedThisTick < frameReplacePerTick.get() && replaceIndex < framesToReplace.size()) {
            BlockPos targetPos = framesToReplace.get(replaceIndex);
            
            // Get facing direction from known data or default to north
            Direction facing = Direction.NORTH;
            FrameData data = knownFramePositions.get(targetPos);
            if (data != null) {
                facing = data.facing;
                log("Using recorded facing: %s for position %s", facing.asString(), targetPos.toShortString());
            } else {
                log("No recorded facing for %s, using NORTH", targetPos.toShortString());
            }

            // Check if there's already a frame here (maybe it was replaced manually)
            List<ItemFrameEntity> existingFrames = mc.world.getEntitiesByClass(
                ItemFrameEntity.class,
                new Box(targetPos),
                frame -> frame != null && frame.getBlockPos().equals(targetPos)
            );

            if (!existingFrames.isEmpty()) {
                // Frame already exists, remove from replacement list
                log("Frame already exists at %s, removing from replacement list", targetPos.toShortString());
                framesToReplace.remove(replaceIndex);
                continue;
            }

            // Get item frame from inventory
            int frameSlot = findItemFrameSlot();
            if (frameSlot == -1) {
                log("No item frames available to replace broken frames");
                currentState = State.WAITING;
                waitTicks = 40;
                return;
            }

            // Switch to frame slot
            InvUtils.swap(frameSlot, true);
            
            // Create final copies for lambda
            final BlockPos finalTargetPos = targetPos;
            final Direction finalFacing = facing;
            
            // Look at the position and right click
            if (rotate.get()) {
                // Calculate yaw/pitch to face the block
                Vec3d targetVec = new Vec3d(finalTargetPos.getX() + 0.5, finalTargetPos.getY() + 0.5, finalTargetPos.getZ() + 0.5);
                float yaw = (float) Rotations.getYaw(targetVec);
                float pitch = (float) Rotations.getPitch(targetVec);
                
                // Rotate and place
                Rotations.rotate(yaw, pitch, () -> {
                    // Create block hit result and place
                    BlockHitResult hitResult = new BlockHitResult(
                        new Vec3d(finalTargetPos.getX() + 0.5, finalTargetPos.getY() + 0.5, finalTargetPos.getZ() + 0.5),
                        finalFacing,
                        finalTargetPos,
                        false
                    );
                    mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hitResult);
                    log("Placed frame at %s facing %s", finalTargetPos.toShortString(), finalFacing.asString());
                });
            } else {
                // Place without rotating
                BlockHitResult hitResult = new BlockHitResult(
                    new Vec3d(finalTargetPos.getX() + 0.5, finalTargetPos.getY() + 0.5, finalTargetPos.getZ() + 0.5),
                    finalFacing,
                    finalTargetPos,
                    false
                );
                mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hitResult);
                log("Placed frame at %s facing %s", finalTargetPos.toShortString(), finalFacing.asString());
            }

            replacedThisTick++;
            replaceIndex++;
        }

        if (replacedThisTick > 0) {
            log("Replaced %d broken frames this tick", replacedThisTick);
        }

        // Remove successfully replaced frames from the list
        for (int i = 0; i < replaceIndex; i++) {
            if (!framesToReplace.isEmpty()) {
                framesToReplace.remove(0);
            }
        }
        replaceIndex = 0;

        // If we still have frames to replace, continue
        if (!framesToReplace.isEmpty()) {
            waitTicks = frameReplaceDelay.get();
        } else {
            log("All broken frames replaced, resuming normal operations");
            currentState = State.SCANNING;
            waitTicks = 0;
        }
    }

    private int findItemFrameSlot() {
        // Check hotbar first
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.getItem() == Items.ITEM_FRAME && stack.getCount() > 0) {
                return i;
            }
        }
        // Check inventory
        for (int i = 9; i < mc.player.getInventory().size(); i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.getItem() == Items.ITEM_FRAME && stack.getCount() > 0) {
                return i;
            }
        }
        return -1;
    }

    private void interactWithFrame(ItemFrameEntity frame) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;

        if (!frame.getHeldItemStack().isEmpty()) {
            return;
        }

        double frameX = frame.getX();
        double frameY = frame.getY();
        double frameZ = frame.getZ();
        
        Vec3d framePos = new Vec3d(frameX, frameY, frameZ);

        if (rotate.get()) {
            float yaw = (float) Rotations.getYaw(framePos);
            float pitch = (float) Rotations.getPitch(framePos);
            Rotations.rotate(yaw, pitch, 
                () -> sendInteractPacket(frame, true));
        } else {
            sendInteractPacket(frame, true);
        }
    }

    private void attackFrame(ItemFrameEntity frame) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;

        if (frame.getHeldItemStack().isEmpty()) {
            return;
        }

        // If block attack packets is enabled, don't send the attack packet
        if (blockAttackPackets.get()) {
            log("Blocked attack packet to prevent frame breaking");
            return;
        }

        double frameX = frame.getX();
        double frameY = frame.getY();
        double frameZ = frame.getZ();
        
        Vec3d framePos = new Vec3d(frameX, frameY, frameZ);

        if (rotate.get()) {
            float yaw = (float) Rotations.getYaw(framePos);
            float pitch = (float) Rotations.getPitch(framePos);
            Rotations.rotate(yaw, pitch, 
                () -> sendInteractPacket(frame, false));
        } else {
            sendInteractPacket(frame, false);
        }
    }

    private void sendInteractPacket(ItemFrameEntity frame, boolean interact) {
        if (mc.getNetworkHandler() == null) return;

        if (interact) {
            mc.getNetworkHandler().sendPacket(
                PlayerInteractEntityC2SPacket.interact(frame, false, Hand.MAIN_HAND)
            );
        } else {
            mc.getNetworkHandler().sendPacket(
                PlayerInteractEntityC2SPacket.attack(frame, false)
            );
        }
    }

    @Override
    public String getInfoString() {
        if (!infoOverlay.get()) return null;
        
        if (blockAttackPackets.get()) {
            return "🔒 Blocking Attacks";
        }
        
        if (frameProtection.get() && !framesToReplace.isEmpty()) {
            return String.format("🔧 %d", framesToReplace.size());
        }
        
        String modeIcon = switch (mode.get()) {
            case SingleTick -> "⚡";
            case SeparateTicks -> "↔️";
            case RateLimited -> "⏱️";
        };
        
        if (currentState == State.PROCESSING) {
            if (mode.get() == Mode.RateLimited) {
                return modeIcon + String.format(" %d/t", operationsPerTick.get());
            }
            return modeIcon + " Active";
        } else if (currentState == State.REFILLING) {
            return modeIcon + " Refill";
        } else if (currentState == State.REPLACING_FRAMES) {
            return modeIcon + " Repair";
        } else if (currentState == State.WAITING) {
            return modeIcon + " Wait";
        }
        return modeIcon + " Scan";
    }
}