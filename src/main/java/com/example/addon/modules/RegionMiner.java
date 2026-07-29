package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.WorldChunk;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

public class RegionMiner extends Module {
    private final SettingGroup sgRegion = settings.createGroup("Region");
    private final SettingGroup sgBlocks = settings.createGroup("Blocks");
    private final SettingGroup sgMovement = settings.createGroup("Movement");
    private final SettingGroup sgMining = settings.createGroup("Mining");
    private final SettingGroup sgServerRows = settings.createGroup("Server Rows");

    // ========== REGION SETTINGS ==========
    private final Setting<Integer> regionStartX = sgRegion.add(new IntSetting.Builder()
        .name("region-start-x")
        .description("Starting X coordinate")
        .defaultValue(200)
        .min(-30000000)
        .max(30000000)
        .build()
    );

    private final Setting<Integer> regionStartZ = sgRegion.add(new IntSetting.Builder()
        .name("region-start-z")
        .description("Starting Z coordinate")
        .defaultValue(200)
        .min(-30000000)
        .max(30000000)
        .build()
    );

    private final Setting<Integer> regionEndX = sgRegion.add(new IntSetting.Builder()
        .name("region-end-x")
        .description("Ending X coordinate")
        .defaultValue(-200)
        .min(-30000000)
        .max(30000000)
        .build()
    );

    private final Setting<Integer> regionEndZ = sgRegion.add(new IntSetting.Builder()
        .name("region-end-z")
        .description("Ending Z coordinate")
        .defaultValue(-200)
        .min(-30000000)
        .max(30000000)
        .build()
    );

    private final Setting<Integer> minY = sgRegion.add(new IntSetting.Builder()
        .name("min-y")
        .description("Minimum Y level")
        .defaultValue(-64)
        .min(-64)
        .max(320)
        .build()
    );

    private final Setting<Integer> maxY = sgRegion.add(new IntSetting.Builder()
        .name("max-y")
        .description("Maximum Y level")
        .defaultValue(320)
        .min(-64)
        .max(320)
        .build()
    );

    private final Setting<Integer> scanInterval = sgRegion.add(new IntSetting.Builder()
        .name("scan-interval")
        .description("Ticks between scans")
        .defaultValue(200)
        .min(50)
        .max(600)
        .build()
    );

    // ========== BLOCK SETTINGS ==========
    private final Setting<List<Block>> targetBlocks = sgBlocks.add(new BlockListSetting.Builder()
        .name("target-blocks")
        .description("Blocks to mine")
        .defaultValue(Blocks.SHULKER_BOX, Blocks.ENDER_CHEST, Blocks.CHEST, Blocks.TRAPPED_CHEST)
        .build()
    );

    // ========== MOVEMENT SETTINGS ==========
    private final Setting<Integer> teleportDelay = sgMovement.add(new IntSetting.Builder()
        .name("teleport-delay")
        .description("Ticks between teleports")
        .defaultValue(1)
        .min(0)
        .max(3)
        .build()
    );

    private final Setting<Integer> teleportStepDistance = sgMovement.add(new IntSetting.Builder()
        .name("teleport-step-distance")
        .description("Max blocks to teleport per step (X, Y, Z individually)")
        .defaultValue(5)
        .min(1)
        .max(15)
        .build()
    );

    // ========== MINING SETTINGS ==========
    private final Setting<Integer> mineDelay = sgMining.add(new IntSetting.Builder()
        .name("mine-delay")
        .description("Ticks between mining")
        .defaultValue(2)
        .min(1)
        .max(10)
        .build()
    );

    private final Setting<Integer> packetMinePackets = sgMining.add(new IntSetting.Builder()
        .name("packet-mine-packets")
        .description("Packets per mine")
        .defaultValue(10)
        .min(1)
        .max(20)
        .build()
    );

