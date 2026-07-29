package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import com.example.addon.utils.BlockColorSampler;
import com.example.addon.utils.ChunkMapWebSocket;
import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.s2c.play.ChunkLoadDistanceS2CPacket;
import net.minecraft.network.packet.s2c.play.GameJoinS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ChunkMapperModule extends Module {
    private static final double FORCED_MOVE_SPEED = 32.0;
    private static final double MOVE_SPEED_RAMP_PER_TICK = 1.0;

    private final SettingGroup sgServer   = settings.createGroup("Server");
    private final SettingGroup sgScan     = settings.createGroup("Scan");
    private final SettingGroup sgMovement = settings.createGroup("Movement");
    private final SettingGroup sgRecovery = settings.createGroup("Recovery");

    // -------------------------------------------------------------------------
    // Server settings
    // -------------------------------------------------------------------------
    private final Setting<String> wsUrl = sgServer.add(new StringSetting.Builder()
        .name("websocket-url")
        .description("ChunkMap backend websocket.")
        .defaultValue("ws://localhost:3000")
        .build()
    );

    private final Setting<String> serverId = sgServer.add(new StringSetting.Builder()
        .name("server-id")
        .description("Server profile id from the localhost website.")
        .defaultValue("server1")
        .build()
    );

    private final Setting<String> accountId = sgServer.add(new StringSetting.Builder()
        .name("account-id")
        .description("Optional manual label. Strip assignment now keys off your in-game name.")
        .defaultValue("acc1")
        .build()
    );

    // -------------------------------------------------------------------------
    // Scan settings
    // -------------------------------------------------------------------------
    private final Setting<Integer> chunkBatchSize = sgScan.add(new IntSetting.Builder()
        .name("chunk-batch-size")
        .description("How many chunks to send per websocket payload.")
        .defaultValue(48)
        .range(8, 256)
        .sliderRange(8, 128)
        .build()
    );

    private final Setting<Integer> hoverTicks = sgScan.add(new IntSetting.Builder()
        .name("hover-ticks")
        .description("How long to hover over a missing chunk before checking again.")
        .defaultValue(25)
        .range(5, 200)
        .sliderRange(5, 80)
        .build()
    );

    // -------------------------------------------------------------------------
    // Movement settings
    // -------------------------------------------------------------------------
    private final Setting<Double> cruiseHeight = sgMovement.add(new DoubleSetting.Builder()
        .name("cruise-height")
        .description("Target Y level for scanning.")
        .defaultValue(220.0)
        .range(96.0, 3200.0)
        .sliderRange(96.0, 320.0)
        .build()
    );

    private final Setting<Double> moveSpeed = sgMovement.add(new DoubleSetting.Builder()
        .name("move-speed")
        .description("Locked to 32; kept visible for old configs.")
        .defaultValue(FORCED_MOVE_SPEED)
        .range(FORCED_MOVE_SPEED, FORCED_MOVE_SPEED)
        .sliderRange(FORCED_MOVE_SPEED, FORCED_MOVE_SPEED)
        .build()
    );

    private final Setting<Double> verticalSpeed = sgMovement.add(new DoubleSetting.Builder()
        .name("vertical-speed")
        .description("How hard to climb back to the cruise height.")
        .defaultValue(0.8)
        .range(0.05, 3.0)
        .sliderRange(0.05, 2.0)
        .build()
    );

    private final Setting<Integer> lookPitch = sgMovement.add(new IntSetting.Builder()
        .name("look-pitch")
        .description("How far down to look while scanning.")
        .defaultValue(82)
        .range(45, 90)
        .sliderRange(60, 90)
        .build()
    );

    private final Setting<Boolean> pressForward = sgMovement.add(new BoolSetting.Builder()
        .name("press-forward")
        .description("Presses the forward key while the module steers.")
        .defaultValue(true)
        .build()
    );

    /**
     * Lateral offset in blocks applied perpendicular to the scan direction.
     * The scanner moves along X (east/west) while Z is the strip axis.
     * This shifts the flight path sideways by this many blocks so that
     * multiple accounts can scan the same strip without overlapping.
     * Range: 0–1028 blocks. Default: 0 (centred on the strip Z).
     */
    private final Setting<Integer> lateralOffset = sgMovement.add(new IntSetting.Builder()
        .name("lateral-offset")
        .description("Shift the flight path this many blocks sideways (perpendicular to the X scan direction). 0 = centred on the strip. Range 0–1028.")
        .defaultValue(0)
        .range(0, 1028)
        .sliderRange(0, 256)
        .build()
    );

    // -------------------------------------------------------------------------
    // Recovery settings
    // -------------------------------------------------------------------------
    private final Setting<Boolean> autoEnableUltraPerformance = sgRecovery.add(new BoolSetting.Builder()
        .name("auto-enable-ultra-performance")
        .description("Enables the existing Ultra Performance module for multi-account setups.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> autoEquipElytra = sgRecovery.add(new BoolSetting.Builder()
        .name("auto-equip-elytra")
        .description("Re-equips an elytra after reconnects or respawns.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> autoStartFlight = sgRecovery.add(new BoolSetting.Builder()
        .name("auto-start-fall-flying")
        .description("Sends the start fall flying packet after elytra recovery.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> recoveryDelayTicks = sgRecovery.add(new IntSetting.Builder()
        .name("recovery-delay")
        .description("Ticks to wait after reconnect / respawn before re-equipping.")
        .defaultValue(60)
        .range(10, 200)
        .sliderRange(20, 120)
        .build()
    );

    // -------------------------------------------------------------------------
    // State
    // -------------------------------------------------------------------------
    private enum Phase {
        IDLE,
        REQUESTING_STRIP,
        ASCENDING,
        MOVING_TO_START,
        SCANNING,
        BACKTRACKING,
        HOVERING,
        RECOVERING
    }

    private ChunkMapWebSocket wsClient;
    private Phase phase = Phase.IDLE;

    private final List<Map<String, Object>> pendingChunkBatch  = new ArrayList<>();
    private final Set<Long>                reportedChunks      = new HashSet<>();
    private final Set<Long>                stripRemainingChunks = new HashSet<>();

    private int detectedRenderDistance = 8;
    private int xMin;
    private int xMax;
    private int zMin;
    private int zMax;
    private int bandZMin;
    private int bandZMax;
    private int currentStripZ;

    /**
     * Strip direction controls the X sweep direction only.
     * +1 → scan from xMin → xMax (negative-X to positive-X within strip)
     * -1 → scan from xMax → xMin
     * The scanner always starts at the most-negative X end of the first strip
     * (i.e. xMin) so that the very first pass goes -- → -+ (negative X toward positive X).
     */
    private int stripDirection = 1;   // start going xMin → xMax (--  →  -+)

    private int  hoverTicksRemaining;
    private int  recoveryTicksRemaining;
    private int  tickCounter;

    private boolean hasAssignment;
    private boolean scanComplete;

    private double targetX;
    private double targetY;
    private double targetZ;
    private double rampedMoveSpeed;

    private long currentMissingChunk = Long.MIN_VALUE;

    public ChunkMapperModule() {
        super(AddonTemplate.SERVER_6B6T, "chunk-mapper", "Scans chunk bands for the localhost ChunkMap website.");
    }

    // =========================================================================
    // Lifecycle
    // =========================================================================

    @Override
    public void onActivate() {
        resetStripState();
        reportedChunks.clear();
        scanComplete    = false;
        hasAssignment   = false;
        stripDirection  = 1;   // first pass: negative-X → positive-X
        detectedRenderDistance = Math.max(2, mc.options.getViewDistance().getValue());
        tickCounter = 0;
        rampedMoveSpeed = 0.0;
        moveSpeed.set(FORCED_MOVE_SPEED);

        if (autoEnableUltraPerformance.get()) {
            UltraPerformanceMode performance = Modules.get().get(UltraPerformanceMode.class);
            if (performance != null && !performance.isActive()) performance.toggle();
        }

        connectWebSocket();
        phase = Phase.REQUESTING_STRIP;
    }

    @Override
    public void onDeactivate() {
        flushChunkBatch();
        releaseMovementKeys();
        disconnectWebSocket();
        rampedMoveSpeed = 0.0;
        phase = Phase.IDLE;
    }

    // =========================================================================
    // WebSocket callbacks
    // =========================================================================

    public void onWsOpen() {
        sendModHello();
    }

    public void onWsMessage(Map<String, Object> msg) {
        Object rawType = msg.get("type");
        if (!(rawType instanceof String type)) return;

        switch (type) {
            case "strip_assignment" -> handleStripAssignment(msg);
            case "scan_complete"    -> {
                scanComplete  = true;
                hasAssignment = false;
                phase = Phase.IDLE;
                releaseMovementKeys();
                info("ChunkMapper finished this server profile.");
            }
            case "block_color" -> handleRemoteBlockColor(msg);
            case "profile"     -> handleProfile(msg);
            default            -> { }
        }
    }

    public void onWsClosed(int code, String reason, boolean remote) {
        if (isActive() && remote) {
            phase = Phase.REQUESTING_STRIP;
            warning("ChunkMap websocket closed, waiting for reconnect: " + reason);
        }
    }

    public void onWsError(Exception error) {
        if (isActive()) warning("ChunkMap websocket error: " + error.getMessage());
    }

    // =========================================================================
    // WebSocket helpers
    // =========================================================================

    private void connectWebSocket() {
        try {
            disconnectWebSocket();
            wsClient = new ChunkMapWebSocket(new URI(wsUrl.get()), this);
            wsClient.connect();
        } catch (Exception e) {
            error("Could not connect ChunkMap websocket: " + e.getMessage());
        }
    }

    private void disconnectWebSocket() {
        if (wsClient == null) return;
        try { wsClient.close(); } catch (Exception ignored) { } finally { wsClient = null; }
    }

    private void sendModHello() {
        if (mc.player == null || wsClient == null) return;

        Map<String, Object> payload = new HashMap<>();
        payload.put("type",             "mod_connect");
        payload.put("serverId",         serverId.get());
        payload.put("accountId",        getAccountIdentity());
        payload.put("playerName",       getPlayerName());
        payload.put("accountLabel",     accountId.get());
        payload.put("renderDistance",   detectedRenderDistance);
        payload.put("minecraftVersion", "1.21.11");
        payload.put("position",         playerPositionMap());
        wsClient.sendJson(payload);

        requestNextStrip();
    }

    // =========================================================================
    // Message handlers
    // =========================================================================

    private void handleProfile(Map<String, Object> msg) {
        xMin = readInt(msg, "xMin", xMin);
        xMax = readInt(msg, "xMax", xMax);
        zMin = readInt(msg, "zMin", zMin);
        zMax = readInt(msg, "zMax", zMax);
    }

    private void handleRemoteBlockColor(Map<String, Object> msg) {
        Object rawBlock = msg.get("block");
        Object rawColor = msg.get("color");
        if (!(rawBlock instanceof String block) || !(rawColor instanceof List<?> colorList) || colorList.size() < 3) return;

        BlockColorSampler.cacheColor(
            block,
            ((Number) colorList.get(0)).intValue(),
            ((Number) colorList.get(1)).intValue(),
            ((Number) colorList.get(2)).intValue()
        );
    }

    private void handleStripAssignment(Map<String, Object> msg) {
        xMin      = readInt(msg, "xMin",           xMin);
        xMax      = readInt(msg, "xMax",           xMax);
        zMin      = readInt(msg, "zMin",           zMin);
        zMax      = readInt(msg, "zMax",           zMax);
        bandZMin  = readInt(msg, "bandZMin",       zMin);
        bandZMax  = readInt(msg, "bandZMax",       zMax);
        currentStripZ       = readInt(msg, "stripZ",        bandZMin);
        detectedRenderDistance = Math.max(2, readInt(msg, "renderDistance", detectedRenderDistance));

        resetStripState();
        hasAssignment = true;
        scanComplete  = false;

        populateRemainingChunkBand();
        seedAlreadyLoadedChunks();
        prepareAscendTarget();

        info("Assigned strip " + currentStripZ + " covering chunk rows " + bandZMin + " to " + bandZMax + ".");
    }

    // =========================================================================
    // Strip preparation
    // =========================================================================

    private void populateRemainingChunkBand() {
        for (int chunkX = xMin; chunkX <= xMax; chunkX++) {
            for (int chunkZ = bandZMin; chunkZ <= bandZMax; chunkZ++) {
                stripRemainingChunks.add(ChunkPos.toLong(chunkX, chunkZ));
            }
        }
    }

    private void seedAlreadyLoadedChunks() {
        if (mc.world == null) return;
        for (int chunkX = xMin; chunkX <= xMax; chunkX++) {
            for (int chunkZ = bandZMin; chunkZ <= bandZMax; chunkZ++) {
                WorldChunk worldChunk = (WorldChunk) mc.world.getChunkManager()
                    .getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
                if (worldChunk != null) acceptChunk(worldChunk);
            }
        }
    }

    private void prepareAscendTarget() {
        if (mc.player == null) return;
        targetX = mc.player.getX();
        targetY = cruiseHeight.get();
        targetZ = mc.player.getZ();
        currentMissingChunk    = Long.MIN_VALUE;
        hoverTicksRemaining    = hoverTicks.get();
        phase = Phase.ASCENDING;
    }

    /**
     * Compute the flight Z for the strip, shifted by the lateral-offset setting.
     * The lateral offset pushes the path sideways (along Z) by the configured
     * number of blocks so that multiple accounts can stagger without overlapping.
     */
    private double flightZ() {
        return centerOfChunk(currentStripZ) + lateralOffset.get();
    }

    private void prepareStripStartTarget() {
        targetY = cruiseHeight.get();
        targetZ = flightZ();
        // First pass direction is 1 (xMin → xMax), i.e. starts at the most-negative X.
        targetX = stripDirection > 0 ? centerOfChunk(xMin) : centerOfChunk(xMax);
        phase = Phase.MOVING_TO_START;
    }

    private void beginStripPass() {
        targetY = cruiseHeight.get();
        targetZ = flightZ();
        // End of this sweep is the opposite X edge.
        targetX = stripDirection > 0 ? centerOfChunk(xMax) : centerOfChunk(xMin);
        phase = Phase.SCANNING;
    }

    // =========================================================================
    // Strip lifecycle
    // =========================================================================

    private void requestNextStrip() {
        if (wsClient == null || !wsClient.isOpen()) return;

        Map<String, Object> payload = new HashMap<>();
        payload.put("type",           "request_next_strip");
        payload.put("serverId",       serverId.get());
        payload.put("accountId",      getAccountIdentity());
        payload.put("renderDistance", detectedRenderDistance);
        wsClient.sendJson(payload);

        phase         = Phase.REQUESTING_STRIP;
        hasAssignment = false;
    }

    private void completeCurrentStrip() {
        flushChunkBatch();
        releaseMovementKeys();

        Map<String, Object> payload = new HashMap<>();
        payload.put("type",      "strip_complete");
        payload.put("serverId",  serverId.get());
        payload.put("accountId", accountId.get());
        payload.put("stripZ",    currentStripZ);
        payload.put("bandZMin",  bandZMin);
        payload.put("bandZMax",  bandZMax);
        if (wsClient != null && wsClient.isOpen()) wsClient.sendJson(payload);

        // Alternate X direction for the next strip (serpentine pattern).
        stripDirection *= -1;
        resetStripState();
        requestNextStrip();
    }

    // =========================================================================
    // Chunk events
    // =========================================================================

    @EventHandler
    private void onChunkData(ChunkDataEvent event) {
        if (!isActive() || mc.world == null) return;
        acceptChunk(event.chunk());
    }

    private void acceptChunk(WorldChunk chunk) {
        if (chunk == null) return;

        int chunkX = chunk.getPos().x;
        int chunkZ = chunk.getPos().z;
        if (!isInsideConfiguredBounds(chunkX, chunkZ)) return;

        long key = chunk.getPos().toLong();
        stripRemainingChunks.remove(key);

        if (!reportedChunks.add(key)) return;

        List<Map<String, Object>> blocks = BlockColorSampler.sampleChunkBlocks(chunk, mc.world);

        Map<String, Object> row = new HashMap<>();
        row.put("cx",     chunkX);
        row.put("cz",     chunkZ);
        row.put("blocks", blocks);
        pendingChunkBatch.add(row);
    }

    // =========================================================================
    // Tick / movement
    // =========================================================================

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (!isActive() || mc.player == null || mc.world == null) return;

        tickCounter++;

        int currentViewDistance = mc.options.getViewDistance().getValue();
        if (currentViewDistance != detectedRenderDistance) {
            detectedRenderDistance = Math.max(2, currentViewDistance);
            sendRenderDistanceUpdate();
        }

        if (!pendingChunkBatch.isEmpty() && tickCounter % 10 == 0) flushChunkBatch();
        if (tickCounter % 20 == 0) sendPositionUpdate();

        if (phase == Phase.RECOVERING) { tickRecovery(); return; }

        if (!hasAssignment || scanComplete) { releaseMovementKeys(); return; }

        if (stripRemainingChunks.isEmpty()) { completeCurrentStrip(); return; }

        switch (phase) {
            case REQUESTING_STRIP -> releaseMovementKeys();
            case ASCENDING        -> tickAscending();
            case MOVING_TO_START  -> tickMoveToStart();
            case SCANNING         -> tickScanning();
            case BACKTRACKING     -> tickBacktracking();
            case HOVERING         -> tickHovering();
            case IDLE             -> releaseMovementKeys();
            default               -> { }
        }
    }

    private void tickAscending() {
        ClientPlayerEntity player = mc.player;
        if (Math.abs(player.getY() - cruiseHeight.get()) <= 3.0) {
            prepareStripStartTarget();
            return;
        }
        moveToward(player.getX(), cruiseHeight.get(), player.getZ(), 30.0F, true);
    }

    private void tickMoveToStart() {
        if (isNearTarget(4.0)) { beginStripPass(); return; }
        moveToward(targetX, targetY, targetZ, lookPitch.get().floatValue(), true);
    }

    private void tickScanning() {
        if (isNearTarget(5.0)) { beginBacktrack(); return; }
        moveToward(targetX, targetY, targetZ, lookPitch.get().floatValue(), true);
    }

    private void beginBacktrack() {
        currentMissingChunk = findClosestRemainingChunk();
        if (currentMissingChunk == Long.MIN_VALUE) { completeCurrentStrip(); return; }

        targetX = centerOfChunk(ChunkPos.getPackedX(currentMissingChunk));
        targetY = cruiseHeight.get();
        targetZ = centerOfChunk(ChunkPos.getPackedZ(currentMissingChunk));
        phase   = Phase.BACKTRACKING;
    }

    private void tickBacktracking() {
        if (currentMissingChunk == Long.MIN_VALUE) { beginBacktrack(); return; }
        if (isNearTarget(4.0)) {
            hoverTicksRemaining = hoverTicks.get();
            phase = Phase.HOVERING;
            return;
        }
        moveToward(targetX, targetY, targetZ, lookPitch.get().floatValue(), true);
    }

    private void tickHovering() {
        releaseMovementKeys();
        lookAt(targetX, targetY - 12.0, targetZ, lookPitch.get().floatValue());

        if (!stripRemainingChunks.contains(currentMissingChunk)) {
            currentMissingChunk = findClosestRemainingChunk();
            if (currentMissingChunk == Long.MIN_VALUE) { completeCurrentStrip(); return; }

            targetX = centerOfChunk(ChunkPos.getPackedX(currentMissingChunk));
            targetZ = centerOfChunk(ChunkPos.getPackedZ(currentMissingChunk));
            phase   = Phase.BACKTRACKING;
            return;
        }

        if (--hoverTicksRemaining <= 0) {
            hoverTicksRemaining = hoverTicks.get();
            phase = Phase.BACKTRACKING;
        }
    }

    private long findClosestRemainingChunk() {
        if (mc.player == null || stripRemainingChunks.isEmpty()) return Long.MIN_VALUE;

        long   bestKey      = Long.MIN_VALUE;
        double bestDistance = Double.MAX_VALUE;

        for (long packed : stripRemainingChunks) {
            double dx = centerOfChunk(ChunkPos.getPackedX(packed)) - mc.player.getX();
            double dz = centerOfChunk(ChunkPos.getPackedZ(packed)) - mc.player.getZ();
            double distance = dx * dx + dz * dz;
            if (distance < bestDistance) { bestDistance = distance; bestKey = packed; }
        }

        return bestKey;
    }

    private void moveToward(double x, double y, double z, float pitchOverride, boolean useForwardKey) {
        ClientPlayerEntity player = mc.player;
        double dx = x - player.getX();
        double dy = y - player.getY();
        double dz = z - player.getZ();
        double horizontalDistance = Math.sqrt(dx * dx + dz * dz);
        double distance           = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance <= 0.001) {
            rampedMoveSpeed = 0.0;
            return;
        }

        double appliedVerticalSpeed = Math.max(-verticalSpeed.get(), Math.min(verticalSpeed.get(), dy * 0.08));
        moveSpeed.set(FORCED_MOVE_SPEED);
        rampedMoveSpeed = Math.min(FORCED_MOVE_SPEED, rampedMoveSpeed + MOVE_SPEED_RAMP_PER_TICK);
        double velocityX = (dx / distance) * rampedMoveSpeed;
        double velocityZ = (dz / distance) * rampedMoveSpeed;
        player.setVelocity(velocityX, appliedVerticalSpeed, velocityZ);

        lookAt(x, y, z, pitchOverride);

        if (pressForward.get() && useForwardKey) {
            mc.options.forwardKey.setPressed(true);
            mc.options.sprintKey.setPressed(true);
        }
        mc.options.jumpKey.setPressed(dy > 3.0 && horizontalDistance < 8.0);
    }

    private void lookAt(double x, double y, double z, float pitchOverride) {
        ClientPlayerEntity player = mc.player;
        double dx  = x - player.getX();
        double dy  = y - player.getY();
        double dz  = z - player.getZ();
        float  yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float  pitch;

        if (pitchOverride < 0.0F) {
            pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        } else {
            pitch = pitchOverride;
        }

        player.setYaw(yaw);
        player.setPitch(pitch);
        player.setHeadYaw(yaw);
        player.setBodyYaw(yaw);
    }

    private boolean isNearTarget(double range) {
        if (mc.player == null) return false;
        double dx = targetX - mc.player.getX();
        double dy = targetY - mc.player.getY();
        double dz = targetZ - mc.player.getZ();
        return dx * dx + dy * dy + dz * dz <= range * range;
    }

    // =========================================================================
    // Network helpers
    // =========================================================================

    private void flushChunkBatch() {
        if (pendingChunkBatch.isEmpty() || wsClient == null || !wsClient.isOpen()) return;

        Map<String, Object> payload = new HashMap<>();
        payload.put("type",      "chunk_data");
        payload.put("serverId",  serverId.get());
        payload.put("accountId", getAccountIdentity());
        payload.put("chunks",    new ArrayList<>(pendingChunkBatch));
        wsClient.sendJson(payload);
        pendingChunkBatch.clear();
    }

    private void sendPositionUpdate() {
        if (wsClient == null || !wsClient.isOpen() || mc.player == null) return;

        Map<String, Object> payload = new HashMap<>();
        payload.put("type",                "position_update");
        payload.put("serverId",            serverId.get());
        payload.put("accountId",           getAccountIdentity());
        payload.put("position",            playerPositionMap());
        payload.put("status",              phase.name().toLowerCase());
        payload.put("remainingBandChunks", stripRemainingChunks.size());
        payload.put("stripZ",              currentStripZ);
        payload.put("renderDistance",      detectedRenderDistance);
        wsClient.sendJson(payload);
    }

    private void sendRenderDistanceUpdate() {
        if (wsClient == null || !wsClient.isOpen()) return;

        Map<String, Object> payload = new HashMap<>();
        payload.put("type",           "render_distance");
        payload.put("serverId",       serverId.get());
        payload.put("accountId",      getAccountIdentity());
        payload.put("renderDistance", detectedRenderDistance);
        wsClient.sendJson(payload);
    }

    private Map<String, Object> playerPositionMap() {
        Map<String, Object> position = new HashMap<>();
        position.put("x", mc.player != null ? mc.player.getX() : 0.0);
        position.put("y", mc.player != null ? mc.player.getY() : 0.0);
        position.put("z", mc.player != null ? mc.player.getZ() : 0.0);
        return position;
    }

    // =========================================================================
    // State helpers
    // =========================================================================

    private void resetStripState() {
        stripRemainingChunks.clear();
        currentMissingChunk = Long.MIN_VALUE;
        hoverTicksRemaining = hoverTicks.get();
        currentStripZ = 0;
        bandZMin      = 0;
        bandZMax      = 0;
        rampedMoveSpeed = 0.0;
    }

    private void tickRecovery() {
        releaseMovementKeys();
        rampedMoveSpeed = 0.0;
        if (recoveryTicksRemaining > 0) { recoveryTicksRemaining--; return; }

        if (autoEquipElytra.get()) equipElytraIfNeeded();
        if (autoStartFlight.get() && mc.player != null && !mc.player.isGliding()) {
            mc.player.networkHandler.sendPacket(
                new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING)
            );
        }

        phase = hasAssignment ? Phase.ASCENDING : Phase.REQUESTING_STRIP;
        if (hasAssignment) prepareAscendTarget();
        else requestNextStrip();
    }

    private void equipElytraIfNeeded() {
        if (mc.player == null) return;
        if (mc.player.getEquippedStack(EquipmentSlot.CHEST).getItem() == Items.ELYTRA) return;

        FindItemResult elytra = InvUtils.find(Items.ELYTRA);
        if (elytra.found()) {
            InvUtils.move().from(elytra.slot()).toArmor(EquipmentSlot.CHEST.getEntitySlotId());
        }
    }

    private void armRecovery() {
        if (!autoEquipElytra.get() && !autoStartFlight.get()) return;
        recoveryTicksRemaining = recoveryDelayTicks.get();
        phase = Phase.RECOVERING;
    }

    private void releaseMovementKeys() {
        mc.options.forwardKey.setPressed(false);
        mc.options.jumpKey.setPressed(false);
        mc.options.sprintKey.setPressed(false);
        rampedMoveSpeed = 0.0;
    }

    // =========================================================================
    // Packet / game events
    // =========================================================================

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (!isActive()) return;

        if (event.packet instanceof ChunkLoadDistanceS2CPacket packet) {
            detectedRenderDistance = Math.max(2, packet.getDistance());
            sendRenderDistanceUpdate();
            return;
        }

        if (event.packet instanceof PlayerRespawnS2CPacket || event.packet instanceof GameJoinS2CPacket) {
            armRecovery();
        }
    }

    @EventHandler
    private void onGameJoined(GameJoinedEvent event) {
        if (!isActive()) return;
        detectedRenderDistance = Math.max(2, mc.options.getViewDistance().getValue());
        connectWebSocket();
        armRecovery();
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        if (!isActive()) return;
        flushChunkBatch();
        releaseMovementKeys();
        disconnectWebSocket();
        rampedMoveSpeed = 0.0;
        phase = Phase.IDLE;
    }

    // =========================================================================
    // Display / utility
    // =========================================================================

    @Override
    public String getInfoString() {
        if (scanComplete)    return "done";
        if (!hasAssignment)  return phase.name().toLowerCase();
        return phase.name().toLowerCase() + " z:" + currentStripZ + " left:" + stripRemainingChunks.size();
    }

    private boolean isInsideConfiguredBounds(int chunkX, int chunkZ) {
        return chunkX >= xMin && chunkX <= xMax && chunkZ >= zMin && chunkZ <= zMax;
    }

    private static double centerOfChunk(int chunkCoord) {
        return chunkCoord * 16.0 + 8.0;
    }

    private static int readInt(Map<String, Object> msg, String key, int fallback) {
        Object raw = msg.get(key);
        if (raw instanceof Number number) return number.intValue();
        return fallback;
    }

    private String getAccountIdentity() {
        String playerName = getPlayerName();
        if (!playerName.isEmpty()) return playerName;

        String manual = accountId.get().trim();
        if (!manual.isEmpty()) return manual;

        return "unknown-account";
    }

    private String getPlayerName() {
        if (mc.player == null || mc.player.getName() == null) return "";
        return mc.player.getName().getString().trim();
    }
}
