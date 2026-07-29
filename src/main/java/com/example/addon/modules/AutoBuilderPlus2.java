package com.example.addon.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShulkerBoxBlock;
import com.example.addon.AddonTemplate;

import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.*;

public class AutoBuilderPlus2 extends Module {

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgShape = settings.createGroup("Shape");
    private final SettingGroup sgMalleable = settings.createGroup("Malleable Blocks");
    private final SettingGroup sgCheats = settings.createGroup("Cheats");
    private final SettingGroup sgRestock = settings.createGroup("Restock");

    // General Settings
    private final Setting<Block> block = sgGeneral.add(new BlockSetting.Builder()
        .name("block")
        .description("The block to place.")
        .defaultValue(Blocks.STONE)
        .build()
    );

    private final Setting<Integer> blocksPerTick = sgGeneral.add(new IntSetting.Builder()
        .name("blocks-per-tick")
        .description("How many blocks to place per tick.")
        .defaultValue(5)
        .min(1)
        .sliderMax(20)
        .build()
    );

    private final Setting<Double> placeRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("place-range")
        .description("Max distance to place a block.")
        .defaultValue(5.5)
        .min(1.0)
        .sliderMax(6.0)
        .build()
    );

    private final Setting<Integer> placeInterval = sgGeneral.add(new IntSetting.Builder()
        .name("place-interval")
        .description("Minimum ticks between placement passes.")
        .defaultValue(0)
        .min(0)
        .sliderMax(40)
        .build()
    );

    private final Setting<Boolean> replaceBlocks = sgGeneral.add(new BoolSetting.Builder()
        .name("replace-blocks")
        .description("Replace blocks that aren't the correct type or go missing.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> replaceDelay = sgGeneral.add(new IntSetting.Builder()
        .name("replace-delay")
        .description("Ticks to wait before checking if a placed block is still there.")
        .defaultValue(2)
        .min(1)
        .sliderMax(20)
        .build()
    );

    private final Setting<Integer> retryDelay = sgGeneral.add(new IntSetting.Builder()
        .name("retry-delay")
        .description("Ticks to wait before retrying failed placement.")
        .defaultValue(10)
        .min(1)
        .sliderMax(100)
        .build()
    );

    // Malleable block settings
    private final Setting<Boolean> malleableEnabled = sgMalleable.add(new BoolSetting.Builder()
        .name("malleable-enabled")
        .description("Use different blocks for different layers/outlines.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Block> primaryBlock = sgMalleable.add(new BlockSetting.Builder()
        .name("primary-block")
        .description("Block for the main fill.")
        .defaultValue(Blocks.DIRT)
        .visible(malleableEnabled::get)
        .build()
    );

    private final Setting<Block> outlineBlock = sgMalleable.add(new BlockSetting.Builder()
        .name("outline-block")
        .description("Block for the outline/border.")
        .defaultValue(Blocks.STONE)
        .visible(malleableEnabled::get)
        .build()
    );

    private final Setting<Block> secondaryBlock = sgMalleable.add(new BlockSetting.Builder()
        .name("secondary-block")
        .description("Block for inner ring/secondary layer.")
        .defaultValue(Blocks.COBBLESTONE)
        .visible(malleableEnabled::get)
        .build()
    );

    private final Setting<Block> coreBlock = sgMalleable.add(new BlockSetting.Builder()
        .name("core-block")
        .description("Block for the center/core.")
        .defaultValue(Blocks.DIAMOND_BLOCK)
        .visible(malleableEnabled::get)
        .build()
    );

    // Shape Settings
    private final Setting<BuildShape> shapeMode = sgShape.add(new EnumSetting.Builder<BuildShape>()
        .name("shape")
        .description("Shape to build.")
        .defaultValue(BuildShape.Circle)
        .build()
    );

    private final Setting<Integer> starPoints = sgShape.add(new IntSetting.Builder()
        .name("star-points")
        .description("Number of points for star shape.")
        .defaultValue(5)
        .min(3)
        .sliderMax(12)
        .visible(() -> shapeMode.get() == BuildShape.Star)
        .build()
    );

    private final Setting<Integer> polygonSides = sgShape.add(new IntSetting.Builder()
        .name("polygon-sides")
        .description("Number of sides for polygon shape.")
        .defaultValue(6)
        .min(3)
        .sliderMax(12)
        .visible(() -> shapeMode.get() == BuildShape.Polygon)
        .build()
    );

    private final Setting<Integer> radius = sgShape.add(new IntSetting.Builder()
        .name("radius")
        .description("Radius of the shape.")
        .defaultValue(50)
        .min(1)
        .sliderMax(500)
        .build()
    );

    private final Setting<Integer> innerRadius = sgShape.add(new IntSetting.Builder()
        .name("inner-radius")
        .description("Inner radius for ring/hollow shapes.")
        .defaultValue(40)
        .min(0)
        .sliderMax(499)
        .visible(() -> shapeMode.get() == BuildShape.Ring)
        .build()
    );

    private final Setting<Integer> width = sgShape.add(new IntSetting.Builder()
        .name("width")
        .description("Width of the shape (for rectangle/line).")
        .defaultValue(10)
        .min(1)
        .sliderMax(100)
        .visible(() -> shapeMode.get() == BuildShape.Rectangle || shapeMode.get() == BuildShape.Line)
        .build()
    );

    private final Setting<Integer> length = sgShape.add(new IntSetting.Builder()
        .name("length")
        .description("Length of the shape (for rectangle).")
        .defaultValue(20)
        .min(1)
        .sliderMax(200)
        .visible(() -> shapeMode.get() == BuildShape.Rectangle)
        .build()
    );

    private final Setting<Integer> buildHeight = sgShape.add(new IntSetting.Builder()
        .name("height")
        .description("Number of layers tall.")
        .defaultValue(1)
        .min(1)
        .sliderMax(20)
        .build()
    );

    private final Setting<Boolean> hollow = sgShape.add(new BoolSetting.Builder()
        .name("hollow")
        .description("Only build the outer ring/edge.")
        .defaultValue(false)
        .build()
    );

    // Cheats Settings
    private final Setting<Boolean> airPlace = sgCheats.add(new BoolSetting.Builder()
        .name("air-place")
        .description("Place blocks without an adjacent solid face.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> flight = sgCheats.add(new BoolSetting.Builder()
        .name("flight")
        .description("Enable flight while the module is active.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Double> flightSpeed = sgCheats.add(new DoubleSetting.Builder()
        .name("flight-speed")
        .description("Flight speed while building.")
        .defaultValue(4.5)
        .min(0.1)
        .sliderMax(10.0)
        .visible(flight::get)
        .build()
    );

    private final Setting<Boolean> autopilot = sgCheats.add(new BoolSetting.Builder()
        .name("autopilot")
        .description("Automatically fly to each block before placing.")
        .defaultValue(true)
        .visible(flight::get)
        .build()
    );

    private final Setting<Double> verticalOffset = sgCheats.add(new DoubleSetting.Builder()
        .name("vertical-offset")
        .description("How many blocks above the target to hover.")
        .defaultValue(0.5)
        .min(0.0)
        .sliderMax(3.0)
        .visible(flight::get)
        .build()
    );

    private final Setting<Boolean> ignoreUnloadedChunks = sgCheats.add(new BoolSetting.Builder()
        .name("ignore-unloaded-chunks")
        .description("Attempt to place blocks in unloaded chunks by tricking the script.")
        .defaultValue(true)
        .build()
    );

    // Restock Settings
    private final Setting<Boolean> shulkerRestock = sgRestock.add(new BoolSetting.Builder()
        .name("restock-enabled")
        .description("Use shulkers to restock blocks when running out.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> restockMinCount = sgRestock.add(new IntSetting.Builder()
        .name("min-count")
        .description("If block count falls below this, auto-restock starts.")
        .defaultValue(0)
        .min(0)
        .sliderRange(0, 256)
        .build()
    );

    private final Setting<Integer> shulkerGrabCount = sgRestock.add(new IntSetting.Builder()
        .name("shulker-grab-count")
        .description("How many shulker boxes to grab when restocking.")
        .defaultValue(4)
        .min(1)
        .sliderRange(1, 27)
        .visible(shulkerRestock::get)
        .build()
    );

    private final Setting<Integer> shulkerPlaceDown = sgRestock.add(new IntSetting.Builder()
        .name("shulker-place-down")
        .description("How many blocks below you to place the shulker.")
        .defaultValue(2)
        .min(1)
        .sliderRange(1, 6)
        .build()
    );

    private final Setting<Boolean> chestRestock = sgRestock.add(new BoolSetting.Builder()
        .name("chest-restock")
        .description("Fly to a chest to grab more shulkers.")
        .defaultValue(true)
        .visible(shulkerRestock::get)
        .build()
    );

    private final Setting<Integer> chestX = sgRestock.add(new IntSetting.Builder()
        .name("chest-x")
        .description("X coordinate of the restock chest.")
        .defaultValue(0)
        .sliderRange(-1000, 1000)
        .visible(() -> shulkerRestock.get() && chestRestock.get())
        .build()
    );

    private final Setting<Integer> chestY = sgRestock.add(new IntSetting.Builder()
        .name("chest-y")
        .description("Y coordinate of the restock chest.")
        .defaultValue(319)
        .sliderMin(-64)
        .sliderMax(320)
        .visible(() -> shulkerRestock.get() && chestRestock.get())
        .build()
    );

    private final Setting<Integer> chestZ = sgRestock.add(new IntSetting.Builder()
        .name("chest-z")
        .description("Z coordinate of the restock chest.")
        .defaultValue(0)
        .sliderRange(-1000, 1000)
        .visible(() -> shulkerRestock.get() && chestRestock.get())
        .build()
    );

    private final Setting<Double> restockFlightSpeed = sgRestock.add(new DoubleSetting.Builder()
        .name("restock-flight-speed")
        .description("Flight speed while traveling during restock.")
        .defaultValue(6.0)
        .min(0.1)
        .sliderMax(10.0)
        .visible(() -> shulkerRestock.get() && chestRestock.get() && flight.get())
        .build()
    );

    private final Setting<Boolean> restockRotate = sgRestock.add(new BoolSetting.Builder()
        .name("rotate")
        .description("Rotate when placing/opening containers.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Integer> returnHeight = sgRestock.add(new IntSetting.Builder()
        .name("return-height")
        .description("Height to fly up to when returning from chest (set to 340 to go above build limit).")
        .defaultValue(340)
        .min(1)
        .sliderMax(350)
        .visible(shulkerRestock::get)
        .build()
    );

    // Queue and tracking variables
    private final List<BlockPos> buildQueue = new ArrayList<>();
    private final Map<BlockPos, Block> blockTypeMap = new HashMap<>();
    private BlockPos lastRestockPos = null;
    private boolean built = false;
    private int placeIntervalTimer = 0;
    private long lifetimePlaced = 0L;
    private int warnCooldown = 0;
    private final Map<BlockPos, Integer> pendingPlacements = new HashMap<>();
    private final Map<BlockPos, Integer> failedPlacements = new HashMap<>();
    private final Map<BlockPos, Integer> placedBlocks = new HashMap<>();
    private final Map<BlockPos, Integer> blocksToReplace = new HashMap<>();
    
    // Timer variables
    private int scanTimer = 0;
    private int queueInfoTimer = 0;
    private int rescanTimer = 0;
    private static final int SCAN_INTERVAL_TICKS = 20;
    private static final int QUEUE_INFO_INTERVAL_TICKS = 20;
    private static final int RESCAN_INTERVAL_TICKS = 40;
    
    private int queueRefreshTimer = 0;
    private static final int QUEUE_REFRESH_INTERVAL_TICKS = 20 * 60;

    // Post-restock delay
    private boolean justRestocked = false;
    private int justRestockedTimer = 0;
    private static final int JUST_RESTOCKED_DELAY = 40;

    // Search for blocks
    private boolean isSearchingForBlocks = false;
    private int searchTimer = 0;
    private BlockPos searchTarget = null;
    private static final int SEARCH_DURATION = 100;
    
    // Circle center
    private int centerX = 0;
    private int centerZ = 0;

    // Restock variables
    private enum RestockPhase {
        Idle, FindShulker, Place, WaitPlace, WaitOpen, TakeAll, Close, 
        FlyToChestWaypoint, OpenChest, TakeShulkers, FlyBackFromChest
    }
    
    private boolean isRestarting = false;
    private int restartTimer = 0;
    private static final int RESTART_DELAY_TICKS = 20;
    private RestockPhase restockPhase = RestockPhase.Idle;
    private int restockWaitTimer = 0;
    private int shulkerInvSlot = -1;
    private int shulkerHotbarSlot = -1;
    private BlockPos placedPos = null;
    private boolean isRestockProcessing = false;
    private boolean isDescendingToChest = false;
    private int chestTakeWait = 0;
    private int openRetries = 0;
    private int placeDelayTimer = 4;
    private BlockPos originalPosition = null;
    private BlockPos waypointPos = null;
    private BlockPos chestPos = null;
    private boolean hasReachedWaypoint = false;
    private boolean hasReachedChestWaypoint = false;
    
    // Constants
    private static final int BLOCK_CONFIRM_TICKS = 40;
    private static final int RESTOCK_TIMEOUT = 600;
    private static final int WARN_COOLDOWN_TICKS = 20;
    private static final int PENDING_PLACEMENT_RETRY_TICKS = 6;
    private static final int RENDER_DISTANCE = 256;
    private static final int SCREEN_SETTLE_TICKS = 4;
    private static final int SCREEN_OPEN_TIMEOUT = 40;
    private static final int OPEN_RETRIES_MAX = 3;

    public AutoBuilderPlus2() {
        super(AddonTemplate.BUILDER, "auto-builder-plus2",
            "Builds circles, squares, stars, polygons, and more - with malleable block support.");
    }

    @Override
    public void onActivate() {
        rebuildQueue();
        built = false;
        placeIntervalTimer = 0;
        warnCooldown = 0;
        pendingPlacements.clear();
        failedPlacements.clear();
        placedBlocks.clear();
        blocksToReplace.clear();
        blockTypeMap.clear();
        lastRestockPos = null;
        scanTimer = 0;
        queueInfoTimer = 0;
        rescanTimer = 0;
        queueRefreshTimer = 0;
        waypointPos = null;
        originalPosition = null;
        chestPos = null;
        hasReachedWaypoint = false;
        justRestocked = false;
        justRestockedTimer = 0;
        isSearchingForBlocks = false;
        searchTimer = 0;
        searchTarget = null;

        restockPhase = RestockPhase.Idle;
        restockWaitTimer = 0;
        shulkerInvSlot = -1;
        shulkerHotbarSlot = -1;
        placedPos = null;
        isRestockProcessing = false;
        chestTakeWait = 0;
        openRetries = 0;

        if (flight.get() && mc.player != null) {
            mc.player.getAbilities().allowFlying = true;
            mc.player.getAbilities().flying = true;
            mc.player.sendAbilitiesUpdate();
        }
        
        info("§a[AutoBuilder+] §fActivated! Shape: " + shapeMode.get() + " | Malleable: " + malleableEnabled.get());
        showQueueInfo();
    }

    @Override
    public void onDeactivate() {
        buildQueue.clear();
        blockTypeMap.clear();
        built = false;
        pendingPlacements.clear();
        failedPlacements.clear();
        placedBlocks.clear();
        blocksToReplace.clear();
        
        isRestarting = false;
        restartTimer = 0;

        try {
            if (mc.player != null) {
                mc.player.setVelocity(Vec3d.ZERO);
                if (!mc.player.getAbilities().creativeMode) {
                    mc.player.getAbilities().allowFlying = false;
                    mc.player.getAbilities().flying = false;
                    mc.player.sendAbilitiesUpdate();
                }
            }
        } catch (Throwable ignored) {
        }
        
        info("§c[AutoBuilder+] §fDeactivated! Total blocks placed: §e" + lifetimePlaced);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        
        if (isRestarting) {
            handleRestart();
            return;
        }
        
        if (justRestocked) {
            justRestockedTimer++;
            if (justRestockedTimer >= JUST_RESTOCKED_DELAY) {
                justRestocked = false;
                justRestockedTimer = 0;
                info("§a[AutoBuilder+] §fPost-restock delay finished, resuming normal operation");
                fullRescan();
            }
            return;
        }

        if (isRestockProcessing) {
            handleRestockPhase();
            return;
        }

        if (flight.get()) {
            mc.player.getAbilities().allowFlying = true;
            mc.player.getAbilities().flying = true;
            if (flightSpeed.get() > 0) {
                mc.player.getAbilities().setFlySpeed(flightSpeed.get().floatValue() / 10f);
                mc.player.sendAbilitiesUpdate();
            }
        }

        if (flight.get() && autopilot.get() && !isRestockProcessing && !isSearchingForBlocks) {
            BlockPos nextTarget = getClosestBlockToPlace();
            if (nextTarget != null) {
                flyToBlock(nextTarget);
            }
        }

        if (built) return;

        queueInfoTimer++;
        if (queueInfoTimer >= QUEUE_INFO_INTERVAL_TICKS) {
            queueInfoTimer = 0;
            showQueueInfo();
        }

        rescanTimer++;
        if (rescanTimer >= RESCAN_INTERVAL_TICKS) {
            rescanTimer = 0;
            fullRescan();
        }

        scanTimer++;
        if (scanTimer >= SCAN_INTERVAL_TICKS) {
            scanTimer = 0;
            scanForMissingBlocks();
        }
        
        queueRefreshTimer++;
        if (queueRefreshTimer >= QUEUE_REFRESH_INTERVAL_TICKS) {
            queueRefreshTimer = 0;
            rebuildQueue();
        }

        // Track placed blocks
        List<BlockPos> toRemove = new ArrayList<>();
        for (Map.Entry<BlockPos, Integer> entry : placedBlocks.entrySet()) {
            BlockPos pos = entry.getKey();
            int ticksRemaining = entry.getValue();
            
            if (ticksRemaining <= 0) {
                Block targetBlock = getCurrentBlockForPos(pos);
                if (mc.world.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                    BlockState state = mc.world.getBlockState(pos);
                    if (state.isAir() || state.getBlock() != targetBlock) {
                        if (!blocksToReplace.containsKey(pos) && !buildQueue.contains(pos)) {
                            blocksToReplace.put(pos, 1);
                            info("§e[AutoBuilder+] §fBlock at §6" + pos.getX() + "," + pos.getY() + "," + pos.getZ() + " §fneeds replacement");
                        }
                    }
                }
                toRemove.add(pos);
            } else {
                entry.setValue(ticksRemaining - 1);
            }
        }
        for (BlockPos pos : toRemove) {
            placedBlocks.remove(pos);
        }

        // Check restock condition
        if (shulkerRestock.get() && restockPhase == RestockPhase.Idle && !isRestockProcessing) {
            BlockPos testPos = getClosestBlockToPlace();
            if (testPos != null) {
                Block testBlock = getCurrentBlockForPos(testPos);
                int looseCount = countLooseBlocks(testBlock);
                if (looseCount <= restockMinCount.get()) {
                    info("§e[AutoBuilder+] §fLow on blocks, starting restock...");
                    lastRestockPos = getClosestBlockToPlace();
                    beginRestock();
                    return;
                }
            }
        }

        if (placeIntervalTimer > 0) {
            placeIntervalTimer--;
            return;
        }

        BlockPos nextBlock = getClosestBlockToPlace();
        if (nextBlock == null) {
            checkBuildComplete();
            return;
        }

        Block targetBlock = getCurrentBlockForPos(nextBlock);
        
        if (!mc.world.getChunkManager().isChunkLoaded(nextBlock.getX() >> 4, nextBlock.getZ() >> 4)) {
            return;
        }

        BlockState stateAtTarget = mc.world.getBlockState(nextBlock);
        if (stateAtTarget.getBlock() == targetBlock) {
            buildQueue.remove(nextBlock);
            blockTypeMap.remove(nextBlock);
            info("§a[AutoBuilder+] §fBlock at §6" + nextBlock.getX() + "," + nextBlock.getY() + "," + nextBlock.getZ() + " §falready has correct block, skipping...");
            return;
        }
        
        if (replaceBlocks.get() && !stateAtTarget.isAir() && stateAtTarget.getBlock() != targetBlock) {
            Vec3d playerEye = mc.player.getEyePos();
            if (playerEye.distanceTo(Vec3d.ofCenter(nextBlock)) <= placeRange.get()) {
                mc.interactionManager.attackBlock(nextBlock, Direction.UP);
                info("§e[AutoBuilder+] §fMining wrong block at §6" + nextBlock.getX() + "," + nextBlock.getY() + "," + nextBlock.getZ());
                return;
            }
        }

        FindItemResult item = InvUtils.findInHotbar(
            s -> s.getItem() instanceof BlockItem bi && bi.getBlock() == targetBlock
        );

        if (!item.found()) {
            item = InvUtils.find(s -> s.getItem() instanceof BlockItem bi && bi.getBlock() == targetBlock);
            if (!item.found()) {
                if (shulkerRestock.get() && !isRestockProcessing) {
                    info("§e[AutoBuilder+] §fOut of " + targetBlock.getName().getString() + ", starting restock...");
                    lastRestockPos = getClosestBlockToPlace();
                    beginRestock();
                    return;
                }
                if (warnCooldown <= 0) {
                    warning("Out of " + targetBlock.getName().getString() + "!");
                    warnCooldown = WARN_COOLDOWN_TICKS;
                }
                return;
            }
            InvUtils.move().from(item.slot()).toHotbar(mc.player.getInventory().getSelectedSlot());
            return;
        }

        pendingPlacements.entrySet().removeIf(entry -> {
            if (!mc.world.getBlockState(entry.getKey()).isAir()) return true;
            return entry.getValue() - 1 <= 0;
        });

        Vec3d playerEye = mc.player.getEyePos();
        List<BlockPos> inRange = new ArrayList<>();
        
        for (BlockPos pos : buildQueue) {
            if (!mc.world.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                continue;
            }
            
            BlockState state = mc.world.getBlockState(pos);
            Block expectedBlock = getCurrentBlockForPos(pos);
            
            if (state.getBlock() == expectedBlock) {
                continue;
            }
            
            if (!state.isAir() && (!replaceBlocks.get())) {
                continue;
            }
            
            if (pendingPlacements.containsKey(pos)) continue;
            
            if (playerEye.distanceTo(Vec3d.ofCenter(pos)) <= placeRange.get()) {
                inRange.add(pos);
            }
        }

        if (inRange.isEmpty()) return;

        inRange.sort(Comparator.comparingDouble(pos -> playerEye.distanceTo(Vec3d.ofCenter(pos))));

        InvUtils.swap(item.slot(), true);
        int placed = 0;
        
        for (BlockPos pos : inRange) {
            if (placed >= blocksPerTick.get()) break;

            Block expectedBlock = getCurrentBlockForPos(pos);
            
            if (mc.world.getBlockState(pos).getBlock() == expectedBlock) {
                buildQueue.remove(pos);
                blockTypeMap.remove(pos);
                info("§a[AutoBuilder+] §fBlock at §6" + pos.getX() + "," + pos.getY() + "," + pos.getZ() + " §fwas already placed, removing from queue");
                continue;
            }

            boolean success;
            if (airPlace.get()) {
                sendAirPlace(pos);
                pendingPlacements.put(pos, PENDING_PLACEMENT_RETRY_TICKS);
                placedBlocks.put(pos, replaceDelay.get());
                success = true;
                placed++;
                lifetimePlaced++;
                buildQueue.remove(pos);
                blockTypeMap.remove(pos);
                lastRestockPos = pos;
                info("§a[AutoBuilder+] §fPlaced " + expectedBlock.getName().getString() + " at §6" + pos.getX() + "," + pos.getY() + "," + pos.getZ() + " §f- §e" + buildQueue.size() + " §fblocks remaining");
            } else {
                success = BlockUtils.place(pos, item, true, 50, false, false, false);
                if (success) {
                    pendingPlacements.put(pos, PENDING_PLACEMENT_RETRY_TICKS);
                    placedBlocks.put(pos, replaceDelay.get());
                    placed++;
                    lifetimePlaced++;
                    buildQueue.remove(pos);
                    blockTypeMap.remove(pos);
                    lastRestockPos = pos;
                    info("§a[AutoBuilder+] §fPlaced " + expectedBlock.getName().getString() + " at §6" + pos.getX() + "," + pos.getY() + "," + pos.getZ() + " §f- §e" + buildQueue.size() + " §fblocks remaining");
                }
            }
            
            if (!success) {
                info("§c[AutoBuilder+] §fPlacement FAILED at §6" + pos.getX() + "," + pos.getY() + "," + pos.getZ() + " §f- keeping in queue for retry");
            }
        }

        if (placed > 0) placeIntervalTimer = placeInterval.get();
        InvUtils.swapBack();
    }
    
    private void fullRescan() {
        if (!replaceBlocks.get()) return;
        if (mc.player == null || mc.world == null) return;
        if (buildQueue.isEmpty()) return;
        
        int foundMissing = 0;
        int foundWrong = 0;
        
        for (BlockPos pos : buildQueue) {
            if (!mc.world.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                continue;
            }
            
            BlockState state = mc.world.getBlockState(pos);
            Block expectedBlock = getCurrentBlockForPos(pos);
            
            if (state.isAir()) {
                if (!blocksToReplace.containsKey(pos)) {
                    blocksToReplace.put(pos, 1);
                    foundMissing++;
                }
            } else if (state.getBlock() != expectedBlock && state.getBlock() != Blocks.AIR) {
                if (!blocksToReplace.containsKey(pos)) {
                    blocksToReplace.put(pos, 1);
                    foundWrong++;
                }
            }
        }
        
        if (foundMissing > 0 || foundWrong > 0) {
            info("§e[AutoBuilder+] §fRescan found §6" + foundMissing + " §fmissing blocks and §6" + foundWrong + " §fwrong blocks to replace");
        }
    }
    
    private void showQueueInfo() {
        if (mc.player == null) return;
        
        int remainingBlocks = buildQueue.size();
        int placedCount = placedBlocks.size();
        int pendingCount = pendingPlacements.size();
        int replaceCount = blocksToReplace.size();
        
        info("§b[Queue Status] §fRemaining: §e" + remainingBlocks + 
             " §f| Placed: §a" + placedCount + 
             " §f| Pending: §6" + pendingCount + 
             " §f| Replace: §c" + replaceCount);
    }
    
    private void scanForMissingBlocks() {
        if (!replaceBlocks.get()) return;
        if (mc.player == null || mc.world == null) return;
        
        int addedCount = 0;
        Vec3d playerPos = mc.player.getEyePos();
        List<BlockPos> toAdd = new ArrayList<>();
        
        for (BlockPos pos : buildQueue) {
            if (blocksToReplace.containsKey(pos)) continue;
            if (playerPos.distanceTo(Vec3d.ofCenter(pos)) > placeRange.get() + 10) continue;
            
            if (!mc.world.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                continue;
            }
            
            BlockState state = mc.world.getBlockState(pos);
            Block expectedBlock = getCurrentBlockForPos(pos);
            
            if (state.isAir()) {
                toAdd.add(pos);
                addedCount++;
            } else if (state.getBlock() != expectedBlock) {
                toAdd.add(pos);
                addedCount++;
            }
        }
        
        for (BlockPos pos : toAdd) {
            if (!blocksToReplace.containsKey(pos)) {
                blocksToReplace.put(pos, 1);
            }
        }
        
        if (addedCount > 0) {
            info("§e[AutoBuilder+] §fFound §6" + addedCount + " §fmissing blocks that need replacement");
        }
    }

    private BlockPos getClosestBlockToPlace() {
        if (buildQueue.isEmpty() || mc.player == null) return null;

        Vec3d playerPos = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        BlockPos closest = null;
        double closestDist = Double.MAX_VALUE;
        boolean foundAnyInRenderDistance = false;

        for (BlockPos pos : buildQueue) {
            boolean isChunkLoaded = mc.world.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4);
            
            if (!isChunkLoaded && !ignoreUnloadedChunks.get()) {
                continue;
            }
            
            BlockState state;
            try {
                state = mc.world.getBlockState(pos);
            } catch (Exception e) {
                continue;
            }
            
            Block expectedBlock = getCurrentBlockForPos(pos);
            boolean canPlace = state.isAir() || (replaceBlocks.get() && state.getBlock() != expectedBlock);
            
            if (canPlace) {
                foundAnyInRenderDistance = true;
                double dist = playerPos.distanceTo(Vec3d.ofCenter(pos));
                if (dist < closestDist) {
                    closestDist = dist;
                    closest = pos;
                }
            }
        }
        
        if (closest != null) {
            isSearchingForBlocks = false;
            searchTimer = 0;
            searchTarget = null;
            return closest;
        }
        
        if (!isSearchingForBlocks) {
            isSearchingForBlocks = true;
            searchTimer = 0;
            searchTarget = getRandomPositionInsideShape();
            info("§e[AutoBuilder+] §fNo blocks within loaded area. Flying to random position...");
            return null;
        }
        
        searchTimer++;
        
        if (searchTarget == null || searchTimer > SEARCH_DURATION) {
            searchTarget = getRandomPositionInsideShape();
            searchTimer = 0;
            info("§e[AutoBuilder+] §fSearching at §6" + searchTarget.getX() + "," + searchTarget.getY() + "," + searchTarget.getZ());
        }
        
        if (searchTarget != null && flight.get() && autopilot.get()) {
            flyToBlock(searchTarget);
            
            Vec3d current = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
            Vec3d targetPoint = Vec3d.ofCenter(searchTarget).add(0, verticalOffset.get(), 0);
            
            if (current.distanceTo(targetPoint) < 5.0) {
                BlockPos nearbyBlock = findNearbyBlockToPlace(searchTarget);
                if (nearbyBlock != null) {
                    isSearchingForBlocks = false;
                    searchTimer = 0;
                    searchTarget = null;
                    info("§a[AutoBuilder+] §fFound block to place at §6" + nearbyBlock.getX() + "," + nearbyBlock.getY() + "," + nearbyBlock.getZ());
                    return nearbyBlock;
                }
                searchTarget = getRandomPositionInsideShape();
                searchTimer = 0;
            }
        }
        
        return null;
    }

    private BlockPos getRandomPositionInsideShape() {
        if (mc.player == null) return null;
        
        Random random = new Random();
        int centerX = (int) mc.player.getX();
        int centerZ = (int) mc.player.getZ();
        int r = radius.get();
        
        int minY = 319;
        int maxY = 319 + buildHeight.get() - 1;
        
        for (int attempt = 0; attempt < 30; attempt++) {
            double angle = random.nextDouble() * 2 * Math.PI;
            double distance = Math.sqrt(random.nextDouble()) * r;
            
            int x = centerX + (int)(Math.cos(angle) * distance);
            int z = centerZ + (int)(Math.sin(angle) * distance);
            int y = minY + random.nextInt(maxY - minY + 1);
            
            BlockPos candidate = new BlockPos(x, y, z);
            
            if (buildQueue.contains(candidate)) {
                BlockState state = mc.world.getBlockState(candidate);
                Block expectedBlock = getCurrentBlockForPos(candidate);
                if (state.isAir() || (replaceBlocks.get() && state.getBlock() != expectedBlock)) {
                    return candidate;
                }
            }
        }
        
        double angle = random.nextDouble() * 2 * Math.PI;
        double distance = Math.sqrt(random.nextDouble()) * r;
        int x = centerX + (int)(Math.cos(angle) * distance);
        int z = centerZ + (int)(Math.sin(angle) * distance);
        int y = minY + random.nextInt(maxY - minY + 1);
        
        return new BlockPos(x, y, z);
    }

    private BlockPos findNearbyBlockToPlace(BlockPos center) {
        if (mc.player == null) return null;
        
        int range = 5;
        BlockPos closest = null;
        double closestDist = Double.MAX_VALUE;
        Vec3d playerPos = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        
        for (int dx = -range; dx <= range; dx++) {
            for (int dy = -range; dy <= range; dy++) {
                for (int dz = -range; dz <= range; dz++) {
                    BlockPos checkPos = center.add(dx, dy, dz);
                    
                    if (!buildQueue.contains(checkPos)) continue;
                    
                    if (!mc.world.getChunkManager().isChunkLoaded(checkPos.getX() >> 4, checkPos.getZ() >> 4)) {
                        continue;
                    }
                    
                    BlockState state = mc.world.getBlockState(checkPos);
                    Block expectedBlock = getCurrentBlockForPos(checkPos);
                    
                    if (state.isAir() || (replaceBlocks.get() && state.getBlock() != expectedBlock)) {
                        double dist = playerPos.distanceTo(Vec3d.ofCenter(checkPos));
                        if (dist < closestDist && dist <= placeRange.get() + 5) {
                            closestDist = dist;
                            closest = checkPos;
                        }
                    }
                }
            }
        }
        
        return closest;
    }

    private boolean isBlockWithinRenderDistance(BlockPos pos) {
        if (mc.player == null) return false;
        double dx = pos.getX() - mc.player.getX();
        double dz = pos.getZ() - mc.player.getZ();
        return Math.sqrt(dx * dx + dz * dz) <= RENDER_DISTANCE;
    }

    private void flyToBlock(BlockPos target) {
        Vec3d current = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        Vec3d targetPoint = Vec3d.ofCenter(target).add(0, verticalOffset.get(), 0);
        Vec3d delta = targetPoint.subtract(current);
        double dist = delta.length();

        if (dist < 0.35) {
            mc.player.setVelocity(Vec3d.ZERO);
            return;
        }

        double speed = flightSpeed.get();
        if (dist < 1.5) speed = speed * (dist / 1.5);

        Vec3d vel = delta.normalize().multiply(Math.min(speed, dist));
        mc.player.setVelocity(vel.x, vel.y, vel.z);
    }

    private void flyToPosition(Vec3d targetPos) {
        Vec3d current = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        Vec3d delta = targetPos.subtract(current);
        double dist = delta.length();

        if (dist < 0.5) {
            mc.player.setVelocity(Vec3d.ZERO);
            return;
        }

        double speed = restockFlightSpeed.get();
        if (dist < 2.0) speed = speed * (dist / 2.0);

        Vec3d vel = delta.normalize().multiply(Math.min(speed, dist));
        mc.player.setVelocity(vel.x, vel.y, vel.z);
    }

    private void sendAirPlace(BlockPos target) {
        if (mc.player == null || mc.world == null) return;

        Direction face = getBestPlaceFace(target);
        Vec3d hitPos = Vec3d.ofCenter(target).add(
            face.getOffsetX() * 0.5,
            face.getOffsetY() * 0.5,
            face.getOffsetZ() * 0.5
        );
        BlockHitResult airHit = new BlockHitResult(hitPos, face, target, false);

        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, airHit);
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    private Direction getBestPlaceFace(BlockPos target) {
        if (mc.player == null) return Direction.UP;

        Vec3d eye = mc.player.getEyePos();
        Vec3d toBlock = Vec3d.ofCenter(target).subtract(eye).normalize();

        for (Direction dir : Direction.values()) {
            BlockPos neighbour = target.offset(dir);
            if (mc.world.getBlockState(neighbour).isSolidBlock(mc.world, neighbour)) {
                return dir.getOpposite();
            }
        }

        Vec3d center = Vec3d.ofCenter(target);
        double dx = eye.x - center.x;
        double dy = eye.y - center.y;
        double dz = eye.z - center.z;
        double ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);

        if (ay >= ax && ay >= az) return dy > 0 ? Direction.DOWN : Direction.UP;
        if (ax >= az) return dx > 0 ? Direction.WEST : Direction.EAST;
        return dz > 0 ? Direction.NORTH : Direction.SOUTH;
    }

    private void checkBuildComplete() {
        if (buildQueue.isEmpty()) {
            built = true;
            info("§a[AutoBuilder+] §fBuild complete! Placed §e" + lifetimePlaced + " §fblocks total.");
            
            if (!isRestarting) {
                isRestarting = true;
                restartTimer = 0;
                info("§a[AutoBuilder+] §fRestarting module in 1 second...");
            }
            return;
        }
        
        int needPlacement = 0;
        int unloadedChunks = 0;
        
        for (BlockPos pos : buildQueue) {
            if (!isBlockWithinRenderDistance(pos)) continue;
            
            if (!mc.world.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                unloadedChunks++;
                continue;
            }
            
            BlockState state = mc.world.getBlockState(pos);
            Block expectedBlock = getCurrentBlockForPos(pos);
            
            if (state.isAir() || (replaceBlocks.get() && state.getBlock() != expectedBlock)) {
                needPlacement++;
            }
        }
        
        if (unloadedChunks > 0) {
            if (built) built = false;
            return;
        }
        
        if (needPlacement == 0) {
            built = true;
            info("§a[AutoBuilder+] §fBuild complete! Placed §e" + lifetimePlaced + " §fblocks total.");
            
            if (!isRestarting) {
                isRestarting = true;
                restartTimer = 0;
                info("§a[AutoBuilder+] §fRestarting module in 1 second...");
            }
        } else {
            built = false;
        }
    }

    private void handleRestart() {
        if (!isRestarting) return;
        
        restartTimer++;
        
        if (restartTimer == 1) {
            info("§6[AutoBuilder+] §fTurning off module...");
            toggle();
        } else if (restartTimer >= RESTART_DELAY_TICKS + 1) {
            info("§6[AutoBuilder+] §fTurning module back on...");
            toggle();
            
            isRestarting = false;
            restartTimer = 0;
            
            built = false;
            lifetimePlaced = 0;
            pendingPlacements.clear();
            failedPlacements.clear();
            placedBlocks.clear();
            blocksToReplace.clear();
            blockTypeMap.clear();
            
            rebuildQueue();
            
            info("§a[AutoBuilder+] §fModule restarted, beginning new build cycle...");
        }
    }

    // SHAPE GENERATION METHODS
    
    private List<BlockPos> generateCircle(int cx, int y, int cz) {
        List<BlockPos> list = new ArrayList<>();
        int r = radius.get();
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                double d = Math.sqrt((double) x * x + (double) z * z);
                if (hollow.get() ? (d <= r && d > r - 1) : (d <= r)) {
                    list.add(new BlockPos(cx + x, y, cz + z));
                }
            }
        }
        return list;
    }

    private List<BlockPos> generateSquare(int cx, int y, int cz) {
        List<BlockPos> list = new ArrayList<>();
        int r = radius.get();
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                if (!hollow.get() || Math.abs(x) == r || Math.abs(z) == r) {
                    list.add(new BlockPos(cx + x, y, cz + z));
                }
            }
        }
        return list;
    }

    private List<BlockPos> generateStar(int cx, int y, int cz) {
        List<BlockPos> list = new ArrayList<>();
        int r = radius.get();
        int points = starPoints.get();
        
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                double angle = Math.atan2(z, x);
                double rad = Math.sqrt(x*x + z*z);
                
                double pointAngle = Math.PI * 2 / points;
                double angleMod = ((angle % pointAngle) + pointAngle) % pointAngle;
                double distanceToEdge = r * Math.cos(angleMod - pointAngle/2) / Math.cos(pointAngle/2);
                
                boolean insideStar = rad <= distanceToEdge;
                
                if (hollow.get()) {
                    insideStar = Math.abs(rad - distanceToEdge) < 1.5;
                }
                
                if (insideStar && rad <= r) {
                    list.add(new BlockPos(cx + x, y, cz + z));
                }
            }
        }
        return list;
    }

    private List<BlockPos> generatePolygon(int cx, int y, int cz) {
        List<BlockPos> list = new ArrayList<>();
        int r = radius.get();
        int sides = polygonSides.get();
        
        List<double[]> vertices = new ArrayList<>();
        for (int i = 0; i < sides; i++) {
            double angle = 2 * Math.PI * i / sides;
            vertices.add(new double[]{Math.cos(angle) * r, Math.sin(angle) * r});
        }
        
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                if (pointInPolygon(x, z, vertices)) {
                    if (hollow.get()) {
                        double minDist = Double.MAX_VALUE;
                        for (double[] v : vertices) {
                            double dist = Math.sqrt(Math.pow(x - v[0], 2) + Math.pow(z - v[1], 2));
                            minDist = Math.min(minDist, dist);
                        }
                        if (Math.abs(minDist - r) < 1.5) {
                            list.add(new BlockPos(cx + x, y, cz + z));
                        }
                    } else {
                        list.add(new BlockPos(cx + x, y, cz + z));
                    }
                }
            }
        }
        return list;
    }

    private List<BlockPos> generateRing(int cx, int y, int cz) {
        List<BlockPos> list = new ArrayList<>();
        int outerR = radius.get();
        int innerR = innerRadius.get();
        
        for (int x = -outerR; x <= outerR; x++) {
            for (int z = -outerR; z <= outerR; z++) {
                double d = Math.sqrt(x*x + z*z);
                if (d <= outerR && d >= innerR) {
                    list.add(new BlockPos(cx + x, y, cz + z));
                }
            }
        }
        return list;
    }

    private List<BlockPos> generateRectangle(int cx, int y, int cz) {
        List<BlockPos> list = new ArrayList<>();
        int w = width.get();
        int l = length.get();
        
        for (int x = -w/2; x <= w/2; x++) {
            for (int z = -l/2; z <= l/2; z++) {
                if (!hollow.get() || Math.abs(x) == w/2 || Math.abs(z) == l/2) {
                    list.add(new BlockPos(cx + x, y, cz + z));
                }
            }
        }
        return list;
    }

    private List<BlockPos> generateLine(int cx, int y, int cz) {
        List<BlockPos> list = new ArrayList<>();
        int len = length.get();
        
        for (int i = 0; i < len; i++) {
            list.add(new BlockPos(cx + i, y, cz));
        }
        return list;
    }

    private List<BlockPos> generateSpiral(int cx, int y, int cz) {
        List<BlockPos> list = new ArrayList<>();
        int maxR = radius.get();
        
        for (double angle = 0; angle < Math.PI * 8; angle += 0.1) {
            double rad = (angle / (Math.PI * 2)) * 2;
            if (rad > maxR) break;
            
            int x = (int) Math.round(Math.cos(angle) * rad);
            int z = (int) Math.round(Math.sin(angle) * rad);
            list.add(new BlockPos(cx + x, y, cz + z));
        }
        
        // Remove duplicates
        return new ArrayList<>(new LinkedHashSet<>(list));
    }

    private boolean pointInPolygon(double x, double z, List<double[]> vertices) {
        boolean inside = false;
        for (int i = 0, j = vertices.size()-1; i < vertices.size(); j = i++) {
            double xi = vertices.get(i)[0], zi = vertices.get(i)[1];
            double xj = vertices.get(j)[0], zj = vertices.get(j)[1];
            
            if (((zi > z) != (zj > z)) && (x < (xj - xi) * (z - zi) / (zj - zi) + xi)) {
                inside = !inside;
            }
        }
        return inside;
    }

    private List<BlockPos> getShapeBlocks(int cx, int y, int cz) {
        return switch (shapeMode.get()) {
            case Circle -> generateCircle(cx, y, cz);
            case Square -> generateSquare(cx, y, cz);
            case Star -> generateStar(cx, y, cz);
            case Polygon -> generatePolygon(cx, y, cz);
            case Ring -> generateRing(cx, y, cz);
            case Rectangle -> generateRectangle(cx, y, cz);
            case Line -> generateLine(cx, y, cz);
            case Spiral -> generateSpiral(cx, y, cz);
        };
    }

    private Block getBlockForPosition(BlockPos pos, int centerX, int centerZ, int maxRadius) {
        int dx = pos.getX() - centerX;
        int dz = pos.getZ() - centerZ;
        double dist = Math.sqrt(dx*dx + dz*dz);
        double distRatio = dist / maxRadius;
        
        // Outline (outer edge)
        if (dist > maxRadius - 1.5) {
            return outlineBlock.get();
        }
        // Core (center)
        else if (dist < 4) {
            return coreBlock.get();
        }
        // Inner ring (mid radius)
        else if (distRatio > 0.5 && distRatio < 0.7) {
            return secondaryBlock.get();
        }
        // Primary fill
        else {
            return primaryBlock.get();
        }
    }

    private Block getCurrentBlockForPos(BlockPos pos) {
        if (malleableEnabled.get() && blockTypeMap.containsKey(pos)) {
            return blockTypeMap.get(pos);
        }
        return block.get();
    }

    private void rebuildQueue() {
        buildQueue.clear();
        blockTypeMap.clear();
        built = false;

        if (mc.player == null) return;

        centerX = (int) mc.player.getX();
        centerZ = (int) mc.player.getZ();
        int cy = 319;

        for (int layer = 0; layer < buildHeight.get(); layer++) {
            int y = cy + layer;
            List<BlockPos> layerBlocks = getShapeBlocks(centerX, y, centerZ);

            for (BlockPos pos : layerBlocks) {
                if (isBlockWithinRenderDistance(pos)) {
                    buildQueue.add(pos);
                    
                    if (malleableEnabled.get()) {
                        Block assignedBlock = getBlockForPosition(pos, centerX, centerZ, radius.get());
                        blockTypeMap.put(pos, assignedBlock);
                    }
                }
            }
        }

        Vec3d playerPos = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        buildQueue.sort(Comparator.comparingDouble(pos -> playerPos.distanceTo(Vec3d.ofCenter(pos))));

        info("§a[AutoBuilder+] §f" + buildQueue.size() + " blocks queued within render distance.");
        if (malleableEnabled.get()) {
            info("§7Malleable mode: Primary=" + primaryBlock.get().getName().getString() + 
                 ", Outline=" + outlineBlock.get().getName().getString() +
                 ", Secondary=" + secondaryBlock.get().getName().getString() +
                 ", Core=" + coreBlock.get().getName().getString());
        }
    }

    // Restock Methods
    private void beginRestock() {
        isRestockProcessing = true;
        restockWaitTimer = 0;
        shulkerInvSlot = -1;
        shulkerHotbarSlot = -1;
        placedPos = null;
        chestTakeWait = 0;
        openRetries = 0;
        hasReachedWaypoint = false;
        hasReachedChestWaypoint = false;
        isDescendingToChest = false;
        
        if (mc.player != null) {
            originalPosition = new BlockPos((int)mc.player.getX(), (int)mc.player.getY(), (int)mc.player.getZ());
            chestPos = new BlockPos(chestX.get(), chestY.get(), chestZ.get());
            
            BlockPos targetBlock = getClosestBlockToPlace();
            if (targetBlock != null) {
                lastRestockPos = targetBlock;
            } else {
                lastRestockPos = originalPosition;
            }
            
            info("§b[Restock] §fStarting restock from §6" + lastRestockPos.getX() + "," + lastRestockPos.getY() + "," + lastRestockPos.getZ());
            info("§b[Restock] §fTarget chest: §6" + chestPos.getX() + "," + chestPos.getY() + "," + chestPos.getZ());
        }
        
        boolean hasShulker = false;
        for (int i = 0; i < 36; i++) {
            if (isShulkerBox(mc.player.getInventory().getStack(i))) {
                hasShulker = true;
                break;
            }
        }
        
        if (hasShulker) {
            restockPhase = RestockPhase.FindShulker;
        } else if (chestRestock.get()) {
            info("§b[Restock] §fNo shulkers in inventory, flying to chest...");
            restockPhase = RestockPhase.FlyToChestWaypoint;
        } else {
            restockFail("no shulker boxes available");
        }
    }

    private void handleRestockPhase() {
        if (mc.player == null || mc.world == null || mc.interactionManager == null) {
            restockFail("mc not ready");
            return;
        }

        restockWaitTimer++;

        if (restockWaitTimer > RESTOCK_TIMEOUT) {
            restockFail("timeout");
            return;
        }

        switch (restockPhase) {
            case FindShulker -> doRestockFindShulker();
            case Place -> doRestockPlace();
            case WaitPlace -> doRestockWaitPlace();
            case WaitOpen -> doRestockWaitOpen();
            case TakeAll -> doRestockTakeAll();
            case Close -> doRestockClose();
            case FlyToChestWaypoint -> doRestockFlyToChestWaypoint();
            case OpenChest -> doRestockOpenChest();
            case TakeShulkers -> doRestockTakeShulkers();
            case FlyBackFromChest -> doRestockFlyBackFromChest();
            default -> restockSucceed();
        }
    }

    private void doRestockFindShulker() {
        BlockPos testPos = lastRestockPos != null ? lastRestockPos : new BlockPos(0, 319, 0);
        Block currentBlock = getCurrentBlockForPos(testPos);
        int loose = countLooseBlocks(currentBlock);
        if (loose > restockMinCount.get()) {
            restockSucceed();
            return;
        }

        shulkerInvSlot = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (isShulkerBox(s)) {
                shulkerInvSlot = i;
                break;
            }
        }

        if (shulkerInvSlot < 0) {
            if (chestRestock.get()) {
                info("§b[Restock] §fNo more shulkers, flying to chest...");
                restockPhase = RestockPhase.FlyToChestWaypoint;
                restockWaitTimer = 0;
            } else {
                restockFail("no shulker box found");
            }
            return;
        }

        if (shulkerInvSlot < 9) {
            shulkerHotbarSlot = shulkerInvSlot;
        } else {
            int hotbar = findFreeHotbarSlot();
            if (hotbar < 0) hotbar = 8;

            mc.interactionManager.clickSlot(
                mc.player.currentScreenHandler.syncId,
                shulkerInvSlot,
                hotbar,
                SlotActionType.SWAP,
                mc.player
            );
            shulkerHotbarSlot = hotbar;
        }

        restockPhase = RestockPhase.Place;
        restockWaitTimer = 0;
    }

    private void doRestockPlace() {
        if (restockWaitTimer < 2) return;
        
        BlockPos targetPos = new BlockPos(
            (int) Math.floor(mc.player.getX()),
            (int) Math.floor(mc.player.getY() - shulkerPlaceDown.get()),
            (int) Math.floor(mc.player.getZ())
        );

        BlockState existingBlock = mc.world.getBlockState(targetPos);
        if (existingBlock.getBlock() instanceof ShulkerBoxBlock) {
            placedPos = targetPos;
            restockPhase = RestockPhase.WaitOpen;
            restockWaitTimer = 0;
            return;
        }
        
        if (placeDelayTimer == 0) {
            placeDelayTimer = 2;
            return;
        }
        
        placeDelayTimer--;
        if (placeDelayTimer > 0) return;
        
        mc.player.getInventory().setSelectedSlot(shulkerHotbarSlot);
        sendAirPlace(targetPos);
        placedPos = targetPos;
        restockPhase = RestockPhase.WaitPlace;
        restockWaitTimer = 0;
        placeDelayTimer = 0;
    }   

    private void doRestockWaitPlace() {
        if (restockWaitTimer < 2) return;
        
        if (placedPos == null) return;

        BlockState state = mc.world.getBlockState(placedPos);
        if (state.getBlock() instanceof ShulkerBoxBlock) {
            restockPhase = RestockPhase.WaitOpen;
            restockWaitTimer = 0;
            return;
        }

        if (restockWaitTimer > BLOCK_CONFIRM_TICKS) {
            restockFail("shulker never appeared");
        }
    }

    private void doRestockWaitOpen() {
        if (restockWaitTimer < 2) return;
        
        if (placedPos == null) return;
        
        if (!(mc.world.getBlockState(placedPos).getBlock() instanceof ShulkerBoxBlock)) {
            restockFail("shulker missing");
            return;
        }

        BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(placedPos), Direction.UP, placedPos, false);
        if (restockRotate.get()) {
            Rotations.rotate(Rotations.getYaw(placedPos), Rotations.getPitch(placedPos), () ->
                mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit)
            );
        } else {
            mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
        }
        
        restockPhase = RestockPhase.TakeAll;
        restockWaitTimer = 0;
    }

    private void doRestockTakeAll() {
        if (restockWaitTimer < 2) return;
        
        BlockPos testPos = lastRestockPos != null ? lastRestockPos : new BlockPos(0, 319, 0);
        Block currentBlock = getCurrentBlockForPos(testPos);
        Item neededItem = currentBlock.asItem();
        
        int currentCount = countLooseBlocks(currentBlock);
        if (currentCount > restockMinCount.get()) {
            restockPhase = RestockPhase.Close;
            restockWaitTimer = 0;
            return;
        }

        int syncId = mc.player.currentScreenHandler.syncId;
        var slots = mc.player.currentScreenHandler.slots;

        for (int i = 0; i < slots.size(); i++) {
            var slot = slots.get(i);
            if (slot.inventory == mc.player.getInventory()) continue;
            ItemStack s = slot.getStack();
            if (!s.isEmpty() && s.getItem() == neededItem) {
                mc.interactionManager.clickSlot(syncId, i, 0, SlotActionType.QUICK_MOVE, mc.player);
                restockWaitTimer = 0;
                return;
            }
        }

        restockPhase = RestockPhase.Close;
        restockWaitTimer = 0;
    }

    private void doRestockClose() {
        if (restockWaitTimer < 2) return;
        
        mc.player.closeHandledScreen();
        
        BlockPos testPos = lastRestockPos != null ? lastRestockPos : new BlockPos(0, 319, 0);
        Block currentBlock = getCurrentBlockForPos(testPos);
        if (countLooseBlocks(currentBlock) > restockMinCount.get()) {
            restockSucceed();
        } else {
            restockPhase = RestockPhase.FindShulker;
            restockWaitTimer = 0;
        }
    }

    private void doRestockFlyToChestWaypoint() {
        if (chestPos == null || originalPosition == null) {
            restockFail("No chest position set");
            return;
        }
        
        Vec3d current = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        
        if (!hasReachedChestWaypoint && !isDescendingToChest) {
            Vec3d targetPos = new Vec3d(originalPosition.getX() + 0.5, returnHeight.get(), originalPosition.getZ() + 0.5);
            double dist = current.distanceTo(targetPos);
            
            if (dist < 1.5) {
                hasReachedChestWaypoint = true;
                mc.player.setVelocity(Vec3d.ZERO);
                info("§b[Restock] §fReached Y=" + returnHeight.get() + " at original position, now flying to chest");
                restockWaitTimer = 0;
                return;
            }
            
            if (flight.get()) {
                flyToPosition(targetPos);
            }
            return;
        }
        
        if (hasReachedChestWaypoint && !isDescendingToChest) {
            Vec3d chestHighTarget = new Vec3d(chestPos.getX() + 0.5, returnHeight.get(), chestPos.getZ() + 0.5);
            double distToChestHigh = current.distanceTo(chestHighTarget);
            
            if (distToChestHigh < 1.5) {
                isDescendingToChest = true;
                mc.player.setVelocity(Vec3d.ZERO);
                info("§b[Restock] §fReached chest at Y=" + returnHeight.get() + ", now descending to chest");
                restockWaitTimer = 0;
                return;
            }
            
            if (flight.get()) {
                flyToPosition(chestHighTarget);
            }
            return;
        }
        
        if (isDescendingToChest) {
            Vec3d chestTarget = new Vec3d(chestPos.getX() + 0.5, chestPos.getY() + 1, chestPos.getZ() + 0.5);
            double distToChest = current.distanceTo(chestTarget);
            
            if (distToChest < 1.5) {
                mc.player.setVelocity(Vec3d.ZERO);
                BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(chestPos), Direction.UP, chestPos, false);
                if (restockRotate.get()) {
                    Rotations.rotate(Rotations.getYaw(chestPos), Rotations.getPitch(chestPos), () ->
                        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit)
                    );
                } else {
                    mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
                }
                restockPhase = RestockPhase.OpenChest;
                restockWaitTimer = 0;
                return;
            }
            
            if (flight.get()) {
                flyToPosition(chestTarget);
            }
            return;
        }
    }
    
    private void doRestockOpenChest() {
        if (restockWaitTimer < 2) return;
        
        if (mc.player.currentScreenHandler != mc.player.playerScreenHandler) {
            restockPhase = RestockPhase.TakeShulkers;
            restockWaitTimer = 0;
        } else if (restockWaitTimer > SCREEN_OPEN_TIMEOUT) {
            if (openRetries >= OPEN_RETRIES_MAX) {
                restockFail("chest open timeout");
                return;
            }
            openRetries++;
            restockWaitTimer = 0;
        }
    }

    private void doRestockTakeShulkers() {
        if (restockWaitTimer < 2) return;
        
        int syncId = mc.player.currentScreenHandler.syncId;
        var slots = mc.player.currentScreenHandler.slots;

        int shulkerCount = 0;
        for (int i = 0; i < 36; i++) {
            if (isShulkerBox(mc.player.getInventory().getStack(i))) shulkerCount++;
        }

        if (shulkerCount >= shulkerGrabCount.get()) {
            mc.player.closeHandledScreen();
            restockPhase = RestockPhase.FlyBackFromChest;
            restockWaitTimer = 0;
            return;
        }

        for (int i = 0; i < slots.size(); i++) {
            var slot = slots.get(i);
            if (slot.inventory == mc.player.getInventory()) continue;
            ItemStack s = slot.getStack();
            if (!s.isEmpty() && isShulkerBox(s)) {
                mc.interactionManager.clickSlot(syncId, i, 0, SlotActionType.QUICK_MOVE, mc.player);
                restockWaitTimer = 0;
                return;
            }
        }

        mc.player.closeHandledScreen();
        restockPhase = RestockPhase.FlyBackFromChest;
        restockWaitTimer = 0;
    }

    private void doRestockFlyBackFromChest() {
        if (chestPos == null || originalPosition == null) {
            restockPhase = RestockPhase.FindShulker;
            restockWaitTimer = 0;
            return;
        }

        if (!hasReachedWaypoint) {
            Vec3d targetPos = new Vec3d(chestPos.getX() + 0.5, returnHeight.get(), chestPos.getZ() + 0.5);
            Vec3d current = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
            double dist = current.distanceTo(targetPos);

            if (dist < 2.0) {
                hasReachedWaypoint = true;
                info("§b[Restock] §fReached Y=" + returnHeight.get() + " at chest position, now flying to building position");
                restockWaitTimer = 0;
                return;
            }

            if (flight.get()) {
                flyToPosition(targetPos);
            }
        } else {
            BlockPos target = lastRestockPos;
            if (target == null) {
                target = getClosestBlockToPlace();
            }

            if (target == null) {
                restockPhase = RestockPhase.FindShulker;
                restockWaitTimer = 0;
                return;
            }

            Vec3d targetPos = new Vec3d(target.getX() + 0.5, returnHeight.get(), target.getZ() + 0.5);
            Vec3d current = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
            double dist = current.distanceTo(targetPos);

            if (dist < 2.0) {
                Vec3d finalPos = Vec3d.ofCenter(target).add(0, verticalOffset.get(), 0);
                if (current.distanceTo(finalPos) < 2.0) {
                    mc.player.setVelocity(Vec3d.ZERO);
                    
                    pendingPlacements.clear();
                    blocksToReplace.clear();
                    placedBlocks.clear();
                    rebuildQueue();

                    restockPhase = RestockPhase.FindShulker;
                    restockWaitTimer = 0;
                    hasReachedWaypoint = false;
                    info("§b[Restock] §fArrived at building position, resuming construction");
                    return;
                }
                if (flight.get()) {
                    flyToBlock(target);
                }
            } else {
                if (flight.get()) {
                    flyToPosition(targetPos);
                }
            }
        }
    }

    private void restockSucceed() {
        info("§a[Restock] §fRestock complete! Waiting for chunks to load...");
        restockPhase = RestockPhase.Idle;
        isRestockProcessing = false;
        hasReachedWaypoint = false;
        hasReachedChestWaypoint = false;
        isDescendingToChest = false;
        waypointPos = null;
        originalPosition = null;
        chestPos = null;
        built = false;
        
        justRestocked = true;
        justRestockedTimer = 0;
        
        fullRescan();
    }

    private void restockFail(String reason) {
        warning("§c[Restock] §fFailed: " + reason);
        if (mc.player != null) mc.player.closeHandledScreen();
        restockPhase = RestockPhase.Idle;
        isRestockProcessing = false;
        hasReachedWaypoint = false;
        hasReachedChestWaypoint = false;
        isDescendingToChest = false;
        waypointPos = null;
        originalPosition = null;
        chestPos = null;
        built = false;
    }

    private int countLooseBlocks(Block b) {
        if (mc.player == null) return 0;
        int count = 0;
        Item item = b.asItem();
        for (int i = 0; i < 36; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (!isShulkerBox(s) && s.getItem() == item) count += s.getCount();
        }
        return count;
    }

    private static boolean isShulkerBox(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (!(stack.getItem() instanceof BlockItem bi)) return false;
        return bi.getBlock() instanceof ShulkerBoxBlock;
    }

    private int findFreeHotbarSlot() {
        if (mc.player == null) return -1;
        for (int i = 0; i < 9; i++)
            if (mc.player.getInventory().getStack(i).isEmpty()) return i;
        return -1;
    }

    public enum BuildShape {
        Circle, Square, Star, Polygon, Ring, Rectangle, Line, Spiral;

        @Override
        public String toString() {
            return switch (this) {
                case Circle -> "Circle";
                case Square -> "Square";
                case Star -> "Star";
                case Polygon -> "Polygon";
                case Ring -> "Ring";
                case Rectangle -> "Rectangle";
                case Line -> "Line";
                case Spiral -> "Spiral";
            };
        }
    }
}