    private final Setting<Boolean> rotateToBlock = sgMining.add(new BoolSetting.Builder()
        .name("rotate-to-block")
        .description("Rotate before mining")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> autoServerRows = sgServerRows.add(new BoolSetting.Builder()
        .name("auto-server-rows")
        .description("Claim 5-wide mining rows from the localhost bot server and mine Y 120-122 automatically.")
        .defaultValue(false)
        .build()
    );

    private final Setting<String> serverUrl = sgServerRows.add(new StringSetting.Builder()
        .name("server-url")
        .description("Local coordinator URL.")
        .defaultValue("http://127.0.0.1:6767")
        .visible(autoServerRows::get)
        .build()
    );

    private final Setting<String> botName = sgServerRows.add(new StringSetting.Builder()
        .name("bot-name")
        .description("Name this bot uses when claiming rows.")
        .defaultValue("miner-bot")
        .visible(autoServerRows::get)
        .build()
    );

    private final Setting<Integer> rowWidth = sgServerRows.add(new IntSetting.Builder()
        .name("row-width")
        .description("Server row width in blocks. 5000 wide area / 5 = about 1000 rows.")
        .defaultValue(5)
        .min(1)
        .max(16)
        .sliderRange(1, 8)
        .visible(autoServerRows::get)
        .build()
    );

    private final Setting<Integer> rowMineRadius = sgServerRows.add(new IntSetting.Builder()
        .name("row-mine-radius")
        .description("How far along the row to packet mine per stop.")
        .defaultValue(2)
        .min(0)
        .max(6)
        .sliderRange(0, 6)
        .visible(autoServerRows::get)
        .build()
    );

    private final Setting<Integer> safePickaxeDurability = sgServerRows.add(new IntSetting.Builder()
        .name("safe-pickaxe-durability")
        .description("Pause before using pickaxes at or below this durability.")
        .defaultValue(40)
        .min(1)
        .max(500)
        .sliderRange(1, 150)
        .visible(autoServerRows::get)
        .build()
    );

    // ========== INTERNAL VARIABLES ==========
    private List<BlockPos> allTargets = new ArrayList<>();
    private Map<Integer, List<BlockPos>> targetsByY = new HashMap<>();
    private BlockPos currentTarget = null;
    private BlockPos currentStandPos = null;
    private int teleportTimer = 0;
    private int mineCooldown = 0;
    private int scanCooldown = 0;
    private boolean isMoving = false;
    private boolean isMining = false;
    private int currentStepIndex = 0;
    private List<Vec3d> currentTeleportPath = new ArrayList<>();
    private int failedMineAttempts = 0;
    private BlockPos lastMinedBlock = null;
    private int currentYLayer = Integer.MAX_VALUE;
    private Set<ChunkPos> scannedChunks = ConcurrentHashMap.newKeySet();
    private boolean hasScanned = false;
    private int totalBlocksFound = 0;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(2)).build();
    private final AtomicBoolean rowRequestInFlight = new AtomicBoolean(false);
    private volatile RowJob currentRowJob = null;
    private int rowCursorZ = 0;
    private int rowDirection = 1;
    private int rowBlocksMined = 0;
    private int rowProgressTimer = 0;
    private int rowPauseTimer = 0;
    private boolean rowConfigured = false;

    public RegionMiner() {
        super(AddonTemplate.MINING, "region-miner", "Mines blocks from top to bottom using teleportation (Bobby mod compatible)");
    }

    @Override
    public void onActivate() {
        resetRuntimeState();

        if (autoServerRows.get()) {
            info("Auto server rows enabled. Connecting to " + serverUrl.get());
            configureRowsAsync();
            claimRowAsync();
            super.onActivate();
            return;
        }
        
        info("Scanning region with Bobby mod support...");
        scanRegion();
        super.onActivate();
    }

