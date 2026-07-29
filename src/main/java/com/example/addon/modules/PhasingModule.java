package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.*;

public class PhasingModule extends Module {
    private final SettingGroup sgGeneral = this.settings.getDefaultGroup();
    private final SettingGroup sgAutoPhase = this.settings.createGroup("Auto-Phase");
    private final SettingGroup sgRender = this.settings.createGroup("Render");

    private final Setting<Integer> maxStepHeight = sgGeneral.add(new IntSetting.Builder()
        .name("max-step-height")
        .description("Maximum height to step up in blocks")
        .defaultValue(4)
        .range(1, 10)
        .build()
    );

    private final Setting<Integer> maxJumpDistance = sgGeneral.add(new IntSetting.Builder()
        .name("max-jump-distance")
        .description("Maximum horizontal distance to jump")
        .defaultValue(20)
        .range(5, 50)
        .build()
    );

    private final Setting<Boolean> autoPhaseOnCollision = sgAutoPhase.add(new BoolSetting.Builder()
        .name("auto-phase-on-collision")
        .description("Automatically phase through walls when you hit them while flying")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> phaseDistance = sgAutoPhase.add(new IntSetting.Builder()
        .name("phase-distance")
        .description("How far to teleport when phasing through a wall")
        .defaultValue(5)
        .range(1, 20)
        .build()
    );

    private final Setting<Boolean> renderDetection = sgRender.add(new BoolSetting.Builder()
        .name("render-detection")
        .description("Render the area being checked for walls")
        .defaultValue(true)
        .build()
    );

    private final Setting<SettingColor> wallColor = sgRender.add(new ColorSetting.Builder()
        .name("wall-color")
        .description("Color of detected walls")
        .defaultValue(Color.RED)
        .build()
    );

    private final Setting<SettingColor> phasePointColor = sgRender.add(new ColorSetting.Builder()
        .name("phase-point-color")
        .description("Color of teleport destination")
        .defaultValue(Color.GREEN)
        .build()
    );

    private Vec3d targetPosition = null;
    private List<Vec3d> calculatedPath = new ArrayList<>();
    private int currentPathIndex = 0;
    private boolean isPhasing = false;
    private Vec3d lastPosition = null;
    private Vec3d currentWallPhasePoint = null;
    private int noMovementTicks = 0;

    public PhasingModule() {
        super(AddonTemplate.MOVEMENT, "phasing", "Intelligently phase through obstacles by finding the shortest path");
    }

    public void calculatePathTo(double targetX, double targetZ) {
        if (mc.player == null) return;
        
        this.targetPosition = new Vec3d(targetX, mc.player.getY(), targetZ);
        this.calculatedPath = findShortestPath(new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ()), this.targetPosition);
        this.currentPathIndex = 0;
        
        ChatUtils.info("Path calculated with %d waypoints", calculatedPath.size());
    }

    public void startPhasing() {
        if (calculatedPath.isEmpty()) {
            ChatUtils.error("No path calculated. Use .calculate phasing <x> <z> first!");
            return;
        }
        
        this.isPhasing = true;
        if (!isActive()) toggle();
        ChatUtils.info("Starting phasing movement");
    }

    public void cancel() {
        this.isPhasing = false;
        this.calculatedPath.clear();
        this.currentWallPhasePoint = null;
        if (isActive()) toggle();
        ChatUtils.info("Phasing cancelled");
    }

    public List<Vec3d> getCurrentPath() {
        return new ArrayList<>(calculatedPath);
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null) return;

        // Auto-phase detection for flying into walls
        if (autoPhaseOnCollision.get() && !isPhasing) {
            detectAndPhaseThroughWall();
        }

        // Regular phasing movement
        if (!isPhasing || calculatedPath.isEmpty() || currentPathIndex >= calculatedPath.size()) {
            if (currentPathIndex >= calculatedPath.size() && isPhasing) {
                isPhasing = false;
                ChatUtils.info("Path complete!");
            }
            return;
        }
        
