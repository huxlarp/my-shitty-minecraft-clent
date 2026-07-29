package com.example.addon.modules;

import baritone.api.BaritoneAPI;
import baritone.api.pathing.goals.GoalBlock;
import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.game.ReceiveMessageEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class HomeChestShuttle extends Module {
    private static final int HOME_WAIT_TICKS = 16 * 20;
    private static final int FAST_HOME_WAIT_TICKS = 4 * 20;
    private static final int HOME_SETTLE_TICKS = 40;
    private static final int SEARCH_Y = 7;
    private static final int ACTION_DELAY = 4;
    private static final int OPEN_ACTION_DELAY = 8;
    private static final int MAX_OPEN_ATTEMPTS = 20;
    private static final double ARRIVE_DISTANCE_SQ = 12.25;
    private static final double INTERACT_DISTANCE_SQ = 20.25;
    private static final double MANUAL_TRANSFER_DISTANCE_SQ = 32 * 32;
    private static final Pattern TELEPORT_WAIT_MIN_SEC = Pattern.compile("(\\d+)\\s*m\\s*(\\d+)\\s*s");
    private static final Pattern TELEPORT_WAIT_SEC = Pattern.compile("(\\d+)\\s*s");
    private static Phase resumeAfterReconnectPhase;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<String> home1Command = sgGeneral.add(new StringSetting.Builder()
        .name("home-1-command")
        .description("Command used to go to the pickup home.")
        .defaultValue("/home 1")
        .build()
    );

    private final Setting<String> home2Command = sgGeneral.add(new StringSetting.Builder()
        .name("home-2-command")
        .description("Command used to go to the dropoff home.")
        .defaultValue("/home 2")
        .build()
    );

    private final Setting<Integer> scanChunks = sgGeneral.add(new IntSetting.Builder()
        .name("scan-chunks")
        .description("How many loaded chunks around the bot to scan for chests and ender chests.")
        .defaultValue(2)
        .min(1)
        .max(16)
        .sliderMin(1)
        .sliderMax(8)
        .build()
    );

    private final Setting<Boolean> manualTransfers = sgGeneral.add(new BoolSetting.Builder()
        .name("experimental-manual-transfers")
        .description("Waits for an outside TPA/move trigger, then automatically sends the needed home command and continues.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> saveFullChests = sgGeneral.add(new BoolSetting.Builder()
        .name("save-full-chests")
        .description("Saves full deposit chest positions to disk so future loops skip them.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> chatUpdates = sgGeneral.add(new BoolSetting.Builder()
        .name("chat-updates")
        .description("Shows Home Chest Shuttle status messages in chat.")
        .defaultValue(false)
        .build()
    );

    private enum Phase {
        SendHome1,
        WaitHome1,
        SourceFindChest,
        SourceGoChest,
        SourceOpenChest,
        SourceTakeChest,
        SourceFindEChest,
        SourceGoEChest,
        SourceOpenEChest,
        SourceFillEChest,
        SendHome2,
        WaitHome2,
        WaitManualTransfer,
        DepositFindChest,
        DepositGoChest,
        DepositOpenChest,
        DepositShulkers,
        DepositFindEChest,
        DepositGoEChest,
        DepositOpenEChest,
        DepositTakeEChest
    }

    private Phase phase;
    private int timer;
    private int actionDelay;
    private int openAttempts;
    private BlockPos targetPos;
    private BlockPos pathTargetPos;
    private BlockPos sourceChestPos;
    private BlockPos sourceEChestPos;
    private BlockPos depositChestPos;
    private BlockPos depositEChestPos;
    private Phase lastHomeSendPhase;
    private Phase manualTransferResumePhase;
    private BlockPos manualTransferStartPos;
    private String manualTransferCommand;
    private BlockPos homeCommandStartPos;
    private boolean homeCommandTransferDetected;
    private final Set<BlockPos> emptySourceChestsThisRun = new HashSet<>();
    private final Set<BlockPos> fullDepositChestsThisRun = new HashSet<>();
    private final Set<BlockPos> knownFullDepositChests = new HashSet<>();
    private final Set<BlockPos> failedOpenContainersThisRun = new HashSet<>();

    public HomeChestShuttle() {
        super(AddonTemplate.SERVER_6B6T, "home-chest-shuttle", "Cycles /home 1 and /home 2, moving shulkers through nearby chests and ender chests.");
    }

    @Override
    public void onActivate() {
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) return;

        resetRuntime(false);
        loadFullChestMemory();
        if (resumeAfterReconnectPhase != null) {
            phase = resumeAfterReconnectPhase;
            homeCommandTransferDetected = true;
            timer = HOME_SETTLE_TICKS;
            chatInfo("Home Chest Shuttle resumed after server transfer on %s.", phase);
        } else {
            phase = Phase.SendHome1;
            chatInfo("Home Chest Shuttle started.");
        }
    }

    @Override
    public void onDeactivate() {
        saveFullChestMemory();
        resetRuntime(true);
    }

    private void resetRuntime(boolean stopBaritone) {
        phase = Phase.SendHome1;
        timer = 0;
        actionDelay = 0;
        openAttempts = 0;
        targetPos = null;
        pathTargetPos = null;
        manualTransferResumePhase = null;
        manualTransferStartPos = null;
        manualTransferCommand = null;
        clearHomeCommandWait();
        emptySourceChestsThisRun.clear();
        fullDepositChestsThisRun.clear();
        knownFullDepositChests.clear();
        failedOpenContainersThisRun.clear();
        if (stopBaritone) cancelBaritone();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.interactionManager == null || mc.getNetworkHandler() == null) return;
        forceLookDown();

        if (timer > 0) {
            timer--;
            return;
        }

        if (actionDelay > 0) {
            actionDelay--;
            return;
        }

        switch (phase) {
            case SendHome1 -> {
                closeScreen();
                cancelBaritone();
                lastHomeSendPhase = Phase.SendHome1;
                if (manualTransfers.get()) {
                    beginManualTransferWait(Phase.WaitHome1, home1Command.get());
                    break;
                }
                resumeAfterReconnectPhase = Phase.WaitHome1;
                sendHome(home1Command.get());
                beginHomeCommandWait();
                emptySourceChestsThisRun.clear();
                failedOpenContainersThisRun.clear();
                phase = Phase.WaitHome1;
                chatInfo("Sent %s, waiting for teleport.", home1Command.get());
            }

            case WaitHome1 -> {
                if (waitForHomeCommandTransfer(Phase.SourceFindChest)) return;
            }

            case SourceFindChest -> {
                BlockPos chest = findNearestContainer(false, emptySourceChestsThisRun);
                if (chest == null) {
                    chatWarning("No loaded source chest near home 1. Waiting.");
                    timer = 40;
                    return;
                }
                sourceChestPos = chest;
                goToContainer(chest, Phase.SourceGoChest);
            }

            case SourceGoChest -> {
                if (arrived(pathTargetPos)) {
                    cancelBaritone();
                    phase = Phase.SourceOpenChest;
                    actionDelay = 1;
                }
            }

            case SourceOpenChest -> openContainer(targetPos, Phase.SourceTakeChest);

            case SourceTakeChest -> {
                GenericContainerScreenHandler handler = currentContainer();
                if (handler == null) {
                    retryOpen(Phase.SourceOpenChest);
                    return;
                }

                int beforeEmpty = emptyCarrySlots();
                boolean moved = quickMoveContainer(handler, stack -> !stack.isEmpty());
                closeScreen();

                if (!moved) emptySourceChestsThisRun.add(sourceChestPos.toImmutable());
                if (moved || emptyCarrySlots() < beforeEmpty || isCarryInventoryFull()) {
                    phase = Phase.SourceFindEChest;
                } else {
                    phase = Phase.SourceFindChest;
                }
                actionDelay = ACTION_DELAY;
            }

            case SourceFindEChest -> {
                BlockPos echest = sourceEChestPos;
                if (!isValidContainer(echest, true) || failedOpenContainersThisRun.contains(echest)) {
                    echest = findNearestContainer(true, Set.of());
                }
                if (echest == null) {
                    chatWarning("No loaded ender chest near home 1. Waiting.");
                    timer = 40;
                    return;
                }
                sourceEChestPos = echest.toImmutable();
                goToContainer(echest, Phase.SourceGoEChest);
            }

            case SourceGoEChest -> {
                if (arrived(pathTargetPos)) {
                    cancelBaritone();
                    phase = Phase.SourceOpenEChest;
                    actionDelay = 1;
                }
            }

            case SourceOpenEChest -> openContainer(targetPos, Phase.SourceFillEChest);

            case SourceFillEChest -> {
                GenericContainerScreenHandler handler = currentContainer();
                if (handler == null) {
                    retryOpen(Phase.SourceOpenEChest);
                    return;
                }

                boolean moved = quickMovePlayer(handler, stack -> !stack.isEmpty());
                boolean eChestFull = isContainerFull(handler);
                boolean inventoryFull = isCarryInventoryFull();
                closeScreen();

                if (eChestFull && inventoryFull) {
                    phase = Phase.SendHome2;
                } else {
                    phase = Phase.SourceFindChest;
                }
                actionDelay = ACTION_DELAY;
            }

            case SendHome2 -> {
                closeScreen();
                cancelBaritone();
                lastHomeSendPhase = Phase.SendHome2;
                if (manualTransfers.get()) {
                    beginManualTransferWait(Phase.WaitHome2, home2Command.get());
                    break;
                }
                resumeAfterReconnectPhase = Phase.WaitHome2;
                sendHome(home2Command.get());
                beginHomeCommandWait();
                fullDepositChestsThisRun.clear();
                failedOpenContainersThisRun.clear();
                phase = Phase.WaitHome2;
                chatInfo("Sent %s, waiting for teleport.", home2Command.get());
            }

            case WaitHome2 -> {
                if (waitForHomeCommandTransfer(hasShulkerInInventory() ? Phase.DepositFindChest : Phase.DepositFindEChest)) return;
            }

            case WaitManualTransfer -> {
                if (manualTransferResumePhase == null || manualTransferStartPos == null || manualTransferCommand == null) {
                    phase = Phase.SendHome1;
                    return;
                }

                if (mc.player.getBlockPos().getSquaredDistance(manualTransferStartPos) >= MANUAL_TRANSFER_DISTANCE_SQ) {
                    finishManualTransferTrigger();
                } else {
                    timer = 1;
                }
            }

            case DepositFindChest -> {
                BlockPos chest = depositChestPos;
                if (!isValidContainer(chest, false) || isKnownFullDepositChest(chest) || failedOpenContainersThisRun.contains(chest)) {
                    chest = findNearestContainer(false, depositExcludedChests());
                }
                if (chest == null) {
                    chatWarning("No loaded deposit chest near home 2. Waiting.");
                    timer = 40;
                    return;
                }
                depositChestPos = chest.toImmutable();
                goToContainer(chest, Phase.DepositGoChest);
            }

            case DepositGoChest -> {
                if (arrived(pathTargetPos)) {
                    cancelBaritone();
                    phase = Phase.DepositOpenChest;
                    actionDelay = 1;
                }
            }

            case DepositOpenChest -> openContainer(targetPos, Phase.DepositShulkers);

            case DepositShulkers -> {
                GenericContainerScreenHandler handler = currentContainer();
                if (handler == null) {
                    retryOpen(Phase.DepositOpenChest);
                    return;
                }

                boolean moved = quickMovePlayer(handler, this::isShulker);
                boolean full = isContainerFull(handler);
                closeScreen();

                if (full) markDepositChestFull(depositChestPos);
                if (hasShulkerInInventory()) {
                    phase = full ? Phase.DepositFindChest : Phase.DepositOpenChest;
                } else {
                    phase = Phase.DepositFindEChest;
                }
                if (!moved && !full) phase = Phase.DepositFindEChest;
                actionDelay = ACTION_DELAY;
            }

            case DepositFindEChest -> {
                BlockPos echest = depositEChestPos;
                if (!isValidContainer(echest, true) || failedOpenContainersThisRun.contains(echest)) {
                    echest = findNearestContainer(true, Set.of());
                }
                if (echest == null) {
                    chatWarning("No loaded ender chest near home 2. Waiting.");
                    timer = 40;
                    return;
                }
                depositEChestPos = echest.toImmutable();
                goToContainer(echest, Phase.DepositGoEChest);
            }

            case DepositGoEChest -> {
                if (arrived(pathTargetPos)) {
                    cancelBaritone();
                    phase = Phase.DepositOpenEChest;
                    actionDelay = 1;
                }
            }

            case DepositOpenEChest -> openContainer(targetPos, Phase.DepositTakeEChest);

            case DepositTakeEChest -> {
                GenericContainerScreenHandler handler = currentContainer();
                if (handler == null) {
                    retryOpen(Phase.DepositOpenEChest);
                    return;
                }

                boolean moved = quickMoveContainer(handler, this::isShulker);
                closeScreen();

                if (moved || hasShulkerInInventory()) {
                    phase = Phase.DepositFindChest;
                } else {
                    phase = Phase.SendHome1;
                }
                actionDelay = ACTION_DELAY;
            }
        }
    }

    @EventHandler
    private void onGameJoined(GameJoinedEvent event) {
        if (phase == Phase.WaitManualTransfer && manualTransferResumePhase != null) {
            if (manualTransferCommand != null) {
                finishManualTransferTrigger();
            } else {
                phase = manualTransferResumePhase;
                resumeAfterReconnectPhase = null;
                clearHomeCommandWait();
                manualTransferResumePhase = null;
                manualTransferStartPos = null;
                timer = 40;
                actionDelay = 0;
                openAttempts = 0;
                targetPos = null;
                pathTargetPos = null;
                chatInfo("Manual server transfer detected, resuming after a short settle wait.");
            }
            return;
        }

        if (resumeAfterReconnectPhase == null) return;
        phase = resumeAfterReconnectPhase;
        homeCommandTransferDetected = true;
        timer = HOME_SETTLE_TICKS;
        actionDelay = 0;
        openAttempts = 0;
        targetPos = null;
        pathTargetPos = null;
        chatInfo("Server transfer detected, resuming %s after a short settle wait.", phase);
    }

    @EventHandler
    private void onReceiveMessage(ReceiveMessageEvent event) {
        if (event.getMessage() == null || lastHomeSendPhase == null) return;

        String text = event.getMessage().getString();
        String lower = text.toLowerCase(Locale.ROOT);
        if (!lower.contains("wait") || !lower.contains("teleport") || !lower.contains("again")) return;

        int seconds = parseTeleportWaitSeconds(lower);
        if (seconds <= 0) return;

        closeScreen();
        cancelBaritone();
        phase = lastHomeSendPhase;
        clearHomeCommandWait();
        timer = (seconds + 1) * 20;
        chatInfo("Teleport cooldown detected, retrying %s in %ds.",
            lastHomeSendPhase == Phase.SendHome1 ? home1Command.get() : home2Command.get(),
            seconds);
    }

    private void sendHome(String command) {
        String cleaned = command == null ? "" : command.trim();
        while (cleaned.startsWith("/")) cleaned = cleaned.substring(1);
        if (!cleaned.isEmpty()) mc.player.networkHandler.sendChatCommand(cleaned);
    }

    private int parseTeleportWaitSeconds(String text) {
        Matcher minSec = TELEPORT_WAIT_MIN_SEC.matcher(text);
        if (minSec.find()) {
            return Integer.parseInt(minSec.group(1)) * 60 + Integer.parseInt(minSec.group(2));
        }

        Matcher sec = TELEPORT_WAIT_SEC.matcher(text);
        if (sec.find()) return Integer.parseInt(sec.group(1));
        return 0;
    }

    private void goTo(BlockPos pos, Phase nextPhase) {
        if (pos == null) return;
        targetPos = pos.toImmutable();
        pathTargetPos = targetPos;
        openAttempts = 0;

        try {
            BaritoneAPI.getProvider().getPrimaryBaritone().getCustomGoalProcess().setGoalAndPath(new GoalBlock(pos));
        } catch (Throwable t) {
            chatWarning("Baritone goto failed for target.");
        }

        phase = nextPhase;
        actionDelay = ACTION_DELAY;
    }

    private void goToContainer(BlockPos container, Phase nextPhase) {
        if (container == null) return;
        targetPos = container.toImmutable();
        pathTargetPos = findStandPos(container).toImmutable();
        openAttempts = 0;

        try {
            BaritoneAPI.getProvider().getPrimaryBaritone().getCustomGoalProcess().setGoalAndPath(new GoalBlock(pathTargetPos));
        } catch (Throwable t) {
            chatWarning("Baritone goto failed for stand spot.");
        }

        phase = nextPhase;
        actionDelay = ACTION_DELAY;
    }

    private void cancelBaritone() {
        try {
            BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().forceCancel();
        } catch (Throwable ignored) {
        }
    }

    private void beginManualTransferWait(Phase resumePhase, String expectedCommand) {
        resumeAfterReconnectPhase = null;
        manualTransferResumePhase = resumePhase;
        manualTransferStartPos = mc.player.getBlockPos().toImmutable();
        manualTransferCommand = expectedCommand;
        if (resumePhase == Phase.WaitHome1) emptySourceChestsThisRun.clear();
        if (resumePhase == Phase.WaitHome2) fullDepositChestsThisRun.clear();
        failedOpenContainersThisRun.clear();
        phase = Phase.WaitManualTransfer;
        timer = 1;
        chatInfo("Ready for %s. Waiting for outside TPA/move trigger, then I will send it automatically.",
            expectedCommand);
    }

    private void finishManualTransferTrigger() {
        Phase resumePhase = manualTransferResumePhase;
        String command = manualTransferCommand;

        resumeAfterReconnectPhase = resumePhase;
        manualTransferResumePhase = null;
        manualTransferStartPos = null;
        manualTransferCommand = null;
        actionDelay = 0;
        openAttempts = 0;
        targetPos = null;
        pathTargetPos = null;

        sendHome(command);
        beginHomeCommandWait();
        homeCommandTransferDetected = true;
        phase = resumePhase;
        timer = FAST_HOME_WAIT_TICKS;
        chatInfo("Outside TPA/move detected, sent %s, continuing in %d seconds.",
            command,
            FAST_HOME_WAIT_TICKS / 20);
    }

    private void beginHomeCommandWait() {
        homeCommandStartPos = mc.player.getBlockPos().toImmutable();
        homeCommandTransferDetected = false;
        timer = 1;
    }

    private boolean waitForHomeCommandTransfer(Phase nextPhase) {
        if (!homeCommandTransferDetected) {
            if (homeCommandStartPos == null) {
                homeCommandTransferDetected = true;
                timer = HOME_SETTLE_TICKS;
                return true;
            }

            if (homeCommandStartPos != null && mc.player.getBlockPos().getSquaredDistance(homeCommandStartPos) >= MANUAL_TRANSFER_DISTANCE_SQ) {
                homeCommandTransferDetected = true;
                timer = HOME_SETTLE_TICKS;
                chatInfo("Home teleport detected, settling for %d seconds.", HOME_SETTLE_TICKS / 20);
                return true;
            }

            timer = 2;
            return true;
        }

        resumeAfterReconnectPhase = null;
        clearHomeCommandWait();
        phase = nextPhase;
        return true;
    }

    private void clearHomeCommandWait() {
        homeCommandStartPos = null;
        homeCommandTransferDetected = false;
    }

    private boolean arrived(BlockPos pos) {
        if (pos == null) return false;
        return mc.player.squaredDistanceTo(Vec3d.ofCenter(pos)) <= ARRIVE_DISTANCE_SQ;
    }

    private BlockPos findStandPos(BlockPos container) {
        return findStandPos(container, 0);
    }

    private BlockPos findStandPos(BlockPos container, int attemptOffset) {
        BlockPos playerPos = mc.player.getBlockPos();
        List<BlockPos> candidates = new ArrayList<>();

        Direction[] directions = { Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST };
        for (Direction direction : directions) {
            for (int dy = -3; dy <= 2; dy++) {
                BlockPos pos = container.offset(direction).add(0, dy, 0);
                if (!isStandable(pos)) continue;
                candidates.add(pos.toImmutable());
            }
        }

        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -3; dy <= 1; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) + Math.abs(dz) == 0) continue;

                    BlockPos pos = container.add(dx, dy, dz);
                    if (!isStandable(pos)) continue;
                    if (Vec3d.ofCenter(pos).squaredDistanceTo(Vec3d.ofCenter(container)) > 20.25) continue;
                    candidates.add(pos.toImmutable());
                }
            }
        }

        if (!candidates.isEmpty()) {
            candidates.sort(Comparator.comparingDouble(pos -> playerPos.getSquaredDistance(pos)));
            int index = Math.min(candidates.size() - 1, Math.max(0, attemptOffset / 4));
            return candidates.get(index);
        }

        if (arrived(container)) return playerPos.toImmutable();
        return container.toImmutable();
    }

    private boolean isStandable(BlockPos pos) {
        if (pos == null || !isLoaded(pos)) return false;
        if (!mc.world.getBlockState(pos).getCollisionShape(mc.world, pos).isEmpty()) return false;

        BlockPos head = pos.up();
        if (!isLoaded(head)) return false;
        if (!mc.world.getBlockState(head).getCollisionShape(mc.world, head).isEmpty()) return false;

        BlockPos floor = pos.down();
        if (!isLoaded(floor)) return false;
        return !mc.world.getBlockState(floor).getCollisionShape(mc.world, floor).isEmpty();
    }

    private void openContainer(BlockPos pos, Phase nextPhase) {
        if (pos == null || !isLoaded(pos)) {
            chatWarning("Target container is unloaded.");
            timer = 20;
            return;
        }

        if (!canReachContainer(pos)) {
            reapproachContainer(openPhaseForNext(nextPhase));
            return;
        }

        Direction face = interactFaceForAttempt(pos);
        Vec3d hitPos = Vec3d.ofCenter(pos).add(
            face.getOffsetX() * 0.45,
            face.getOffsetY() * 0.45,
            face.getOffsetZ() * 0.45
        );
        BlockHitResult hit = new BlockHitResult(hitPos, face, pos, false);
        Rotations.rotate(Rotations.getYaw(pos), 90, () ->
            mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit)
        );
        phase = nextPhase;
        actionDelay = OPEN_ACTION_DELAY;
    }

    private void forceLookDown() {
        Rotations.rotate(mc.player.getYaw(), 90);
    }

    private Direction bestInteractFace(BlockPos pos) {
        Vec3d player = mc.player.getEyePos();
        Vec3d center = Vec3d.ofCenter(pos);
        double dx = player.x - center.x;
        double dy = player.y - center.y;
        double dz = player.z - center.z;

        if (Math.abs(dy) > Math.abs(dx) && Math.abs(dy) > Math.abs(dz)) {
            return dy > 0 ? Direction.UP : Direction.DOWN;
        }

        if (Math.abs(dx) > Math.abs(dz)) return dx > 0 ? Direction.EAST : Direction.WEST;
        return dz > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private Direction interactFaceForAttempt(BlockPos pos) {
        Direction best = bestInteractFace(pos);
        if (openAttempts < 3) return best;

        Direction[] fallbacks = {
            Direction.NORTH,
            Direction.SOUTH,
            Direction.EAST,
            Direction.WEST,
            Direction.UP,
            Direction.DOWN
        };
        return fallbacks[Math.min(fallbacks.length - 1, openAttempts - 3)];
    }

    private void retryOpen(Phase openPhase) {
        openAttempts++;

        if (openAttempts == 4 || openAttempts == 9 || openAttempts == 14) {
            reapproachContainer(openPhase);
            return;
        }

        if (openAttempts > MAX_OPEN_ATTEMPTS) {
            if (targetPos != null) failedOpenContainersThisRun.add(targetPos.toImmutable());
            chatWarning("Could not open container, skipping it for this run and rescanning.");
            closeScreen();
            phase = openPhase == Phase.SourceOpenChest ? Phase.SourceFindChest
                : openPhase == Phase.DepositOpenChest ? Phase.DepositFindChest
                : openPhase == Phase.SourceOpenEChest ? Phase.SourceFindEChest
                : Phase.DepositFindEChest;
            openAttempts = 0;
            return;
        }

        phase = openPhase;
        actionDelay = ACTION_DELAY;
    }

    private boolean canReachContainer(BlockPos pos) {
        if (pos == null || mc.player == null) return false;
        if (mc.player.squaredDistanceTo(Vec3d.ofCenter(pos)) <= INTERACT_DISTANCE_SQ) return true;
        return pathTargetPos != null && mc.player.squaredDistanceTo(Vec3d.ofCenter(pathTargetPos)) <= ARRIVE_DISTANCE_SQ;
    }

    private Phase openPhaseForNext(Phase nextPhase) {
        return switch (nextPhase) {
            case SourceTakeChest -> Phase.SourceOpenChest;
            case SourceFillEChest -> Phase.SourceOpenEChest;
            case DepositShulkers -> Phase.DepositOpenChest;
            case DepositTakeEChest -> Phase.DepositOpenEChest;
            default -> phase;
        };
    }

    private void reapproachContainer(Phase openPhase) {
        if (targetPos == null) {
            phase = openPhase;
            actionDelay = ACTION_DELAY;
            return;
        }

        int attempts = openAttempts;
        pathTargetPos = findStandPos(targetPos, openAttempts).toImmutable();
        try {
            BaritoneAPI.getProvider().getPrimaryBaritone().getCustomGoalProcess().setGoalAndPath(new GoalBlock(pathTargetPos));
        } catch (Throwable ignored) {
        }
        openAttempts = attempts;
        phase = switch (openPhase) {
            case SourceOpenChest -> Phase.SourceGoChest;
            case SourceOpenEChest -> Phase.SourceGoEChest;
            case DepositOpenChest -> Phase.DepositGoChest;
            case DepositOpenEChest -> Phase.DepositGoEChest;
            default -> openPhase;
        };
        actionDelay = ACTION_DELAY;
    }

    private GenericContainerScreenHandler currentContainer() {
        if (mc.player.currentScreenHandler instanceof GenericContainerScreenHandler handler) return handler;
        return null;
    }

    private boolean quickMoveContainer(GenericContainerScreenHandler handler, Predicate<ItemStack> filter) {
        boolean moved = false;
        int sync = handler.syncId;
        int containerSlots = handler.getInventory().size();

        for (int i = 0; i < containerSlots; i++) {
            ItemStack stack = handler.getSlot(i).getStack();
            if (!stack.isEmpty() && filter.test(stack)) {
                mc.interactionManager.clickSlot(sync, i, 0, SlotActionType.QUICK_MOVE, mc.player);
                moved = true;
            }
        }

        return moved;
    }

    private boolean quickMovePlayer(GenericContainerScreenHandler handler, Predicate<ItemStack> filter) {
        boolean moved = false;
        int sync = handler.syncId;
        int containerSlots = handler.getInventory().size();

        for (int i = containerSlots; i < handler.slots.size(); i++) {
            ItemStack stack = handler.getSlot(i).getStack();
            if (!stack.isEmpty() && filter.test(stack)) {
                mc.interactionManager.clickSlot(sync, i, 0, SlotActionType.QUICK_MOVE, mc.player);
                moved = true;
            }
        }

        return moved;
    }

    private boolean isContainerFull(GenericContainerScreenHandler handler) {
        int containerSlots = handler.getInventory().size();
        for (int i = 0; i < containerSlots; i++) {
            if (handler.getSlot(i).getStack().isEmpty()) return false;
        }
        return true;
    }

    private int emptyCarrySlots() {
        int empty = 0;
        int cargoSlots = Math.min(36, mc.player.getInventory().size());
        for (int i = 0; i < cargoSlots; i++) {
            if (mc.player.getInventory().getStack(i).isEmpty()) empty++;
        }
        return empty;
    }

    private boolean isCarryInventoryFull() {
        return emptyCarrySlots() == 0;
    }

    private boolean hasShulkerInInventory() {
        for (int i = 0; i < mc.player.getInventory().size(); i++) {
            if (isShulker(mc.player.getInventory().getStack(i))) return true;
        }
        return false;
    }

    private boolean isShulker(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ShulkerBoxBlock;
    }

    private BlockPos findNearestContainer(boolean enderChest, Set<BlockPos> excluded) {
        BlockPos center = mc.player.getBlockPos();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        int searchXz = Math.max(1, scanChunks.get()) * 16;

        for (int dx = -searchXz; dx <= searchXz; dx++) {
            for (int dy = -SEARCH_Y; dy <= SEARCH_Y; dy++) {
                for (int dz = -searchXz; dz <= searchXz; dz++) {
                    BlockPos pos = center.add(dx, dy, dz);
                    if (excluded.contains(pos)) continue;
                    if (failedOpenContainersThisRun.contains(pos)) continue;
                    if (!isValidContainer(pos, enderChest)) continue;

                    double distance = center.getSquaredDistance(pos);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = pos.toImmutable();
                    }
                }
            }
        }

        return best;
    }

    private boolean isValidContainer(BlockPos pos, boolean enderChest) {
        if (pos == null || !isLoaded(pos)) return false;
        Block block = mc.world.getBlockState(pos).getBlock();
        if (enderChest) return block == Blocks.ENDER_CHEST;
        return block == Blocks.CHEST || block == Blocks.TRAPPED_CHEST;
    }

    private Set<BlockPos> depositExcludedChests() {
        Set<BlockPos> excluded = new HashSet<>(knownFullDepositChests);
        excluded.addAll(fullDepositChestsThisRun);
        return excluded;
    }

    private boolean isKnownFullDepositChest(BlockPos pos) {
        return pos != null && (knownFullDepositChests.contains(pos) || fullDepositChestsThisRun.contains(pos));
    }

    private void markDepositChestFull(BlockPos pos) {
        if (pos == null) return;
        BlockPos immutable = pos.toImmutable();
        fullDepositChestsThisRun.add(immutable);
        knownFullDepositChests.add(immutable);
        saveFullChestMemory();
    }

    private Path fullChestMemoryPath() {
        return mc.runDirectory.toPath()
            .resolve("hux-home-chest-shuttle")
            .resolve("full-deposit-chests.txt");
    }

    private void loadFullChestMemory() {
        knownFullDepositChests.clear();
        if (!saveFullChests.get()) return;

        Path path = fullChestMemoryPath();
        if (!Files.isRegularFile(path)) return;

        try {
            for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String clean = line.trim();
                if (clean.isEmpty() || clean.startsWith("#")) continue;

                String[] parts = clean.split(",");
                if (parts.length != 3) continue;

                int x = Integer.parseInt(parts[0].trim());
                int y = Integer.parseInt(parts[1].trim());
                int z = Integer.parseInt(parts[2].trim());
                knownFullDepositChests.add(new BlockPos(x, y, z));
            }
        } catch (Throwable ignored) {
            knownFullDepositChests.clear();
        }
    }

    private void saveFullChestMemory() {
        if (!saveFullChests.get() || mc == null) return;

        try {
            Path path = fullChestMemoryPath();
            Files.createDirectories(path.getParent());

            List<String> lines = new ArrayList<>();
            lines.add("# Full deposit chests remembered by Home Chest Shuttle.");
            lines.add("# Delete a line, or delete this file, to make the bot try that chest again.");
            for (BlockPos pos : knownFullDepositChests) {
                lines.add(pos.getX() + "," + pos.getY() + "," + pos.getZ());
            }

            Files.write(path, lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private void chatInfo(String message, Object... args) {
        if (chatUpdates.get()) info(message, args);
    }

    private void chatWarning(String message, Object... args) {
        if (chatUpdates.get()) warning(message, args);
    }

    private boolean isLoaded(BlockPos pos) {
        return mc.world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private void closeScreen() {
        if (mc.player.currentScreenHandler != mc.player.playerScreenHandler) {
            mc.player.closeHandledScreen();
        }
    }
}