    @Override
    public void onDeactivate() {
        if (currentTarget != null && mc.player != null && mc.getNetworkHandler() != null) {
            mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(
                PlayerActionC2SPacket.Action.ABORT_DESTROY_BLOCK,
                currentTarget,
                Direction.UP
            ));
        }
        resetRuntimeState();
        super.onDeactivate();
    }

    private void resetRuntimeState() {
        allTargets.clear();
        targetsByY.clear();
        currentTarget = null;
        currentStandPos = null;
        teleportTimer = 0;
        mineCooldown = 0;
        scanCooldown = 0;
        isMoving = false;
        isMining = false;
        currentStepIndex = 0;
        currentTeleportPath.clear();
        failedMineAttempts = 0;
        lastMinedBlock = null;
        currentYLayer = Integer.MAX_VALUE;
        scannedChunks.clear();
        hasScanned = false;
        totalBlocksFound = 0;
        currentRowJob = null;
        rowCursorZ = 0;
        rowDirection = 1;
        rowBlocksMined = 0;
        rowProgressTimer = 0;
        rowPauseTimer = 0;
        rowConfigured = false;
        rowRequestInFlight.set(false);
    }

    private Vec3d getPlayerPos() {
        if (mc.player == null) return Vec3d.ZERO;
        return new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
    }

    private double getDistanceToBlock(BlockPos pos) {
        if (mc.player == null) return Double.MAX_VALUE;
        return getPlayerPos().distanceTo(new Vec3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
    }

    private boolean hasTwoAirBlocks(BlockPos pos) {
        if (mc.world == null) return false;
        BlockState feet = mc.world.getBlockState(pos);
        BlockState head = mc.world.getBlockState(pos.up());
        return (feet.isAir() || feet.isReplaceable()) && (head.isAir() || head.isReplaceable());
    }

    private BlockPos findBestStandPosition(BlockPos target) {
        if (mc.world == null) return target.up();
        
        for (int yOffset = 1; yOffset <= 5; yOffset++) {
            BlockPos pos = target.up(yOffset);
            if (hasTwoAirBlocks(pos)) {
                return pos;
            }
        }
        
        for (Direction dir : Direction.Type.HORIZONTAL) {
            BlockPos side = target.offset(dir);
            if (hasTwoAirBlocks(side)) {
                return side;
            }
            BlockPos sideUp = side.up();
            if (hasTwoAirBlocks(sideUp)) {
                return sideUp;
            }
            BlockPos sideUp2 = side.up(2);
            if (hasTwoAirBlocks(sideUp2)) {
                return sideUp2;
            }
        }
        
        return target.up();
    }

    private List<Vec3d> calculateTeleportSteps(Vec3d start, Vec3d end) {
        List<Vec3d> steps = new ArrayList<>();
        int stepDist = teleportStepDistance.get();
        
        double diffX = end.x - start.x;
        double diffY = end.y - start.y;
        double diffZ = end.z - start.z;
        
        int stepsX = (int) Math.ceil(Math.abs(diffX) / stepDist);
        int stepsY = (int) Math.ceil(Math.abs(diffY) / stepDist);
        int stepsZ = (int) Math.ceil(Math.abs(diffZ) / stepDist);
        
        int numSteps = Math.max(stepsX, Math.max(stepsY, stepsZ));
        
        if (numSteps <= 1) {
            steps.add(end);
            return steps;
        }
        
        double stepX = diffX / numSteps;
        double stepY = diffY / numSteps;
        double stepZ = diffZ / numSteps;
        
        for (int i = 1; i <= numSteps; i++) {
            double x = start.x + (stepX * i);
            double y = start.y + (stepY * i);
            double z = start.z + (stepZ * i);
            
            if (Math.abs(x - end.x) < 0.1 && i < numSteps) x = end.x;
            if (Math.abs(y - end.y) < 0.1 && i < numSteps) y = end.y;
            if (Math.abs(z - end.z) < 0.1 && i < numSteps) z = end.z;
            
            BlockPos stepPos = new BlockPos((int)Math.floor(x), (int)Math.floor(y), (int)Math.floor(z));
            if (!hasTwoAirBlocks(stepPos)) {
                for (int offset = 0; offset <= 10; offset++) {
                    BlockPos checkUp = stepPos.up(offset);
                    if (hasTwoAirBlocks(checkUp)) {
                        y = checkUp.getY();
                        break;
                    }
                    BlockPos checkDown = stepPos.down(offset);
                    if (hasTwoAirBlocks(checkDown)) {
                        y = checkDown.getY();
                        break;
                    }
                }
            }
            
            steps.add(new Vec3d(x, y, z));
        }
        
        if (!steps.isEmpty()) {
            steps.set(steps.size() - 1, end);
        }
        
        return steps;
    }

    // Scan entire region using Bobby mod's cached chunks
    private void scanRegion() {
        if (mc.world == null || mc.player == null) return;
        
        new Thread(() -> {
            try {
                List<BlockPos> found = new ArrayList<>();
                Set<Block> blocks = new HashSet<>(targetBlocks.get());
                
                int minX = Math.min(regionStartX.get(), regionEndX.get());
                int maxX = Math.max(regionStartX.get(), regionEndX.get());
                int minZ = Math.min(regionStartZ.get(), regionEndZ.get());
                int maxZ = Math.max(regionStartZ.get(), regionEndZ.get());
                
                int minChunkX = minX >> 4;
                int maxChunkX = maxX >> 4;
                int minChunkZ = minZ >> 4;
                int maxChunkZ = maxZ >> 4;
                
                int totalChunks = (maxChunkX - minChunkX + 1) * (maxChunkZ - minChunkZ + 1);
                int scannedChunksCount = 0;
                
                info(String.format("Scanning region (%d chunks) for blocks...", totalChunks));
                
                // Scan all chunks in the region
                for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
                    for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                        scannedChunksCount++;
                        ChunkPos chunkPos = new ChunkPos(chunkX, chunkZ);
                        
                        // Skip if we've already scanned this chunk
                        if (scannedChunks.contains(chunkPos)) {
                            continue;
                        }
                        scannedChunks.add(chunkPos);
                        
                        // Check if chunk is loaded (Bobby mod caches it)
                        if (mc.world.getChunkManager().isChunkLoaded(chunkX, chunkZ)) {
                            WorldChunk chunk = mc.world.getChunk(chunkX, chunkZ);
                            
                            int chunkMinX = Math.max(chunkX << 4, minX);
                            int chunkMaxX = Math.min((chunkX << 4) + 15, maxX);
                            int chunkMinZ = Math.max(chunkZ << 4, minZ);
                            int chunkMaxZ = Math.min((chunkZ << 4) + 15, maxZ);
                            
                            for (int x = chunkMinX; x <= chunkMaxX; x++) {
                                for (int z = chunkMinZ; z <= chunkMaxZ; z++) {
                                    for (int y = minY.get(); y <= maxY.get(); y++) {
                                        BlockPos pos = new BlockPos(x, y, z);
                                        BlockState state = chunk.getBlockState(pos);
                                        if (blocks.contains(state.getBlock())) {
                                            found.add(pos);
                                        }
                                    }
                                }
                            }
                        }
                        
                        // Progress update every 100 chunks
                        if (scannedChunksCount % 100 == 0) {
                            int finalScanned = scannedChunksCount;
                            mc.execute(() -> info(String.format("Scanning... %d/%d chunks", finalScanned, totalChunks)));
                        }
                    }
                }
                
                if (!found.isEmpty()) {
                    // Group by Y level
                    Map<Integer, List<BlockPos>> grouped = found.stream()
                        .collect(Collectors.groupingBy(BlockPos::getY));
                    
                    // Sort each group by distance to player (for efficiency)
                    for (List<BlockPos> group : grouped.values()) {
                        group.sort(Comparator.comparingDouble(this::getDistanceToBlock));
                    }
                    
                    int finalTotalBlocks = found.size();
                    mc.execute(() -> {
                        allTargets.clear();
                        targetsByY.clear();
                        
                        // Sort Y levels from highest to lowest
                        List<Integer> yLevels = new ArrayList<>(grouped.keySet());
                        yLevels.sort(Collections.reverseOrder());
                        
                        for (int y : yLevels) {
                            targetsByY.put(y, grouped.get(y));
                            allTargets.addAll(grouped.get(y));
                        }
                        
                        int highestY = allTargets.get(0).getY();
                        int lowestY = allTargets.get(allTargets.size() - 1).getY();
                        totalBlocksFound = finalTotalBlocks;
                        
                        info(String.format("✓ Found %d blocks across %d Y levels (Y%d to Y%d)", 
                             totalBlocksFound, yLevels.size(), highestY, lowestY));
                        
                        // Start with the highest Y level
                        if (currentYLayer == Integer.MAX_VALUE && !allTargets.isEmpty()) {
                            currentYLayer = highestY;
                            int blocksInLayer = targetsByY.get(currentYLayer).size();
                            info(String.format("Starting with Y level %d (%d blocks)", currentYLayer, blocksInLayer));
                        }
                        
                        hasScanned = true;
                    });
                } else {
                    mc.execute(() -> {
                        if (allTargets.isEmpty()) {
                            info("No target blocks found in the specified region");
                            hasScanned = true;
                        }
                    });
                }
            } catch (Exception e) {
                mc.execute(() -> info("Error during scan: " + e.getMessage()));
            }
        }).start();
    }

    private void teleportMove(Vec3d targetPos) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;
        
        Vec3d currentPos = getPlayerPos();
        currentTeleportPath = calculateTeleportSteps(currentPos, targetPos);
        currentStepIndex = 0;
        isMoving = true;
        executeNextTeleport();
    }
    
    private void executeNextTeleport() {
        if (!isMoving || currentStepIndex >= currentTeleportPath.size()) {
            isMoving = false;
            currentTeleportPath.clear();
            return;
        }
        
        Vec3d step = currentTeleportPath.get(currentStepIndex);
        
        mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
            step.x, step.y, step.z, true, false
        ));
        mc.player.setPosition(step.x, step.y, step.z);
        
        currentStepIndex++;
        
        if (currentStepIndex >= currentTeleportPath.size()) {
            isMoving = false;
            currentTeleportPath.clear();
        }
        
        teleportTimer = teleportDelay.get();
    }

    private void mineBlock(BlockPos pos) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;
        
        BlockState state = mc.world.getBlockState(pos);
        if (state.isAir()) return;
        
        if (rotateToBlock.get()) {
            Rotations.rotate(Rotations.getYaw(pos), Rotations.getPitch(pos));
        }
        
        for (int i = 0; i < packetMinePackets.get(); i++) {
            mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(
                PlayerActionC2SPacket.Action.START_DESTROY_BLOCK,
                pos,
                Direction.UP
            ));
            mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(
                PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK,
                pos,
                Direction.UP
            ));
        }
        
        mc.player.swingHand(Hand.MAIN_HAND);
        lastMinedBlock = pos;
    }

    private void tickAutoServerRows() {
        if (!rowConfigured && !rowRequestInFlight.get()) configureRowsAsync();

        if (rowPauseTimer > 0) {
            rowPauseTimer--;
            return;
        }

        if (!ensureUsablePickaxe()) {
            if (mc.player.age % 100 == 0) warning("Auto rows paused: no usable pickaxe above " + safePickaxeDurability.get() + " durability.");
            return;
        }

        if (currentRowJob == null) {
            claimRowAsync();
            return;
        }

        if (teleportTimer > 0) {
            teleportTimer--;
            if (teleportTimer == 0 && isMoving && currentStepIndex < currentTeleportPath.size()) executeNextTeleport();
            return;
        }

        if (mineCooldown > 0) {
            mineCooldown--;
            return;
        }

        if (isRowFinished(currentRowJob, rowCursorZ)) {
            RowJob done = currentRowJob;
            currentRowJob = null;
            finishRowAsync(done, rowBlocksMined);
            return;
        }

        int centerX = (currentRowJob.xStart + currentRowJob.xEnd) / 2;
        Vec3d stand = new Vec3d(centerX + 0.5, currentRowJob.maxY + 1.1, rowCursorZ + 0.5);
        if (getPlayerPos().distanceTo(stand) > 1.35) {
            if (!isMoving) teleportMove(stand);
            return;
        }

        int mined = massMineRowSlice(currentRowJob, rowCursorZ);
        rowBlocksMined += mined;
        rowCursorZ += rowDirection;
        mineCooldown = Math.max(0, mineDelay.get());

        if (++rowProgressTimer >= 20) {
            rowProgressTimer = 0;
            postProgressAsync();
        }
    }

    private int massMineRowSlice(RowJob row, int centerZ) {
        if (mc.world == null || mc.getNetworkHandler() == null) return 0;

        int mined = 0;
        int zMin = Math.max(row.zStart, centerZ - rowMineRadius.get());
        int zMax = Math.min(row.zEnd, centerZ + rowMineRadius.get());

        for (int y = row.maxY; y >= row.minY; y--) {
            for (int z = zMin; z <= zMax; z++) {
                for (int x = row.xStart; x <= row.xEnd; x++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!shouldAutoRowMine(pos)) continue;
                    if (rotateToBlock.get() && mined == 0) Rotations.rotate(Rotations.getYaw(pos), Rotations.getPitch(pos));
                    sendMassMinePackets(pos);
                    mined++;
                }
            }
        }

        if (mined > 0) mc.player.swingHand(Hand.MAIN_HAND);
        return mined;
    }

    private boolean shouldAutoRowMine(BlockPos pos) {
        if (mc.world == null || mc.player == null) return false;
        ChunkPos chunkPos = new ChunkPos(pos);
        if (!mc.world.getChunkManager().isChunkLoaded(chunkPos.x, chunkPos.z)) return false;

        BlockState state = mc.world.getBlockState(pos);
        if (state.isAir()) return false;

        Block block = state.getBlock();
        if (block == Blocks.BEDROCK || block == Blocks.OBSIDIAN || block == Blocks.CRYING_OBSIDIAN) return false;
        if (!mc.player.getMainHandStack().isSuitableFor(state)) return false;
        return true;
    }

    private void sendMassMinePackets(BlockPos pos) {
        Direction dir = Direction.UP;
        int packets = Math.max(1, packetMinePackets.get());
        for (int i = 0; i < packets; i++) {
            mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, pos, dir));
            mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, pos, dir));
        }
    }

    private boolean ensureUsablePickaxe() {
        if (mc.player == null) return false;
        ItemStack current = mc.player.getMainHandStack();
        if (isUsablePickaxe(current)) return true;

        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = mc.player.getInventory().getStack(slot);
            if (isUsablePickaxe(stack)) {
                mc.player.getInventory().setSelectedSlot(slot);
                return true;
            }
        }

        for (int slot = 9; slot < Math.min(36, mc.player.getInventory().size()); slot++) {
            ItemStack stack = mc.player.getInventory().getStack(slot);
            if (!isUsablePickaxe(stack)) continue;
            int hotbar = findWeakestHotbarPickaxeSlot();
            mc.interactionManager.clickSlot(mc.player.currentScreenHandler.syncId, slot, hotbar, net.minecraft.screen.slot.SlotActionType.SWAP, mc.player);
            mc.player.getInventory().setSelectedSlot(hotbar);
            return true;
        }

        return false;
    }

    private int findWeakestHotbarPickaxeSlot() {
        int bestSlot = 0;
        int lowestDurability = Integer.MAX_VALUE;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = mc.player.getInventory().getStack(slot);
            int durability = remainingDurability(stack);
            if (stack.isEmpty()) return slot;
            if (durability < lowestDurability) {
                lowestDurability = durability;
                bestSlot = slot;
            }
        }
        return bestSlot;
    }

    private boolean isUsablePickaxe(ItemStack stack) {
        return !stack.isEmpty() && stack.isIn(ItemTags.PICKAXES) && remainingDurability(stack) > safePickaxeDurability.get();
    }

    private int remainingDurability(ItemStack stack) {
        if (stack.isEmpty() || !stack.isDamageable()) return Integer.MAX_VALUE;
        return stack.getMaxDamage() - stack.getDamage();
    }

    private boolean isRowFinished(RowJob row, int z) {
        return rowDirection > 0 ? z > row.zEnd : z < row.zStart;
    }

    private void configureRowsAsync() {
        if (!rowRequestInFlight.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                String json = "{"
                    + "\"startX\":" + regionStartX.get() + ","
                    + "\"endX\":" + regionEndX.get() + ","
                    + "\"startZ\":" + regionStartZ.get() + ","
                    + "\"endZ\":" + regionEndZ.get() + ","
                    + "\"minY\":120,"
                    + "\"maxY\":122,"
                    + "\"rowWidth\":" + rowWidth.get()
                    + "}";
                postJson("/api/miner/config", json);
                rowConfigured = true;
            } catch (Exception e) {
                mc.execute(() -> warning("Miner server config failed: " + e.getMessage()));
            } finally {
                rowRequestInFlight.set(false);
            }
        }, "hux-miner-config").start();
    }

    private void claimRowAsync() {
        if (!rowRequestInFlight.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                String body = "{\"bot\":\"" + jsonEscape(botName.get()) + "\"}";
                String response = postJson("/api/miner/claim", body);
                RowJob row = parseRowJob(response);
                mc.execute(() -> {
                    if (row == null) {
                        info("No miner rows left to claim.");
                        currentRowJob = null;
                        return;
                    }
                    beginRow(row);
                });
            } catch (Exception e) {
                mc.execute(() -> warning("Miner row claim failed: " + e.getMessage()));
            } finally {
                rowRequestInFlight.set(false);
            }
        }, "hux-miner-claim").start();
    }

    private void beginRow(RowJob row) {
        currentRowJob = row;
        rowBlocksMined = 0;
        rowProgressTimer = 0;
        rowDirection = Math.abs(mc.player.getBlockZ() - row.zStart) <= Math.abs(mc.player.getBlockZ() - row.zEnd) ? 1 : -1;
        rowCursorZ = rowDirection > 0 ? row.zStart : row.zEnd;
        isMoving = false;
        currentTeleportPath.clear();
        currentStepIndex = 0;
        info("Claimed miner row " + row.id + " x=" + row.xStart + ".." + row.xEnd + " z=" + row.zStart + ".." + row.zEnd);
    }

    private void finishRowAsync(RowJob row, int mined) {
        if (!rowRequestInFlight.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                String body = "{\"bot\":\"" + jsonEscape(botName.get()) + "\",\"rowId\":\"" + jsonEscape(row.id) + "\",\"mined\":" + mined + "}";
                String response = postJson("/api/miner/done", body);
                RowJob next = parseNamedRowJob(response, "next");
                mc.execute(() -> {
                    info("Finished miner row " + row.id + " mined=" + mined);
                    if (next != null) beginRow(next);
                    else claimRowAsync();
                });
            } catch (Exception e) {
                mc.execute(() -> warning("Miner row finish failed: " + e.getMessage()));
            } finally {
                rowRequestInFlight.set(false);
            }
        }, "hux-miner-done").start();
    }

    private void postProgressAsync() {
        RowJob row = currentRowJob;
        if (row == null) return;
        new Thread(() -> {
            try {
                String body = "{\"bot\":\"" + jsonEscape(botName.get()) + "\",\"rowId\":\"" + jsonEscape(row.id) + "\",\"mined\":" + rowBlocksMined
                    + ",\"pos\":{\"x\":" + Math.floor(mc.player.getX()) + ",\"y\":" + Math.floor(mc.player.getY()) + ",\"z\":" + Math.floor(mc.player.getZ()) + "}}";
                postJson("/api/miner/progress", body);
            } catch (Exception ignored) {
            }
        }, "hux-miner-progress").start();
    }

    private String postJson(String path, String body) throws Exception {
        String base = serverUrl.get();
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + path))
            .timeout(java.time.Duration.ofSeconds(5))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) throw new IllegalStateException("HTTP " + response.statusCode());
        return response.body();
    }

    private RowJob parseRowJob(String json) {
        return parseNamedRowJob(json, "row");
    }

    private RowJob parseNamedRowJob(String json, String name) {
        int key = json.indexOf("\"" + name + "\"");
        if (key < 0) return null;
        int nullAt = json.indexOf("null", key);
        int brace = json.indexOf('{', key);
        if (nullAt >= 0 && (brace < 0 || nullAt < brace)) return null;
        if (brace < 0) return null;
        int end = matchingBrace(json, brace);
        if (end < 0) return null;
        String obj = json.substring(brace, end + 1);
        return new RowJob(
            extractString(obj, "id"),
            extractInt(obj, "xStart"),
            extractInt(obj, "xEnd"),
            extractInt(obj, "zStart"),
            extractInt(obj, "zEnd"),
            extractInt(obj, "minY"),
            extractInt(obj, "maxY")
        );
    }

    private int matchingBrace(String s, int start) {
        int depth = 0;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i;
        }
        return -1;
    }

    private String extractString(String json, String key) {
        String token = "\"" + key + "\":";
        int idx = json.indexOf(token);
        if (idx < 0) return "";
        int start = json.indexOf('"', idx + token.length());
        if (start < 0) return "";
        int end = json.indexOf('"', start + 1);
        return end < 0 ? "" : json.substring(start + 1, end);
    }

    private int extractInt(String json, String key) {
        String token = "\"" + key + "\":";
        int idx = json.indexOf(token);
        if (idx < 0) return 0;
        int start = idx + token.length();
        while (start < json.length() && Character.isWhitespace(json.charAt(start))) start++;
        int end = start;
        while (end < json.length() && (json.charAt(end) == '-' || Character.isDigit(json.charAt(end)))) end++;
        try {
            return Integer.parseInt(json.substring(start, end));
        } catch (Exception ignored) {
            return 0;
        }
    }

    private String jsonEscape(String value) {
        return String.valueOf(value).replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private boolean isAtMiningPosition(BlockPos target) {
        if (mc.player == null) return false;
        
        BlockPos standPos = findBestStandPosition(target);
        BlockPos playerBlock = getPlayerBlockPos();
        
        return playerBlock.equals(standPos) && getDistanceToBlock(target) <= 4.0;
    }
    
    private BlockPos getPlayerBlockPos() {
        if (mc.player == null) return BlockPos.ORIGIN;
        return mc.player.getBlockPos();
    }
    
    private int getNextYLayer() {
        List<Integer> yLevels = new ArrayList<>(targetsByY.keySet());
        yLevels.sort(Collections.reverseOrder());
        
        int currentIndex = yLevels.indexOf(currentYLayer);
        if (currentIndex + 1 < yLevels.size()) {
            return yLevels.get(currentIndex + 1);
        }
        return Integer.MIN_VALUE;
    }

    private void updateTarget() {
        // Check if current target still exists
        if (currentTarget != null) {
            BlockState currentState = mc.world.getBlockState(currentTarget);
            boolean targetExists = !currentState.isAir() && targetBlocks.get().contains(currentState.getBlock());
            
            if (!targetExists && !currentTarget.equals(lastMinedBlock)) {
                info("Target at Y=" + currentTarget.getY() + " was mined");
                currentTarget = null;
                currentStandPos = null;
                isMining = false;
                isMoving = false;
                currentTeleportPath.clear();
                currentStepIndex = 0;
                failedMineAttempts = 0;
                teleportTimer = 0;
                mineCooldown = 0;
            }
        }
        
        // Update the current Y layer's block list (remove mined ones)
        if (targetsByY.containsKey(currentYLayer)) {
            List<BlockPos> currentLayerBlocks = targetsByY.get(currentYLayer);
            currentLayerBlocks.removeIf(pos -> {
                BlockState state = mc.world.getBlockState(pos);
                return state.isAir() || !targetBlocks.get().contains(state.getBlock());
            });
            
            // If there are blocks in current layer, target the closest one
            if (!currentLayerBlocks.isEmpty()) {
                BlockPos newTarget = currentLayerBlocks.get(0);
                
                if (currentTarget == null || !currentTarget.equals(newTarget)) {
                    if (currentTarget != null) {
                        info("Moving to next block at Y=" + currentYLayer);
                    }
                    currentTarget = newTarget;
                    currentStandPos = findBestStandPosition(currentTarget);
                    isMining = false;
                    isMoving = false;
                    currentTeleportPath.clear();
                    currentStepIndex = 0;
                    failedMineAttempts = 0;
                    teleportTimer = 0;
                }
                return;
            }
        }
        
        // Current layer is done, move to next Y level
        if (currentYLayer != Integer.MIN_VALUE && hasScanned) {
            int nextY = getNextYLayer();
            if (nextY != Integer.MIN_VALUE) {
                int oldY = currentYLayer;
                currentYLayer = nextY;
                int blocksInLayer = targetsByY.containsKey(currentYLayer) ? targetsByY.get(currentYLayer).size() : 0;
                info(String.format("✓ Completed Y%d, moving to Y%d (%d blocks)", oldY, currentYLayer, blocksInLayer));
                currentTarget = null;
                currentStandPos = null;
                isMining = false;
                isMoving = false;
                teleportTimer = 0;
                mineCooldown = 0;
            } else {
                info("✓ All Y levels completed! Total blocks mined: " + totalBlocksFound);
                currentYLayer = Integer.MIN_VALUE;
            }
        }
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;

        if (autoServerRows.get()) {
            tickAutoServerRows();
            return;
        }
        
        updateTarget();
        
        if (teleportTimer > 0) {
            teleportTimer--;
            if (teleportTimer == 0 && isMoving && currentStepIndex < currentTeleportPath.size()) {
                executeNextTeleport();
            }
            return;
        }
        
        if (mineCooldown > 0) {
            mineCooldown--;
            return;
        }
        
        // Periodic rescan to catch any new blocks
        if (scanCooldown <= 0 && hasScanned) {
            scanRegion();
            scanCooldown = scanInterval.get();
        } else {
            scanCooldown--;
        }
        
        if (currentTarget == null) return;
        
        // Mining state
        if (isMining) {
            BlockState targetState = mc.world.getBlockState(currentTarget);
            boolean targetExists = !targetState.isAir() && targetBlocks.get().contains(targetState.getBlock());
            
            if (!targetExists) {
                info("Mined block at Y=" + currentTarget.getY());
                isMining = false;
                currentTarget = null;
                currentStandPos = null;
                failedMineAttempts = 0;
                return;
            }
            
            mineBlock(currentTarget);
            mineCooldown = mineDelay.get();
            
            failedMineAttempts++;
            if (failedMineAttempts > 20) {
                info("Block at Y=" + currentTarget.getY() + " isn't breaking, skipping...");
                isMining = false;
                currentTarget = null;
                currentStandPos = null;
                failedMineAttempts = 0;
                return;
            }
            return;
        }
        
        // Check if we can mine
        if (isAtMiningPosition(currentTarget)) {
            info("Mining block at Y=" + currentTarget.getY());
            isMining = true;
            failedMineAttempts = 0;
            mineBlock(currentTarget);
            mineCooldown = mineDelay.get();
            return;
        }
        
        // Update stand position
        if (currentStandPos == null || !hasTwoAirBlocks(currentStandPos)) {
            currentStandPos = findBestStandPosition(currentTarget);
        }
        
        // Move using teleportation
        if (!isMoving && currentTarget != null) {
            Vec3d targetVec = new Vec3d(currentStandPos.getX() + 0.5, currentStandPos.getY() + 0.1, currentStandPos.getZ() + 0.5);
            teleportMove(targetVec);
        }
    }
    
    @Override
    public String getInfoString() {
        if (autoServerRows.get()) {
            if (currentRowJob != null) return currentRowJob.id + " z=" + rowCursorZ + " mined=" + rowBlocksMined;
            if (rowRequestInFlight.get()) return "server...";
            return "rows idle";
        }
        if (isMining && currentTarget != null) {
            int remaining = targetsByY.containsKey(currentYLayer) ? targetsByY.get(currentYLayer).size() : 0;
            return String.format("Y%d: %d left", currentYLayer, remaining);
        }
        if (isMoving && currentTarget != null) {
            return String.format("Y%d: %d/%d steps", currentYLayer, currentStepIndex, currentTeleportPath.size());
        }
        if (currentTarget != null) {
            int remaining = targetsByY.containsKey(currentYLayer) ? targetsByY.get(currentYLayer).size() : 0;
            return String.format("Y%d: %d left", currentYLayer, remaining);
        }
        if (!hasScanned) {
            return "Scanning...";
        }
        if (allTargets.isEmpty()) {
            return "No targets";
        }
        return String.format("%d blocks", allTargets.size());
    }

    private static class RowJob {
        final String id;
        final int xStart;
        final int xEnd;
        final int zStart;
        final int zEnd;
        final int minY;
        final int maxY;

        RowJob(String id, int xStart, int xEnd, int zStart, int zEnd, int minY, int maxY) {
            this.id = id;
            this.xStart = Math.min(xStart, xEnd);
            this.xEnd = Math.max(xStart, xEnd);
            this.zStart = Math.min(zStart, zEnd);
            this.zEnd = Math.max(zStart, zEnd);
            this.minY = Math.min(minY, maxY);
            this.maxY = Math.max(minY, maxY);
        }
    }
}