        Vec3d target = calculatedPath.get(currentPathIndex);
        Vec3d currentPos = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        
        if (currentPos.distanceTo(target) < 0.5) {
            currentPathIndex++;
            if (currentPathIndex >= calculatedPath.size()) {
                isPhasing = false;
                ChatUtils.info("Arrived at destination!");
            }
        } else {
            // Teleport instantly to next waypoint (single tick)
            mc.player.requestTeleport(target.x, target.y, target.z);
        }
    }

    private void detectAndPhaseThroughWall() {
        Vec3d currentPos = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        
        // Check if player is moving
        if (lastPosition != null) {
            if (currentPos.distanceTo(lastPosition) < 0.01) {
                noMovementTicks++;
            } else {
                noMovementTicks = 0;
            }
        }
        
        lastPosition = currentPos;
        
        // If stuck for more than 5 ticks, try to phase through wall
        if (noMovementTicks > 5) {
            Vec3d movementDir = getMovementDirection();
            if (movementDir != null) {
                phaseThroughWall(movementDir);
                noMovementTicks = 0;
            }
        }
        
        // Also check for immediate collisions in the direction you're looking
        Vec3d lookDir = getLookDirection();
        BlockPos hitPos = raycastWall(lookDir, 3);
        
        if (hitPos != null) {
            currentWallPhasePoint = findTeleportPosition(hitPos, lookDir);
            if (currentWallPhasePoint != null) {
                phaseToPosition(currentWallPhasePoint);
                ChatUtils.info("Auto-phased through wall");
            }
        }
    }

    private Vec3d getLookDirection() {
        float yaw = mc.player.getYaw();
        float pitch = mc.player.getPitch();
        float yawRad = (float) Math.toRadians(yaw);
        float pitchRad = (float) Math.toRadians(pitch);
        
        return new Vec3d(
            -Math.sin(yawRad) * Math.cos(pitchRad),
            -Math.sin(pitchRad),
            Math.cos(yawRad) * Math.cos(pitchRad)
        );
    }

    private Vec3d getMovementDirection() {
        double velX = mc.player.getVelocity().x;
        double velZ = mc.player.getVelocity().z;
        
        if (Math.abs(velX) < 0.01 && Math.abs(velZ) < 0.01) {
            return null;
        }
        
        return new Vec3d(Math.signum(velX), 0, Math.signum(velZ)).normalize();
    }

    private BlockPos raycastWall(Vec3d direction, double maxDistance) {
        Vec3d start = mc.player.getEyePos();
        
        for (double i = 0; i <= maxDistance; i += 0.5) {
            Vec3d checkPoint = start.add(direction.x * i, direction.y * i, direction.z * i);
            BlockPos checkPos = new BlockPos((int)checkPoint.x, (int)checkPoint.y, (int)checkPoint.z);
            
            if (!mc.world.getBlockState(checkPos).isAir()) {
                return checkPos;
            }
        }
        
        return null;
    }

    private Vec3d findTeleportPosition(BlockPos wallPos, Vec3d direction) {
        // Find the other side of the wall
        int phaseDist = phaseDistance.get();
        
        for (int i = 1; i <= phaseDist; i++) {
            Vec3d testPos = new Vec3d(
                wallPos.getX() + direction.x * i,
                wallPos.getY() + 1,
                wallPos.getZ() + direction.z * i
            );
            
            BlockPos testBlock = new BlockPos((int)testPos.x, (int)testPos.y, (int)testPos.z);
            
            // Find an air pocket on the other side
            if (mc.world.getBlockState(testBlock).isAir()) {
                // Check if there's space to stand
                boolean hasSpace = true;
                for (int y = 0; y < 2; y++) {
                    BlockPos spaceCheck = testBlock.up(y);
                    if (!mc.world.getBlockState(spaceCheck).isAir()) {
                        hasSpace = false;
                        break;
                    }
                }
                
                if (hasSpace) {
                    return new Vec3d(testPos.x, testPos.y, testPos.z);
                }
            }
        }
        
        // Fallback: teleport above the wall
        return new Vec3d(wallPos.getX() + 0.5, wallPos.getY() + maxStepHeight.get() + 1, wallPos.getZ() + 0.5);
    }

    private void phaseThroughWall(Vec3d direction) {
        Vec3d currentPos = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        Vec3d phasePos = currentPos.add(direction.x * phaseDistance.get(), 0, direction.z * phaseDistance.get());
        
        // Try to find a clear spot at different heights
        for (int yOffset = -2; yOffset <= maxStepHeight.get(); yOffset++) {
            Vec3d testPos = new Vec3d(phasePos.x, currentPos.y + yOffset, phasePos.z);
            if (isPositionClear(testPos)) {
                mc.player.requestTeleport(testPos.x, testPos.y, testPos.z);
                ChatUtils.info("Phased through wall");
                return;
            }
        }
        
        // If no clear spot found, teleport upward
        Vec3d upPos = new Vec3d(currentPos.x, currentPos.y + maxStepHeight.get() + 1, currentPos.z);
        if (isPositionClear(upPos)) {
            mc.player.requestTeleport(upPos.x, upPos.y, upPos.z);
            ChatUtils.info("Phased upward to avoid wall");
        }
    }

    private void phaseToPosition(Vec3d position) {
        if (position != null && isPositionClear(position)) {
            mc.player.requestTeleport(position.x, position.y, position.z);
        }
    }

    private boolean isPositionClear(Vec3d position) {
        BlockPos blockPos = new BlockPos((int)position.x, (int)position.y, (int)position.z);
        
        // Check if the position and the space above it are clear
        for (int y = 0; y < 2; y++) {
            BlockPos checkPos = blockPos.up(y);
            if (!mc.world.getBlockState(checkPos).isAir()) {
                return false;
            }
        }
        
        return true;
    }

    private List<Vec3d> findShortestPath(Vec3d start, Vec3d end) {
        PriorityQueue<PathNode> openSet = new PriorityQueue<>(Comparator.comparingDouble(n -> n.fCost));
        Map<BlockPos, PathNode> allNodes = new HashMap<>();
        
        PathNode startNode = new PathNode(new BlockPos((int)start.x, (int)start.y, (int)start.z));
        startNode.gCost = 0;
        startNode.hCost = calculateHeuristic(startNode.pos, end);
        openSet.add(startNode);
        allNodes.put(startNode.pos, startNode);
        
        Set<BlockPos> closedSet = new HashSet<>();
        
        while (!openSet.isEmpty()) {
            PathNode current = openSet.poll();
            
            if (isWithinReach(current.pos, end)) {
                return reconstructPath(current);
            }
            
            closedSet.add(current.pos);
            
            // Explore neighbors in 3D space
            for (BlockPos neighbor : getNeighbors(current.pos, end)) {
                if (closedSet.contains(neighbor)) continue;
                if (!isPositionAccessible(neighbor)) continue;
                
                double tentativeGCost = current.gCost + current.pos.getManhattanDistance(neighbor);
                
                PathNode neighborNode = allNodes.getOrDefault(neighbor, new PathNode(neighbor));
                
                if (tentativeGCost < neighborNode.gCost) {
                    neighborNode.parent = current;
                    neighborNode.gCost = tentativeGCost;
                    neighborNode.hCost = calculateHeuristic(neighbor, end);
                    neighborNode.fCost = neighborNode.gCost + neighborNode.hCost;
                    
                    if (!openSet.contains(neighborNode)) {
                        openSet.add(neighborNode);
                    }
                    allNodes.put(neighbor, neighborNode);
                }
            }
        }
        
        // If no path found, return direct path as fallback
        return Arrays.asList(start, end);
    }

    private List<BlockPos> getNeighbors(BlockPos pos, Vec3d target) {
        List<BlockPos> neighbors = new ArrayList<>();
        
        // 3D movement: up, down, and all horizontal directions
        int[][] directions = {
            {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1},
            {1, 1, 0}, {-1, 1, 0}, {1, -1, 0}, {-1, -1, 0},
            {0, 1, 1}, {0, 1, -1}, {0, -1, 1}, {0, -1, -1}
        };
        
        for (int[] dir : directions) {
            BlockPos neighbor = pos.add(dir[0], dir[1], dir[2]);
            
            // Don't go too far from direct path
            double distanceToTarget = calculateHeuristic(neighbor, target);
            double directDistance = calculateHeuristic(pos, target);
            if (distanceToTarget > directDistance + maxJumpDistance.get()) {
                continue;
            }
            
            neighbors.add(neighbor);
        }
        
        return neighbors;
    }

    private boolean isPositionAccessible(BlockPos pos) {
        // Check if position is safe (not inside solid blocks)
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                BlockPos checkPos = pos.add(x, 0, z);
                if (!mc.world.getBlockState(checkPos).isAir()) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean isWithinReach(BlockPos pos, Vec3d target) {
        return Math.abs(pos.getX() - target.x) <= 1 &&
               Math.abs(pos.getY() - target.y) <= maxStepHeight.get() &&
               Math.abs(pos.getZ() - target.z) <= 1;
    }

    private double calculateHeuristic(BlockPos pos, Vec3d target) {
        // Manhattan distance with height priority
        return Math.abs(pos.getX() - target.x) + 
               Math.abs(pos.getY() - target.y) * 2 + 
               Math.abs(pos.getZ() - target.z);
    }

    private List<Vec3d> reconstructPath(PathNode endNode) {
        List<Vec3d> path = new ArrayList<>();
        PathNode current = endNode;
        
        while (current != null) {
            path.add(0, new Vec3d(current.pos.getX() + 0.5, current.pos.getY(), current.pos.getZ() + 0.5));
            current = current.parent;
        }
        
        // Smooth the path by removing redundant points
        return smoothPath(path);
    }

    private List<Vec3d> smoothPath(List<Vec3d> path) {
        List<Vec3d> smoothed = new ArrayList<>();
        if (path.size() < 3) return path;
        
        smoothed.add(path.get(0));
        
        for (int i = 1; i < path.size() - 1; i++) {
            Vec3d prev = path.get(i - 1);
            Vec3d curr = path.get(i);
            Vec3d next = path.get(i + 1);
            
            // Check if this point is necessary (not on a straight line)
            Vec3d dir1 = curr.subtract(prev).normalize();
            Vec3d dir2 = next.subtract(curr).normalize();
            
            if (dir1.dotProduct(dir2) < 0.99) { // Angle change > ~8 degrees
                smoothed.add(curr);
            }
        }
        
        smoothed.add(path.get(path.size() - 1));
        return smoothed;
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!renderDetection.get()) return;
        
        // Render current wall phase point
        if (currentWallPhasePoint != null) {
            Box phaseBox = new Box(
                currentWallPhasePoint.x - 0.5, currentWallPhasePoint.y - 0.5, currentWallPhasePoint.z - 0.5,
                currentWallPhasePoint.x + 0.5, currentWallPhasePoint.y + 0.5, currentWallPhasePoint.z + 0.5
            );
            event.renderer.box(phaseBox, phasePointColor.get(), phasePointColor.get(), ShapeMode.Both, 0);
        }
        
        // Render calculated path
        if (!calculatedPath.isEmpty()) {
            for (int i = 0; i < calculatedPath.size() - 1; i++) {
                Vec3d p1 = calculatedPath.get(i);
                Vec3d p2 = calculatedPath.get(i + 1);
                
                Box line = new Box(
                    Math.min(p1.x, p2.x), Math.min(p1.y, p2.y), Math.min(p1.z, p2.z),
                    Math.max(p1.x, p2.x) + 0.1, Math.max(p1.y, p2.y) + 0.1, Math.max(p1.z, p2.z) + 0.1
                );
                
                event.renderer.box(line, wallColor.get(), wallColor.get(), ShapeMode.Lines, 0);
            }
            
            // Highlight waypoints
            for (Vec3d waypoint : calculatedPath) {
                Box box = new Box(waypoint.x - 0.2, waypoint.y - 0.2, waypoint.z - 0.2,
                                    waypoint.x + 0.2, waypoint.y + 0.2, waypoint.z + 0.2);
                event.renderer.box(box, phasePointColor.get(), phasePointColor.get(), ShapeMode.Both, 0);
            }
        }
        
        // Render raycast for wall detection
        if (autoPhaseOnCollision.get()) {
            Vec3d lookDir = getLookDirection();
            Vec3d start = mc.player.getEyePos();
            
            for (double i = 0; i <= 3; i += 0.5) {
                Vec3d point = start.add(lookDir.x * i, lookDir.y * i, lookDir.z * i);
                Box pointBox = new Box(point.x - 0.1, point.y - 0.1, point.z - 0.1,
                                        point.x + 0.1, point.y + 0.1, point.z + 0.1);
                event.renderer.box(pointBox, wallColor.get(), wallColor.get(), ShapeMode.Both, 0);
            }
        }
    }

    private static class PathNode {
        BlockPos pos;
        PathNode parent;
        double gCost = Double.MAX_VALUE;
        double hCost = 0;
        double fCost = Double.MAX_VALUE;
        
        PathNode(BlockPos pos) {
            this.pos = pos;
        }
        
        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof PathNode other)) return false;
            return pos.equals(other.pos);
        }
        
        @Override
        public int hashCode() {
            return pos.hashCode();
        }
    }
}
