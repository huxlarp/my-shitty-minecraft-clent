/*
 * This file is part of the Auto Builder addon for Meteor Client.
 * Builds 5x5 platforms or custom shapes with auto-restock.
 */

package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

public class Auto5x5Builder extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgBuilding = settings.createGroup("Building");
    private final SettingGroup sgRestock = settings.createGroup("Restocking");
    private final SettingGroup sgTiming = settings.createGroup("Timing");
    private final SettingGroup sgShape = settings.createGroup("Shape");

    // Mode selection
    private final Setting<ModuleMode> mode = sgGeneral.add(new EnumSetting.Builder<ModuleMode>()
        .name("mode")
        .description("Module operation mode")
        .defaultValue(ModuleMode.PlatformBuilder)
        .build()
    );

    // Corner settings (Platform Builder mode)
    private final Setting<BlockPos> corner1 = sgGeneral.add(new BlockPosSetting.Builder()
        .name("corner-1")
        .description("First corner of the build area")
        .defaultValue(BlockPos.ORIGIN)
        .visible(() -> mode.get() == ModuleMode.PlatformBuilder)
        .build()
    );

    private final Setting<BlockPos> corner2 = sgGeneral.add(new BlockPosSetting.Builder()
        .name("corner-2")
        .description("Second corner of the build area")
        .defaultValue(BlockPos.ORIGIN)
        .visible(() -> mode.get() == ModuleMode.PlatformBuilder)
        .build()
    );

    // Diff Builder settings - Single center point
    private final Setting<BlockPos> shapeCenter = sgGeneral.add(new BlockPosSetting.Builder()
        .name("shape-center")
        .description("Center point of the shape")
        .defaultValue(BlockPos.ORIGIN)
        .visible(() -> mode.get() == ModuleMode.DiffBuilder)
        .build()
    );

    private final Setting<ShapeType> shapeType = sgShape.add(new EnumSetting.Builder<ShapeType>()
        .name("shape-type")
        .description("Type of shape to build")
        .defaultValue(ShapeType.Square)
        .visible(() -> mode.get() == ModuleMode.DiffBuilder)
        .build()
    );

    private final Setting<BuildMode> buildMode = sgShape.add(new EnumSetting.Builder<BuildMode>()
        .name("build-mode")
        .description("What to build")
        .defaultValue(BuildMode.Outline)
        .visible(() -> mode.get() == ModuleMode.DiffBuilder)
        .build()
    );

    // Size settings
    private final Setting<Integer> squareSize = sgShape.add(new IntSetting.Builder()
        .name("square-size")
        .description("Size of the square (1-2000)")
        .defaultValue(5)
        .range(1, 2000)
        .sliderRange(1, 500)
        .visible(() -> mode.get() == ModuleMode.DiffBuilder && shapeType.get() == ShapeType.Square)
        .build()
    );

    private final Setting<Integer> outlineThickness = sgShape.add(new IntSetting.Builder()
        .name("outline-thickness")
        .description("Thickness of the outline in blocks")
        .defaultValue(1)
        .range(1, 20)
        .sliderRange(1, 10)
        .visible(() -> mode.get() == ModuleMode.DiffBuilder && buildMode.get() == BuildMode.Outline)
        .build()
    );

    private final Setting<Integer> circleDiameter = sgShape.add(new IntSetting.Builder()
        .name("circle-diameter")
        .description("Diameter of the circle (1-2000)")
        .defaultValue(5)
        .range(1, 2000)
        .sliderRange(1, 500)
        .visible(() -> mode.get() == ModuleMode.DiffBuilder && shapeType.get() == ShapeType.Circle)
        .build()
    );

    private final Setting<Integer> ellipseWidth = sgShape.add(new IntSetting.Builder()
        .name("ellipse-width")
        .description("Width of the ellipse (X axis) (1-2000)")
        .defaultValue(7)
        .range(1, 2000)
        .sliderRange(1, 500)
        .visible(() -> mode.get() == ModuleMode.DiffBuilder && shapeType.get() == ShapeType.Ellipse)
        .build()
    );

    private final Setting<Integer> ellipseDepth = sgShape.add(new IntSetting.Builder()
        .name("ellipse-depth")
        .description("Depth of the ellipse (Z axis) (1-2000)")
        .defaultValue(5)
        .range(1, 2000)
        .sliderRange(1, 500)
        .visible(() -> mode.get() == ModuleMode.DiffBuilder && shapeType.get() == ShapeType.Ellipse)
        .build()
    );

    // Building settings
    private final Setting<List<Block>> blocks = sgBuilding.add(new BlockListSetting.Builder()
        .name("blocks")
        .description("Blocks to use for building")
        .defaultValue(List.of(Blocks.NETHERITE_BLOCK))
        .build()
    );

    private final Setting<Integer> blocksPerTick = sgBuilding.add(new IntSetting.Builder()
        .name("blocks-per-tick")
        .description("Blocks placed per tick (1-8)")
        .min(1)
        .max(8)
        .defaultValue(4)
        .sliderRange(1, 8)
        .build()
    );

    private final Setting<Integer> buildHeight = sgBuilding.add(new IntSetting.Builder()
        .name("build-height")
        .description("Y-level to build at (auto if -1)")
        .min(-64)
        .max(320)
        .defaultValue(-1)
        .build()
    );

    private final Setting<Integer> flyUpHeight = sgBuilding.add(new IntSetting.Builder()
        .name("fly-up-height")
        .description("Blocks above to hover while building")
        .min(1)
        .max(10)
        .defaultValue(1)
        .build()
    );

    private final Setting<Boolean> autoEquipBlocks = sgBuilding.add(new BoolSetting.Builder()
        .name("auto-equip")
        .description("Auto equip building blocks")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> buildClosestFirst = sgBuilding.add(new BoolSetting.Builder()
        .name("build-closest-first")
        .description("Build closest platform first")
        .defaultValue(true)
        .visible(() -> mode.get() == ModuleMode.PlatformBuilder)
        .build()
    );

    // Movement settings
    private final Setting<Integer> moveSpeed = sgBuilding.add(new IntSetting.Builder()
        .name("move-speed")
        .description("Blocks to move per tick")
        .min(1)
        .max(10)
        .defaultValue(5)
        .sliderRange(1, 10)
        .build()
    );


    // Timing settings
    private final Setting<Integer> waitAfterPlatform = sgTiming.add(new IntSetting.Builder()
        .name("wait-after-platform")
        .description("Wait ticks after each platform")
        .min(0)
        .max(200)
        .defaultValue(20)
        .sliderRange(0, 100)
        .visible(() -> mode.get() == ModuleMode.PlatformBuilder)
        .build()
    );

    private final Setting<Integer> waitAfterRestock = sgTiming.add(new IntSetting.Builder()
        .name("wait-after-restock")
        .description("Wait ticks after restocking")
        .min(0)
        .max(200)
        .defaultValue(5)
        .sliderRange(0, 100)
        .build()
    );

    private final Setting<Integer> placeRetryDelay = sgTiming.add(new IntSetting.Builder()
        .name("place-retry-delay")
        .description("Ticks to wait before retrying to place a block")
        .min(1)
        .max(20)
        .defaultValue(5)
        .build()
    );

    // Restock settings
    private final Setting<Boolean> autoRestock = sgRestock.add(new BoolSetting.Builder()
        .name("auto-restock")
        .description("Auto restock from shulkers")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> restockThreshold = sgRestock.add(new IntSetting.Builder()
        .name("restock-threshold")
        .description("Restock when below this number")
        .min(1)
        .max(1000)
        .defaultValue(64)
        .sliderRange(1, 500)
        .build()
    );

    private final Setting<Integer> targetBlocks = sgRestock.add(new IntSetting.Builder()
        .name("target-blocks")
        .description("Restock until reaching this many")
        .min(1)
        .max(1000)
        .defaultValue(256)
        .sliderRange(1, 500)
        .build()
    );

    private enum ModuleMode {
        PlatformBuilder,
        DiffBuilder
    }

    private enum BuildMode {
        Outline,
        Filled
    }

    private enum ShapeType {
        Square,
        Circle,
        Ellipse
    }

    // Platform Builder variables
    private final List<PlatformInfo> allPlatforms = new ArrayList<>();
    private final Queue<PlatformInfo> platformsToBuild = new ConcurrentLinkedQueue<>();
    private final List<BlockPos> currentPlatformBlocks = new ArrayList<>();
    
    // Diff Builder variables
    private final List<BlockPos> shapeBlocks = new ArrayList<>();
    private final Queue<BlockPos> buildQueue = new ConcurrentLinkedQueue<>();
    private final List<BlockPos> chunkQueue = new ArrayList<>();
    
    // Common variables
    private boolean isBuilding = false;
    private boolean isRestocking = false;
    private boolean isWaiting = false;
    private boolean isMoving = false;
    private int actualBuildHeight;
    private int totalPlatforms;
    private int completedPlatforms;
    private BlockPos currentBuildCenter;
    private BlockPos targetPosition;
    private int currentBlockIndex;
    private int ticksSinceLastPlace;
    private int restockCycleTicks;
    private int waitTicks;
    private int restockStep = 0;
    private BlockPos shulkerPlacePos;
    private int shulkerSlot = -1;
    private boolean shapeGenerated = false;
    private int currentChunkIndex = 0;
    private boolean placingShulker = false;
    
    // Retry system
    private final Map<BlockPos, Integer> failedPlacements = new HashMap<>();
    private final Map<BlockPos, Integer> retryDelays = new HashMap<>();

    private static class PlatformInfo {
        BlockPos center;
        double distance;
        
        PlatformInfo(BlockPos center, double distance) {
            this.center = center;
            this.distance = distance;
        }
    }

    public Auto5x5Builder() {
        super(AddonTemplate.BUILDER, "auto-builder", "Auto builds platforms or custom shapes");
    }

    @Override
    public void onActivate() {
        if (mc.player == null || mc.world == null) return;

        resetRuntimeState();

        actualBuildHeight = buildHeight.get();
        if (actualBuildHeight == -1) {
            if (mode.get() == ModuleMode.PlatformBuilder) {
                actualBuildHeight = Math.max(corner1.get().getY(), corner2.get().getY());
            } else {
                actualBuildHeight = (int) mc.player.getY();
            }
        }

        if (mode.get() == ModuleMode.PlatformBuilder) {
            activatePlatformBuilder();
        } else {
            activateDiffBuilder();
        }
        
        mc.player.getAbilities().allowFlying = true;
        mc.player.getAbilities().flying = true;
        mc.player.sendAbilitiesUpdate();
        
        // Clear retry maps
        failedPlacements.clear();
        retryDelays.clear();
    }

    private void activatePlatformBuilder() {
        if (corner1.get().equals(BlockPos.ORIGIN) && corner2.get().equals(BlockPos.ORIGIN)) {
            error("Please set both corners");
            toggle();
            return;
        }

        scanAndSortPlatforms();

        if (allPlatforms.isEmpty()) {
            error("No platforms found");
            toggle();
            return;
        }

        totalPlatforms = allPlatforms.size();
        completedPlatforms = 0;
        
        for (PlatformInfo platform : allPlatforms) {
            platformsToBuild.add(platform);
        }
        
        if (autoEquipBlocks.get()) {
            equipBuildingBlocks();
        }
        
        isBuilding = false;
        isRestocking = false;
        isWaiting = false;
        isMoving = false;
    }

    private void activateDiffBuilder() {
        if (shapeCenter.get().equals(BlockPos.ORIGIN)) {
            error("Please set shape center");
            toggle();
            return;
        }

        shapeBlocks.clear();
        buildQueue.clear();
        chunkQueue.clear();
        isBuilding = false;
        isRestocking = false;
        isWaiting = false;
        isMoving = false;
        shapeGenerated = false;
        currentChunkIndex = 0;
        
        generateShape();
    }

    @Override
    public void onDeactivate() {
        resetRuntimeState();

        if (mc.player != null) {
            mc.player.setVelocity(Vec3d.ZERO);
            if (!mc.player.getAbilities().creativeMode) {
                mc.player.getAbilities().allowFlying = false;
                mc.player.getAbilities().flying = false;
            }
            mc.player.sendAbilitiesUpdate();
        }
    }

    private void resetRuntimeState() {
        isBuilding = false;
        isRestocking = false;
        isWaiting = false;
        isMoving = false;
        shapeGenerated = false;
        actualBuildHeight = 0;
        currentChunkIndex = 0;
        totalPlatforms = 0;
        completedPlatforms = 0;
        ticksSinceLastPlace = 0;
        restockCycleTicks = 0;
        waitTicks = 0;
        platformsToBuild.clear();
        allPlatforms.clear();
        currentPlatformBlocks.clear();
        shapeBlocks.clear();
        buildQueue.clear();
        chunkQueue.clear();
        placingShulker = false;
        currentBuildCenter = null;
        targetPosition = null;
        currentBlockIndex = 0;
        restockStep = 0;
        shulkerPlacePos = null;
        shulkerSlot = -1;
        failedPlacements.clear();
        retryDelays.clear();
    }

    private void equipBuildingBlocks() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.getItem() instanceof BlockItem) {
                Block block = ((BlockItem) stack.getItem()).getBlock();
                if (blocks.get().contains(block)) {
                    return;
                }
            }
        }
        
        for (int i = 9; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.getItem() instanceof BlockItem) {
                Block block = ((BlockItem) stack.getItem()).getBlock();
                if (blocks.get().contains(block)) {
                    InvUtils.move().from(i).toHotbar(0);
                    break;
                }
            }
        }
    }

    // Helper method to check if a position can be replaced (air or water)
    private boolean isReplaceable(BlockPos pos) {
        return mc.world.getBlockState(pos).isAir() || 
               mc.world.getBlockState(pos).getBlock() == Blocks.WATER;
    }

    // ========== SHAPE GENERATION ==========
    
    private void generateShape() {
        shapeBlocks.clear();
        
        switch (shapeType.get()) {
            case Square:
                generateSquare();
                break;
            case Circle:
                generateCircle();
                break;
            case Ellipse:
                generateEllipse();
                break;
        }
        // Calculate distance using player position
        List<BlockPos> sortedList = new ArrayList<>(shapeBlocks);
        sortedList.sort(Comparator.comparingDouble(pos -> {
            double dx = pos.getX() + 0.5 - mc.player.getX();
            double dz = pos.getZ() + 0.5 - mc.player.getZ();
            return Math.sqrt(dx * dx + dz * dz);
        }));
        shapeBlocks.clear();
        shapeBlocks.addAll(sortedList);
        
        splitIntoChunks();
        shapeGenerated = true;
        
        if (!chunkQueue.isEmpty()) {
            targetPosition = chunkQueue.get(0);
            startMoving();
        }
    }

    private void generateSquare() {
        int size = squareSize.get();
        int radius = size / 2;
        int thickness = outlineThickness.get();
        
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (buildMode.get() == BuildMode.Outline) {
                    boolean inOutline = false;
                    for (int t = 0; t < thickness; t++) {
                        int checkRadius = radius - t;
                        if (Math.abs(dx) == checkRadius || Math.abs(dz) == checkRadius) {
                            inOutline = true;
                            break;
                        }
                    }
                    if (inOutline) {
                        shapeBlocks.add(shapeCenter.get().add(dx, actualBuildHeight, dz));
                    }
                } else {
                    shapeBlocks.add(shapeCenter.get().add(dx, actualBuildHeight, dz));
                }
            }
        }
    }

    private void generateCircle() {
        int diameter = circleDiameter.get();
        int radius = diameter / 2;
        double thickness = outlineThickness.get();
        
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                double distance = Math.sqrt(dx * dx + dz * dz);
                
                if (buildMode.get() == BuildMode.Outline) {
                    if (Math.abs(distance - radius) < thickness) {
                        shapeBlocks.add(shapeCenter.get().add(dx, actualBuildHeight, dz));
                    }
                } else {
                    if (distance <= radius) {
                        shapeBlocks.add(shapeCenter.get().add(dx, actualBuildHeight, dz));
                    }
                }
            }
        }
    }

    private void generateEllipse() {
        int width = ellipseWidth.get();
        int depth = ellipseDepth.get();
        int rx = width / 2;
        int rz = depth / 2;
        double rxSq = rx * rx;
        double rzSq = rz * rz;
        double thickness = outlineThickness.get() / Math.max(rx, rz);
        
        for (int dx = -rx; dx <= rx; dx++) {
            for (int dz = -rz; dz <= rz; dz++) {
                double value = (dx * dx) / rxSq + (dz * dz) / rzSq;
                
                if (buildMode.get() == BuildMode.Outline) {
                    if (Math.abs(value - 1.0) < thickness) {
                        shapeBlocks.add(shapeCenter.get().add(dx, actualBuildHeight, dz));
                    }
                } else {
                    if (value <= 1.0) {
                        shapeBlocks.add(shapeCenter.get().add(dx, actualBuildHeight, dz));
                    }
                }
            }
        }
    }

    private void splitIntoChunks() {
        chunkQueue.clear();
        
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        
        for (BlockPos pos : shapeBlocks) {
            minX = Math.min(minX, pos.getX());
            maxX = Math.max(maxX, pos.getX());
            minZ = Math.min(minZ, pos.getZ());
            maxZ = Math.max(maxZ, pos.getZ());
        }
        
        for (int x = minX; x <= maxX; x += 5) {
            for (int z = minZ; z <= maxZ; z += 5) {
                chunkQueue.add(new BlockPos(x + 2, actualBuildHeight, z + 2));
            }
        }
        
        // Sort chunks by distance using player position
        chunkQueue.sort(Comparator.comparingDouble(pos -> {
            double dx = pos.getX() + 0.5 - mc.player.getX();
            double dz = pos.getZ() + 0.5 - mc.player.getZ();
            return Math.sqrt(dx * dx + dz * dz);
        }));
    }

    private void addBlocksInChunk(BlockPos chunkCenter) {
        buildQueue.clear();
        int chunkRadius = 2;
        
        List<BlockPos> chunkBlocks = new ArrayList<>();
        for (BlockPos pos : shapeBlocks) {
            if (Math.abs(pos.getX() - chunkCenter.getX()) <= chunkRadius &&
                Math.abs(pos.getZ() - chunkCenter.getZ()) <= chunkRadius) {
                chunkBlocks.add(pos);
            }
        }
        
        chunkBlocks.sort(Comparator.comparingDouble(pos -> 
            Math.abs(pos.getX() - chunkCenter.getX()) + Math.abs(pos.getZ() - chunkCenter.getZ())));
        
        buildQueue.addAll(chunkBlocks);
    }

    // ========== PLATFORM BUILDER ==========
    
    private void scanAndSortPlatforms() {
        allPlatforms.clear();

        int minX = Math.min(corner1.get().getX(), corner2.get().getX());
        int maxX = Math.max(corner1.get().getX(), corner2.get().getX());
        int minZ = Math.min(corner1.get().getZ(), corner2.get().getZ());
        int maxZ = Math.max(corner1.get().getZ(), corner2.get().getZ());

        List<PlatformInfo> foundPlatforms = new ArrayList<>();
        double playerX = mc.player.getX();
        double playerZ = mc.player.getZ();

        for (int x = minX; x <= maxX; x += 5) {
            for (int z = minZ; z <= maxZ; z += 5) {
                if (x + 4 <= maxX && z + 4 <= maxZ) {
                    boolean needsBuild = false;
                    for (int dx = 0; dx < 5 && !needsBuild; dx++) {
                        for (int dz = 0; dz < 5 && !needsBuild; dz++) {
                            BlockPos pos = new BlockPos(x + dx, actualBuildHeight, z + dz);
                            if (isReplaceable(pos)) {
                                needsBuild = true;
                            }
                        }
                    }
                    
                    if (needsBuild) {
                        BlockPos center = new BlockPos(x + 2, actualBuildHeight, z + 2);
                        double distance = Math.sqrt(Math.pow(center.getX() + 0.5 - playerX, 2) + 
                                                    Math.pow(center.getZ() + 0.5 - playerZ, 2));
                        foundPlatforms.add(new PlatformInfo(center, distance));
                    }
                }
            }
        }

        if (buildClosestFirst.get()) {
            foundPlatforms.sort(Comparator.comparingDouble(p -> p.distance));
        } else {
            foundPlatforms.sort((a, b) -> {
                if (a.center.getX() != b.center.getX()) return Integer.compare(a.center.getX(), b.center.getX());
                return Integer.compare(a.center.getZ(), b.center.getZ());
            });
        }

        allPlatforms.addAll(foundPlatforms);
    }

    private void generateCurrentPlatformBlocks() {
        currentPlatformBlocks.clear();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                BlockPos pos = currentBuildCenter.add(dx, 0, dz);
                if (isReplaceable(pos)) {
                    currentPlatformBlocks.add(pos);
                }
            }
        }
        currentPlatformBlocks.sort((a, b) -> {
            double distA = Math.abs(a.getX() - currentBuildCenter.getX()) + Math.abs(a.getZ() - currentBuildCenter.getZ());
            double distB = Math.abs(b.getX() - currentBuildCenter.getX()) + Math.abs(b.getZ() - currentBuildCenter.getZ());
            return Double.compare(distA, distB);
        });
    }

    // ========== MOVEMENT & BUILDING ==========
    
    private void moveToTarget(BlockPos target) {
        double playerX = mc.player.getX();
        double playerZ = mc.player.getZ();
        
        double targetX = target.getX() + 0.5;
        double targetY = target.getY() + flyUpHeight.get();
        double targetZ = target.getZ() + 0.5;
        
        double deltaX = targetX - playerX;
        double deltaZ = targetZ - playerZ;
        
        double moveX = 0, moveZ = 0;
        
        if (Math.abs(deltaX) > 0.1) moveX = Math.signum(deltaX) * Math.min(moveSpeed.get(), Math.abs(deltaX));
        if (Math.abs(deltaZ) > 0.1) moveZ = Math.signum(deltaZ) * Math.min(moveSpeed.get(), Math.abs(deltaZ));
        
        double newX = playerX + moveX;
        double newZ = playerZ + moveZ;
        
        mc.player.setPosition(newX, targetY, newZ);
        mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(newX, targetY, newZ, false, false));
        
        if (Math.sqrt(Math.pow(targetX - newX, 2) + Math.pow(targetZ - newZ, 2)) < 0.5) {
            isMoving = false;
            if (mode.get() == ModuleMode.PlatformBuilder) {
                startBuildingAtTarget();
            } else {
                startBuildingChunk();
            }
        }
    }

    private void startMoving() {
        if (targetPosition == null) return;
        isMoving = true;
    }

    private void startBuildingAtTarget() {
        currentBuildCenter = targetPosition;
        generateCurrentPlatformBlocks();
        currentBlockIndex = 0;
        isBuilding = true;
        
        double hoverX = currentBuildCenter.getX() + 0.5;
        double hoverY = currentBuildCenter.getY() + flyUpHeight.get();
        double hoverZ = currentBuildCenter.getZ() + 0.5;
        
        mc.player.setPosition(hoverX, hoverY, hoverZ);
        mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(hoverX, hoverY, hoverZ, false, false));
        
        // Clear retry data for new platform
        failedPlacements.clear();
        retryDelays.clear();
    }

    private void startBuildingChunk() {
        currentBuildCenter = targetPosition;
        addBlocksInChunk(currentBuildCenter);
        currentBlockIndex = 0;
        isBuilding = true;
        
        double hoverX = currentBuildCenter.getX() + 0.5;
        double hoverY = currentBuildCenter.getY() + flyUpHeight.get();
        double hoverZ = currentBuildCenter.getZ() + 0.5;
        
        mc.player.setPosition(hoverX, hoverY, hoverZ);
        mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(hoverX, hoverY, hoverZ, false, false));
        
        // Clear retry data for new chunk
        failedPlacements.clear();
        retryDelays.clear();
    }

    private void placeBlock(BlockPos pos) {
        // Check if block is already placed or if position is replaceable
        if (!isReplaceable(pos)) {
            return;
        }
        
        int slot = findBlockInHotbar();
        if (slot == -1) {
            if (autoEquipBlocks.get()) {
                equipBuildingBlocks();
                slot = findBlockInHotbar();
                if (slot == -1) {
                    stopBuilding();
                    return;
                }
            } else {
                stopBuilding();
                return;
            }
        }

        InvUtils.swap(slot, true);
        
        BlockHitResult hitResult = new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false);
        mc.getNetworkHandler().sendPacket(new PlayerInteractBlockC2SPacket(Hand.MAIN_HAND, hitResult, 0));
    }

    private int findBlockInHotbar() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.getItem() instanceof BlockItem) {
                if (blocks.get().contains(((BlockItem) stack.getItem()).getBlock())) {
                    return i;
                }
            }
        }
        return -1;
    }

    private int countBuildingBlocks() {
        int count = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.getItem() instanceof BlockItem) {
                if (blocks.get().contains(((BlockItem) stack.getItem()).getBlock())) {
                    count += stack.getCount();
                }
            }
        }
        return count;
    }

    private void platformCompleted() {
        if (mode.get() == ModuleMode.PlatformBuilder) {
            completedPlatforms++;
            if (!platformsToBuild.isEmpty()) platformsToBuild.poll();

            if (platformsToBuild.isEmpty()) {
                stopBuilding();
            } else {
                isBuilding = false;
                isWaiting = true;
                waitTicks = 0;
            }
        } else {
            currentChunkIndex++;
            if (currentChunkIndex >= chunkQueue.size()) {
                stopBuilding();
            } else {
                targetPosition = chunkQueue.get(currentChunkIndex);
                isBuilding = false;
                isWaiting = true;
                waitTicks = 0;
            }
        }
    }

    private void stopBuilding() {
        isBuilding = false;
        isRestocking = false;
        isWaiting = false;
        isMoving = false;
        currentPlatformBlocks.clear();
        targetPosition = null;
        failedPlacements.clear();
        retryDelays.clear();
        if (mode.get() == ModuleMode.DiffBuilder && currentChunkIndex >= chunkQueue.size()) {
            info("Build complete!");
        } else if (mode.get() == ModuleMode.PlatformBuilder && platformsToBuild.isEmpty()) {
            info("All platforms built!");
        }
    }

    // ========== RESTOCK METHODS ==========
    
    private int findShulkerInInventory() {
        for (int i = 0; i < 36; i++) {
            if (mc.player.getInventory().getStack(i).getItem() == Items.SHULKER_BOX) {
                return i;
            }
        }
        return -1;
    }

    private BlockPos findShulkerPlacePos() {
        // Place shulker at Y=318, at player's current X,Z
        int placeY = 318;
        BlockPos pos = new BlockPos((int) mc.player.getX(), placeY, (int) mc.player.getZ());
        
        // Find a solid block to place on
        for (int y = placeY - 1; y >= placeY - 5; y--) {
            BlockPos checkPos = new BlockPos(pos.getX(), y, pos.getZ());
            if (!mc.world.getBlockState(checkPos).isAir()) {
                return new BlockPos(pos.getX(), y + 1, pos.getZ());
            }
        }
        
        // If no block found, just return the position - will place in air
        return pos;
    }

    private void startRestockSequence() {
        if (!autoRestock.get()) return;
        
        isRestocking = true;
        isBuilding = false;
        restockCycleTicks = 0;
        restockStep = 0;
        placingShulker = true;
        
        shulkerPlacePos = findShulkerPlacePos();
        shulkerSlot = findShulkerInInventory();
        
        if (shulkerSlot == -1) {
            isRestocking = false;
            return;
        }
        
        placeShulkerBox();
    }

    private void placeShulkerBox() {
        // Teleport to Y=320 to place shulker
        double teleportX = shulkerPlacePos.getX() + 0.5;
        double teleportY = 320;
        double teleportZ = shulkerPlacePos.getZ() + 0.5;
        
        mc.player.setPosition(teleportX, teleportY, teleportZ);
        mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(teleportX, teleportY, teleportZ, false, false));
        
        InvUtils.swap(shulkerSlot, true);
        
        // Place shulker box facing DOWN
        BlockHitResult hitResult = new BlockHitResult(
            Vec3d.ofCenter(shulkerPlacePos), 
            Direction.DOWN,
            shulkerPlacePos, 
            false
        );
        mc.getNetworkHandler().sendPacket(new PlayerInteractBlockC2SPacket(Hand.MAIN_HAND, hitResult, 0));
        
        placingShulker = false;
    }

    private void executeRestockCycle() {
        restockCycleTicks++;
        if (restockCycleTicks < 10) return;
        restockCycleTicks = 0;
        
        switch (restockStep) {
            case 0:
                if (mc.world.getBlockState(shulkerPlacePos).getBlock() == Blocks.SHULKER_BOX) {
                    mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, 
                        new BlockHitResult(Vec3d.ofCenter(shulkerPlacePos), Direction.UP, shulkerPlacePos, false));
                    restockStep++;
                }
                break;
                
            case 1:
                if (mc.player.currentScreenHandler instanceof GenericContainerScreenHandler handler) {
                    for (int i = 0; i < handler.getInventory().size(); i++) {
                        ItemStack stack = handler.getSlot(i).getStack();
                        if (!stack.isEmpty()) {
                            mc.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, mc.player);
                            try { Thread.sleep(10); } catch (InterruptedException ignored) {}
                        }
                    }
                    restockStep++;
                }
                break;
                
            case 2:
                mc.player.closeHandledScreen();
                restockStep++;
                break;
                
            case 3:
                if (mc.world.getBlockState(shulkerPlacePos).getBlock() == Blocks.SHULKER_BOX) {
                    mc.interactionManager.attackBlock(shulkerPlacePos, Direction.UP);
                    restockStep = 0;
                    
                    if (countBuildingBlocks() >= targetBlocks.get()) {
                        isRestocking = false;
                        isWaiting = true;
                        waitTicks = 0;
                    } else {
                        shulkerSlot = findShulkerInInventory();
                        if (shulkerSlot == -1) {
                            isRestocking = false;
                            isWaiting = true;
                            waitTicks = 0;
                        } else {
                            shulkerPlacePos = findShulkerPlacePos();
                            placeShulkerBox();
                        }
                    }
                }
                break;
        }
    }

    private void finishRestockSequence() {
        isRestocking = false;
        
        if (autoEquipBlocks.get()) {
            equipBuildingBlocks();
        }
        
        if (mode.get() == ModuleMode.PlatformBuilder) {
            if (!platformsToBuild.isEmpty()) {
                targetPosition = platformsToBuild.peek().center;
                startMoving();
            }
        } else {
            if (currentChunkIndex < chunkQueue.size()) {
                targetPosition = chunkQueue.get(currentChunkIndex);
                startMoving();
            }
        }
    }

    // ========== TICK HANDLER ==========
    
    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;
        if (placingShulker) return;

        // Update retry delays
        retryDelays.replaceAll((pos, delay) -> delay - 1);
        retryDelays.entrySet().removeIf(entry -> entry.getValue() <= 0);

        if (isMoving) {
            if (targetPosition != null) moveToTarget(targetPosition);
            return;
        }

        if (isWaiting) {
            waitTicks++;
            if (waitTicks >= (isRestocking ? waitAfterRestock.get() : (mode.get() == ModuleMode.PlatformBuilder ? waitAfterPlatform.get() : 5))) {
                isWaiting = false;
                waitTicks = 0;
                if (isRestocking) {
                    finishRestockSequence();
                } else {
                    if (mode.get() == ModuleMode.PlatformBuilder) {
                        if (!platformsToBuild.isEmpty()) {
                            targetPosition = platformsToBuild.peek().center;
                            startMoving();
                        }
                    } else {
                        if (currentChunkIndex < chunkQueue.size()) {
                            targetPosition = chunkQueue.get(currentChunkIndex);
                            startMoving();
                        }
                    }
                }
            }
            return;
        }

        if (!isBuilding && !isRestocking && !isMoving && !isWaiting) {
            if (mode.get() == ModuleMode.PlatformBuilder) {
                if (!platformsToBuild.isEmpty()) {
                    targetPosition = platformsToBuild.peek().center;
                    startMoving();
                }
            } else if (shapeGenerated && currentChunkIndex < chunkQueue.size()) {
                targetPosition = chunkQueue.get(currentChunkIndex);
                startMoving();
            }
        }

        if (isBuilding && !isRestocking) {
            if (autoRestock.get() && countBuildingBlocks() < restockThreshold.get()) {
                startRestockSequence();
                return;
            }
            
            if (autoEquipBlocks.get() && findBlockInHotbar() == -1) {
                equipBuildingBlocks();
                if (findBlockInHotbar() == -1) {
                    stopBuilding();
                    return;
                }
            }

            ticksSinceLastPlace++;
            if (ticksSinceLastPlace >= 1) {
                if (mode.get() == ModuleMode.PlatformBuilder) {
                    int toPlace = blocksPerTick.get();
                    int placed = 0;
                    
                    while (placed < toPlace && currentBlockIndex < currentPlatformBlocks.size()) {
                        BlockPos pos = currentPlatformBlocks.get(currentBlockIndex);
                        
                        // Check if block can be placed (air or water)
                        if (isReplaceable(pos)) {
                            // Check if we need to retry this block
                            Integer retryDelay = retryDelays.get(pos);
                            if (retryDelay == null || retryDelay <= 0) {
                                placeBlock(pos);
                                placed++;
                                currentBlockIndex++;
                                
                                // Add small delay after placing to prevent packet overflow
                                try { Thread.sleep(5); } catch (InterruptedException ignored) {}
                            } else {
                                // Skip this block for now, move to next
                                currentBlockIndex++;
                            }
                        } else {
                            // Block already placed, move to next
                            currentBlockIndex++;
                        }
                    }
                    
                    if (currentBlockIndex >= currentPlatformBlocks.size()) {
                        // Verify all blocks in platform are placed
                        boolean allPlaced = true;
                        for (BlockPos pos : currentPlatformBlocks) {
                            if (isReplaceable(pos)) {
                                allPlaced = false;
                                // Add failed block to retry queue
                                if (!retryDelays.containsKey(pos)) {
                                    failedPlacements.put(pos, failedPlacements.getOrDefault(pos, 0) + 1);
                                    retryDelays.put(pos, placeRetryDelay.get());
                                }
                                break;
                            }
                        }
                        
                        if (allPlaced) {
                            platformCompleted();
                        } else {
                            // Reset index to retry failed blocks
                            currentBlockIndex = 0;
                        }
                    }
                } else {
                    int toPlace = blocksPerTick.get();
                    int placed = 0;
                    List<BlockPos> tempQueue = new ArrayList<>(buildQueue);
                    
                    for (BlockPos pos : tempQueue) {
                        if (placed >= toPlace) break;
                        
                        if (isReplaceable(pos)) {
                            Integer retryDelay = retryDelays.get(pos);
                            if (retryDelay == null || retryDelay <= 0) {
                                placeBlock(pos);
                                buildQueue.remove(pos);
                                placed++;
                                
                                // Add small delay after placing to prevent packet overflow
                                try { Thread.sleep(5); } catch (InterruptedException ignored) {}
                            }
                        } else {
                            buildQueue.remove(pos);
                        }
                    }
                    
                    if (buildQueue.isEmpty()) {
                        platformCompleted();
                    }
                }
                ticksSinceLastPlace = 0;
            }
        } else if (isRestocking) {
            executeRestockCycle();
        }
    }

    // ========== STATUS METHODS ==========
    
    public String getStatus() {
        if (mode.get() == ModuleMode.PlatformBuilder) {
            if (isMoving) return "Moving";
            if (isWaiting) return "Waiting";
            if (isRestocking) return "Restocking";
            if (isBuilding) return "Building " + completedPlatforms + "/" + totalPlatforms;
        } else {
            if (isMoving) return "Moving";
            if (isWaiting) return "Waiting";
            if (isRestocking) return "Restocking";
            if (isBuilding) return "Chunk " + (currentChunkIndex + 1) + "/" + chunkQueue.size();
            if (!shapeGenerated) return "Generating";
        }
        return "Idle";
    }

    public int getProgressPercentage() {
        if (mode.get() == ModuleMode.PlatformBuilder) {
            if (totalPlatforms == 0) return 0;
            return (completedPlatforms * 100) / totalPlatforms;
        } else {
            if (chunkQueue.isEmpty()) return 0;
            return (currentChunkIndex * 100) / chunkQueue.size();
        }
    }
}