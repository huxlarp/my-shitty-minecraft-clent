package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerPosition;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.VehicleMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.VehicleMoveS2CPacket;
import net.minecraft.util.math.Vec3d;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class ServerMovementAudit extends Module {
    private static final Gson GSON = new Gson();
    private static final int MAX_EVENTS = 200;
    private static final long PROBE_COOLDOWN_MS = 10_000L;
    private static final long SUITE_COOLDOWN_MS = 60_000L;
    private static final double SUITE_ABORT_DISTANCE = 3.0;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgProbe = settings.createGroup("Authorized Probe");

    private final Setting<Boolean> logCorrections = sgGeneral.add(new BoolSetting.Builder()
        .name("log-corrections")
        .description("Records server position corrections in memory and a local JSONL file.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> localApi = sgGeneral.add(new BoolSetting.Builder()
        .name("local-api")
        .description("Exposes status and audit tools on 127.0.0.1 while this module is active.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> apiPort = sgGeneral.add(new IntSetting.Builder()
        .name("api-port")
        .description("Loopback HTTP port. Re-enable the module after changing it.")
        .defaultValue(8768)
        .min(1024)
        .max(65535)
        .sliderRange(8000, 9000)
        .build()
    );

    private final Setting<String> apiToken = sgGeneral.add(new StringSetting.Builder()
        .name("api-token")
        .description("Token required in X-Audit-Token for commands. Change the default before probing.")
        .defaultValue("change-me")
        .build()
    );

    private final Setting<Boolean> enableActiveProbe = sgProbe.add(new BoolSetting.Builder()
        .name("enable-active-probe")
        .description("Allows the same-X/Z vertical test only on an explicitly authorized server.")
        .defaultValue(false)
        .build()
    );

    private final Setting<String> authorizedServers = sgProbe.add(new StringSetting.Builder()
        .name("authorized-servers")
        .description("Comma-separated server addresses you own or are authorized to test. Wildcards are not accepted.")
        .defaultValue("localhost,127.0.0.1")
        .build()
    );

    private final Setting<Double> probeY = sgProbe.add(new DoubleSetting.Builder()
        .name("probe-y")
        .description("Vertical test Y. The test always keeps the player's current X and Z.")
        .defaultValue(-80.0)
        .min(-128.0)
        .max(0.0)
        .sliderRange(-128.0, 0.0)
        .build()
    );

    private final Object eventLock = new Object();
    private final Deque<JsonObject> events = new ArrayDeque<>();
    private final AtomicBoolean probeQueued = new AtomicBoolean();
    private final AtomicBoolean vehicleProbeQueued = new AtomicBoolean();
    private final AtomicBoolean suiteQueued = new AtomicBoolean();
    private final AtomicBoolean vehicleSuiteQueued = new AtomicBoolean();
    private final Deque<ProbeStep> suiteSteps = new ArrayDeque<>();

    private volatile Snapshot snapshot = Snapshot.disconnected();
    private volatile MountSnapshot mountSnapshot = MountSnapshot.dismounted();
    private volatile long correctionCount;
    private volatile long vehicleCorrectionCount;
    private volatile long lastProbeAt;
    private volatile long lastVehicleProbeAt;
    private volatile long lastSuiteAt;
    private volatile String lastProbeResult = "never";
    private volatile String lastVehicleProbeResult = "never";
    private volatile String lastSuiteResult = "never";
    private volatile boolean suiteRunning;
    private volatile int suiteStepIndex;
    private volatile int suiteStepCount;

    private Vec3d suiteOrigin;
    private String suiteServer;
    private String suiteId;
    private SuiteKind suiteKind = SuiteKind.PLAYER;
    private int suiteVehicleId = -1;
    private volatile int queuedVehicleProbeId = -1;
    private int suiteDelayTicks;
    private long suiteCorrectionStart;

    private HttpServer server;
    private ExecutorService apiExecutor;
    private ExecutorService logExecutor;

    public ServerMovementAudit() {
        super(AddonTemplate.UTILITY, "server-movement-audit",
            "Audits server position corrections and exposes a guarded localhost testing bridge.");
    }

    @Override
    public void onActivate() {
        correctionCount = 0;
        vehicleCorrectionCount = 0;
        lastProbeAt = 0;
        lastVehicleProbeAt = 0;
        lastSuiteAt = 0;
        lastProbeResult = "never";
        lastVehicleProbeResult = "never";
        lastSuiteResult = "never";
        probeQueued.set(false);
        vehicleProbeQueued.set(false);
        suiteQueued.set(false);
        vehicleSuiteQueued.set(false);
        suiteRunning = false;
        suiteStepIndex = 0;
        suiteStepCount = 0;
        suiteSteps.clear();
        synchronized (eventLock) {
            events.clear();
        }

        logExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "hux-movement-audit-log");
            thread.setDaemon(true);
            return thread;
        });

        if (localApi.get()) startApi();
    }

    @Override
    public void onDeactivate() {
        stopApi();
        ExecutorService executor = logExecutor;
        logExecutor = null;
        if (executor != null) executor.shutdown();
        probeQueued.set(false);
        vehicleProbeQueued.set(false);
        suiteQueued.set(false);
        vehicleSuiteQueued.set(false);
        suiteRunning = false;
        suiteSteps.clear();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        snapshot = captureSnapshot();
        mountSnapshot = captureMountSnapshot();

        if (probeQueued.compareAndSet(true, false)) {
            runVerticalProbe();
            return;
        }
        if (vehicleProbeQueued.compareAndSet(true, false)) {
            runVehicleVerticalProbe();
            return;
        }
        if (suiteQueued.compareAndSet(true, false)) startMovementSuite();
        if (vehicleSuiteQueued.compareAndSet(true, false)) startVehicleSuite();
        if (suiteRunning) tickMovementSuite();
    }

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (!logCorrections.get() || mc.player == null) return;
        if (event.packet instanceof PlayerPositionLookS2CPacket packet) {
            PlayerPosition current = PlayerPosition.fromEntity(mc.player);
            PlayerPosition applied = PlayerPosition.apply(current, packet.change(), packet.relatives());
            Vec3d from = mc.player.getPos();
            Vec3d to = applied.position();

            JsonObject record = new JsonObject();
            record.addProperty("time", Instant.now().toString());
            record.addProperty("type", "server-position-correction");
            record.addProperty("server", currentServer());
            record.addProperty("teleportId", packet.teleportId());
            record.add("from", vector(from));
            record.add("to", vector(to));
            record.add("delta", vector(to.subtract(from)));
            record.add("velocity", vector(applied.deltaMovement()));
            record.addProperty("yaw", applied.yaw());
            record.addProperty("pitch", applied.pitch());

            JsonArray relativeFlags = new JsonArray();
            packet.relatives().stream()
                .map(Enum::name)
                .sorted()
                .forEach(relativeFlags::add);
            record.add("relativeFlags", relativeFlags);

            correctionCount++;
            addEvent(record);
            return;
        }

        if (event.packet instanceof VehicleMoveS2CPacket packet) {
            Entity vehicle = mc.player.getVehicle();
            Vec3d from = vehicle == null ? mc.player.getPos() : vehicle.getPos();
            Vec3d to = packet.position();

            JsonObject record = new JsonObject();
            record.addProperty("time", Instant.now().toString());
            record.addProperty("type", "server-vehicle-correction");
            record.addProperty("server", currentServer());
            record.addProperty("vehicleId", vehicle == null ? -1 : vehicle.getId());
            record.addProperty("vehicleType", vehicle == null ? "unknown" : vehicle.getType().toString());
            record.add("from", vector(from));
            record.add("to", vector(to));
            record.add("delta", vector(to.subtract(from)));
            record.addProperty("yaw", packet.yaw());
            record.addProperty("pitch", packet.pitch());

            vehicleCorrectionCount++;
            addEvent(record);
        }
    }

    private void runVerticalProbe() {
        Snapshot state = snapshot;
        long now = System.currentTimeMillis();

        if (!enableActiveProbe.get()) {
            lastProbeResult = "refused: enable-active-probe is off";
            return;
        }
        if (!state.connected()) {
            lastProbeResult = "refused: not connected";
            return;
        }
        if (!isAuthorized(state.server())) {
            lastProbeResult = "refused: server is not in authorized-servers";
            return;
        }
        if (now - lastProbeAt < PROBE_COOLDOWN_MS) {
            lastProbeResult = "refused: 10 second cooldown";
            return;
        }
        if (mc.player == null || mc.player.networkHandler == null) {
            lastProbeResult = "refused: player is unavailable";
            return;
        }

        double x = mc.player.getX();
        double z = mc.player.getZ();
        double y = probeY.get();
        lastProbeAt = now;
        lastProbeResult = String.format(Locale.ROOT, "sent: %.3f %.3f %.3f", x, y, z);
        mc.player.networkHandler.sendPacket(
            new PlayerMoveC2SPacket.PositionAndOnGround(x, y, z, false, false)
        );

        JsonObject record = new JsonObject();
        record.addProperty("time", Instant.now().toString());
        record.addProperty("type", "authorized-vertical-probe");
        record.addProperty("server", state.server());
        record.addProperty("x", x);
        record.addProperty("y", y);
        record.addProperty("z", z);
        addEvent(record);
        info("Authorized vertical probe sent at the current X/Z. Watch the audit events for a correction.");
    }

    private void runVehicleVerticalProbe() {
        Snapshot state = snapshot;
        Entity vehicle = mc.player == null ? null : mc.player.getVehicle();
        long now = System.currentTimeMillis();

        if (!enableActiveProbe.get() || !state.connected() || !isAuthorized(state.server())) {
            lastVehicleProbeResult = "refused: active probing is not authorized";
            return;
        }
        if (mc.player == null || mc.player.networkHandler == null || vehicle == null) {
            lastVehicleProbeResult = "refused: player is not riding a vehicle";
            return;
        }
        if (vehicle.getId() != queuedVehicleProbeId) {
            lastVehicleProbeResult = "refused: mounted vehicle changed before execution";
            return;
        }
        if (now - lastVehicleProbeAt < PROBE_COOLDOWN_MS) {
            lastVehicleProbeResult = "refused: 10 second cooldown";
            return;
        }

        Vec3d from = vehicle.getPos();
        double y = probeY.get();
        lastVehicleProbeAt = now;
        lastVehicleProbeResult = String.format(Locale.ROOT,
            "sent vehicle %d: %.3f %.3f %.3f", vehicle.getId(), from.x, y, from.z);
        mc.player.networkHandler.sendPacket(
            new VehicleMoveC2SPacket(new Vec3d(from.x, y, from.z), vehicle.getYaw(), vehicle.getPitch(), false)
        );

        JsonObject record = new JsonObject();
        record.addProperty("time", Instant.now().toString());
        record.addProperty("type", "authorized-vehicle-vertical-probe");
        record.addProperty("server", state.server());
        record.addProperty("vehicleId", vehicle.getId());
        record.addProperty("vehicleType", vehicle.getType().toString());
        record.addProperty("x", from.x);
        record.addProperty("y", y);
        record.addProperty("z", from.z);
        addEvent(record);
        info("Authorized vehicle vertical probe sent at the mount's current X/Z.");
    }

    private void startMovementSuite() {
        Snapshot state = snapshot;
        if (!enableActiveProbe.get() || !state.connected() || !isAuthorized(state.server())) {
            lastSuiteResult = "refused: active probing is not authorized";
            return;
        }
        if (mc.player == null || mc.player.networkHandler == null) {
            lastSuiteResult = "refused: player is unavailable";
            return;
        }

        suiteOrigin = mc.player.getPos();
        suiteServer = state.server();
        suiteId = Long.toUnsignedString(System.currentTimeMillis(), 36);
        suiteKind = SuiteKind.PLAYER;
        suiteVehicleId = -1;
        suiteCorrectionStart = totalCorrectionCount();
        suiteStepIndex = 0;
        suiteDelayTicks = 0;
        suiteSteps.clear();

        suiteSteps.add(new ProbeStep("airborne-flag-at-origin", 0.0, 0.0, 0.0, false, 6));
        suiteSteps.add(new ProbeStep("grounded-flag-at-origin", 0.0, 0.0, 0.0, true, 6));
        suiteSteps.add(new ProbeStep("levitation-rise-0.5", 0.0, 0.5, 0.0, false, 4));
        suiteSteps.add(new ProbeStep("levitation-rise-1.0", 0.0, 1.0, 0.0, false, 4));
        suiteSteps.add(new ProbeStep("levitation-rise-1.5", 0.0, 1.5, 0.0, false, 4));
        suiteSteps.add(new ProbeStep("levitation-rise-2.0", 0.0, 2.0, 0.0, false, 4));
        for (int i = 1; i <= 5; i++) {
            suiteSteps.add(new ProbeStep("levitation-hover-" + i, 0.0, 2.0, 0.0, false, 2));
        }
        suiteSteps.add(new ProbeStep("horizontal-x-0.75", 0.75, 0.0, 0.0, false, 6));
        suiteSteps.add(new ProbeStep("horizontal-z-0.75", 0.0, 0.0, 0.75, false, 6));
        suiteSteps.add(new ProbeStep("horizontal-diagonal-0.75", 0.75, 0.0, 0.75, false, 6));
        suiteSteps.add(new ProbeStep("vertical-down-1.0", 0.0, -1.0, 0.0, false, 8));
        suiteSteps.add(new ProbeStep("below-world", 0.0, probeY.get() - suiteOrigin.y, 0.0, false, 10));
        suiteSteps.add(new ProbeStep("restore-origin", 0.0, 0.0, 0.0, true, 0));

        suiteStepCount = suiteSteps.size();
        suiteRunning = true;
        lastSuiteAt = System.currentTimeMillis();
        lastSuiteResult = "running 0/" + suiteStepCount;

        JsonObject record = suiteRecord(suiteEventType("start"));
        record.add("origin", vector(suiteOrigin));
        record.addProperty("steps", suiteStepCount);
        addEvent(record);
        info("Authorized movement suite started (%d paced steps). Stay still until it finishes.", suiteStepCount);
    }

    private void startVehicleSuite() {
        Snapshot state = snapshot;
        Entity vehicle = mc.player == null ? null : mc.player.getVehicle();
        if (!enableActiveProbe.get() || !state.connected() || !isAuthorized(state.server())) {
            lastSuiteResult = "refused: active probing is not authorized";
            return;
        }
        if (mc.player == null || mc.player.networkHandler == null || vehicle == null) {
            lastSuiteResult = "refused: player is not riding a vehicle";
            return;
        }

        suiteOrigin = vehicle.getPos();
        suiteServer = state.server();
        suiteId = Long.toUnsignedString(System.currentTimeMillis(), 36);
        suiteKind = SuiteKind.VEHICLE;
        suiteVehicleId = vehicle.getId();
        suiteCorrectionStart = totalCorrectionCount();
        suiteStepIndex = 0;
        suiteDelayTicks = 0;
        suiteSteps.clear();

        suiteSteps.add(new ProbeStep("vehicle-airborne-flag-at-origin", 0.0, 0.0, 0.0, false, 6));
        suiteSteps.add(new ProbeStep("vehicle-grounded-flag-at-origin", 0.0, 0.0, 0.0, true, 6));
        suiteSteps.add(new ProbeStep("vehicle-rise-0.5", 0.0, 0.5, 0.0, false, 4));
        suiteSteps.add(new ProbeStep("vehicle-rise-1.0", 0.0, 1.0, 0.0, false, 4));
        suiteSteps.add(new ProbeStep("vehicle-rise-2.0", 0.0, 2.0, 0.0, false, 4));
        for (int i = 1; i <= 4; i++) {
            suiteSteps.add(new ProbeStep("vehicle-hover-" + i, 0.0, 2.0, 0.0, false, 2));
        }
        suiteSteps.add(new ProbeStep("vehicle-horizontal-x-0.75", 0.75, 0.0, 0.0, false, 6));
        suiteSteps.add(new ProbeStep("vehicle-horizontal-z-0.75", 0.0, 0.0, 0.75, false, 6));
        suiteSteps.add(new ProbeStep("vehicle-diagonal-0.75", 0.75, 0.0, 0.75, false, 6));
        suiteSteps.add(new ProbeStep("vehicle-down-1.0", 0.0, -1.0, 0.0, false, 8));
        suiteSteps.add(new ProbeStep("vehicle-below-world", 0.0, probeY.get() - suiteOrigin.y, 0.0, false, 10));
        suiteSteps.add(new ProbeStep("vehicle-restore-origin", 0.0, 0.0, 0.0, true, 0));

        suiteStepCount = suiteSteps.size();
        suiteRunning = true;
        lastSuiteAt = System.currentTimeMillis();
        lastSuiteResult = "running 0/" + suiteStepCount;

        JsonObject record = suiteRecord(suiteEventType("start"));
        record.add("origin", vector(suiteOrigin));
        record.addProperty("steps", suiteStepCount);
        record.addProperty("vehicleId", suiteVehicleId);
        record.addProperty("vehicleType", vehicle.getType().toString());
        addEvent(record);
        info("Authorized vehicle suite started (%d paced steps). Keep riding and stay still.", suiteStepCount);
    }

    private void tickMovementSuite() {
        if (suiteDelayTicks > 0) {
            suiteDelayTicks--;
            return;
        }
        if (mc.player == null || mc.player.networkHandler == null) {
            finishMovementSuite("aborted: player is unavailable");
            return;
        }
        if (!currentServer().equalsIgnoreCase(suiteServer) || !isAuthorized(currentServer())) {
            finishMovementSuite("aborted: server changed or authorization was removed");
            return;
        }
        Entity vehicle = suiteKind == SuiteKind.VEHICLE ? mc.player.getVehicle() : null;
        if (suiteKind == SuiteKind.VEHICLE && (vehicle == null || vehicle.getId() != suiteVehicleId)) {
            finishMovementSuite("aborted: player dismounted or switched vehicles");
            return;
        }

        Vec3d currentPosition = suiteKind == SuiteKind.VEHICLE ? vehicle.getPos() : mc.player.getPos();
        if (currentPosition.distanceTo(suiteOrigin) > SUITE_ABORT_DISTANCE) {
            finishMovementSuite("aborted: player or vehicle moved more than 3 blocks");
            return;
        }

        ProbeStep step = suiteSteps.pollFirst();
        if (step == null) {
            finishMovementSuite("completed");
            return;
        }

        suiteStepIndex++;
        double x = suiteOrigin.x + step.dx();
        double y = suiteOrigin.y + step.dy();
        double z = suiteOrigin.z + step.dz();
        if (suiteKind == SuiteKind.VEHICLE) {
            mc.player.networkHandler.sendPacket(
                new VehicleMoveC2SPacket(new Vec3d(x, y, z), vehicle.getYaw(), vehicle.getPitch(), step.onGround())
            );
        } else {
            mc.player.networkHandler.sendPacket(
                new PlayerMoveC2SPacket.PositionAndOnGround(x, y, z, step.onGround(), false)
            );
        }

        JsonObject record = suiteRecord(suiteEventType("step"));
        record.addProperty("step", suiteStepIndex);
        record.addProperty("totalSteps", suiteStepCount);
        record.addProperty("name", step.name());
        record.addProperty("x", x);
        record.addProperty("y", y);
        record.addProperty("z", z);
        record.addProperty("onGround", step.onGround());
        if (suiteKind == SuiteKind.VEHICLE) record.addProperty("vehicleId", suiteVehicleId);
        addEvent(record);

        suiteDelayTicks = step.delayAfterTicks();
        lastSuiteResult = "running " + suiteStepIndex + "/" + suiteStepCount + ": " + step.name();
        if (suiteSteps.isEmpty() && suiteDelayTicks == 0) finishMovementSuite("completed");
    }

    private void finishMovementSuite(String result) {
        boolean completed = result.equals("completed");
        suiteRunning = false;
        suiteSteps.clear();
        suiteDelayTicks = 0;
        lastSuiteResult = result;

        JsonObject record = suiteRecord(suiteEventType(completed ? "complete" : "abort"));
        record.addProperty("result", result);
        record.addProperty("stepsSent", suiteStepIndex);
        record.addProperty("correctionsDuringSuite", totalCorrectionCount() - suiteCorrectionStart);
        addEvent(record);

        if (completed) info("Authorized movement suite completed. Corrections observed: %d",
            totalCorrectionCount() - suiteCorrectionStart);
        else warning("Authorized movement suite %s", result);
    }

    private JsonObject suiteRecord(String type) {
        JsonObject record = new JsonObject();
        record.addProperty("time", Instant.now().toString());
        record.addProperty("type", type);
        record.addProperty("server", suiteServer);
        record.addProperty("suiteId", suiteId);
        record.addProperty("suiteKind", suiteKind.name().toLowerCase(Locale.ROOT));
        return record;
    }

    private String suiteEventType(String suffix) {
        return suiteKind == SuiteKind.VEHICLE
            ? "authorized-vehicle-suite-" + suffix
            : "authorized-suite-" + suffix;
    }

    private long totalCorrectionCount() {
        return correctionCount + vehicleCorrectionCount;
    }

    private boolean isAuthorized(String serverAddress) {
        String normalized = normalizeAddress(serverAddress);
        if (normalized.isBlank()) return false;
        if (normalized.equals("singleplayer")) return true;

        Set<String> allowed = Arrays.stream(authorizedServers.get().split(","))
            .map(this::normalizeAddress)
            .filter(value -> !value.isBlank() && !value.contains("*"))
            .collect(java.util.stream.Collectors.toSet());

        return allowed.contains(normalized) || allowed.contains(stripPort(normalized));
    }

    private String normalizeAddress(String address) {
        return address == null ? "" : address.trim().toLowerCase(Locale.ROOT);
    }

    private String stripPort(String address) {
        int colon = address.lastIndexOf(':');
        return colon > 0 && address.indexOf(':') == colon ? address.substring(0, colon) : address;
    }

    private Snapshot captureSnapshot() {
        if (mc.player == null || mc.world == null) return Snapshot.disconnected();
        Vec3d pos = mc.player.getPos();
        return new Snapshot(true, currentServer(), pos.x, pos.y, pos.z);
    }

    private MountSnapshot captureMountSnapshot() {
        Entity vehicle = mc.player == null ? null : mc.player.getVehicle();
        if (vehicle == null) return MountSnapshot.dismounted();
        Vec3d pos = vehicle.getPos();
        return new MountSnapshot(true, vehicle.getId(), vehicle.getType().toString(), pos.x, pos.y, pos.z);
    }

    private String currentServer() {
        if (mc.isIntegratedServerRunning()) return "singleplayer";
        return mc.getCurrentServerEntry() == null ? "unknown" : mc.getCurrentServerEntry().address;
    }

    private void startApi() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", apiPort.get()), 0);
            server.createContext("/status", this::handleStatus);
            server.createContext("/events", this::handleEvents);
            server.createContext("/tools", this::handleTools);
            server.createContext("/clear", this::handleClear);
            server.createContext("/probe/vertical", this::handleVerticalProbe);
            server.createContext("/probe/vehicle-vertical", this::handleVehicleVerticalProbe);
            server.createContext("/probe/suite", this::handleMovementSuite);
            server.createContext("/probe/vehicle-suite", this::handleVehicleSuite);

            apiExecutor = Executors.newSingleThreadExecutor(r -> {
                Thread thread = new Thread(r, "hux-movement-audit-api");
                thread.setDaemon(true);
                return thread;
            });
            server.setExecutor(apiExecutor);
            server.start();
            info("Movement audit API listening on http://127.0.0.1:%d", apiPort.get());
        } catch (IOException exception) {
            error("Could not start movement audit API: %s", exception.getMessage());
            stopApi();
        }
    }

    private void stopApi() {
        HttpServer currentServer = server;
        server = null;
        if (currentServer != null) currentServer.stop(0);

        ExecutorService executor = apiExecutor;
        apiExecutor = null;
        if (executor != null) executor.shutdownNow();
    }

    private void handleStatus(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "GET")) return;
        Snapshot state = snapshot;
        JsonObject response = baseResponse();
        response.addProperty("connected", state.connected());
        response.addProperty("server", state.server());
        response.addProperty("x", state.x());
        response.addProperty("y", state.y());
        response.addProperty("z", state.z());
        response.addProperty("correctionCount", correctionCount);
        response.addProperty("vehicleCorrectionCount", vehicleCorrectionCount);
        response.addProperty("totalCorrectionCount", totalCorrectionCount());
        response.addProperty("probeEnabled", enableActiveProbe.get());
        response.addProperty("serverAuthorized", isAuthorized(state.server()));
        response.addProperty("probeQueued", probeQueued.get());
        response.addProperty("lastProbeResult", lastProbeResult);
        response.addProperty("vehicleProbeQueued", vehicleProbeQueued.get());
        response.addProperty("lastVehicleProbeResult", lastVehicleProbeResult);
        response.addProperty("suiteQueued", suiteQueued.get());
        response.addProperty("suiteRunning", suiteRunning);
        response.addProperty("suiteStep", suiteStepIndex);
        response.addProperty("suiteSteps", suiteStepCount);
        response.addProperty("lastSuiteResult", lastSuiteResult);
        MountSnapshot mount = mountSnapshot;
        response.addProperty("mounted", mount.mounted());
        response.addProperty("vehicleId", mount.vehicleId());
        response.addProperty("vehicleType", mount.vehicleType());
        response.addProperty("vehicleX", mount.x());
        response.addProperty("vehicleY", mount.y());
        response.addProperty("vehicleZ", mount.z());
        response.addProperty("vehicleSuiteQueued", vehicleSuiteQueued.get());
        sendJson(exchange, 200, response);
    }

    private void handleEvents(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "GET")) return;
        JsonArray copy = new JsonArray();
        synchronized (eventLock) {
            events.forEach(copy::add);
        }
        JsonObject response = baseResponse();
        response.addProperty("count", copy.size());
        response.add("events", copy);
        sendJson(exchange, 200, response);
    }

    private void handleTools(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "GET")) return;
        JsonObject response = baseResponse();
        JsonArray tools = new JsonArray();
        tools.add(tool("GET", "/status", "Current connection, position, correction count, and probe state."));
        tools.add(tool("GET", "/events", "Up to 200 recent correction and probe events."));
        tools.add(tool("POST", "/clear", "Clears in-memory events. Requires X-Audit-Token."));
        tools.add(tool("POST", "/probe/vertical",
            "Queues one same-X/Z vertical packet using probe-y. Requires token, enable-active-probe, allowlist, and cooldown."));
        tools.add(tool("POST", "/probe/vehicle-vertical",
            "Queues one same-X/Z mounted-vehicle vertical packet using probe-y, with mount identity validation."));
        tools.add(tool("POST", "/probe/suite",
            "Runs a bounded paced movement suite with origin restore. Requires token, enable-active-probe, allowlist, and cooldown."));
        tools.add(tool("POST", "/probe/vehicle-suite",
            "Runs a bounded mounted-vehicle suite with identity checks and origin restore. Requires an active mount and the normal safeguards."));
        response.add("tools", tools);
        sendJson(exchange, 200, response);
    }

    private void handleClear(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "POST") || !requireToken(exchange)) return;
        synchronized (eventLock) {
            events.clear();
        }
        correctionCount = 0;
        vehicleCorrectionCount = 0;
        JsonObject response = baseResponse();
        response.addProperty("cleared", true);
        sendJson(exchange, 200, response);
    }

    private void handleVerticalProbe(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "POST") || !requireToken(exchange)) return;
        Snapshot state = snapshot;

        if (!enableActiveProbe.get()) {
            sendError(exchange, 403, "enable-active-probe is off");
            return;
        }
        if (!isAuthorized(state.server())) {
            sendError(exchange, 403, "current server is not explicitly authorized");
            return;
        }
        if (System.currentTimeMillis() - lastProbeAt < PROBE_COOLDOWN_MS) {
            sendError(exchange, 429, "vertical probe has a 10 second cooldown");
            return;
        }
        if (suiteRunning || suiteQueued.get() || vehicleSuiteQueued.get() || vehicleProbeQueued.get()
            || !probeQueued.compareAndSet(false, true)) {
            sendError(exchange, 409, "another movement test is queued or running");
            return;
        }

        JsonObject response = baseResponse();
        response.addProperty("queued", true);
        response.addProperty("x", state.x());
        response.addProperty("y", probeY.get());
        response.addProperty("z", state.z());
        sendJson(exchange, 202, response);
    }

    private void handleVehicleVerticalProbe(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "POST") || !requireToken(exchange)) return;
        Snapshot state = snapshot;
        MountSnapshot mount = mountSnapshot;

        if (!enableActiveProbe.get()) {
            sendError(exchange, 403, "enable-active-probe is off");
            return;
        }
        if (!isAuthorized(state.server())) {
            sendError(exchange, 403, "current server is not explicitly authorized");
            return;
        }
        if (!mount.mounted()) {
            sendError(exchange, 409, "player is not currently riding a vehicle");
            return;
        }
        if (System.currentTimeMillis() - lastVehicleProbeAt < PROBE_COOLDOWN_MS) {
            sendError(exchange, 429, "vehicle vertical probe has a 10 second cooldown");
            return;
        }
        if (suiteRunning || suiteQueued.get() || vehicleSuiteQueued.get() || probeQueued.get()
            || !vehicleProbeQueued.compareAndSet(false, true)) {
            sendError(exchange, 409, "another movement test is queued or running");
            return;
        }

        queuedVehicleProbeId = mount.vehicleId();
        JsonObject response = baseResponse();
        response.addProperty("queued", true);
        response.addProperty("vehicleId", mount.vehicleId());
        response.addProperty("vehicleType", mount.vehicleType());
        response.addProperty("x", mount.x());
        response.addProperty("y", probeY.get());
        response.addProperty("z", mount.z());
        sendJson(exchange, 202, response);
    }

    private void handleMovementSuite(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "POST") || !requireToken(exchange)) return;
        Snapshot state = snapshot;

        if (!enableActiveProbe.get()) {
            sendError(exchange, 403, "enable-active-probe is off");
            return;
        }
        if (!isAuthorized(state.server())) {
            sendError(exchange, 403, "current server is not explicitly authorized");
            return;
        }
        if (System.currentTimeMillis() - lastSuiteAt < SUITE_COOLDOWN_MS) {
            sendError(exchange, 429, "movement suite has a 60 second cooldown");
            return;
        }
        if (suiteRunning || suiteQueued.get() || vehicleSuiteQueued.get()
            || probeQueued.get() || vehicleProbeQueued.get()) {
            sendError(exchange, 409, "another movement test is queued or running");
            return;
        }
        if (!suiteQueued.compareAndSet(false, true)) {
            sendError(exchange, 409, "movement suite is already queued");
            return;
        }

        JsonObject response = baseResponse();
        response.addProperty("queued", true);
        response.addProperty("tests",
            "ground flags, short levitation and hover, bounded horizontal offsets, below-world, origin restore");
        sendJson(exchange, 202, response);
    }

    private void handleVehicleSuite(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "POST") || !requireToken(exchange)) return;
        Snapshot state = snapshot;
        MountSnapshot mount = mountSnapshot;

        if (!enableActiveProbe.get()) {
            sendError(exchange, 403, "enable-active-probe is off");
            return;
        }
        if (!isAuthorized(state.server())) {
            sendError(exchange, 403, "current server is not explicitly authorized");
            return;
        }
        if (!mount.mounted()) {
            sendError(exchange, 409, "player is not currently riding a vehicle");
            return;
        }
        if (System.currentTimeMillis() - lastSuiteAt < SUITE_COOLDOWN_MS) {
            sendError(exchange, 429, "movement suites share a 60 second cooldown");
            return;
        }
        if (suiteRunning || suiteQueued.get() || vehicleSuiteQueued.get()
            || probeQueued.get() || vehicleProbeQueued.get()) {
            sendError(exchange, 409, "another movement test is queued or running");
            return;
        }
        if (!vehicleSuiteQueued.compareAndSet(false, true)) {
            sendError(exchange, 409, "vehicle suite is already queued");
            return;
        }

        JsonObject response = baseResponse();
        response.addProperty("queued", true);
        response.addProperty("vehicleId", mount.vehicleId());
        response.addProperty("vehicleType", mount.vehicleType());
        response.addProperty("tests",
            "vehicle ground flags, short rise and hover, bounded horizontal offsets, below-world, vehicle origin restore");
        sendJson(exchange, 202, response);
    }

    private boolean requireMethod(HttpExchange exchange, String method) throws IOException {
        if (exchange.getRequestMethod().equalsIgnoreCase(method)) return true;
        exchange.getResponseHeaders().set("Allow", method);
        sendError(exchange, 405, "method must be " + method);
        return false;
    }

    private boolean requireToken(HttpExchange exchange) throws IOException {
        String configured = apiToken.get().trim();
        String supplied = exchange.getRequestHeaders().getFirst("X-Audit-Token");
        if (configured.length() >= 12 && !configured.equals("change-me") && configured.equals(supplied)) return true;
        sendError(exchange, 401, "set a 12+ character api-token and send it as X-Audit-Token");
        return false;
    }

    private JsonObject baseResponse() {
        JsonObject response = new JsonObject();
        response.addProperty("api", "hux-server-movement-audit");
        response.addProperty("version", 4);
        return response;
    }

    private JsonObject tool(String method, String path, String description) {
        JsonObject tool = new JsonObject();
        tool.addProperty("method", method);
        tool.addProperty("path", path);
        tool.addProperty("description", description);
        return tool;
    }

    private void sendError(HttpExchange exchange, int status, String message) throws IOException {
        JsonObject response = baseResponse();
        response.addProperty("error", message);
        sendJson(exchange, status, response);
    }

    private void sendJson(HttpExchange exchange, int status, JsonObject value) throws IOException {
        byte[] body = GSON.toJson(value).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        try (var output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    private void addEvent(JsonObject record) {
        synchronized (eventLock) {
            events.addLast(record.deepCopy());
            while (events.size() > MAX_EVENTS) events.removeFirst();
        }

        ExecutorService executor = logExecutor;
        if (executor == null || executor.isShutdown()) return;
        String line = GSON.toJson(record) + System.lineSeparator();
        executor.execute(() -> appendLog(line));
    }

    private void appendLog(String line) {
        try {
            Path path = mc.runDirectory.toPath()
                .resolve("meteor-client")
                .resolve("server-movement-audit.jsonl");
            Files.createDirectories(path.getParent());
            Files.writeString(path, line, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException exception) {
            AddonTemplate.LOG.warn("Could not append server movement audit log", exception);
        }
    }

    private JsonObject vector(Vec3d value) {
        JsonObject vector = new JsonObject();
        vector.addProperty("x", value.x);
        vector.addProperty("y", value.y);
        vector.addProperty("z", value.z);
        return vector;
    }

    @Override
    public String getInfoString() {
        return totalCorrectionCount() + " corrections";
    }

    private record Snapshot(boolean connected, String server, double x, double y, double z) {
        private static Snapshot disconnected() {
            return new Snapshot(false, "disconnected", 0.0, 0.0, 0.0);
        }
    }

    private record MountSnapshot(
        boolean mounted,
        int vehicleId,
        String vehicleType,
        double x,
        double y,
        double z
    ) {
        private static MountSnapshot dismounted() {
            return new MountSnapshot(false, -1, "none", 0.0, 0.0, 0.0);
        }
    }

    private record ProbeStep(
        String name,
        double dx,
        double dy,
        double dz,
        boolean onGround,
        int delayAfterTicks
    ) {}

    private enum SuiteKind {
        PLAYER,
        VEHICLE
    }
}
