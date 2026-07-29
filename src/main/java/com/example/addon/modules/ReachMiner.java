package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.Freecam;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Method;
import java.util.*;

public class ReachMiner extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgSelection = settings.createGroup("Block Selection");
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Double> triggerRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("trigger-range")
        .description("Only starts when you try to mine this far away or farther.")
        .defaultValue(6.0)
        .min(0.0)
        .sliderRange(0.0, 12.0)
        .build()
    );

    private final Setting<Integer> waitTicks = sgGeneral.add(new IntSetting.Builder()
        .name("wait-ticks")
        .description("How many ticks to wait before packet mining.")
        .defaultValue(2)
        .range(0, 10)
        .sliderRange(0, 10)
        .build()
    );

    private final Setting<Integer> maxBlocks = sgGeneral.add(new IntSetting.Builder()
        .name("max-blocks")
        .description("How many matching nearby blocks to mine in one run.")
        .defaultValue(1)
        .range(1, 64)
        .sliderRange(1, 16)
        .build()
    );

    private final Setting<Integer> clusterRadius = sgGeneral.add(new IntSetting.Builder()
        .name("cluster-radius")
        .description("Search radius for extra matching blocks.")
        .defaultValue(4)
        .range(1, 8)
        .sliderRange(1, 8)
        .visible(() -> maxBlocks.get() > 1)
        .build()
    );

    private final Setting<Boolean> clusterNonConnected = sgGeneral.add(new BoolSetting.Builder()
        .name("cluster-non-connected")
        .description("Also mine blocks that are within radius but not connected to the original.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> doubleMine = sgGeneral.add(new BoolSetting.Builder()
        .name("double-mine")
        .description("Mines up to 2 nearby blocks at the same time when possible.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Double> doubleMineRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("double-mine-range")
        .description("Maximum eye distance for the second block from your current teleported spot.")
        .defaultValue(4.5)
        .range(1.0, 6.0)
        .sliderRange(1.0, 6.0)
        .visible(doubleMine::get)
        .build()
    );

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("rotate")
        .description("Rotate to the target block before mining.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> retryTicks = sgGeneral.add(new IntSetting.Builder()
        .name("retry-ticks")
        .description("Ticks between packet mine retries.")
        .defaultValue(2)
        .range(1, 10)
        .sliderRange(1, 10)
        .build()
    );

    private final Setting<Integer> timeoutTicks = sgGeneral.add(new IntSetting.Builder()
        .name("timeout-ticks")
        .description("Skip a block if it takes too long.")
        .defaultValue(50)
        .range(10, 200)
        .sliderRange(10, 100)
        .build()
    );

    private final Setting<Boolean> mineStandingBlockLast = sgGeneral.add(new BoolSetting.Builder()
        .name("mine-standing-last")
        .description("Mines the block you're standing on after all other selected blocks.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> topDownMining = sgGeneral.add(new BoolSetting.Builder()
        .name("top-down-mining")
        .description("Mine from the top block downward (highest Y first).")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> addBlockKey = sgSelection.add(new IntSetting.Builder()
        .name("add-block-key")
        .description("Key to add the block you're looking at to the selection list (GLFW key code).")
        .defaultValue(GLFW.GLFW_KEY_UNKNOWN)
        .min(0)
        .max(348)
        .build()
    );

    private final Setting<Integer> removeBlockKey = sgSelection.add(new IntSetting.Builder()
        .name("remove-block-key")
        .description("Key to remove the block you're looking at from the selection list (GLFW key code).")
        .defaultValue(GLFW.GLFW_KEY_UNKNOWN)
        .min(0)
        .max(348)
        .build()
    );

    private final Setting<Integer> clearSelectionKey = sgSelection.add(new IntSetting.Builder()
        .name("clear-selection-key")
        .description("Key to clear all selected blocks (GLFW key code).")
        .defaultValue(GLFW.GLFW_KEY_UNKNOWN)
        .min(0)
        .max(348)
        .build()
    );

    private final Setting<Boolean> renderSelected = sgRender.add(new BoolSetting.Builder()
        .name("render-selected")
        .description("Renders the selected blocks.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> render = sgRender.add(new BoolSetting.Builder()
        .name("render")
        .description("Renders the current target and queued targets.")
        .defaultValue(true)
        .build()
    );

    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode")
        .description("How the render boxes are drawn.")
        .defaultValue(ShapeMode.Both)
        .build()
    );

    private final Setting<SettingColor> currentColor = sgRender.add(new ColorSetting.Builder()
        .name("current-color")
        .description("Color for the block being mined.")
        .defaultValue(new SettingColor(255, 0, 0, 80))
        .build()
    );

    private final Setting<SettingColor> queueColor = sgRender.add(new ColorSetting.Builder()
        .name("queue-color")
        .description("Color for queued blocks.")
        .defaultValue(new SettingColor(255, 180, 0, 40))
        .build()
    );

    private final Setting<SettingColor> originColor = sgRender.add(new ColorSetting.Builder()
        .name("origin-color")
        .description("Color for the saved start position.")
        .defaultValue(Color.MAGENTA)
        .build()
    );

    private final Setting<SettingColor> selectedBlockColor = sgRender.add(new ColorSetting.Builder()
        .name("selected-block-color")
        .description("Color for manually selected blocks.")
        .defaultValue(new SettingColor(0, 255, 0, 100))
        .build()
    );

    private final Setting<SettingColor> standingBlockColor = sgRender.add(new ColorSetting.Builder()
        .name("standing-block-color")
        .description("Color for the block you're standing on.")
        .defaultValue(new SettingColor(255, 255, 0, 100))
        .build()
    );

    private enum Stage {
        IDLE,
        MOVING_TO_TARGET,
        WAITING,
        MINING,
        MOVING_HOME
    }

    private static class ToolPlan {
        int selectedHotbarSlot = -1;
        int inventorySlot = -1;
        boolean switchedHotbar;
        boolean swappedInventory;
    }

    // HighwayBuilder-style DoubleMineBlock class
    public static class DoubleMineBlock {
        public static boolean rateLimited = false;
        public final BlockPos blockPos;
        public final BlockState blockState;

        private final Block block;
        private final Direction direction;
        private final ReachMiner module;

        private int normalStartTime, packetStartTime;
        private boolean packet;
        private boolean finished;

        public DoubleMineBlock(ReachMiner module, BlockPos pos) {
            this.module = module;
            this.blockPos = pos;
            this.blockState = module.mc.world.getBlockState(this.blockPos);
            this.block = this.blockState.getBlock();
            this.direction = BlockUtils.getDirection(pos);
            this.packet = false;
            this.finished = false;
        }

        public DoubleMineBlock startDestroying() {
            if (module.mc.getNetworkHandler() != null) {
                module.mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(
                    PlayerActionC2SPacket.Action.START_DESTROY_BLOCK,
                    this.blockPos,
                    this.direction
                ));
            }
            normalStartTime = module.mc.player.age;
            return this;
        }

        public DoubleMineBlock stopDestroying() {
            if (module.mc.getNetworkHandler() != null) {
                module.mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(
                    PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK,
                    this.blockPos,
                    this.direction
                ));
            }
            return this;
        }

        public DoubleMineBlock packetMine() {
            packetStartTime = module.mc.player.age;
            packet = true;
            finished = true;
            return stopDestroying();
        }

        public boolean isReady() {
            return progress() >= 0.7; // Fast break enabled by default
        }

        public boolean shouldRemove() {
            double dx = blockPos.getX() + direction.getOffsetX() - module.mc.player.getEyePos().x;
            double dy = blockPos.getY() + direction.getOffsetY() - module.mc.player.getEyePos().y;
            double dz = blockPos.getZ() + direction.getOffsetZ() - module.mc.player.getEyePos().z;
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            
            boolean distanceCheck = !packet && distance > module.mc.player.getBlockInteractionRange();
            boolean timeout = progress() > 2 && (module.mc.player.age - (packet ? packetStartTime : normalStartTime) > module.timeoutTicks.get());

            return distanceCheck || timeout || finished;
        }

        public double progress() {
            int slot = module.mc.player.getInventory().getSelectedSlot();
            return BlockUtils.getBreakDelta(slot, blockState) * ((module.mc.player.age - (packet ? packetStartTime : normalStartTime)) + 1);
        }
    }

    private final Deque<BlockPos> queue = new ArrayDeque<>();
    private final List<Vec3d> movePath = new ArrayList<>();
    private final Set<BlockPos> selectedBlocks = new HashSet<>();
    private BlockPos standingBlock;
    private boolean addKeyPressed = false;
    private boolean removeKeyPressed = false;
    private boolean clearKeyPressed = false;

    private Stage stage = Stage.IDLE;

    private BlockPos currentTarget;
    private BlockState currentState;
    private BlockPos secondaryTarget;
    private BlockState secondaryState;
    private Vec3d startPos;
    private Vec3d cameraAnchor;
    private ToolPlan toolPlan;

    // Double mining variables
    private DoubleMineBlock normalMining;
    private DoubleMineBlock packetMining;
    private int breakTimer;

    private int pathIndex;
    private int waitTimer;
    private int mineStartTick;
    private int secondaryMineStartTick;
    private boolean freecamEnabledByMod;

    public ReachMiner() {
        super(AddonTemplate.MINING, "reach-miner", "Teleports to far blocks, mines them, and returns to your start.");
    }

    @Override
    public void onActivate() {
        reset(false);
    }

    @Override
    public void onDeactivate() {
        reset(true);
    }

    @EventHandler
    private void onStartBreakingBlock(StartBreakingBlockEvent event) {
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) return;

        if (stage != Stage.IDLE) {
            event.cancel();
            return;
        }

        BlockPos clicked = new BlockPos(event.blockPos);
        BlockState state = mc.world.getBlockState(clicked);

        if (!BlockUtils.canBreak(clicked, state)) return;
        if (distanceTo(clicked) < triggerRange.get()) return;

        event.cancel();
        beginRun(clicked, state);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) return;
        
        handleBlockSelection();
        
        if (stage == Stage.IDLE) return;

        keepCameraAnchored();

        // Handle break timer for double mining
        if (breakTimer > 0) {
            breakTimer--;
        }

        switch (stage) {
            case MOVING_TO_TARGET -> tickMoveToTarget();
            case WAITING -> tickWaiting();
            case MINING -> tickMining();
            case MOVING_HOME -> tickMoveHome();
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!render.get() && !renderSelected.get()) return;
        
        if (stage != Stage.IDLE && render.get()) {
            if (startPos != null) {
                double s = 0.3;
                event.renderer.box(
                    startPos.x - s, startPos.y, startPos.z - s,
                    startPos.x + s, startPos.y + 1.8, startPos.z + s,
                    originColor.get(), originColor.get(), shapeMode.get(), 0
                );
            }

            if (currentTarget != null) {
                event.renderer.box(currentTarget, currentColor.get(), currentColor.get(), shapeMode.get(), 0);
            }

            if (secondaryTarget != null) {
                event.renderer.box(secondaryTarget, currentColor.get(), currentColor.get(), shapeMode.get(), 0);
            }

            for (BlockPos pos : queue) {
                event.renderer.box(pos, queueColor.get(), queueColor.get(), shapeMode.get(), 0);
            }
        }
        
        if (renderSelected.get()) {
            for (BlockPos pos : selectedBlocks) {
                event.renderer.box(pos, selectedBlockColor.get(), selectedBlockColor.get(), shapeMode.get(), 0);
            }
            
            if (standingBlock != null) {
                event.renderer.box(standingBlock, standingBlockColor.get(), standingBlockColor.get(), shapeMode.get(), 0);
            }
        }
    }

    private void handleBlockSelection() {
        if (mc.player == null || mc.world == null || mc.crosshairTarget == null) return;
        
        // Add block
        if (addBlockKey.get() != GLFW.GLFW_KEY_UNKNOWN && GLFW.glfwGetKey(mc.getWindow().getHandle(), addBlockKey.get()) == GLFW.GLFW_PRESS) {
            if (!addKeyPressed && mc.crosshairTarget instanceof BlockHitResult) {
                BlockPos pos = ((BlockHitResult) mc.crosshairTarget).getBlockPos();
                if (pos != null && !selectedBlocks.contains(pos)) {
                    selectedBlocks.add(pos);
                    info("Added block at " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + " to selection.");
                }
                addKeyPressed = true;
            }
        } else {
            addKeyPressed = false;
        }
        
        // Remove block
        if (removeBlockKey.get() != GLFW.GLFW_KEY_UNKNOWN && GLFW.glfwGetKey(mc.getWindow().getHandle(), removeBlockKey.get()) == GLFW.GLFW_PRESS) {
            if (!removeKeyPressed && mc.crosshairTarget instanceof BlockHitResult) {
                BlockPos pos = ((BlockHitResult) mc.crosshairTarget).getBlockPos();
                if (pos != null && selectedBlocks.remove(pos)) {
                    info("Removed block at " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + " from selection.");
                }
                removeKeyPressed = true;
            }
        } else {
            removeKeyPressed = false;
        }
        
        // Clear selection
        if (clearSelectionKey.get() != GLFW.GLFW_KEY_UNKNOWN && GLFW.glfwGetKey(mc.getWindow().getHandle(), clearSelectionKey.get()) == GLFW.GLFW_PRESS) {
            if (!clearKeyPressed) {
                selectedBlocks.clear();
                info("Cleared all selected blocks.");
                clearKeyPressed = true;
            }
        } else {
            clearKeyPressed = false;
        }
    }

    private void beginRun(BlockPos firstTarget, BlockState firstState) {
        reset(false);

        startPos = playerPos();
        cameraAnchor = startPos.add(0.0, 1.8, 0.0);

        // Get the block we're standing on
        standingBlock = new BlockPos(mc.player.getBlockX(), mc.player.getBlockY() - 1, mc.player.getBlockZ());
        
        queue.addAll(collectTargets(firstTarget, firstState.getBlock()));
        
        // Also add manually selected blocks that match the same type
        for (BlockPos pos : selectedBlocks) {
            BlockState state = mc.world.getBlockState(pos);
            if (state.getBlock() == firstState.getBlock() && BlockUtils.canBreak(pos, state)) {
                if (!queue.contains(pos)) {
                    queue.add(pos);
                }
            }
        }
        
        // Add standing block to queue if enabled and it's the same type
        if (mineStandingBlockLast.get() && standingBlock != null) {
            BlockState standingState = mc.world.getBlockState(standingBlock);
            if (standingState.getBlock() == firstState.getBlock() && BlockUtils.canBreak(standingBlock, standingState)) {
                // Add to end of queue to mine last
                queue.addLast(standingBlock);
            }
        }
        
        if (queue.isEmpty()) {
            error("No valid targets found.");
            reset(false);
            return;
        }

        // Order the queue with top-down option
        List<BlockPos> ordered;
        if (topDownMining.get()) {
            // Sort by Y level descending (highest first)
            ordered = new ArrayList<>(queue);
            ordered.sort((a, b) -> Integer.compare(b.getY(), a.getY()));
        } else {
            // Original behavior: order by shortest route
            ordered = orderByShortestRoute(new ArrayList<>(queue), startPos);
        }
        
        queue.clear();
        queue.addAll(ordered);

        enableCameraAnchor();
        startNextTarget();
    }

    private void startNextTarget() {
        restoreTool();
        clearActiveTargets();

        BlockPos nextTarget = queue.poll();
        if (nextTarget == null) {
            beginReturn();
            return;
        }

        currentTarget = nextTarget;
        currentState = mc.world.getBlockState(currentTarget);

        if (currentState.isAir() || !BlockUtils.canBreak(currentTarget, currentState)) {
            startNextTarget();
            return;
        }

        movePath.clear();
        // ALWAYS teleport on top of the target block
        Vec3d abovePos = new Vec3d(
            currentTarget.getX() + 0.5,
            currentTarget.getY() + 1, // Stand on top of the block
            currentTarget.getZ() + 0.5
        );
        movePath.add(abovePos);
        
        pathIndex = 0;
        stage = Stage.MOVING_TO_TARGET;
    }

    private void beginReturn() {
        restoreTool();
        clearActiveTargets();

        movePath.clear();
        
        // Return to 0.5 blocks above start position
        Vec3d returnPos = startPos.add(0, 0.5, 0);
        buildAxisPath(playerPos(), returnPos, movePath);
        pathIndex = 0;
        stage = Stage.MOVING_HOME;
    }

    private void tickMoveToTarget() {
        if (stepPath()) return;
        waitTimer = waitTicks.get();
        stage = Stage.WAITING;
    }

    private void tickMoveHome() {
        if (stepPath()) return;
        reset(false);
    }

    private boolean stepPath() {
        if (pathIndex >= movePath.size()) return false;

        teleportTo(movePath.get(pathIndex));
        pathIndex++;
        return pathIndex < movePath.size();
    }

    private void tickWaiting() {
        if (currentTarget == null) {
            beginReturn();
            return;
        }

        if (mc.world.getBlockState(currentTarget).isAir()) {
            startNextTarget();
            return;
        }

        if (waitTimer > 0) {
            waitTimer--;
            return;
        }

        if (!equipBestTool(currentState)) {
            error("No usable mining tool found.");
            beginReturn();
            return;
        }

        mineStartTick = mc.player.age;
        
        // Start double mining like HighwayBuilder
        if (doubleMine.get()) {
            normalMining = null;
            packetMining = null;
            breakTimer = 0;
        }
        
        fillOpenMiningSlots();
        sendInitialMinePackets();
        stage = Stage.MINING;
    }

    private void tickMining() {
        if (currentTarget == null && secondaryTarget == null) {
            if (queue.isEmpty()) beginReturn();
            else startNextTarget();
            return;
        }

        // Always teleport on top of the primary target before mining
        if (currentTarget != null) {
            Vec3d abovePos = new Vec3d(
                currentTarget.getX() + 0.5,
                currentTarget.getY() + 1,
                currentTarget.getZ() + 0.5
            );
            teleportTo(abovePos);
        }

        // Handle double mining like HighwayBuilder
        if (doubleMine.get()) {
            tickDoubleMining();
        } else {
            // Single mining logic
            boolean changed = false;

            if (currentTarget != null && shouldDropTarget(currentTarget, currentState, mineStartTick)) {
                clearPrimaryTarget();
                changed = true;
            }

            if (secondaryTarget != null && shouldDropTarget(secondaryTarget, secondaryState, secondaryMineStartTick)) {
                clearSecondaryTarget();
                changed = true;
            }

            if (changed) {
                fillOpenMiningSlots();
            }

            if (currentTarget == null && secondaryTarget == null) {
                if (queue.isEmpty()) beginReturn();
                else startNextTarget();
                return;
            }

            int activeCount = getActiveTargetCount();

            if (currentTarget != null && shouldRetry(mineStartTick)) {
                sendMinePackets(currentTarget, rotate.get() && activeCount == 1);
            }

            if (secondaryTarget != null && shouldRetry(secondaryMineStartTick)) {
                sendMinePackets(secondaryTarget, rotate.get() && activeCount == 1);
            }
        }
    }

    // HighwayBuilder-style double mining tick
    private void tickDoubleMining() {
        if (breakTimer > 0) return;
        
        // Check if current target is still there
        if (currentTarget != null) {
            BlockState state = mc.world.getBlockState(currentTarget);
            if (state.isAir()) {
                clearPrimaryTarget();
                if (queue.isEmpty()) beginReturn();
                else startNextTarget();
                return;
            }
        }
        
        // Check if normal mining is done
        if (normalMining != null && normalMining.shouldRemove()) {
            normalMining = null;
        }
        
        // Check if packet mining is done
        if (packetMining != null && packetMining.shouldRemove()) {
            packetMining = null;
        }
        
        // Start new double mining if needed
        if (currentTarget != null) {
            if (normalMining == null && packetMining == null) {
                normalMining = new DoubleMineBlock(this, currentTarget).startDestroying();
                breakTimer = 1;
            } 
            // If normal mining is ready, do packet mine
            else if (normalMining != null && packetMining == null && normalMining.isReady()) {
                packetMining = normalMining.packetMine();
                normalMining = null;
                breakTimer = 1;
            }
        }
        
        // Check timeout for primary target
        if (currentTarget != null && mc.player.age - mineStartTick > timeoutTicks.get()) {
            clearPrimaryTarget();
            if (queue.isEmpty()) beginReturn();
            else startNextTarget();
        }
        
        // Handle secondary target mining if enabled
        if (doubleMine.get() && secondaryTarget != null) {
            if (shouldDropTarget(secondaryTarget, secondaryState, secondaryMineStartTick)) {
                clearSecondaryTarget();
                fillOpenMiningSlots();
            } else {
                sendMinePackets(secondaryTarget, false);
            }
        }
    }

    private void fillOpenMiningSlots() {
        if (currentTarget == null) {
            BlockPos next = pollReachableQueuedTarget();
            if (next != null) {
                currentTarget = next;
                currentState = mc.world.getBlockState(currentTarget);
                mineStartTick = mc.player.age;
                normalMining = null;
                packetMining = null;
                breakTimer = 0;
            }
        }

        if (doubleMine.get() && secondaryTarget == null) {
            BlockPos next = pollReachableQueuedTarget();
            if (next != null) {
                secondaryTarget = next;
                secondaryState = mc.world.getBlockState(secondaryTarget);
                secondaryMineStartTick = mc.player.age;
            }
        }
    }

    private void sendInitialMinePackets() {
        if (doubleMine.get()) {
            if (currentTarget != null) {
                normalMining = new DoubleMineBlock(this, currentTarget).startDestroying();
                breakTimer = 1;
            }
        } else {
            int activeCount = getActiveTargetCount();
            if (currentTarget != null) {
                sendMinePackets(currentTarget, rotate.get() && activeCount == 1);
            }
            if (secondaryTarget != null) {
                sendMinePackets(secondaryTarget, rotate.get() && activeCount == 1);
            }
        }
    }

    private boolean shouldDropTarget(BlockPos target, BlockState originalState, int startedAt) {
        BlockState latestState = mc.world.getBlockState(target);
        if (latestState.isAir() || latestState.getBlock() != originalState.getBlock()) return true;
        if (mc.player.age - startedAt > timeoutTicks.get()) return true;
        return false;
    }

    private boolean shouldRetry(int startedAt) {
        int age = mc.player.age - startedAt;
        return age > 0 && age % retryTicks.get() == 0;
    }

    private void sendMinePackets(BlockPos target, boolean allowRotate) {
        Runnable mine = () -> {
            mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(
                PlayerActionC2SPacket.Action.START_DESTROY_BLOCK,
                target,
                Direction.UP
            ));

            mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(
                PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK,
                target,
                Direction.UP
            ));

            mc.player.swingHand(Hand.MAIN_HAND);
        };

        if (allowRotate) {
            Rotations.rotate(Rotations.getYaw(target), Rotations.getPitch(target), mine);
        } else {
            mine.run();
        }
    }

    private boolean equipBestTool(BlockState state) {
        if (toolPlan != null) return true;

        int selected = mc.player.getInventory().getSelectedSlot();
        int bestSlot = -1;
        float bestSpeed = 1.0f;

        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.isEmpty()) continue;

            float speed = stack.getMiningSpeedMultiplier(state);
            if (!stack.isSuitableFor(state) && speed <= bestSpeed) continue;

            if (speed > bestSpeed) {
                bestSpeed = speed;
                bestSlot = i;
            }
        }

        if (bestSlot == -1) return false;

        toolPlan = new ToolPlan();

        if (bestSlot < 9) {
            toolPlan.selectedHotbarSlot = bestSlot;
            if (bestSlot != selected) {
                InvUtils.swap(bestSlot, true);
                toolPlan.switchedHotbar = true;
            }
        } else {
            toolPlan.selectedHotbarSlot = selected;
            toolPlan.inventorySlot = bestSlot;
            InvUtils.quickSwap().fromHotbar(selected).to(bestSlot);
            toolPlan.swappedInventory = true;
        }

        return true;
    }

    private void restoreTool() {
        if (toolPlan == null) return;

        if (toolPlan.switchedHotbar) {
            InvUtils.swapBack();
        }

        if (toolPlan.swappedInventory) {
            InvUtils.quickSwap().fromHotbar(toolPlan.selectedHotbarSlot).to(toolPlan.inventorySlot);
        }

        toolPlan = null;
    }

    private void enableCameraAnchor() {
        Freecam freecam = Modules.get().get(Freecam.class);
        if (freecam == null) return;

        if (!freecam.isActive()) {
            freecam.toggle();
            freecamEnabledByMod = true;
        }

        setFreecamPosition(freecam, cameraAnchor);
    }

    private void keepCameraAnchored() {
        if (cameraAnchor == null) return;

        Freecam freecam = Modules.get().get(Freecam.class);
        if (freecam == null || !freecam.isActive()) return;

        setFreecamPosition(freecam, cameraAnchor);
    }

    private void disableCameraAnchor() {
        if (!freecamEnabledByMod) return;

        Freecam freecam = Modules.get().get(Freecam.class);
        if (freecam != null && freecam.isActive()) {
            freecam.toggle();
        }

        freecamEnabledByMod = false;
    }

    private void setFreecamPosition(Freecam freecam, Vec3d pos) {
        try {
            Object posField = freecam.getClass().getField("pos").get(freecam);
            Object prevPosField = freecam.getClass().getField("prevPos").get(freecam);

            Method setMethod = posField.getClass().getMethod("set", double.class, double.class, double.class);
            setMethod.invoke(posField, pos.x, pos.y, pos.z);
            setMethod.invoke(prevPosField, pos.x, pos.y, pos.z);
        } catch (Exception ignored) {
        }
    }

    private void teleportTo(Vec3d pos) {
        if (mc.player == null || mc.player.networkHandler == null) return;

        mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
            pos.x,
            pos.y,
            pos.z,
            mc.player.isOnGround(),
            false
        ));

        mc.player.setPosition(pos.x, pos.y, pos.z);
    }

    private List<BlockPos> collectTargets(BlockPos start, Block blockType) {
        List<BlockPos> found = new ArrayList<>();
        
        if (clusterNonConnected.get()) {
            // Search in a cube radius for any matching blocks (not just connected)
            for (int x = -clusterRadius.get(); x <= clusterRadius.get(); x++) {
                for (int y = -clusterRadius.get(); y <= clusterRadius.get(); y++) {
                    for (int z = -clusterRadius.get(); z <= clusterRadius.get(); z++) {
                        BlockPos pos = start.add(x, y, z);
                        if (manhattan(start, pos) > clusterRadius.get()) continue;
                        
                        BlockState state = mc.world.getBlockState(pos);
                        if (state.getBlock() == blockType && BlockUtils.canBreak(pos, state)) {
                            if (!found.contains(pos)) {
                                found.add(pos);
                                if (found.size() >= maxBlocks.get()) break;
                            }
                        }
                    }
                    if (found.size() >= maxBlocks.get()) break;
                }
                if (found.size() >= maxBlocks.get()) break;
            }
        } else {
            // Original flood fill for connected blocks only
            Deque<BlockPos> search = new ArrayDeque<>();
            Set<BlockPos> visited = new HashSet<>();
            search.add(start);

            while (!search.isEmpty() && found.size() < maxBlocks.get() && visited.size() < 512) {
                BlockPos pos = search.removeFirst();
                if (!visited.add(pos)) continue;
                if (manhattan(start, pos) > clusterRadius.get()) continue;

                BlockState state = mc.world.getBlockState(pos);
                if (state.getBlock() != blockType) continue;
                if (!BlockUtils.canBreak(pos, state)) continue;

                found.add(pos);

                for (Direction direction : Direction.values()) {
                    search.addLast(pos.offset(direction));
                }
            }
        }
        
        return orderByShortestRoute(found, startPos);
    }

    private List<BlockPos> orderByShortestRoute(List<BlockPos> input, Vec3d from) {
        List<BlockPos> remaining = new ArrayList<>(input);
        List<BlockPos> ordered = new ArrayList<>();
        Vec3d cursor = from;

        while (!remaining.isEmpty()) {
            BlockPos best = null;
            double bestDistance = Double.MAX_VALUE;

            for (BlockPos pos : remaining) {
                double distance = cursor.squaredDistanceTo(getStandPos(pos));
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = pos;
                }
            }

            ordered.add(best);
            remaining.remove(best);
            cursor = getStandPos(best);
        }

        return ordered;
    }

    private BlockPos pollReachableQueuedTarget() {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;

        Iterator<BlockPos> iterator = queue.iterator();
        while (iterator.hasNext()) {
            BlockPos pos = iterator.next();
            BlockState state = mc.world.getBlockState(pos);

            if (state.isAir() || !BlockUtils.canBreak(pos, state)) {
                iterator.remove();
                continue;
            }

            double distance = distanceTo(pos);
            if (distance > doubleMineRange.get()) continue;

            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos;
            }
        }

        if (best != null) queue.remove(best);
        return best;
    }

    private void buildAxisPath(Vec3d from, Vec3d to, List<Vec3d> out) {
        Vec3d xStep = new Vec3d(to.x, from.y, from.z);
        Vec3d zStep = new Vec3d(to.x, from.y, to.z);
        Vec3d yStep = new Vec3d(to.x, to.y, to.z);

        addStepIfNeeded(out, xStep, from);
        addStepIfNeeded(out, zStep, out.isEmpty() ? from : out.get(out.size() - 1));
        addStepIfNeeded(out, yStep, out.isEmpty() ? from : out.get(out.size() - 1));
    }

    private void addStepIfNeeded(List<Vec3d> out, Vec3d next, Vec3d previous) {
        if (previous.squaredDistanceTo(next) > 0.0001) out.add(next);
    }

    private Vec3d getStandPos(BlockPos pos) {
        return new Vec3d(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5);
    }

    private Vec3d playerPos() {
        return new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
    }

    private double distanceTo(BlockPos pos) {
        return mc.player.getEyePos().distanceTo(Vec3d.ofCenter(pos));
    }

    private int manhattan(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX())
            + Math.abs(a.getY() - b.getY())
            + Math.abs(a.getZ() - b.getZ());
    }

    private int getActiveTargetCount() {
        int active = 0;
        if (currentTarget != null) active++;
        if (secondaryTarget != null) active++;
        return active;
    }

    private void clearPrimaryTarget() {
        currentTarget = null;
        currentState = null;
        mineStartTick = 0;
        normalMining = null;
        packetMining = null;
    }

    private void clearSecondaryTarget() {
        secondaryTarget = null;
        secondaryState = null;
        secondaryMineStartTick = 0;
    }

    private void clearActiveTargets() {
        clearPrimaryTarget();
        clearSecondaryTarget();
    }

    private void reset(boolean forceReturn) {
        restoreTool();

        if (forceReturn && startPos != null && mc.player != null) {
            teleportTo(startPos);
        }

        disableCameraAnchor();

        queue.clear();
        movePath.clear();
        clearActiveTargets();
        startPos = null;
        cameraAnchor = null;
        toolPlan = null;
        normalMining = null;
        packetMining = null;
        pathIndex = 0;
        waitTimer = 0;
        breakTimer = 0;
        stage = Stage.IDLE;
    }
}