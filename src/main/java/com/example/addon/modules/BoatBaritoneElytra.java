package com.example.addon.modules;

import baritone.api.BaritoneAPI;
import baritone.api.pathing.path.IPathExecutor;
import baritone.api.utils.BetterBlockPos;
import com.example.addon.AddonTemplate;
import dev.babbaj.pathfinder.NetherPathfinder;
import dev.babbaj.pathfinder.PathSegment;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.passive.PigEntity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.network.packet.c2s.play.VehicleMoveC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.Set;

public class BoatBaritoneElytra extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("Render");
    public static BoatBaritoneElytra INSTANCE;

    private final Setting<Double> timer = sgGeneral.add(new DoubleSetting.Builder()
        .name("timer")
        .description("Vehicle movement updates per tick. Supports decimals like 2.5.")
        .defaultValue(2.0)
        .range(0.1, 20.0)
        .sliderRange(1.0, 5.0)
        .build()
    );

    private final Setting<Double> boatSpeed = sgGeneral.add(new DoubleSetting.Builder()
        .name("boat-speed")
        .description("Direct-mode speed in blocks per second. Walk mode uses the mount's normal movement speed.")
        .defaultValue(19.0)
        .range(0.0, 100.0)
        .sliderRange(0.0, 30.0)
        .build()
    );

    private final Setting<MovementMode> movementMode = sgGeneral.add(new EnumSetting.Builder<MovementMode>()
        .name("movement-mode")
        .description("Direct moves a mount by position, Walk uses normal mounted controls, and Elytra aims the player at route waypoints while holding forward.")
        .defaultValue(MovementMode.Direct)
        .build()
    );

    private final Setting<Double> walkTurnSpeed = sgGeneral.add(new DoubleSetting.Builder()
        .name("steering-turn-speed")
        .description("Maximum yaw/pitch turn speed in degrees per tick while using Walk or Elytra mode.")
        .defaultValue(20.0)
        .range(1.0, 180.0)
        .sliderRange(5.0, 90.0)
        .visible(() -> movementMode.get() == MovementMode.Walk || movementMode.get() == MovementMode.Elytra)
        .build()
    );

    private final Setting<RouteMode> routeMode = sgGeneral.add(new EnumSetting.Builder<RouteMode>()
        .name("route-mode")
        .description("Normal uses the existing route builders. Highway mode follows one of the 8 overworld highways.")
        .defaultValue(RouteMode.Normal)
        .build()
    );

    private final Setting<Boolean> requireForward = sgGeneral.add(new BoolSetting.Builder()
        .name("require-forward")
        .description("Only move the mounted vehicle while W is pressed. Turn off if Baritone only rotates your view.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> usePitch = sgGeneral.add(new BoolSetting.Builder()
        .name("use-pitch")
        .description("Include look pitch in mounted-vehicle motion. Off keeps movement horizontal.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> sendPackets = sgGeneral.add(new BoolSetting.Builder()
        .name("send-vehicle-packets")
        .description("Send VehicleMoveC2SPacket after each mounted-vehicle movement update.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> avoidObstacles = sgGeneral.add(new BoolSetting.Builder()
        .name("avoid-obstacles")
        .description("Collision-check custom route segments so the mounted vehicle does not knowingly move through blocks.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> airTravel = sgGeneral.add(new BoolSetting.Builder()
        .name("air-travel")
        .description("For x z commands, route through air at air-y.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> useElytraPathfinder = sgGeneral.add(new BoolSetting.Builder()
        .name("use-elytra-pathfinder")
        .description("Optional: ask Baritone's elytra process for a route. Off uses the built-in boat air pathfinder.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> useNetherPathfinder = sgGeneral.add(new BoolSetting.Builder()
        .name("use-nether-pathfinder")
        .description("Use Baritone's bundled Nether elytra pathfinder data for boat route nodes.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> netherCacheRadius = sgGeneral.add(new IntSetting.Builder()
        .name("nether-cache-radius")
        .description("Loaded chunks around the boat to feed into the Nether pathfinder.")
        .defaultValue(16)
        .range(2, 64)
        .sliderRange(8, 24)
        .build()
    );

    private final Setting<Integer> netherTimeoutMs = sgGeneral.add(new IntSetting.Builder()
        .name("nether-timeout-ms")
        .description("Maximum time for one Nether pathfinder attempt.")
        .defaultValue(10000)
        .range(1000, 30000)
        .sliderRange(3000, 15000)
        .build()
    );

    private final Setting<Boolean> followBaritoneLook = sgGeneral.add(new BoolSetting.Builder()
        .name("follow-baritone-look")
        .description("Push the boat where Baritone's elytra command aims when no path nodes are exposed.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> sendHashElytraCommand = sgGeneral.add(new BoolSetting.Builder()
        .name("send-hash-elytra-command")
        .description("Optional: run #goal then #elytra instead of the API hook.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Double> airY = sgGeneral.add(new DoubleSetting.Builder()
        .name("air-y")
        .description("Y level used by x z air travel commands.")
        .defaultValue(120.0)
        .range(-64.0, 320.0)
        .sliderRange(0.0, 256.0)
        .build()
    );

    private final Setting<Integer> airSegment = sgGeneral.add(new IntSetting.Builder()
        .name("air-segment")
        .description("3D air path node spacing in blocks.")
        .defaultValue(8)
        .range(2, 64)
        .sliderRange(4, 16)
        .build()
    );

    private final Setting<Integer> elytraFallbackTicks = sgGeneral.add(new IntSetting.Builder()
        .name("elytra-fallback-ticks")
        .description("Ticks to wait for Baritone's elytra route before building the built-in 3D air route.")
        .defaultValue(40)
        .range(0, 200)
        .sliderRange(0, 80)
        .build()
    );

    private final Setting<Integer> pathGrid = sgGeneral.add(new IntSetting.Builder()
        .name("path-grid")
        .description("A* node spacing in blocks. Lower is smarter but heavier.")
        .defaultValue(4)
        .range(2, 32)
        .sliderRange(4, 16)
        .build()
    );

    private final Setting<Integer> maxPathNodes = sgGeneral.add(new IntSetting.Builder()
        .name("max-path-nodes")
        .description("Maximum A* nodes to search before falling back to a direct route.")
        .defaultValue(12000)
        .range(1000, 100000)
        .sliderRange(4000, 24000)
        .build()
    );

    private final Setting<Integer> obstaclePadding = sgGeneral.add(new IntSetting.Builder()
        .name("obstacle-padding")
        .description("Extra block radius to keep away from solid blocks.")
        .defaultValue(2)
        .range(0, 8)
        .sliderRange(0, 4)
        .build()
    );

    private final Setting<Integer> highwayWidth = sgGeneral.add(new IntSetting.Builder()
        .name("highway-width")
        .description("How far Highway Boat may leave the highway center for small sidesteps.")
        .defaultValue(6)
        .range(1, 32)
        .sliderRange(2, 12)
        .build()
    );

    private final Setting<Integer> highwayRecalcTicks = sgGeneral.add(new IntSetting.Builder()
        .name("highway-recalc-ticks")
        .description("How often Highway Boat recalculates its next loaded route prefix.")
        .defaultValue(10)
        .range(1, 100)
        .sliderRange(5, 30)
        .build()
    );

    private final Setting<Integer> highwayWallScan = sgGeneral.add(new IntSetting.Builder()
        .name("highway-wall-scan")
        .description("Maximum loaded blocks to scan through a fully blocking highway wall.")
        .defaultValue(48)
        .range(4, 256)
        .sliderRange(16, 96)
        .build()
    );

    private final Setting<Boolean> debug = sgGeneral.add(new BoolSetting.Builder()
        .name("debug")
        .description("Print a status line when enabling and occasionally while moving.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> renderPath = sgRender.add(new BoolSetting.Builder()
        .name("render-path")
        .description("Show the mounted vehicle target and the route it is trying to follow.")
        .defaultValue(true)
        .build()
    );

    private final Setting<SettingColor> pathColor = sgRender.add(new ColorSetting.Builder()
        .name("path-color")
        .description("Color for the route line.")
        .defaultValue(new SettingColor(0, 180, 255, 180))
        .build()
    );

    private final Setting<SettingColor> waypointColor = sgRender.add(new ColorSetting.Builder()
        .name("waypoint-color")
        .description("Color for route waypoints.")
        .defaultValue(new SettingColor(80, 255, 120, 110))
        .build()
    );

    private final Setting<SettingColor> targetColor = sgRender.add(new ColorSetting.Builder()
        .name("target-color")
        .description("Color for the final target.")
        .defaultValue(new SettingColor(255, 80, 80, 150))
        .build()
    );

    private final Queue<Vec3d> commandPath = new ArrayDeque<>();
    private Vec3d commandTarget;
    private boolean commandMode;
    private boolean usingAirRoute;
    private boolean usingElytraPath;
    private boolean usingNetherRoute;
    private boolean waitingForElytraPath;
    private int pathRequestTick;
    private int nextPathSyncTick;
    private int pendingElytraCommandTicks;
    private int nextNetherRepathTick;
    private long netherContext;
    private boolean usingHighwayRoute;
    private HighwayRoute highwayRoute;
    private int nextHighwayRecalcTick;
    private int highwayWallPassTicks;
    private double movementUpdateBudget;
    private Entity lastVehicle;
    private int remountCooldown;
    private boolean automaticForwardPressed;

    public BoatBaritoneElytra() {
        super(AddonTemplate.MOVEMENT, "boat-baritone-elytra", "Routes boats, horses, pigs, or Elytra steering toward a target.");
        INSTANCE = this;
    }

    @Override
    public void onActivate() {
        movementUpdateBudget = 0.0;
        lastVehicle = null;
        remountCooldown = 0;
        automaticForwardPressed = false;
        if (debug.get()) info("Vehicle Baritone Elytra enabled: mode %s, timer %.2f, vehicle speed %.2f.",
            movementMode.get(), timer.get(), boatSpeed.get());
    }

    @Override
    public void onDeactivate() {
        releaseWalkControls();
        freeNetherContext();
        cancelBaritone();
        movementUpdateBudget = 0.0;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) {
            releaseWalkControls();
            return;
        }
        sendPendingElytraCommand();

        // Elytra mode follows the route as the player. It never teleports or directly changes velocity;
        // it only aims toward the next 3D waypoint and holds the normal forward key.
        if (movementMode.get() == MovementMode.Elytra) {
            movementUpdateBudget = 0.0;

            if (!commandMode) {
                releaseWalkControls();
                return;
            }

            Vec3d direction = getMoveDirection(mc.player);
            if (direction.lengthSquared() <= 0.0) {
                releaseWalkControls();
                return;
            }

            applyElytraMovement(direction);
            if (debug.get() && mc.player.age % 40 == 0) {
                info("Elytra steering toward route, dir %.2f %.2f %.2f.",
                    direction.x, direction.y, direction.z);
            }
            return;
        }

        Entity vehicle = mc.player.getVehicle();
        if (!isSupportedVehicle(vehicle)) {
            releaseWalkControls();
            if (commandMode) tryRemountVehicle();
            return;
        }
        lastVehicle = vehicle;

        // Walk mode uses normal mounted movement instead of changing entity position.
        if (movementMode.get() == MovementMode.Walk) {
            movementUpdateBudget = 0.0;

            // Without a route, Walk mode only moves when the player is already holding W.
            if (!commandMode) {
                releaseWalkControls();
                return;
            }

            Vec3d direction = getMoveDirection(vehicle);
            if (direction.lengthSquared() <= 0.0) {
                releaseWalkControls();
                return;
            }

            applyWalkMovement(direction);
            if (debug.get() && mc.player.age % 40 == 0) {
                info("%s walking normally toward route, dir %.2f %.2f %.2f.",
                    getVehicleName(vehicle), direction.x, direction.y, direction.z);
            }
            return;
        }

        releaseWalkControls();
        if (requireForward.get() && !mc.options.forwardKey.isPressed()) return;

        Vec3d direction = getMoveDirection(vehicle);
        if (direction.lengthSquared() <= 0.0) return;

        movementUpdateBudget = Math.min(100.0, movementUpdateBudget + Math.max(0.1, timer.get()));
        int updates = Math.max(0, (int) Math.floor(movementUpdateBudget));
        movementUpdateBudget -= updates;
        if (updates <= 0) return;
        double blocksPerTick = boatSpeed.get() / 20.0;
        Vec3d velocity = direction.normalize().multiply(blocksPerTick);

        for (int i = 0; i < updates; i++) {
            Vec3d nextPos = vehicle.getPos().add(velocity);
            if (commandMode && (!isLoadedLine(vehicle.getPos(), nextPos) || !isMovePassable(nextPos))) {
                warning("Vehicle pathing stopped before unloaded or blocked space.");
                stopCommandPath();
                return;
            }

            if (highwayWallPassTicks > 0) highwayWallPassTicks--;
            vehicle.setVelocity(velocity);
            vehicle.updatePosition(
                nextPos.x,
                nextPos.y,
                nextPos.z
            );
            mc.player.setPosition(vehicle.getX(), vehicle.getY(), vehicle.getZ());
            if (sendPackets.get()) mc.player.networkHandler.sendPacket(VehicleMoveC2SPacket.fromVehicle(vehicle));
        }

        if (debug.get() && mc.player.age % 40 == 0) {
            info("%s moving %.2f bps, timer %.2f, updates %d, dir %.2f %.2f %.2f.",
                getVehicleName(vehicle),
                boatSpeed.get(), timer.get(), updates, direction.x, direction.y, direction.z);
        }
    }

    private void applyWalkMovement(Vec3d direction) {
        if (mc.player == null) return;

        Vec3d horizontal = new Vec3d(direction.x, 0.0, direction.z);
        if (horizontal.lengthSquared() <= 1.0E-6) {
            releaseWalkControls();
            return;
        }

        horizontal = horizontal.normalize();
        float targetYaw = (float) Math.toDegrees(Math.atan2(-horizontal.x, horizontal.z));
        float currentYaw = mc.player.getYaw();
        float yawDifference = wrapDegrees(targetYaw - currentYaw);
        float maximumTurn = walkTurnSpeed.get().floatValue();
        float turn = Math.max(-maximumTurn, Math.min(maximumTurn, yawDifference));

        mc.player.setYaw(currentYaw + turn);
        mc.options.forwardKey.setPressed(true);
        automaticForwardPressed = true;
    }

    private void applyElytraMovement(Vec3d direction) {
        if (mc.player == null) return;
        if (direction.lengthSquared() <= 1.0E-6) {
            releaseWalkControls();
            return;
        }

        Vec3d normalized = direction.normalize();
        double horizontalLength = Math.sqrt(normalized.x * normalized.x + normalized.z * normalized.z);

        float targetYaw = (float) Math.toDegrees(Math.atan2(-normalized.x, normalized.z));
        float targetPitch = (float) -Math.toDegrees(Math.atan2(normalized.y, horizontalLength));
        float maximumTurn = walkTurnSpeed.get().floatValue();

        float currentYaw = mc.player.getYaw();
        float yawDifference = wrapDegrees(targetYaw - currentYaw);
        float yawTurn = Math.max(-maximumTurn, Math.min(maximumTurn, yawDifference));

        float currentPitch = mc.player.getPitch();
        float pitchDifference = targetPitch - currentPitch;
        float pitchTurn = Math.max(-maximumTurn, Math.min(maximumTurn, pitchDifference));

        mc.player.setYaw(currentYaw + yawTurn);
        mc.player.setPitch(Math.max(-90.0F, Math.min(90.0F, currentPitch + pitchTurn)));
        mc.options.forwardKey.setPressed(true);
        automaticForwardPressed = true;
    }

    private void releaseWalkControls() {
        if (!automaticForwardPressed) return;
        if (mc.options != null) mc.options.forwardKey.setPressed(false);
        automaticForwardPressed = false;
    }

    private float wrapDegrees(float degrees) {
        degrees %= 360.0F;
        if (degrees >= 180.0F) degrees -= 360.0F;
        if (degrees < -180.0F) degrees += 360.0F;
        return degrees;
    }

    private void tryRemountVehicle() {
        if (mc.player == null || mc.world == null || mc.interactionManager == null) return;
        if (remountCooldown-- > 0) return;
        remountCooldown = 2;

        Entity vehicle = lastVehicle;
        if (!isValidRemountCandidate(vehicle) || vehicle.squaredDistanceTo(mc.player) > 36.0) {
            Box search = mc.player.getBoundingBox().expand(5.0);
            List<Entity> vehicles = mc.world.getOtherEntities(
                mc.player,
                search,
                this::isValidRemountCandidate
            );

            vehicle = null;
            double best = Double.MAX_VALUE;
            for (Entity candidate : vehicles) {
                double distance = candidate.squaredDistanceTo(mc.player);
                if (distance < best) {
                    best = distance;
                    vehicle = candidate;
                }
            }
        }

        if (vehicle == null) return;
        if (!isLoaded((int) Math.floor(vehicle.getX()), (int) Math.floor(vehicle.getZ()))) return;

        mc.interactionManager.interactEntity(mc.player, vehicle, Hand.MAIN_HAND);
        lastVehicle = vehicle;
        restartRouteAfterRemount(vehicle.getPos());
        if (debug.get()) info("Remounting %s and restarting route.", getVehicleName(vehicle));
    }

    private boolean isSupportedVehicle(Entity entity) {
        return entity instanceof BoatEntity
            || entity instanceof AbstractHorseEntity
            || entity instanceof PigEntity;
    }

    private boolean isValidRemountCandidate(Entity entity) {
        return entity != null
            && !entity.isRemoved()
            && isSupportedVehicle(entity)
            && !entity.hasPassengers();
    }

    private String getVehicleName(Entity entity) {
        if (entity instanceof PigEntity) return "pig";
        if (entity instanceof AbstractHorseEntity) return "horse";
        if (entity instanceof BoatEntity) return "boat";
        return "vehicle";
    }

    private void restartRouteAfterRemount(Vec3d start) {
        if (!commandMode || commandTarget == null) return;
        commandPath.clear();
        nextPathSyncTick = 0;
        nextNetherRepathTick = 0;
        nextHighwayRecalcTick = 0;

        if (usingHighwayRoute) {
            rebuildHighwayPath(start, false);
        } else if (movementMode.get() == MovementMode.Walk) {
            buildWalkingPath(start, new Vec3d(commandTarget.x, start.y, commandTarget.z));
            commandTarget = new Vec3d(commandTarget.x, start.y, commandTarget.z);
        } else if (usingAirRoute) {
            buildFallbackAirPath(start);
        } else if (usingNetherRoute) {
            List<Vec3d> path = buildNetherPath(start, commandTarget);
            if (!path.isEmpty()) commandPath.addAll(path);
        } else if (usingElytraPath || waitingForElytraPath || useElytraPathfinder.get()) {
            requestElytraPath(commandTarget);
            waitingForElytraPath = true;
        } else {
            buildCommandPath(start, commandTarget);
        }
    }

    public void startCommandPath(double x, double y, double z) {
        if (mc.player == null) {
            error("No player loaded.");
            return;
        }

        commandPath.clear();
        movementUpdateBudget = 0.0;
        commandMode = true;
        commandTarget = new Vec3d(x, y, z);
        usingAirRoute = false;
        usingElytraPath = false;
        usingNetherRoute = false;
        waitingForElytraPath = false;
        usingHighwayRoute = false;
        highwayRoute = null;
        highwayWallPassTicks = 0;
        pathRequestTick = mc.player.age;
        nextPathSyncTick = 0;
        nextNetherRepathTick = 0;
        nextHighwayRecalcTick = 0;
        Entity vehicle = mc.player.getVehicle();
        Vec3d start = vehicle != null ? vehicle.getPos() : mc.player.getPos();

        if (movementMode.get() == MovementMode.Walk && routeMode.get() != RouteMode.HighwayBoat) {
            Vec3d walkingTarget = new Vec3d(x, start.y, z);
            commandTarget = walkingTarget;
            buildWalkingPath(start, walkingTarget);
            info("Walk-mode target set: %.1f %.1f %.1f, waypoints=%d.",
                walkingTarget.x, walkingTarget.y, walkingTarget.z, commandPath.size());
            return;
        }

        if (routeMode.get() == RouteMode.HighwayBoat) {
            if (startHighwayPath(start, commandTarget)) {
                info("Highway Boat target set: %.1f %.1f %.1f, highway=%s, waypoints=%d.",
                    x, y, z, highwayRoute.name, commandPath.size());
            }
            return;
        }

        if (useNetherPathfinder.get()) {
            List<Vec3d> netherPath = buildNetherPath(start, commandTarget);
            if (!netherPath.isEmpty()) {
                commandPath.addAll(netherPath);
                usingNetherRoute = true;
                usingAirRoute = false;
                usingElytraPath = false;
                info("BoatBaritone Nether route set: %.1f %.1f %.1f, waypoints=%d%s.",
                    x, y, z, commandPath.size(), isNearTarget(netherPath.get(netherPath.size() - 1), commandTarget) ? "" : " (loaded prefix)");
                return;
            }

            warning("No loaded Nether pathfinder route found. Using Baritone elytra pathfinder instead.");
            requestElytraPath(commandTarget);
            usingElytraPath = true;
            waitingForElytraPath = true;
            info("BoatBaritone elytra path target set: %.1f %.1f %.1f. Syncing Baritone route.",
                x, y, z);
            return;
        }

        if (useElytraPathfinder.get()) {
            requestElytraPath(commandTarget);
            waitingForElytraPath = true;
            if (elytraFallbackTicks.get() <= 0) buildFallbackAirPath(vehicle != null ? vehicle.getPos() : mc.player.getPos());
            info("BoatBaritone elytra path target set: %.1f %.1f %.1f. Waiting for Baritone route.",
                x, y, z);
            return;
        }

        buildCommandPath(vehicle != null ? vehicle.getPos() : mc.player.getPos(), commandTarget);
        info("BoatBaritone custom target set: %.1f %.1f %.1f, waypoints=%d.",
            x, y, z, commandPath.size());
    }

    public void startCommandPath(double x, double z) {
        double currentY = 0.0;
        if (mc.player != null) {
            Entity vehicle = mc.player.getVehicle();
            currentY = vehicle != null ? vehicle.getY() : mc.player.getY();
        }

        double y = movementMode.get() == MovementMode.Walk
            ? currentY
            : (airTravel.get() ? airY.get() : currentY);
        startCommandPath(x, y, z);
    }

    public void stopCommandPath() {
        releaseWalkControls();
        commandPath.clear();
        commandTarget = null;
        commandMode = false;
        usingAirRoute = false;
        usingElytraPath = false;
        usingNetherRoute = false;
        usingHighwayRoute = false;
        highwayRoute = null;
        highwayWallPassTicks = 0;
        movementUpdateBudget = 0.0;
        waitingForElytraPath = false;
        freeNetherContext();
        cancelBaritone();
        info("BoatBaritone path stopped.");
    }

    public String getCommandStatus() {
        if (!commandMode || commandTarget == null) return "BoatBaritone command path is stopped.";
        return String.format("BoatBaritone target %.1f %.1f %.1f, remaining waypoints %d, source %s%s.",
            commandTarget.x, commandTarget.y, commandTarget.z, commandPath.size(),
            usingHighwayRoute ? "highway-boat" : (movementMode.get() == MovementMode.Walk ? "normal-walk" : (movementMode.get() == MovementMode.Elytra ? "elytra-steering" : (usingNetherRoute ? "nether-pathfinder" : (usingElytraPath ? "baritone-elytra" : (usingAirRoute ? "custom-air" : "custom"))))),
            waitingForElytraPath ? ", waiting" : "");
    }

    private void requestElytraPath(Vec3d target) {
        try {
            BaritoneAPI.getProvider().getPrimaryBaritone().getElytraProcess().resetState();
            String goalCommand = String.format("goal %.0f %.0f %.0f", target.x, target.y, target.z);
            String elytraCommand = "elytra";

            if (sendHashElytraCommand.get()) {
                ChatUtils.sendPlayerMsg("#" + goalCommand);
                pendingElytraCommandTicks = 2;
            } else {
                BaritoneAPI.getProvider().getPrimaryBaritone().getCommandManager().execute(goalCommand);
                boolean commandStarted = BaritoneAPI.getProvider().getPrimaryBaritone().getCommandManager().execute(elytraCommand);
                if (!commandStarted) {
                    BaritoneAPI.getProvider().getPrimaryBaritone().getElytraProcess().pathTo(BlockPos.ofFloored(target.x, target.y, target.z));
                }
            }

            if (!isBaritoneRunning()) {
                BaritoneAPI.getProvider().getPrimaryBaritone().getElytraProcess().pathTo(BlockPos.ofFloored(target.x, target.y, target.z));
            }
            if (debug.get()) info("Requested Baritone elytra path.");
        } catch (Throwable t) {
            warning("Could not start Baritone elytra pathfinder. Turn use-elytra-pathfinder off for custom air routing.");
            waitingForElytraPath = false;
        }
    }

    private void sendPendingElytraCommand() {
        if (pendingElytraCommandTicks <= 0) return;

        pendingElytraCommandTicks--;
        if (pendingElytraCommandTicks == 0) {
            ChatUtils.sendPlayerMsg("#elytra");
            if (debug.get()) info("Sent delayed #elytra command.");
        }
    }

    private void cancelBaritone() {
        try {
            BaritoneAPI.getProvider().getPrimaryBaritone().getElytraProcess().resetState();
            BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().forceCancel();
        } catch (Throwable ignored) {
        }
    }

    private void buildWalkingPath(Vec3d start, Vec3d target) {
        commandPath.clear();
        usingAirRoute = false;
        usingElytraPath = false;
        usingNetherRoute = false;
        waitingForElytraPath = false;
        cancelBaritone();

        if (avoidObstacles.get()) {
            List<Vec3d> path = findObstaclePath(start, target);
            if (!path.isEmpty()) {
                commandPath.addAll(path);
                return;
            }
            warning("No loaded flat walking route found. Walk mode is best suited to roads and highways.");
            return;
        }

        Vec3d delta = target.subtract(start);
        double horizontalDistance = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        int steps = Math.max(1, (int) Math.ceil(horizontalDistance / Math.max(2.0, pathGrid.get())));
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / (double) steps;
            commandPath.add(new Vec3d(
                start.x + delta.x * t,
                start.y,
                start.z + delta.z * t
            ));
        }
    }

    private void buildCommandPath(Vec3d start, Vec3d target) {
        if (airTravel.get()) {
            List<Vec3d> path = buildAirRoute(start, target);
            if (!path.isEmpty()) {
                commandPath.addAll(path);
                usingAirRoute = true;
                if (debug.get()) info("Custom air route built with %d waypoint%s.", path.size(), path.size() == 1 ? "" : "s");
                return;
            }
            warning("No clear custom air route found.");
            return;
        }

        if (avoidObstacles.get()) {
            List<Vec3d> path = findObstaclePath(start, target);
            if (!path.isEmpty()) {
                commandPath.addAll(path);
                if (debug.get()) info("A* route built with %d waypoint%s.", path.size(), path.size() == 1 ? "" : "s");
                return;
            }
            warning("No loaded-world A* route found. Not using a direct wall-cutting route.");
            return;
        }

        List<Vec3d> points = new ArrayList<>();
        Vec3d delta = target.subtract(start);
        double horizontalDistance = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        int steps = Math.max(1, (int) Math.ceil(horizontalDistance / 64.0));

        for (int i = 1; i <= steps; i++) {
            double t = (double) i / (double) steps;
            points.add(new Vec3d(
                start.x + delta.x * t,
                start.y + delta.y * t,
                start.z + delta.z * t
            ));
        }

        commandPath.addAll(points);
    }

    private List<Vec3d> buildAirRoute(Vec3d start, Vec3d target) {
        List<Vec3d> path = findAirPath3d(start, target);
        if (!path.isEmpty()) return path;

        if (avoidObstacles.get()) {
            path = findLoadedAirPrefix3d(start, target);
            if (!path.isEmpty()) return path;
            return Collections.emptyList();
        }
        return buildDirectAirRoute(start, target);
    }

    private List<Vec3d> buildDirectAirRoute(Vec3d start, Vec3d target) {
        List<Vec3d> path = new ArrayList<>();
        double dx = target.x - start.x;
        double dy = target.y - start.y;
        double dz = target.z - start.z;
        double distance = start.distanceTo(target);
        int steps = Math.max(1, (int) Math.ceil(distance / Math.max(2, airSegment.get())));

        for (int i = 1; i <= steps; i++) {
            double t = (double) i / (double) steps;
            path.add(new Vec3d(start.x + dx * t, start.y + dy * t, start.z + dz * t));
        }

        return path;
    }

    private boolean startHighwayPath(Vec3d start, Vec3d target) {
        highwayRoute = selectHighway(target);
        usingHighwayRoute = true;
        usingAirRoute = false;
        usingElytraPath = false;
        usingNetherRoute = false;
        waitingForElytraPath = false;
        cancelBaritone();
        return rebuildHighwayPath(start, true);
    }

    private boolean rebuildHighwayPath(Vec3d start, boolean reportFailure) {
        if (highwayRoute == null || commandTarget == null) return false;

        commandPath.clear();
        Vec3d end = highwayRoute.project(commandTarget, commandTarget.y);
        List<Vec3d> points = buildHighwaySegment(start, end);

        if (points.isEmpty()) {
            if (reportFailure) warning("Highway Boat has no safe loaded route prefix. Waiting for chunks or a clear path.");
            return false;
        }

        commandPath.addAll(points);
        nextHighwayRecalcTick = mc.player == null ? 0 : mc.player.age + Math.max(1, highwayRecalcTicks.get());
        return true;
    }

    private HighwayRoute selectHighway(Vec3d target) {
        double ax = Math.abs(target.x);
        double az = Math.abs(target.z);
        double diagonalScore = Math.abs(ax - az);
        double straightScore = Math.min(ax, az);

        if (ax > 1.0 && az > 1.0 && diagonalScore <= Math.max(64.0, Math.max(ax, az) * 0.08)) {
            int sx = target.x < 0.0 ? -1 : 1;
            int sz = target.z < 0.0 ? -1 : 1;
            return new HighwayRoute((sx < 0 ? "-" : "+") + "X " + (sz < 0 ? "-" : "+") + "Z diagonal", sx, sz, true);
        }

        if (ax >= az || straightScore <= Math.max(16.0, Math.max(ax, az) * 0.08)) {
            int sx = target.x < 0.0 ? -1 : 1;
            return new HighwayRoute(sx < 0 ? "West" : "East", sx, 0, false);
        }

        int sz = target.z < 0.0 ? -1 : 1;
        return new HighwayRoute(sz < 0 ? "North" : "South", 0, sz, false);
    }

    private List<Vec3d> buildHighwaySegment(Vec3d start, Vec3d targetCenter) {
        List<Vec3d> out = new ArrayList<>();
        if (highwayRoute == null) return out;

        Vec3d centerStart = highwayRoute.project(start, start.y);
        if (start.distanceTo(centerStart) > waypointReachDistance() && isRoutePointPassable(centerStart) && linePassable(start, centerStart, 0)) {
            out.add(centerStart);
        }

        Vec3d cursor = out.isEmpty() ? start : centerStart;
        double remaining = highwayRoute.forwardDistance(cursor, targetCenter);
        double step = Math.max(4.0, pathGrid.get());
        int maxSteps = Math.min(4096, Math.max(1, (int) Math.ceil(Math.abs(remaining) / step)));
        int dir = remaining < 0.0 ? -1 : 1;

        for (int i = 1; i <= maxSteps; i++) {
            double along = Math.min(Math.abs(remaining), i * step) * dir;
            Vec3d center = highwayRoute.offset(cursor, along, start.y);
            if (!isLoaded((int) Math.floor(center.x), (int) Math.floor(center.z))) break;

            if (isRoutePointPassable(center) && linePassable(out.isEmpty() ? start : out.get(out.size() - 1), center, 0)) {
                addSparseWaypoint(out, center);
                continue;
            }

            Vec3d sidestep = findHighwaySidestep(center, out.isEmpty() ? start : out.get(out.size() - 1));
            if (sidestep != null) {
                addSparseWaypoint(out, sidestep);
                Vec3d returnCenter = highwayRoute.offset(center, step * 2.0 * dir, start.y);
                if (isRoutePointPassable(returnCenter) && linePassable(sidestep, returnCenter, 0)) addSparseWaypoint(out, returnCenter);
                continue;
            }

            Vec3d wallExit = findHighwayWallExit(center, dir, start.y);
            if (wallExit != null) {
                Vec3d beforeWall = highwayRoute.offset(center, -dir, start.y);
                if (isRoutePointPassable(beforeWall)) addSparseWaypoint(out, beforeWall);
                addSparseWaypoint(out, wallExit);
                highwayWallPassTicks = Math.max(highwayWallPassTicks, 20);
                continue;
            }

            warning("Highway Boat stopped before blocked or unloaded highway at %.0f %.0f.", center.x, center.z);
            break;
        }

        if (isLoaded((int) Math.floor(targetCenter.x), (int) Math.floor(targetCenter.z)) && isRoutePointPassable(targetCenter)) {
            addSparseWaypoint(out, targetCenter);
        }

        return smoothPath(out);
    }

    private Vec3d findHighwaySidestep(Vec3d center, Vec3d previous) {
        int max = Math.max(1, highwayWidth.get());
        for (int side = 1; side <= max; side++) {
            for (int sign : new int[] { 1, -1 }) {
                Vec3d candidate = highwayRoute.sideOffset(center, side * sign);
                if (!isLoaded((int) Math.floor(candidate.x), (int) Math.floor(candidate.z))) continue;
                if (!isRoutePointPassable(candidate)) continue;
                if (!linePassable(previous, candidate, 0)) continue;
                return candidate;
            }
        }
        return null;
    }

    private Vec3d findHighwayWallExit(Vec3d firstBlockedCenter, int dir, double y) {
        if (highwayRoute == null) return null;
        int max = Math.max(4, highwayWallScan.get());

        for (int i = 1; i <= max; i++) {
            Vec3d check = highwayRoute.offset(firstBlockedCenter, i * dir, y);
            if (!isLoaded((int) Math.floor(check.x), (int) Math.floor(check.z))) return null;
            if (findHighwaySidestep(check, firstBlockedCenter) != null) return null;
            if (isRoutePointPassable(check)) return check;
        }

        return null;
    }

    private void addSparseWaypoint(List<Vec3d> out, Vec3d point) {
        if (!out.isEmpty() && out.get(out.size() - 1).distanceTo(point) < waypointReachDistance()) return;
        out.add(point);
    }

    private List<Vec3d> buildNetherPath(Vec3d start, Vec3d target) {
        if (mc.world == null) return Collections.emptyList();

        try {
            if (!NetherPathfinder.isThisSystemSupported()) return Collections.emptyList();
            long context = getNetherContext();
            insertLoadedChunks(context, start, target);
            NetherPathfinder.cullFarChunks(context, floorChunk(start.x), floorChunk(start.z), netherCacheRadius.get() * 32);

            PathSegment segment = NetherPathfinder.pathFind(
                context,
                (int) Math.floor(start.x), clampNetherY(start.y), (int) Math.floor(start.z),
                (int) Math.floor(target.x), clampNetherY(target.y), (int) Math.floor(target.z),
                true,
                true,
                Math.max(1000, netherTimeoutMs.get()),
                false
            );

            if (segment == null || segment.packed == null || segment.packed.length == 0) return Collections.emptyList();

            List<Vec3d> path = new ArrayList<>();
            Vec3d previous = start;
            for (long packed : segment.packed) {
                BlockPos pos = unpackPathfinderPos(packed);
                Vec3d point = new Vec3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
                if (previous.distanceTo(point) <= waypointReachDistance()) continue;

                if (!isLoaded(pos.getX(), pos.getZ()) || !isRoutePointPassable(point) || !linePassable(previous, point, 0)) {
                    break;
                }

                path.add(point);
                previous = point;
            }

            if (path.isEmpty()) return Collections.emptyList();

            Vec3d last = path.get(path.size() - 1);
            if (isNearTarget(last, target) && linePassable(last, target, 0) && isRoutePointPassable(target)) {
                path.add(target);
            }

            return path;
        } catch (Throwable t) {
            if (debug.get()) warning("Nether pathfinder failed: %s", t.getClass().getSimpleName());
            return Collections.emptyList();
        }
    }

    private long getNetherContext() {
        if (netherContext == 0L) netherContext = NetherPathfinder.newContext(0L);
        return netherContext;
    }

    private void freeNetherContext() {
        if (netherContext == 0L) return;

        try {
            NetherPathfinder.freeContext(netherContext);
        } catch (Throwable ignored) {
        }
        netherContext = 0L;
    }

    private void insertLoadedChunks(long context, Vec3d start, Vec3d target) {
        int radius = Math.max(2, netherCacheRadius.get());
        insertLoadedChunksAround(context, floorChunk(start.x), floorChunk(start.z), radius);
        insertLoadedChunksAround(context, floorChunk(target.x), floorChunk(target.z), Math.min(4, radius));
    }

    private void insertLoadedChunksAround(long context, int centerChunkX, int centerChunkZ, int radius) {
        for (int cx = centerChunkX - radius; cx <= centerChunkX + radius; cx++) {
            for (int cz = centerChunkZ - radius; cz <= centerChunkZ + radius; cz++) {
                if (NetherPathfinder.hasChunkFromJava(context, cx, cz)) continue;
                if (!mc.world.isChunkLoaded(cx, cz)) continue;
                NetherPathfinder.insertChunkData(context, cx, cz, buildChunkCollisionData(cx, cz));
            }
        }
    }

    private boolean[] buildChunkCollisionData(int chunkX, int chunkZ) {
        boolean[] data = new boolean[16 * 16 * 128];

        for (int y = 0; y < 128; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockPos pos = new BlockPos((chunkX << 4) + x, y, (chunkZ << 4) + z);
                    BlockState state = mc.world.getBlockState(pos);
                    data[(y << 8) | (z << 4) | x] = !state.getCollisionShape(mc.world, pos).isEmpty();
                }
            }
        }

        return data;
    }

    private BlockPos unpackPathfinderPos(long packed) {
        int x = signExtend((int) ((packed >> 38) & 0x3ffffffL), 26);
        int y = (int) ((packed >> 26) & 0xfffL);
        int z = signExtend((int) (packed & 0x3ffffffL), 26);
        return new BlockPos(x, y, z);
    }

    private int signExtend(int value, int bits) {
        int signBit = 1 << (bits - 1);
        int mask = (1 << bits) - 1;
        value &= mask;
        return (value ^ signBit) - signBit;
    }

    private int clampNetherY(double y) {
        return Math.max(1, Math.min(126, (int) Math.floor(y)));
    }

    private int floorChunk(double block) {
        return ((int) Math.floor(block)) >> 4;
    }

    private boolean isNearTarget(Vec3d point, Vec3d target) {
        return point.distanceTo(target) <= Math.max(16.0, waypointReachDistance() * 2.0);
    }

    private List<Vec3d> findAirPath3d(Vec3d start, Vec3d target) {
        return findAirPath3d(start, target, true);
    }

    private List<Vec3d> findLoadedAirPrefix3d(Vec3d start, Vec3d target) {
        return findAirPath3d(start, target, false);
    }

    private List<Vec3d> findAirPath3d(Vec3d start, Vec3d target, boolean requireExactTarget) {
        int grid = Math.max(2, airSegment.get());
        int startX = toCell(start.x, grid);
        int startY = toCell(start.y, grid);
        int startZ = toCell(start.z, grid);
        int targetX = toCell(target.x, grid);
        int targetY = toCell(target.y, grid);
        int targetZ = toCell(target.z, grid);

        PriorityQueue<PathNode> open = new PriorityQueue<>((a, b) -> Double.compare(a.fCost, b.fCost));
        Map<Long, PathNode> nodes = new HashMap<>();
        Set<Long> closed = new HashSet<>();

        PathNode startNode = new PathNode(startX, startY, startZ);
        startNode.gCost = 0.0;
        startNode.hCost = heuristic3d(startX, startY, startZ, targetX, targetY, targetZ);
        startNode.fCost = startNode.hCost;
        nodes.put(cellKey(startX, startY, startZ), startNode);
        open.add(startNode);

        PathNode bestNode = startNode;
        double bestTargetDistance = start.distanceTo(target);
        int searched = 0;
        int maxNodes = Math.max(1000, maxPathNodes.get());
        double cruiseY = target.y;

        while (!open.isEmpty() && searched++ < maxNodes) {
            PathNode current = open.poll();
            long currentKey = cellKey(current.x, current.y, current.z);
            if (closed.contains(currentKey)) continue;
            closed.add(currentKey);

            if (current.x == targetX && current.y == targetY && current.z == targetZ) {
                return reconstructPath3d(current, grid, target);
            }

            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;

                        int nx = current.x + dx;
                        int ny = current.y + dy;
                        int nz = current.z + dz;
                        Vec3d from = fromCell(current.x, current.y, current.z, grid);
                        Vec3d to = fromCell(nx, ny, nz, grid);

                        if (!withinBuildHeight(to.y) || !isRoutePointPassable(to)) continue;
                        if (avoidObstacles.get() && !linePassable(from, to, 0)) continue;

                        long key = cellKey(nx, ny, nz);
                        if (closed.contains(key)) continue;

                        double stepCost = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        double cruisePenalty = Math.abs(to.y - cruiseY) / Math.max(8.0, grid);
                        double tentativeG = current.gCost + stepCost;
                        tentativeG += cruisePenalty * 0.15;
                        PathNode neighbor = nodes.get(key);

                        if (neighbor == null) {
                            neighbor = new PathNode(nx, ny, nz);
                            nodes.put(key, neighbor);
                        } else if (tentativeG >= neighbor.gCost) {
                            continue;
                        }

                        neighbor.parent = current;
                        neighbor.gCost = tentativeG;
                        neighbor.hCost = heuristic3d(nx, ny, nz, targetX, targetY, targetZ);
                        neighbor.fCost = neighbor.gCost + neighbor.hCost;
                        open.add(neighbor);

                        double targetDistance = to.distanceTo(target);
                        if (targetDistance + 0.5 < bestTargetDistance && start.distanceTo(to) >= grid * 2.0) {
                            bestTargetDistance = targetDistance;
                            bestNode = neighbor;
                        }
                    }
                }
            }
        }

        if (!requireExactTarget && bestNode != startNode) {
            return reconstructPath3dPrefix(bestNode, grid);
        }

        return Collections.emptyList();
    }

    private List<Vec3d> findObstaclePath(Vec3d start, Vec3d target) {
        int grid = Math.max(2, pathGrid.get());
        int startX = toCell(start.x, grid);
        int startZ = toCell(start.z, grid);
        int targetX = toCell(target.x, grid);
        int targetZ = toCell(target.z, grid);

        PriorityQueue<PathNode> open = new PriorityQueue<>((a, b) -> Double.compare(a.fCost, b.fCost));
        Map<Long, PathNode> nodes = new HashMap<>();
        Set<Long> closed = new HashSet<>();

        PathNode startNode = new PathNode(startX, 0, startZ);
        startNode.gCost = 0.0;
        startNode.hCost = heuristic(startX, startZ, targetX, targetZ);
        startNode.fCost = startNode.hCost;
        nodes.put(cellKey(startX, startZ), startNode);
        open.add(startNode);

        int searched = 0;
        int maxNodes = Math.max(1000, maxPathNodes.get());

        while (!open.isEmpty() && searched++ < maxNodes) {
            PathNode current = open.poll();
            long currentKey = cellKey(current.x, current.z);
            if (closed.contains(currentKey)) continue;
            closed.add(currentKey);

            if (current.x == targetX && current.z == targetZ) return reconstructPath(current, grid, target.y, target);

            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;

                    int nx = current.x + dx;
                    int nz = current.z + dz;
                    long key = cellKey(nx, nz);
                    if (closed.contains(key)) continue;

                    Vec3d worldPoint = fromCell(nx, nz, grid, target.y);
                    if (!isRoutePointPassable(worldPoint)) continue;
                    if (!linePassable(fromCell(current.x, current.z, grid, target.y), worldPoint, 0)) continue;
                    if (dx != 0 && dz != 0 && (!isRoutePointPassable(fromCell(current.x + dx, current.z, grid, target.y)) || !isRoutePointPassable(fromCell(current.x, current.z + dz, grid, target.y)))) {
                        continue;
                    }

                    double stepCost = dx != 0 && dz != 0 ? 1.41421356237 : 1.0;
                    double tentativeG = current.gCost + stepCost;
                    PathNode neighbor = nodes.get(key);

                    if (neighbor == null) {
                        neighbor = new PathNode(nx, 0, nz);
                        nodes.put(key, neighbor);
                    } else if (tentativeG >= neighbor.gCost) {
                        continue;
                    }

                    neighbor.parent = current;
                    neighbor.gCost = tentativeG;
                    neighbor.hCost = heuristic(nx, nz, targetX, targetZ);
                    neighbor.fCost = neighbor.gCost + neighbor.hCost;
                    open.add(neighbor);
                }
            }
        }

        return Collections.emptyList();
    }

    private List<Vec3d> reconstructPath(PathNode end, int grid, double y, Vec3d exactTarget) {
        List<Vec3d> path = new ArrayList<>();
        PathNode current = end;

        while (current != null) {
            path.add(0, fromCell(current.x, current.z, grid, y));
            current = current.parent;
        }

        if (!path.isEmpty()) path.remove(0);
        path.add(exactTarget);
        return path;
    }

    private List<Vec3d> reconstructPath3d(PathNode end, int grid, Vec3d exactTarget) {
        List<Vec3d> path = new ArrayList<>();
        PathNode current = end;

        while (current != null) {
            path.add(0, fromCell(current.x, current.y, current.z, grid));
            current = current.parent;
        }

        if (!path.isEmpty()) path.remove(0);
        path.add(exactTarget);
        return path;
    }

    private List<Vec3d> reconstructPath3dPrefix(PathNode end, int grid) {
        List<Vec3d> path = new ArrayList<>();
        PathNode current = end;

        while (current != null) {
            path.add(0, fromCell(current.x, current.y, current.z, grid));
            current = current.parent;
        }

        if (!path.isEmpty()) path.remove(0);
        return path;
    }

    private List<Vec3d> smoothPath(List<Vec3d> path) {
        if (path.size() < 3) return path;

        List<Vec3d> smoothed = new ArrayList<>();
        int index = 0;
        smoothed.add(path.get(0));

        while (index < path.size() - 1) {
            int next = path.size() - 1;
            while (next > index + 1 && !linePassable(path.get(index), path.get(next), 0)) next--;
            smoothed.add(path.get(next));
            index = next;
        }

        return smoothed;
    }

    private boolean linePassable(Vec3d a, Vec3d b) {
        return linePassable(a, b, Math.max(0, obstaclePadding.get()));
    }

    private boolean linePassable(Vec3d a, Vec3d b, int padding) {
        double distance = a.distanceTo(b);
        int samples = Math.max(1, (int) Math.ceil(distance));

        for (int i = 1; i <= samples; i++) {
            double t = (double) i / (double) samples;
            Vec3d sample = new Vec3d(
                a.x + (b.x - a.x) * t,
                a.y + (b.y - a.y) * t,
                a.z + (b.z - a.z) * t
            );
            if (!isCellPassable(sample, padding)) return false;
        }

        return true;
    }

    private boolean isCellPassable(Vec3d pos) {
        return isCellPassable(pos, Math.max(0, obstaclePadding.get()));
    }

    private boolean isRoutePointPassable(Vec3d pos) {
        return isCellPassable(pos, 0);
    }

    private boolean isMovePassable(Vec3d pos) {
        if (usingHighwayRoute && highwayWallPassTicks > 0) {
            return isLoaded((int) Math.floor(pos.x), (int) Math.floor(pos.z));
        }
        return commandMode ? isRoutePointPassable(pos) : isCellPassable(pos);
    }

    private boolean isCellPassable(Vec3d pos, int padding) {
        if (mc.world == null) return false;

        padding = Math.max(0, padding);
        int baseY = (int) Math.floor(pos.y);
        int baseX = (int) Math.floor(pos.x);
        int baseZ = (int) Math.floor(pos.z);

        if (!isLoaded(baseX, baseZ)) return false;

        for (int x = -padding; x <= padding; x++) {
            for (int z = -padding; z <= padding; z++) {
                if (!isLoaded(baseX + x, baseZ + z)) return false;

                for (int y = 0; y <= 1; y++) {
                    BlockPos check = new BlockPos(baseX + x, baseY + y, baseZ + z);
                    BlockState state = mc.world.getBlockState(check);
                    if (!state.getCollisionShape(mc.world, check).isEmpty()) return false;
                }
            }
        }

        return true;
    }

    private boolean isLoaded(int blockX, int blockZ) {
        if (mc.world == null) return false;
        return mc.world.isChunkLoaded(blockX >> 4, blockZ >> 4);
    }

    private boolean isLoadedLine(Vec3d a, Vec3d b) {
        double distance = a.distanceTo(b);
        int samples = Math.max(1, (int) Math.ceil(distance * 2.0));

        for (int i = 0; i <= samples; i++) {
            double t = (double) i / (double) samples;
            int x = (int) Math.floor(a.x + (b.x - a.x) * t);
            int z = (int) Math.floor(a.z + (b.z - a.z) * t);
            if (!isLoaded(x, z)) return false;
        }

        return true;
    }

    private int toCell(double value, int grid) {
        return (int) Math.round(value / (double) grid);
    }

    private Vec3d fromCell(int x, int z, int grid, double y) {
        return new Vec3d(x * grid + 0.5, y, z * grid + 0.5);
    }

    private Vec3d fromCell(int x, int y, int z, int grid) {
        return new Vec3d(x * grid + 0.5, y * grid + 0.5, z * grid + 0.5);
    }

    private long cellKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private long cellKey(int x, int y, int z) {
        long key = 1469598103934665603L;
        key = (key ^ x) * 1099511628211L;
        key = (key ^ y) * 1099511628211L;
        key = (key ^ z) * 1099511628211L;
        return key;
    }

    private double heuristic(int x, int z, int targetX, int targetZ) {
        int dx = Math.abs(x - targetX);
        int dz = Math.abs(z - targetZ);
        int min = Math.min(dx, dz);
        int max = Math.max(dx, dz);
        return min * 1.41421356237 + (max - min);
    }

    private double heuristic3d(int x, int y, int z, int targetX, int targetY, int targetZ) {
        int dx = x - targetX;
        int dy = y - targetY;
        int dz = z - targetZ;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private boolean withinBuildHeight(double y) {
        return y >= -64.0 && y <= 320.0;
    }

    private Vec3d getMoveDirection(Entity vehicle) {
        if (commandMode && commandTarget != null) {
            if (usingHighwayRoute) {
                if (mc.player != null && mc.player.age >= nextHighwayRecalcTick) {
                    rebuildHighwayPath(vehicle.getPos(), false);
                }
            }

            if (useElytraPathfinder.get() || usingElytraPath || waitingForElytraPath) syncElytraPath(vehicle);

            while (!commandPath.isEmpty() && vehicle.getPos().distanceTo(commandPath.peek()) < waypointReachDistance()) {
                commandPath.poll();
            }

            if (commandPath.isEmpty()) {
                if (vehicle.getPos().distanceTo(commandTarget) <= waypointReachDistance()) {
                    info("BoatBaritone reached target %.1f %.1f %.1f.", commandTarget.x, commandTarget.y, commandTarget.z);
                    commandMode = false;
                    commandTarget = null;
                    waitingForElytraPath = false;
                    cancelBaritone();
                } else if (usingNetherRoute && mc.player.age >= nextNetherRepathTick) {
                    nextNetherRepathTick = mc.player.age + 10;
                    List<Vec3d> path = buildNetherPath(vehicle.getPos(), commandTarget);
                    if (!path.isEmpty()) {
                        commandPath.addAll(path);
                        if (debug.get()) info("Replanned Nether route prefix: %d waypoint%s.", path.size(), path.size() == 1 ? "" : "s");
                    }
                } else if (usingAirRoute && mc.player.age >= nextNetherRepathTick) {
                    nextNetherRepathTick = mc.player.age + 10;
                    buildFallbackAirPath(vehicle.getPos());
                } else if (usingHighwayRoute && mc.player.age >= nextHighwayRecalcTick) {
                    if (!rebuildHighwayPath(vehicle.getPos(), false)) return Vec3d.ZERO;
                } else if ((useElytraPathfinder.get() || usingElytraPath || waitingForElytraPath) && followBaritoneLook.get() && isBaritoneRunning()) {
                    Vec3d look = mc.player.getRotationVec(1.0F);
                    if (look.lengthSquared() > 0.0) return look.normalize();
                } else if (waitingForElytraPath && mc.player.age - pathRequestTick >= elytraFallbackTicks.get()) {
                    pathRequestTick = mc.player.age;
                    requestElytraPath(commandTarget);
                }
                return Vec3d.ZERO;
            }

            Vec3d next = commandPath.peek();
            if ((!isRoutePointPassable(next) || !linePassable(vehicle.getPos(), next, 0)) && !(usingHighwayRoute && highwayWallPassTicks > 0 && isLoaded((int) Math.floor(next.x), (int) Math.floor(next.z)))) {
                if (usingHighwayRoute) {
                    commandPath.clear();
                    nextHighwayRecalcTick = mc.player.age + 5;
                    return Vec3d.ZERO;
                }

                if (usingNetherRoute) {
                    commandPath.clear();
                    nextNetherRepathTick = mc.player.age + 10;
                    return Vec3d.ZERO;
                }

                if (usingAirRoute) {
                    buildFallbackAirPath(vehicle.getPos());
                    return Vec3d.ZERO;
                }

                commandPath.poll();
                return Vec3d.ZERO;
            }

            Vec3d delta = next.subtract(vehicle.getPos());
            if (delta.lengthSquared() > 0.0) return delta.normalize();
            return Vec3d.ZERO;
        }

        Vec3d look = mc.player.getRotationVec(1.0F);
        if (usePitch.get()) return look;

        Vec3d horizontal = new Vec3d(look.x, 0.0, look.z);
        if (horizontal.lengthSquared() > 0.0) return horizontal.normalize();
        return Vec3d.ZERO;
    }

    private boolean isBaritoneRunning() {
        try {
            return BaritoneAPI.getProvider().getPrimaryBaritone().getElytraProcess().isActive()
                || BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().isPathing();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void syncElytraPath(Entity vehicle) {
        if (mc.player == null || mc.player.age < nextPathSyncTick) return;
        nextPathSyncTick = mc.player.age + 5;

        try {
            IPathExecutor executor = BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().getCurrent();
            if (executor == null || executor.getPath() == null) {
                executor = BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().getNext();
            }
            if (executor == null || executor.getPath() == null) return;

            List<BetterBlockPos> positions = executor.getPath().positions();
            if (positions == null || positions.isEmpty()) return;

            int startIndex = Math.max(0, executor.getPosition());
            List<Vec3d> points = new ArrayList<>();
            Vec3d previous = vehicle.getPos();

            for (int i = startIndex; i < positions.size(); i++) {
                BetterBlockPos pos = positions.get(i);
                Vec3d point = new Vec3d(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5);
                if (previous.distanceTo(point) <= waypointReachDistance()) continue;

                points.add(point);
                previous = point;
            }

            if (!points.isEmpty()) {
                commandPath.clear();
                commandPath.addAll(points);
                usingElytraPath = true;
                usingAirRoute = false;
                waitingForElytraPath = false;
                if (debug.get()) info("Synced Baritone elytra route: %d waypoint%s.", points.size(), points.size() == 1 ? "" : "s");
            }
        } catch (Throwable t) {
            if (debug.get()) warning("Could not sync Baritone elytra route.");
        }
    }

    private double waypointReachDistance() {
        return Math.max(2.5, pathGrid.get() * 0.75);
    }

    private void buildFallbackAirPath(Vec3d start) {
        if (commandTarget == null) return;

        commandPath.clear();
        waitingForElytraPath = false;
        List<Vec3d> path = buildAirRoute(start, commandTarget);

        if (path.isEmpty()) {
            warning("No 3D air route found around loaded blocks.");
            return;
        }

        commandPath.addAll(path);
        usingAirRoute = true;
        usingElytraPath = false;
        info("Using built-in 3D air route: %d waypoint%s.", commandPath.size(), commandPath.size() == 1 ? "" : "s");
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!renderPath.get() || !commandMode || commandTarget == null) return;

        Vec3d previous = null;
        Entity vehicle = mc.player != null ? mc.player.getVehicle() : null;
        if (isSupportedVehicle(vehicle)) previous = vehicle.getPos();

        for (Vec3d point : commandPath) {
            renderSmallBox(event, point, waypointColor.get(), 0.45);
            if (previous != null && linePassable(previous, point)) renderLineBox(event, previous, point, pathColor.get());
            previous = point;
        }

        renderSmallBox(event, commandTarget, targetColor.get(), 1.25);
        if (previous != null && linePassable(previous, commandTarget)) renderLineBox(event, previous, commandTarget, pathColor.get());
    }

    private void renderSmallBox(Render3DEvent event, Vec3d point, SettingColor color, double radius) {
        Box box = new Box(
            point.x - radius, point.y - 0.1, point.z - radius,
            point.x + radius, point.y + 1.2, point.z + radius
        );
        event.renderer.box(box, color, color, ShapeMode.Both, 0);
    }

    private void renderLineBox(Render3DEvent event, Vec3d from, Vec3d to, SettingColor color) {
        double distance = horizontalDistance(from, to);
        int samples = Math.max(1, (int) Math.ceil(distance / 3.0));

        for (int i = 1; i <= samples; i++) {
            double t = (double) i / (double) samples;
            Vec3d point = new Vec3d(
                from.x + (to.x - from.x) * t,
                from.y + (to.y - from.y) * t,
                from.z + (to.z - from.z) * t
            );
            renderSmallBox(event, point, color, 0.16);
        }
    }

    private double horizontalDistance(Vec3d a, Vec3d b) {
        double dx = a.x - b.x;
        double dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    public enum MovementMode {
        Direct("Direct / Teleport"),
        Walk("Walk Normally"),
        Elytra("Elytra Look + Forward");

        private final String title;

        MovementMode(String title) {
            this.title = title;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    public enum RouteMode {
        Normal("Normal"),
        HighwayBoat("Highway Boat");

        private final String title;

        RouteMode(String title) {
            this.title = title;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    private static class HighwayRoute {
        final String name;
        final int signX;
        final int signZ;
        final boolean diagonal;
        final double dirX;
        final double dirZ;
        final double normalX;
        final double normalZ;

        HighwayRoute(String name, int signX, int signZ, boolean diagonal) {
            this.name = name;
            this.signX = signX;
            this.signZ = signZ;
            this.diagonal = diagonal;

            if (diagonal) {
                double inv = 1.0 / Math.sqrt(2.0);
                this.dirX = signX * inv;
                this.dirZ = signZ * inv;
            } else {
                this.dirX = signX;
                this.dirZ = signZ;
            }

            this.normalX = -this.dirZ;
            this.normalZ = this.dirX;
        }

        Vec3d project(Vec3d pos, double y) {
            double along = pos.x * dirX + pos.z * dirZ;
            return new Vec3d(dirX * along, y, dirZ * along);
        }

        double forwardDistance(Vec3d from, Vec3d to) {
            return (to.x - from.x) * dirX + (to.z - from.z) * dirZ;
        }

        Vec3d offset(Vec3d from, double along, double y) {
            Vec3d center = project(from, y);
            return new Vec3d(center.x + dirX * along, y, center.z + dirZ * along);
        }

        Vec3d sideOffset(Vec3d center, double side) {
            Vec3d projected = project(center, center.y);
            return new Vec3d(projected.x + normalX * side, center.y, projected.z + normalZ * side);
        }
    }

    private static class PathNode {
        final int x;
        final int y;
        final int z;
        PathNode parent;
        double gCost = Double.MAX_VALUE;
        double hCost;
        double fCost = Double.MAX_VALUE;

        PathNode(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }
}
