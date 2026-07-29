package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.boss.WitherEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.RaycastContext;

import java.util.*;

public class Stalker extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgTargeting = settings.createGroup("Targeting");
    private final SettingGroup sgMovement = settings.createGroup("Movement");
    private final SettingGroup sgPrediction = settings.createGroup("Prediction");
    private final SettingGroup sgAttack = settings.createGroup("Attack");
    private final SettingGroup sgTeleport = settings.createGroup("Teleport");
    private final SettingGroup sgSpin = settings.createGroup("Spin");
    private final SettingGroup sgFollow = settings.createGroup("Follow");
    private final SettingGroup sgPathfinding = settings.createGroup("Pathfinding");

    private final Setting<TargetMode> targetMode = sgGeneral.add(new EnumSetting.Builder<TargetMode>()
        .name("target-mode")
        .description("How to select target")
        .defaultValue(TargetMode.Nearest)
        .build()
    );

    private final Setting<Boolean> disableOnTargetDeath = sgGeneral.add(new BoolSetting.Builder()
        .name("disable-on-target-death")
        .description("Disable module when target dies")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> phaseThroughWalls = sgGeneral.add(new BoolSetting.Builder()
        .name("phase-through-walls")
        .description("Emergency teleport through walls if completely stuck")
        .defaultValue(false)
        .build()
    );

    private final Setting<Double> targetRange = sgTargeting.add(new DoubleSetting.Builder()
        .name("target-range")
        .description("Maximum distance to look for targets")
        .defaultValue(1000.0)
        .min(0.0)
        .max(10000.0)
        .sliderRange(100.0, 5000.0)
        .build()
    );

    private final Setting<Boolean> targetPlayers = sgTargeting.add(new BoolSetting.Builder()
        .name("target-players")
        .description("Target players")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> targetWither = sgTargeting.add(new BoolSetting.Builder()
        .name("target-wither")
        .description("Target wither bosses")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> targetCustomMobs = sgTargeting.add(new BoolSetting.Builder()
        .name("target-custom-mobs")
        .description("Target other custom mobs")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> ignoreFriends = sgTargeting.add(new BoolSetting.Builder()
        .name("ignore-friends")
        .description("Ignore friends list players")
        .defaultValue(true)
        .visible(() -> targetPlayers.get())
        .build()
    );

    private final Setting<Double> stickDistance = sgMovement.add(new DoubleSetting.Builder()
        .name("stick-distance")
        .description("How close to stick to the target")
        .defaultValue(1.5)
        .min(0.5)
        .max(4.0)
        .sliderRange(1.0, 3.0)
        .build()
    );

    private final Setting<Double> catchUpSpeed = sgMovement.add(new DoubleSetting.Builder()
        .name("catch-up-speed")
        .description("How fast to catch up to target")
        .defaultValue(50.0)
        .min(5.0)
        .max(200.0)
        .sliderRange(20.0, 150.0)
        .build()
    );

    private final Setting<Double> movementSmoothing = sgMovement.add(new DoubleSetting.Builder()
        .name("movement-smoothing")
        .description("How smooth the movement should be")
        .defaultValue(0.3)
        .min(0.1)
        .max(1.0)
        .sliderRange(0.1, 0.8)
        .build()
    );

    private final Setting<Boolean> usePingPrediction = sgPrediction.add(new BoolSetting.Builder()
        .name("use-ping-prediction")
        .description("Use ping to predict where the target will be")
        .defaultValue(true)
        .build()
    );

    private final Setting<Double> predictionFactor = sgPrediction.add(new DoubleSetting.Builder()
        .name("prediction-factor")
        .description("How much to predict ahead")
        .defaultValue(1.2)
        .min(0.0)
        .max(3.0)
        .sliderRange(0.5, 2.0)
        .visible(() -> usePingPrediction.get())
        .build()
    );

    private final Setting<Boolean> useVelocityPrediction = sgPrediction.add(new BoolSetting.Builder()
        .name("use-velocity-prediction")
        .description("Use target's velocity to predict movement")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> velocitySamples = sgPrediction.add(new IntSetting.Builder()
        .name("velocity-samples")
        .description("Number of ticks to sample for velocity")
        .defaultValue(5)
        .min(1)
        .max(20)
        .sliderRange(3, 10)
        .visible(() -> useVelocityPrediction.get())
        .build()
    );

    private final Setting<AttackMode> attackMode = sgAttack.add(new EnumSetting.Builder<AttackMode>()
        .name("attack-mode")
        .description("How to interact with target")
        .defaultValue(AttackMode.Attack)
        .build()
    );

    private final Setting<AttackSpeed> attackSpeed = sgAttack.add(new EnumSetting.Builder<AttackSpeed>()
        .name("attack-speed")
        .description("How fast to attack")
        .defaultValue(AttackSpeed.Insane)
        .visible(() -> attackMode.get() == AttackMode.Attack)
        .build()
    );

    private final Setting<Integer> customHitsPerSecond = sgAttack.add(new IntSetting.Builder()
        .name("custom-hits-per-second")
        .description("Custom hits per second")
        .defaultValue(20)
        .min(1)
        .max(20)
        .sliderRange(5, 20)
        .visible(() -> attackSpeed.get() == AttackSpeed.Custom && attackMode.get() == AttackMode.Attack)
        .build()
    );

    private final Setting<Double> attackRange = sgAttack.add(new DoubleSetting.Builder()
        .name("attack-range")
        .description("Range to attack from")
        .defaultValue(4.5)
        .min(0.0)
        .max(6.0)
        .sliderRange(3.0, 5.0)
        .visible(() -> attackMode.get() == AttackMode.Attack)
        .build()
    );

    private final Setting<Boolean> autoSwing = sgAttack.add(new BoolSetting.Builder()
        .name("auto-swing")
        .description("Swing hand when attacking")
        .defaultValue(true)
        .visible(() -> attackMode.get() == AttackMode.Attack)
        .build()
    );

    private final Setting<Boolean> dualWield = sgAttack.add(new BoolSetting.Builder()
        .name("dual-wield")
        .description("Attack with both hands")
        .defaultValue(true)
        .visible(() -> attackMode.get() == AttackMode.Attack)
        .build()
    );

    private final Setting<Boolean> rotateToTarget = sgAttack.add(new BoolSetting.Builder()
        .name("rotate-to-target")
        .description("Rotate towards target when attacking")
        .defaultValue(true)
        .visible(() -> attackMode.get() == AttackMode.Attack)
        .build()
    );

    private final Setting<Boolean> alwaysAttack = sgAttack.add(new BoolSetting.Builder()
        .name("always-attack")
        .description("Always try to attack even if not perfectly in range")
        .defaultValue(true)
        .visible(() -> attackMode.get() == AttackMode.Attack)
        .build()
    );

    private final Setting<Integer> attackAttempts = sgAttack.add(new IntSetting.Builder()
        .name("attack-attempts")
        .description("Number of attack attempts per tick")
        .defaultValue(3)
        .min(1)
        .max(10)
        .sliderRange(1, 5)
        .visible(() -> attackMode.get() == AttackMode.Attack)
        .build()
    );

    private final Setting<TeleportMode> teleportMode = sgTeleport.add(new EnumSetting.Builder<TeleportMode>()
        .name("teleport-mode")
        .description("When to use teleportation")
        .defaultValue(TeleportMode.PathOnly)
        .build()
    );

    private final Setting<Double> teleportDistance = sgTeleport.add(new DoubleSetting.Builder()
        .name("teleport-distance")
        .description("How far to teleport each time")
        .defaultValue(10.0)
        .min(1.0)
        .max(50.0)
        .sliderRange(5.0, 30.0)
        .build()
    );

    private final Setting<Integer> teleportDelay = sgTeleport.add(new IntSetting.Builder()
        .name("teleport-delay")
        .description("Ticks between teleport attempts")
        .defaultValue(1)
        .min(0)
        .max(5)
        .sliderRange(0, 2)
        .build()
    );

    private final Setting<Boolean> teleportToSameY = sgTeleport.add(new BoolSetting.Builder()
        .name("teleport-to-same-y")
        .description("Teleport to same Y level first")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> teleportThroughY = sgTeleport.add(new BoolSetting.Builder()
        .name("teleport-through-y")
        .description("Teleport directly even with large Y difference")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> verticalStepSize = sgTeleport.add(new IntSetting.Builder()
        .name("vertical-step-size")
        .description("How many blocks to move vertically per teleport when far away")
        .defaultValue(5)
        .min(1)
        .max(20)
        .sliderRange(2, 10)
        .build()
    );

    private final Setting<Boolean> spinAroundTarget = sgSpin.add(new BoolSetting.Builder()
        .name("spin-around-target")
        .description("Smoothly orbit around the target")
        .defaultValue(false)
        .build()
    );

    private final Setting<Double> orbitDistance = sgSpin.add(new DoubleSetting.Builder()
        .name("orbit-distance")
        .description("Distance to maintain from target while spinning")
        .defaultValue(4.0)
        .min(2.0)
        .max(100.0)
        .sliderRange(3.0, 100)
        .visible(() -> spinAroundTarget.get())
        .build()
    );

    private final Setting<Double> spinSpeed = sgSpin.add(new DoubleSetting.Builder()
        .name("spin-speed")
        .description("How fast to orbit (degrees per tick)")
        .defaultValue(5.0)
        .min(1.0)
        .max(100)
        .sliderRange(2.0, 100)
        .visible(() -> spinAroundTarget.get())
        .build()
    );

    private final Setting<Boolean> maintainYLevel = sgSpin.add(new BoolSetting.Builder()
        .name("maintain-y-level")
        .description("Stay at same Y level as target while spinning")
        .defaultValue(true)
        .visible(() -> spinAroundTarget.get())
        .build()
    );

    private final Setting<FollowMode> followMode = sgFollow.add(new EnumSetting.Builder<FollowMode>()
        .name("follow-mode")
        .description("How to follow the target")
        .defaultValue(FollowMode.Normal)
        .build()
    );

    private final Setting<Boolean> usePathfinding = sgPathfinding.add(new BoolSetting.Builder()
        .name("use-pathfinding")
        .description("Find paths through air blocks instead of just teleporting")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> pathfindingRange = sgPathfinding.add(new IntSetting.Builder()
        .name("pathfinding-range")
        .description("How far to search for a valid path")
        .defaultValue(30)
        .min(10)
        .max(100)
        .sliderRange(15, 50)
        .visible(() -> usePathfinding.get())
        .build()
    );

    private final Setting<Integer> pathfindingIterations = sgPathfinding.add(new IntSetting.Builder()
        .name("pathfinding-iterations")
        .description("Max iterations for pathfinding")
        .defaultValue(1000)
        .min(200)
        .max(5000)
        .sliderRange(500, 2000)
        .visible(() -> usePathfinding.get())
        .build()
    );

    private final Setting<Boolean> requireTwoAir = sgPathfinding.add(new BoolSetting.Builder()
        .name("require-two-air")
        .description("Require 2 air blocks (for player height) when pathfinding")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> allowSwimming = sgPathfinding.add(new BoolSetting.Builder()
        .name("allow-swimming")
        .description("Allow pathfinding through water/lava")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> preferGround = sgPathfinding.add(new BoolSetting.Builder()
        .name("prefer-ground")
        .description("Prefer staying on solid ground when possible")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> maxClimbHeight = sgPathfinding.add(new IntSetting.Builder()
        .name("max-climb-height")
        .description("Maximum blocks the path can climb in one step")
        .defaultValue(3)
        .min(1)
        .max(10)
        .sliderRange(1, 5)
        .build()
    );

    private final Setting<Integer> maxDropHeight = sgPathfinding.add(new IntSetting.Builder()
        .name("max-drop-height")
        .description("Maximum blocks the path can drop in one step")
        .defaultValue(10)
        .min(1)
        .max(20)
        .sliderRange(2, 15)
        .build()
    );

    private final Setting<Boolean> optimizePath = sgPathfinding.add(new BoolSetting.Builder()
        .name("optimize-path")
        .description("Remove unnecessary nodes from the path for smoother movement")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> pathRecalculationDelay = sgPathfinding.add(new IntSetting.Builder()
        .name("path-recalc-delay")
        .description("Ticks between path recalculations")
        .defaultValue(2)
        .min(0)
        .max(10)
        .sliderRange(1, 5)
        .build()
    );

    private final Setting<Double> pathNodeTolerance = sgPathfinding.add(new DoubleSetting.Builder()
        .name("path-node-tolerance")
        .description("How close to get to path nodes before moving to next")
        .defaultValue(1.0)
        .min(0.1)
        .max(3.0)
        .sliderRange(0.5, 2.0)
        .build()
    );

    private final Setting<Integer> maxPathAttempts = sgPathfinding.add(new IntSetting.Builder()
        .name("max-path-attempts")
        .description("Maximum attempts to find a path before giving up")
        .defaultValue(3)
        .min(1)
        .max(10)
        .sliderRange(1, 5)
        .build()
    );

    private final Setting<Boolean> useRaycastDetection = sgPathfinding.add(new BoolSetting.Builder()
        .name("use-raycast-detection")
        .description("Use raycasting to detect obstacles before moving")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> raycastResolution = sgPathfinding.add(new IntSetting.Builder()
        .name("raycast-resolution")
        .description("How many points to check when raycasting")
        .defaultValue(5)
        .min(2)
        .max(20)
        .sliderRange(3, 10)
        .visible(() -> useRaycastDetection.get())
        .build()
    );

    private final Setting<Boolean> dynamicPathfinding = sgPathfinding.add(new BoolSetting.Builder()
        .name("dynamic-pathfinding")
        .description("Dynamically adjust pathfinding based on entity type")
        .defaultValue(true)
        .build()
    );
private final Setting<Double> yOffset = sgGeneral.add(new DoubleSetting.Builder()
    .name("y-offset")
    .description("How many blocks below the target to stay (negative = above)")
    .defaultValue(0.0)
    .min(-10.0)
    .max(10.0)
    .sliderRange(-5.0, 5.0)
    .build()
);

private final Setting<Boolean> maintainYOffset = sgGeneral.add(new BoolSetting.Builder()
    .name("maintain-y-offset")
    .description("Always maintain the Y offset relative to target")
    .defaultValue(true)
    .build()
);
    private final Setting<Boolean> fallbackToDirect = sgPathfinding.add(new BoolSetting.Builder()
        .name("fallback-to-direct")
        .description("Fallback to direct teleport if pathfinding fails")
        .defaultValue(true)
        .build()
    );

    public enum TargetMode {
        Nearest("Nearest"),
        Cursor("Cursor Target");

        private final String title;
        TargetMode(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    public enum TeleportMode {
        PathOnly("Path Only"),
        WallsOnly("Walls Only"),
        Always("Always"),
        SpamWhenClose("Spam When Close");

        private final String title;
        TeleportMode(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    public enum AttackMode {
        Attack("Attack"),
        FollowOnly("Follow Only (No Attack)");

        private final String title;
        AttackMode(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    public enum AttackSpeed {
        Vanilla("Vanilla (4 HPS)"),
        Fast("Fast (10 HPS)"),
        VeryFast("Very Fast (15 HPS)"),
        Insane("Insane (20 HPS)"),
        Custom("Custom");

        private final String title;
        AttackSpeed(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    public enum FollowMode {
        Normal("Normal"),
        NoHit("No Hit (Go to them but don't hit)"),
        SameWithWither("Same (No hit for wither too)");

        private final String title;
        FollowMode(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    private static class PathNode3D {
        BlockPos pos;
        PathNode3D parent;
        double gCost;
        double hCost;
        double fCost;
        boolean hasGroundBelow;

        PathNode3D(BlockPos pos, PathNode3D parent, double gCost, double hCost, boolean isAir, boolean isLiquid, boolean hasGroundBelow) {
            this.pos = pos;
            this.parent = parent;
            this.gCost = gCost;
            this.hCost = hCost;
            this.fCost = gCost + hCost;
            this.hasGroundBelow = hasGroundBelow;;
        }
    }

    private static class PathResult {
        List<Vec3d> path;
        boolean complete;
        double cost;

        PathResult(List<Vec3d> path, boolean complete, double cost, int nodesExplored) {
            this.path = path;
            this.complete = complete;
            this.cost = cost;
        }
    }

    private LivingEntity target;
    private int teleportTimer = 0;
    private int noTargetTicks = 0;
    private int attackTimer = 0;
    private double spinAngle = 0;
    private Vec3d targetVelocity = Vec3d.ZERO;
    private Vec3d[] positionHistory;
    private int historyIndex = 0;
    private long lastPingCheck = 0;
    private int targetPing = 0;
    private Vec3d currentVelocity = Vec3d.ZERO;
    private List<Vec3d> currentPath = new ArrayList<>();
    private int pathIndex = 0;
    private int pathRecalcTimer = 0;
    private BlockPos lastTargetBlockPos = null;
    private int failedPathAttempts = 0;
    private boolean emergencyMode = false;
    private int emergencyTimer = 0;
    private int stuckCounter = 0;
    private Vec3d lastPosition = Vec3d.ZERO;
    private int samePositionTicks = 0;

    public Stalker() {
        super(AddonTemplate.COMBAT, "stalker", "Advanced stalker with 3D pathfinding and intelligent movement");
    }

    private double getDistanceTo(LivingEntity entity) {
        if (mc.player == null || entity == null) return Double.MAX_VALUE;
        return mc.player.distanceTo(entity);
    }

    private Vec3d getEntityPos(LivingEntity entity) {
        return new Vec3d(entity.getX(), entity.getY(), entity.getZ());
    }

    private Vec3d getMyPos() {
        if (mc.player == null) return Vec3d.ZERO;
        return new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
    }

    private int getPlayerPing(PlayerEntity player) {
        if (mc.getNetworkHandler() == null) return 0;
        try {
            return mc.getNetworkHandler().getPlayerListEntry(player.getUuid()).getLatency();
        } catch (Exception e) {
            return 0;
        }
    }

    private int getAttackDelay() {
        return switch (attackSpeed.get()) {
            case Vanilla -> 5;
            case Fast -> 2;
            case VeryFast -> 1;
            case Insane -> 0;
            case Custom -> Math.max(1, 20 / customHitsPerSecond.get());
        };
    }

    private boolean shouldAttack() {
        if (followMode.get() == FollowMode.NoHit || followMode.get() == FollowMode.SameWithWither) {
            return false;
        }
        return attackMode.get() == AttackMode.Attack;
    }

    private Vec3d calculatePredictedPosition() {
        if (target == null) return getEntityPos(target);
        Vec3d currentPos = getEntityPos(target);
        if (!usePingPrediction.get() && !useVelocityPrediction.get()) {
            return currentPos;
        }
        Vec3d predictedPos = currentPos;
        if (useVelocityPrediction.get()) {
            if (positionHistory == null) {
                positionHistory = new Vec3d[velocitySamples.get()];
                Arrays.fill(positionHistory, currentPos);
            }
            positionHistory[historyIndex] = currentPos;
            historyIndex = (historyIndex + 1) % velocitySamples.get();
            Vec3d oldestPos = positionHistory[historyIndex];
            if (oldestPos != null) {
                Vec3d displacement = currentPos.subtract(oldestPos);
                double timeSpan = velocitySamples.get() / 20.0;
                targetVelocity = displacement.multiply(1.0 / timeSpan);
                double maxVelocity = dynamicPathfinding.get() && target instanceof WitherEntity ? 3.0 : 2.0;
                if (targetVelocity.length() > maxVelocity) {
                    targetVelocity = targetVelocity.normalize().multiply(maxVelocity);
                }
            }
        }
        if (usePingPrediction.get() && target instanceof PlayerEntity playerTarget) {
            if (System.currentTimeMillis() - lastPingCheck > 1000) {
                targetPing = getPlayerPing(playerTarget);
                lastPingCheck = System.currentTimeMillis();
            }
            int ourPing = getPlayerPing(mc.player);
            double pingDifference = Math.max(0, targetPing - ourPing) / 1000.0;
            double predictionTime = Math.min(pingDifference * predictionFactor.get(), 0.5);
            if (useVelocityPrediction.get() && targetVelocity.lengthSquared() > 0.01) {
                predictedPos = currentPos.add(targetVelocity.multiply(predictionTime));
            }
        }
        if (dynamicPathfinding.get() && target instanceof WitherEntity) {
            predictedPos = predictedPos.add(0, 1.5, 0);
        }
        return predictedPos;
    }

    private boolean isLiquid(BlockPos pos) {
        if (mc.world == null) return false;
        FluidState fluidState = mc.world.getFluidState(pos);
        return !fluidState.isEmpty();
    }

    private boolean isPositionSafe(Vec3d pos) {
        if (mc.world == null) return false;
        BlockPos blockPos = BlockPos.ofFloored(pos);
        BlockPos headPos = blockPos.up(1);
        boolean feetSafe = mc.world.isAir(blockPos) || (allowSwimming.get() && isLiquid(blockPos));
        if (requireTwoAir.get()) {
            boolean headSafe = mc.world.isAir(headPos) || (allowSwimming.get() && isLiquid(headPos));
            return feetSafe && headSafe;
        }
        return feetSafe;
    }

    private boolean isBlockWalkable(BlockPos pos) {
        if (mc.world == null) return false;
        BlockPos headPos = pos.up(1);
        boolean feetSafe = mc.world.isAir(pos) || (allowSwimming.get() && isLiquid(pos));
        if (!feetSafe) return false;
        if (requireTwoAir.get()) {
            boolean headSafe = mc.world.isAir(headPos) || (allowSwimming.get() && isLiquid(headPos));
            if (!headSafe) return false;
        }
        return true;
    }



    private boolean isDirectPathClear(Vec3d start, Vec3d end) {
        if (mc.world == null || !useRaycastDetection.get()) return true;
        Vec3d direction = end.subtract(start).normalize();
        double distance = start.distanceTo(end);
        int steps = Math.max(2, (int)(distance * raycastResolution.get()));
        for (int i = 1; i < steps; i++) {
            double t = (double)i / steps;
            Vec3d checkPos = start.add(direction.multiply(distance * t));
            BlockPos blockPos = BlockPos.ofFloored(checkPos);
            if (!mc.world.isAir(blockPos) && mc.world.getBlockState(blockPos).isSolidBlock(mc.world, blockPos)) {
                return false;
            }
            if (requireTwoAir.get()) {
                BlockPos headPos = blockPos.up(1);
                if (!mc.world.isAir(headPos) && mc.world.getBlockState(headPos).isSolidBlock(mc.world, headPos)) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean hasLineOfSight(Vec3d start, Vec3d end) {
        if (mc.world == null) return false;
        BlockHitResult result = mc.world.raycast(new RaycastContext(
            start, end, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, mc.player
        ));
        return result.getType() == HitResult.Type.MISS;
    }

    private PathResult findPath3D(BlockPos start, BlockPos targetPos) {
        if (!usePathfinding.get() || mc.world == null) {
            List<Vec3d> directPath = new ArrayList<>();
            directPath.add(new Vec3d(targetPos.getX() + 0.5, targetPos.getY(), targetPos.getZ() + 0.5));
            return new PathResult(directPath, true, 0, 0);
        }
        PriorityQueue<PathNode3D> openSet = new PriorityQueue<>(Comparator.comparingDouble(n -> n.fCost));
        Map<BlockPos, PathNode3D> allNodes = new HashMap<>();
        Set<BlockPos> closedSet = new HashSet<>();
        boolean isTargetFlying = dynamicPathfinding.get() && (target instanceof WitherEntity || (target instanceof PlayerEntity && !target.isOnGround()));
        PathNode3D startNode = new PathNode3D(
            start, null, 0, heuristic3D(start, targetPos, isTargetFlying),
            isBlockWalkable(start), isLiquid(start), isOnGround(start)
        );
        openSet.add(startNode);
        allNodes.put(start, startNode);
        int iterations = 0;
        int maxIterations = pathfindingIterations.get();
        PathNode3D bestNode = startNode;
        double bestHeuristic = heuristic3D(start, targetPos, isTargetFlying);
        while (!openSet.isEmpty() && iterations < maxIterations) {
            PathNode3D current = openSet.poll();
            if (closedSet.contains(current.pos)) continue;
            closedSet.add(current.pos);
            double currentHeuristic = heuristic3D(current.pos, targetPos, isTargetFlying);
            if (currentHeuristic < bestHeuristic) {
                bestHeuristic = currentHeuristic;
                bestNode = current;
            }
            if (current.pos.getManhattanDistance(targetPos) <= 2) {
                return new PathResult(reconstructPath(current), true, current.gCost, iterations);
            }
            for (Vec3i offset : getNeighborOffsets3D(isTargetFlying)) {
                BlockPos neighborPos = current.pos.add(offset);
                if (Math.abs(neighborPos.getX() - start.getX()) > pathfindingRange.get() ||
                    Math.abs(neighborPos.getY() - start.getY()) > pathfindingRange.get() ||
                    Math.abs(neighborPos.getZ() - start.getZ()) > pathfindingRange.get()) {
                    continue;
                }
                if (closedSet.contains(neighborPos)) continue;
                if (!isMoveValid(current.pos, neighborPos, isTargetFlying)) continue;
                if (!isTargetFlying && !isBlockWalkable(neighborPos)) continue;
                if (isTargetFlying && !mc.world.isAir(neighborPos) && !isLiquid(neighborPos)) continue;
                double gCost = current.gCost + getMoveCost(current.pos, neighborPos, current, isTargetFlying);
                double hCost = heuristic3D(neighborPos, targetPos, isTargetFlying);
                PathNode3D neighbor = allNodes.get(neighborPos);
                if (neighbor == null) {
                    neighbor = new PathNode3D(
                        neighborPos, current, gCost, hCost,
                        isBlockWalkable(neighborPos), isLiquid(neighborPos), isOnGround(neighborPos)
                    );
                    openSet.add(neighbor);
                    allNodes.put(neighborPos, neighbor);
                } else if (gCost < neighbor.gCost) {
                    neighbor.gCost = gCost;
                    neighbor.fCost = gCost + neighbor.hCost;
                    neighbor.parent = current;
                    openSet.add(neighbor);
                }
            }
            iterations++;
        }
        return new PathResult(reconstructPath(bestNode), bestNode.pos.getManhattanDistance(targetPos) <= 5, bestHeuristic, iterations);
    }

    private List<Vec3i> getNeighborOffsets3D(boolean isFlying) {
        List<Vec3i> offsets = new ArrayList<>();
        if (isFlying) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) <= 3) {
                            offsets.add(new Vec3i(dx, dy, dz));
                        }
                    }
                }
            }
        } else {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        if (dy < 0 && Math.abs(dy) > maxDropHeight.get()) continue;
                        if (dy > 0 && dy > maxClimbHeight.get()) continue;
                        offsets.add(new Vec3i(dx, dy, dz));
                    }
                }
            }
        }
        return offsets;
    }

    private boolean isMoveValid(BlockPos from, BlockPos to, boolean isFlying) {
        if (isFlying) return true;
        int dy = to.getY() - from.getY();
        if (dy > maxClimbHeight.get() || dy < -maxDropHeight.get()) {
            return false;
        }
        if (Math.abs(dy) > 1) {
            int stepY = dy > 0 ? 1 : -1;
            for (int y = from.getY() + stepY; y != to.getY(); y += stepY) {
                BlockPos intermediate = new BlockPos(from.getX(), y, from.getZ());
                if (!isBlockWalkable(intermediate)) {
                    return false;
                }
            }
        }
        return true;
    }

    private double getMoveCost(BlockPos from, BlockPos to, PathNode3D currentNode, boolean isFlying) {
        if (isFlying) {
            double distance = Math.sqrt(from.getSquaredDistance(to));
            boolean toAir = mc.world.isAir(to);
            boolean toLiquid = isLiquid(to);
            if (!toAir && !toLiquid) return distance * 10;
            if (toLiquid && !allowSwimming.get()) return distance * 5;
            return distance;
        }
        double cost = 1.0;
        int dy = to.getY() - from.getY();
        if (dy > 0) {
            cost += dy * 2.0;
        } else if (dy < 0) {
            cost += Math.abs(dy) * 0.5;
        }
        boolean toGround = isOnGround(to);
        boolean fromGround = currentNode.hasGroundBelow;
        if (preferGround.get()) {
            if (fromGround && !toGround) {
                cost += 5.0;
            } else if (!fromGround && toGround) {
                cost -= 2.0;
            }
        }
        if (isLiquid(to) && !allowSwimming.get()) {
            cost += 10.0;
        }
        return cost;
    }

    private boolean isOnGround(BlockPos pos) {
        if (mc.world == null) return false;
        BlockPos below = pos.down();
        return !mc.world.isAir(below) && mc.world.getBlockState(below).isSolidBlock(mc.world, below);
    }

    private double heuristic3D(BlockPos a, BlockPos b, boolean isFlying) {
        if (isFlying) {
            return Math.sqrt(a.getSquaredDistance(b));
        } else {
            double dx = Math.abs(a.getX() - b.getX());
            double dy = Math.abs(a.getY() - b.getY());
            double dz = Math.abs(a.getZ() - b.getZ());
            return dx + dy * 1.5 + dz + Math.sqrt(dx * dx + dz * dz) * 0.5;
        }
    }

    private List<Vec3d> reconstructPath(PathNode3D node) {
        List<Vec3d> path = new ArrayList<>();
        PathNode3D current = node;
        while (current != null) {
            path.add(0, new Vec3d(current.pos.getX() + 0.5, current.pos.getY(), current.pos.getZ() + 0.5));
            current = current.parent;
        }
        return path;
    }

    private List<Vec3d> optimizePath(List<Vec3d> path) {
        if (!optimizePath.get() || path.size() < 3) {
            return path;
        }
        List<Vec3d> optimized = new ArrayList<>();
        optimized.add(path.get(0));
        int currentIndex = 0;
        while (currentIndex < path.size() - 1) {
            int farthestVisible = currentIndex + 1;
            for (int i = farthestVisible + 1; i < path.size(); i++) {
                if (isDirectPathClear(path.get(currentIndex), path.get(i)) || hasLineOfSight(path.get(currentIndex), path.get(i))) {
                    farthestVisible = i;
                } else {
                    break;
                }
            }
            if (farthestVisible > currentIndex + 1) {
                optimized.add(path.get(farthestVisible));
                currentIndex = farthestVisible;
            } else {
                currentIndex++;
                if (currentIndex < path.size()) {
                    optimized.add(path.get(currentIndex));
                }
            }
        }
        return optimized;
    }

    private Vec3d findTeleportPosition(Vec3d targetPos) {
        if (mc.world == null || mc.player == null) return null;
        Vec3d myPos = getMyPos();
        boolean isTargetFlying = dynamicPathfinding.get() && target != null && (target instanceof WitherEntity || (target instanceof PlayerEntity && !target.isOnGround()));
        if (emergencyMode) {
            emergencyTimer--;
            if (emergencyTimer <= 0) {
                emergencyMode = false;
                failedPathAttempts = 0;
            }
            if (phaseThroughWalls.get()) {
                Vec3d direction = targetPos.subtract(myPos).normalize();
                double distance = myPos.distanceTo(targetPos);
                double teleportDist = Math.min(teleportDistance.get(), distance - stickDistance.get());
                if (teleportDist > 0) {
                    return myPos.add(direction.multiply(teleportDist));
                }
            }
            return null;
        }
        if (usePathfinding.get() && !currentPath.isEmpty() && pathIndex < currentPath.size()) {
            Vec3d nextPoint = currentPath.get(pathIndex);
            double distanceToNode = myPos.distanceTo(nextPoint);
            if (distanceToNode < pathNodeTolerance.get()) {
                pathIndex++;
                if (pathIndex >= currentPath.size()) {
                    currentPath.clear();
                    pathIndex = 0;
                } else {
                    nextPoint = currentPath.get(pathIndex);
                }
            }
            if (nextPoint != null) {
                if (isPositionSafe(nextPoint) || (isTargetFlying && mc.world.isAir(BlockPos.ofFloored(nextPoint)))) {
                    return nextPoint;
                } else {
                    currentPath.clear();
                    pathIndex = 0;
                }
            }
        }
        double yDiff = Math.abs(myPos.y - targetPos.y);
        if (yDiff > 10 && teleportThroughY.get()) {
            int steps = (int) Math.ceil(yDiff / verticalStepSize.get());
            double stepY = (targetPos.y - myPos.y) / steps;
            for (int i = 1; i <= steps; i++) {
                Vec3d intermediate = new Vec3d(
                    myPos.x + (targetPos.x - myPos.x) * (i / (double) steps),
                    myPos.y + stepY * i,
                    myPos.z + (targetPos.z - myPos.z) * (i / (double) steps)
                );
                if (isPositionSafe(intermediate) || (isTargetFlying && mc.world.isAir(BlockPos.ofFloored(intermediate)))) {
                    return intermediate;
                }
            }
        }
        if (teleportToSameY.get() && Math.abs(myPos.y - targetPos.y) > 1) {
            Vec3d sameYPos = new Vec3d(myPos.x, targetPos.y, myPos.z);
            if (isPositionSafe(sameYPos) || (isTargetFlying && mc.world.isAir(BlockPos.ofFloored(sameYPos)))) {
                return sameYPos;
            }
        }
        Vec3d direction = targetPos.subtract(myPos).normalize();
        double distance = myPos.distanceTo(targetPos);
        double teleportDist = Math.min(teleportDistance.get(), distance - stickDistance.get());
        if (teleportDist > 0) {
            Vec3d teleportPos = myPos.add(direction.multiply(teleportDist));
            if (isPositionSafe(teleportPos) || (isTargetFlying && mc.world.isAir(BlockPos.ofFloored(teleportPos)))) {
                return teleportPos;
            }
            Vec3d safePos = findSafePositionNear(targetPos, teleportPos, isTargetFlying);
            if (safePos != null) {
                return safePos;
            }
        }
        return null;
    }

    private Vec3d findSafePositionNear(Vec3d targetPos, Vec3d desiredPos, boolean isTargetFlying) {
        if (mc.world == null) return null;
        BlockPos desiredBlock = BlockPos.ofFloored(desiredPos);
        int searchRadius = 5;
        List<Vec3d> candidates = new ArrayList<>();
        for (int r = 1; r <= searchRadius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > r * 2) continue;
                        BlockPos checkPos = desiredBlock.add(dx, dy, dz);
                        Vec3d checkVec = new Vec3d(checkPos.getX() + 0.5, checkPos.getY(), checkPos.getZ() + 0.5);
                        boolean safe = isTargetFlying ? 
                            mc.world.isAir(checkPos) : 
                            isPositionSafe(checkVec);
                        if (safe) {
                            candidates.add(checkVec);
                        }
                    }
                }
            }
            if (!candidates.isEmpty()) {
                candidates.sort(Comparator.comparingDouble(v -> v.distanceTo(desiredPos)));
                for (Vec3d candidate : candidates) {
                    if (isDirectPathClear(getMyPos(), candidate) || phaseThroughWalls.get()) {
                        return candidate;
                    }
                }
                return candidates.get(0);
            }
        }
        return null;
    }

    private boolean shouldTeleport() {
        if (target == null || mc.player == null) return false;
        if (emergencyMode) return true;
        double distance = getDistanceTo(target);
        Vec3d myPos = getMyPos();
        Vec3d targetPos = getEntityPos(target);
        if (usePathfinding.get() && !currentPath.isEmpty()) {
            return true;
        }
        return switch (teleportMode.get()) {
            case PathOnly -> usePathfinding.get() && !currentPath.isEmpty();
            case WallsOnly -> !isDirectPathClear(myPos, targetPos) && !hasLineOfSight(myPos, targetPos);
            case Always -> true;
            case SpamWhenClose -> distance <= 30.0;
        };
    }

    private void recalculatePath() {
        if (mc.player == null || target == null) return;
        boolean isTargetFlying = dynamicPathfinding.get() && (target instanceof WitherEntity || (target instanceof PlayerEntity && !target.isOnGround()));
        BlockPos myPos = BlockPos.ofFloored(getMyPos());
        BlockPos targetPos = BlockPos.ofFloored(calculatePredictedPosition());
        boolean shouldRecalc = pathRecalcTimer <= 0 || emergencyMode;
        if (lastTargetBlockPos != null && !shouldRecalc) {
            double movedDistance = Math.sqrt(lastTargetBlockPos.getSquaredDistance(targetPos));
            if (movedDistance > (isTargetFlying ? 5 : 3)) {
                shouldRecalc = true;
            }
        }
        if (!shouldRecalc) {
            pathRecalcTimer--;
            return;
        }
        PathResult result = findPath3D(myPos, targetPos);
        if (!result.path.isEmpty() && (result.complete || result.cost < 1000)) {
            currentPath = optimizePath(result.path);
            pathIndex = 0;
            lastTargetBlockPos = targetPos;
            failedPathAttempts = 0;
            emergencyMode = false;
        } else {
            failedPathAttempts++;
            if (failedPathAttempts >= maxPathAttempts.get()) {
                emergencyMode = true;
                emergencyTimer = 20;
                if (fallbackToDirect.get()) {
                    currentPath.clear();
                    pathIndex = 0;
                    List<Vec3d> directPath = new ArrayList<>();
                    directPath.add(new Vec3d(targetPos.getX() + 0.5, targetPos.getY(), targetPos.getZ() + 0.5));
                    currentPath = directPath;
                }
            }
        }
        pathRecalcTimer = pathRecalculationDelay.get();
    }

    private void teleportToTarget() {
        if (mc.player == null || target == null) return;
        if (teleportDelay.get() > 0 && teleportTimer > 0) {
            teleportTimer--;
            return;
        }
        Vec3d targetPos = calculatePredictedPosition();
        if (usePathfinding.get()) {
            recalculatePath();
        }
        Vec3d teleportPos = findTeleportPosition(targetPos);
        if (teleportPos != null) {
            if (performTeleport(teleportPos)) {
                teleportTimer = teleportDelay.get();
            }
        }
    }

    private boolean performTeleport(Vec3d teleportPos) {
        if (mc.player == null) return false;
        boolean isTargetFlying = dynamicPathfinding.get() && target != null && (target instanceof WitherEntity || (target instanceof PlayerEntity && !target.isOnGround()));
        boolean safe = isTargetFlying ? 
            mc.world.isAir(BlockPos.ofFloored(teleportPos)) : 
            isPositionSafe(teleportPos);
        if (!safe && !phaseThroughWalls.get()) {
            return false;
        }
        mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
            teleportPos.x, teleportPos.y, teleportPos.z, true, mc.player.horizontalCollision
        ));
        mc.player.setPosition(teleportPos.x, teleportPos.y, teleportPos.z);
        return true;
    }

private Vec3d calculateOrbitPosition() {
    if (target == null || mc.player == null) return null;
    Vec3d targetPos = getEntityPos(target);
    
    // Apply Y offset for spin mode
    if (maintainYOffset.get()) {
        targetPos = new Vec3d(targetPos.x, targetPos.y + yOffset.get(), targetPos.z);
    }
    
    spinAngle += spinSpeed.get();
    if (spinAngle >= 360) spinAngle -= 360;
    double radianAngle = Math.toRadians(spinAngle);
    double x = targetPos.x + Math.cos(radianAngle) * orbitDistance.get();
    double z = targetPos.z + Math.sin(radianAngle) * orbitDistance.get();
    double y = maintainYLevel.get() ? targetPos.y : mc.player.getY();
    return new Vec3d(x, y, z);
}

    private void moveToOrbitPosition() {
        if (!spinAroundTarget.get()) return;
        Vec3d orbitPos = calculateOrbitPosition();
        if (orbitPos == null) return;
        if (isPositionSafe(orbitPos) || phaseThroughWalls.get()) {
            performTeleport(orbitPos);
        }
    }

private void stickToTarget() {
    if (target == null || mc.player == null || spinAroundTarget.get()) return;
    
    Vec3d targetPos = calculatePredictedPosition();
    Vec3d myPos = getMyPos();
    
    // Apply Y offset to target position
    Vec3d adjustedTargetPos = targetPos;
    if (maintainYOffset.get()) {
        adjustedTargetPos = new Vec3d(targetPos.x, targetPos.y + yOffset.get(), targetPos.z);
    }
    
    if (myPos.distanceTo(lastPosition) < 0.1) {
        samePositionTicks++;
        if (samePositionTicks > 20) {
            stuckCounter++;
            samePositionTicks = 0;
        }
    } else {
        samePositionTicks = 0;
        stuckCounter = 0;
    }
    
    lastPosition = myPos;
    
    if (stuckCounter > 3) {
        emergencyMode = true;
        emergencyTimer = 10;
        stuckCounter = 0;
    }
    
    if (usePathfinding.get() && !currentPath.isEmpty() && pathIndex < currentPath.size()) {
        Vec3d nextPoint = currentPath.get(pathIndex);
        double distance = myPos.distanceTo(nextPoint);
        if (distance > 0.5) {
            Vec3d direction = nextPoint.subtract(myPos).normalize();
            double moveSpeed = catchUpSpeed.get() / 20.0;
            Vec3d velocity = direction.multiply(Math.min(moveSpeed, distance));
            mc.player.setVelocity(velocity);
            currentVelocity = velocity;
            return;
        } else {
            pathIndex++;
        }
    } else {
        Vec3d directionFromTarget = myPos.subtract(adjustedTargetPos).normalize();
        Vec3d desiredPos = adjustedTargetPos.add(directionFromTarget.multiply(stickDistance.get()));
        double dx = desiredPos.x - myPos.x;
        double dy = desiredPos.y - myPos.y;
        double dz = desiredPos.z - myPos.z;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance > 0.1) {
            double smoothFactor = movementSmoothing.get();
            double maxSpeed = catchUpSpeed.get() / 20.0;
            double targetSpeed = Math.min(distance * smoothFactor, maxSpeed);
            double moveX = (dx / distance) * targetSpeed;
            double moveY = (dy / distance) * targetSpeed;
            double moveZ = (dz / distance) * targetSpeed;
            Vec3d targetVelocity = new Vec3d(moveX, moveY, moveZ);
            currentVelocity = currentVelocity.multiply(0.7).add(targetVelocity.multiply(0.3));
            mc.player.setVelocity(currentVelocity);
        } else {
            if (useVelocityPrediction.get() && this.targetVelocity.lengthSquared() > 0.01) {
                mc.player.setVelocity(this.targetVelocity);
                currentVelocity = this.targetVelocity;
            } else {
                mc.player.setVelocity(0, 0, 0);
                currentVelocity = Vec3d.ZERO;
            }
        }
    }
}

    private void performAttack() {
        if (target == null || mc.player == null || !shouldAttack()) return;
        double distance = getDistanceTo(target);
        boolean inRange = distance <= attackRange.get();
        if (inRange || alwaysAttack.get()) {
            if (attackTimer > 0) {
                attackTimer--;
                return;
            }
            for (int i = 0; i < attackAttempts.get(); i++) {
                if (rotateToTarget.get()) {
                    Rotations.rotate(Rotations.getYaw(target), Rotations.getPitch(target));
                }
                mc.interactionManager.attackEntity(mc.player, target);
                if (dualWield.get()) {
                    mc.interactionManager.attackEntity(mc.player, target);
                }
            }
            if (autoSwing.get()) {
                mc.player.swingHand(Hand.MAIN_HAND);
                if (dualWield.get()) {
                    mc.player.swingHand(Hand.OFF_HAND);
                }
            }
            attackTimer = getAttackDelay();
        }
    }

    private boolean isTargetValid(LivingEntity entity) {
        if (entity == null || !entity.isAlive() || entity == mc.player) return false;
        if (entity instanceof PlayerEntity player) {
            if (!targetPlayers.get()) return false;
            if (ignoreFriends.get() && Friends.get().isFriend(player)) return false;
        } else if (entity instanceof WitherEntity) {
            if (!targetWither.get()) return false;
        } else {
            if (!targetCustomMobs.get()) return false;
        }
        return true;
    }

    private LivingEntity getCursorTarget() {
        if (mc.targetedEntity instanceof LivingEntity entity) {
            if (isTargetValid(entity)) {
                return entity;
            }
        }
        return null;
    }

    private void findNewTarget() {
        if (mc.world == null) return;
        LivingEntity newTarget = null;
        switch (targetMode.get()) {
            case Nearest:
                List<LivingEntity> potentialTargets = mc.world.getEntitiesByClass(LivingEntity.class, 
                    mc.player.getBoundingBox().expand(targetRange.get()), 
                    this::isTargetValid);
                newTarget = potentialTargets.stream()
                    .min(Comparator.comparingDouble(this::getDistanceTo))
                    .orElse(null);
                break;
            case Cursor:
                newTarget = getCursorTarget();
                break;
        }
        if (target != null && disableOnTargetDeath.get()) {
            if (newTarget == null || !newTarget.equals(target) || !target.isAlive()) {
                toggle();
                return;
            }
        }
        if (target != newTarget) {
            currentPath.clear();
            pathIndex = 0;
            lastTargetBlockPos = null;
            failedPathAttempts = 0;
            emergencyMode = false;
        }
        target = newTarget;
        if (target != null) {
            positionHistory = null;
            historyIndex = 0;
            currentVelocity = Vec3d.ZERO;
        }
    }

    @Override
    public void onActivate() {
        target = null;
        teleportTimer = 0;
        noTargetTicks = 0;
        attackTimer = 0;
        targetVelocity = Vec3d.ZERO;
        positionHistory = null;
        historyIndex = 0;
        currentVelocity = Vec3d.ZERO;
        spinAngle = 0;
        currentPath.clear();
        pathIndex = 0;
        pathRecalcTimer = 0;
        lastTargetBlockPos = null;
        failedPathAttempts = 0;
        emergencyMode = false;
        emergencyTimer = 0;
        stuckCounter = 0;
        lastPosition = Vec3d.ZERO;
        samePositionTicks = 0;
    }

    @Override
    public void onDeactivate() {
        if (mc.player != null) {
            mc.player.setVelocity(0, 0, 0);
        }
        target = null;
        teleportTimer = 0;
        noTargetTicks = 0;
        attackTimer = 0;
        targetVelocity = Vec3d.ZERO;
        positionHistory = null;
        historyIndex = 0;
        currentVelocity = Vec3d.ZERO;
        spinAngle = 0;
        currentPath.clear();
        pathIndex = 0;
        pathRecalcTimer = 0;
        lastTargetBlockPos = null;
        failedPathAttempts = 0;
        emergencyMode = false;
        emergencyTimer = 0;
        stuckCounter = 0;
        lastPosition = Vec3d.ZERO;
        samePositionTicks = 0;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;
        findNewTarget();
        if (target == null) {
            noTargetTicks++;
            if (noTargetTicks > 100) {
                toggle();
            }
            return;
        }
        noTargetTicks = 0;
        if (emergencyMode) {
            emergencyTimer--;
            if (emergencyTimer <= 0) {
                emergencyMode = false;
                failedPathAttempts = 0;
            }
        }
        if (shouldTeleport()) {
            teleportToTarget();
        }
        if (spinAroundTarget.get()) {
            moveToOrbitPosition();
        } else {
            stickToTarget();
        }
        performAttack();
    }
}
