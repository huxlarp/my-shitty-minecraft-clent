package com.example.addon.commands;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.command.CommandSource;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

public class LookAtCommand extends Command {
    private final List<BlockPos> targets = new ArrayList<>();
    private final List<BlockPos> savedState = new ArrayList<>();
    private int currentIndex = 0;
    private int savedIndex = 0;
    private boolean running = false;
    private boolean registered = false;
    private boolean loopMode = false;
    private int loopCount = 0;
    private String mode = "normal"; // normal, loop, spiral
    private boolean paused = false;
    private static final int MAX_LOOP_COUNT = 1000; // Safety limit

    public LookAtCommand() {
        super("lookat", "Locks your view to coordinates. Modes: normal, loop, or spiral with decreasing squares.");
    }

    @Override
    public void build(LiteralArgumentBuilder<CommandSource> builder) {
        // Normal points command
        builder.then(argument("points", StringArgumentType.greedyString()).executes(context -> {
            if (mc.player == null) return SINGLE_SUCCESS;

            // Stop previous run if active
            stop();
            
            String input = StringArgumentType.getString(context, "points").trim();
            if (input.isEmpty()) {
                error("Usage: .lookat x,z x,z ...");
                error("Example: .lookat 100,200 -300,400 500,-600");
                error("Use .lookat loop <points> for continuous looping");
                error("Use .lookat x <size> [down <step> [max]] for spiral squares");
                error("Use .lookat pause to pause and .lookat resume to resume");
                return SINGLE_SUCCESS;
            }

            mode = "normal";
            loopMode = false;
            paused = false;
            
            // Parse coordinates
            parseCoordinates(input);
            
            if (targets.isEmpty()) {
                error("No valid coordinates provided.");
                return SINGLE_SUCCESS;
            }

            // Register for tick events if not already registered
            if (!registered) {
                MeteorClient.EVENT_BUS.subscribe(this);
                registered = true;
            }
            
            running = true;
            currentIndex = 0;
            loopCount = 0;
            
            info("Started lookat with " + targets.size() + " target(s). Use '.lookat stop' to cancel.");
            info("Use '.lookat pause' to pause at current target.");
            
            return SINGLE_SUCCESS;
        }));
        
        // Loop command for continuous cycling
        builder.then(literal("loop").then(argument("points", StringArgumentType.greedyString()).executes(context -> {
            if (mc.player == null) return SINGLE_SUCCESS;

            // Stop previous run if active
            stop();
            
            String input = StringArgumentType.getString(context, "points").trim();
            if (input.isEmpty()) {
                error("Usage: .lookat loop x,z x,z ...");
                error("Example: .lookat loop 500,500 500,-500");
                return SINGLE_SUCCESS;
            }

            mode = "loop";
            loopMode = true;
            paused = false;
            info("Loop mode enabled - will continuously cycle through targets");

            // Parse coordinates
            parseCoordinates(input);

            if (targets.isEmpty()) {
                error("No valid coordinates provided.");
                return SINGLE_SUCCESS;
            }

            // Register for tick events if not already registered
            if (!registered) {
                MeteorClient.EVENT_BUS.subscribe(this);
                registered = true;
            }
            
            running = true;
            currentIndex = 0;
            loopCount = 0;
            info("Started lookat loop with " + targets.size() + " target(s). Use '.lookat stop' to cancel.");
            info("Use '.lookat pause' to pause at current target.");
            
            return SINGLE_SUCCESS;
        })));
        
        // Spiral square command: .lookat x <size> [down <step> [max]]
        builder.then(literal("x").then(argument("size", IntegerArgumentType.integer())
            .executes(context -> {
                int size = IntegerArgumentType.getInteger(context, "size");
                return startSpiral(size, size, null); // Default step = size (one square only)
            })
            .then(literal("down").then(argument("step", IntegerArgumentType.integer())
                .executes(context -> {
                    int size = IntegerArgumentType.getInteger(context, "size");
                    int step = IntegerArgumentType.getInteger(context, "step");
                    return startSpiral(size, step, null);
                })
                .then(argument("max", IntegerArgumentType.integer())
                    .executes(context -> {
                        int size = IntegerArgumentType.getInteger(context, "size");
                        int step = IntegerArgumentType.getInteger(context, "step");
                        int max = IntegerArgumentType.getInteger(context, "max");
                        return startSpiral(size, step, max);
                    })
                )
            ))));
        
        // Stop command
        builder.then(literal("stop").executes(context -> {
            if (running) {
                stop();
                info("Lookat stopped.");
            } else {
                info("Lookat is not running.");
            }
            return SINGLE_SUCCESS;
        }));
        
        // Pause command
        builder.then(literal("pause").executes(context -> {
            if (!running) {
                error("Lookat is not running.");
                return SINGLE_SUCCESS;
            }
            
            if (paused) {
                info("Lookat is already paused.");
                return SINGLE_SUCCESS;
            }
            
            paused = true;
            saveState();
            info("Lookat paused at target " + (currentIndex + 1) + "/" + targets.size());
            info("Use '.lookat resume' to continue from this point.");
            return SINGLE_SUCCESS;
        }));
        
        // Resume command
        builder.then(literal("resume").executes(context -> {
            if (!running) {
                error("Lookat is not running. Start a new lookat first.");
                return SINGLE_SUCCESS;
            }
            
            if (!paused) {
                info("Lookat is not paused.");
                return SINGLE_SUCCESS;
            }
            
            // Check if we have saved state
            if (savedState.isEmpty()) {
                error("No saved state found. Starting from beginning.");
                currentIndex = 0;
            } else {
                // Restore from saved state
                targets.clear();
                targets.addAll(savedState);
                currentIndex = savedIndex;
                savedState.clear();
            }
            
            paused = false;
            info("Lookat resumed at target " + (currentIndex + 1) + "/" + targets.size());
            return SINGLE_SUCCESS;
        }));
        
        // Status command
        builder.then(literal("status").executes(context -> {
            if (running) {
                if (paused) {
                    info("Lookat is PAUSED in " + mode.toUpperCase() + " mode.");
                    info("Paused at target: " + (currentIndex + 1) + "/" + targets.size());
                } else {
                    info("Lookat is running in " + mode.toUpperCase() + " mode.");
                    info("Current target: " + (currentIndex + 1) + "/" + targets.size());
                }
                
                if (!targets.isEmpty() && currentIndex < targets.size()) {
                    BlockPos target = targets.get(currentIndex);
                    info("Target coordinates: " + target.getX() + ", " + target.getZ());
                }
                if (mode.equals("spiral")) {
                    info("Spiral progress: Loop " + loopCount + " completed.");
                }
            } else {
                info("Lookat is not running.");
            }
            return SINGLE_SUCCESS;
        }));
    }
    
    private void parseCoordinates(String input) {
        targets.clear();
        String[] parts = input.split("\\s+");
        
        for (String part : parts) {
            String[] coords = part.split(",");
            if (coords.length != 2) {
                error("Invalid coordinate format: " + part + ". Use x,z format.");
                continue;
            }

            try {
                int x = Integer.parseInt(coords[0].trim());
                int z = Integer.parseInt(coords[1].trim());
                // Use player's current Y position for vertical alignment
                targets.add(new BlockPos(x, mc.player.getBlockY(), z));
            } catch (NumberFormatException e) {
                error("Invalid number in coordinate: " + part);
            }
        }
    }
    
    private void saveState() {
        savedState.clear();
        savedState.addAll(targets);
        savedIndex = currentIndex;
    }
    
    private int startSpiral(int size, int step, Integer max) {
        if (mc.player == null) return SINGLE_SUCCESS;
        
        // Stop previous run if active
        stop();
        
        // Allow negative size for reverse spiral
        int absSize = Math.abs(size);
        int absStep = Math.abs(step);
        
        if (absSize == 0) {
            error("Size cannot be zero.");
            return SINGLE_SUCCESS;
        }
        
        if (absStep == 0) {
            error("Step cannot be zero.");
            return SINGLE_SUCCESS;
        }
        
        mode = "spiral";
        loopMode = true;
        paused = false;
        
        // Generate spiral squares based on parameters
        int playerY = mc.player.getBlockY();
        targets.clear();
        
        // Calculate direction based on step sign
        boolean increasing = step < 0;
        
        if (increasing) {
            // Increasing squares: from size towards infinity or max
            int start = size;
            int end;
            
            if (max != null) {
                // Use provided max value
                if (size > 0 && max > 0 && max <= size) {
                    error("For increasing squares, max must be greater than size.");
                    return SINGLE_SUCCESS;
                }
                if (size < 0 && max < 0 && max >= size) {
                    error("For increasing squares with negative values, max must be less than size.");
                    return SINGLE_SUCCESS;
                }
                if ((size > 0 && max < 0) || (size < 0 && max > 0)) {
                    error("Size and max must have the same sign for increasing squares.");
                    return SINGLE_SUCCESS;
                }
                end = max;
            } else {
                // No max specified - use a large default value (2000)
                end = size > 0 ? 2000 : -2000;
            }
            
            // Generate increasing squares
            if (size > 0) {
                // Positive increasing: 1000, 1100, 1200, ... up to 2000
                for (int currentSize = start; currentSize <= end; currentSize -= step) { // step is negative
                    addSquarePoints(currentSize, playerY);
                }
            } else {
                // Negative increasing: -1000, -1100, -1200, ... up to -2000
                for (int currentSize = start; currentSize >= end; currentSize += step) { // step is negative
                    addSquarePoints(currentSize, playerY);
                }
            }
            
            // Add final point at the max value
            targets.add(new BlockPos(end, playerY, end));
            
        } else {
            // Decreasing squares: from size down to 0 or max
            int start = size;
            int end = 0;
            
            if (max != null) {
                end = max;
                
                // Validate max for decreasing squares
                if (size > 0 && max >= size) {
                    error("For decreasing squares, max must be less than size.");
                    return SINGLE_SUCCESS;
                }
                if (size < 0 && max <= size) {
                    error("For decreasing squares with negative values, max must be greater than size.");
                    return SINGLE_SUCCESS;
                }
                if ((size > 0 && max < 0) || (size < 0 && max > 0)) {
                    error("Size and max must have the same sign for decreasing squares.");
                    return SINGLE_SUCCESS;
                }
            }
            
            // Generate decreasing squares
            if (size > 0) {
                // Positive decreasing: 1000, 900, 800, ... down to max or 0
                for (int currentSize = start; currentSize >= end; currentSize -= step) {
                    addSquarePoints(currentSize, playerY);
                }
            } else {
                // Negative decreasing: -1000, -900, -800, ... up to max or 0
                for (int currentSize = start; currentSize <= end; currentSize += step) {
                    addSquarePoints(currentSize, playerY);
                }
            }
            
            // Add final point at the end value
            if (end == 0) {
                targets.add(new BlockPos(0, playerY, 0));
            } else {
                targets.add(new BlockPos(end, playerY, end));
            }
        }
        
        if (targets.isEmpty()) {
            error("Failed to generate spiral points.");
            return SINGLE_SUCCESS;
        }

        // Register for tick events if not already registered
        if (!registered) {
            MeteorClient.EVENT_BUS.subscribe(this);
            registered = true;
        }
        
        running = true;
        currentIndex = 0;
        loopCount = 0;
        
        // Build info message
        StringBuilder infoMsg = new StringBuilder();
        infoMsg.append("Started spiral lookat with size ").append(size);
        
        if (max != null) {
            infoMsg.append(", step ").append(step).append(", max ").append(max);
            
            // Calculate number of squares
            int squareCount;
            if (step < 0) { // Increasing
                if (size > 0) {
                    squareCount = (max - size) / (-step) + 1;
                } else {
                    squareCount = (size - max) / (-step) + 1;
                }
            } else { // Decreasing
                if (size > 0) {
                    squareCount = (size - max) / step + 1;
                } else {
                    squareCount = (max - size) / step + 1;
                }
            }
            
            infoMsg.append("\nWill create ").append(squareCount).append(" squares");
            if (size > 0) {
                infoMsg.append(" from ").append(size).append(" to ").append(max);
            } else {
                infoMsg.append(" from ").append(size).append(" to ").append(max);
            }
        } else {
            infoMsg.append(", step ").append(step);
            if (step < 0) {
                infoMsg.append("\nWill create increasing squares from ").append(size).append(" to 2000");
            } else {
                infoMsg.append("\nWill create decreasing squares from ").append(size).append(" to 0");
            }
        }
        
        infoMsg.append("\nTotal points: ").append(targets.size());
        infoMsg.append("\nUse '.lookat stop' to cancel or '.lookat pause' to pause.");
        
        info(infoMsg.toString());
        
        return SINGLE_SUCCESS;
    }
    
    private void addSquarePoints(int size, int y) {
        // Create square points for current size
        // Order: top-right, top-left, bottom-left, bottom-right, back to top-right
        targets.add(new BlockPos(size, y, size));      // Top-right
        targets.add(new BlockPos(-size, y, size));     // Top-left
        targets.add(new BlockPos(-size, y, -size));    // Bottom-left
        targets.add(new BlockPos(size, y, -size));     // Bottom-right
        targets.add(new BlockPos(size, y, size));      // Back to top-right (connects to next square)
    }
    
    @EventHandler(priority = EventPriority.HIGH)
    private void onTick(TickEvent.Post event) {
        if (!running || paused || mc.player == null || mc.world == null) return;
        
        // Safety check - prevent infinite loops from causing issues
        if (loopCount > MAX_LOOP_COUNT && loopMode) {
            warning("Loop limit reached (" + MAX_LOOP_COUNT + " cycles). Stopping for safety.");
            stop();
            return;
        }

        // Check if we have targets
        if (targets.isEmpty()) {
            stop();
            return;
        }

        // Make sure currentIndex is valid
        if (currentIndex >= targets.size()) {
            if (loopMode) {
                // Loop back to the beginning
                currentIndex = 0;
                loopCount++;
                
                if (mode.equals("spiral")) {
                    info("Completed spiral cycle " + loopCount + ". Restarting from beginning.");
                } else {
                    info("Completed loop cycle " + loopCount + ". Restarting from beginning.");
                }
            } else {
                // Normal mode - stop after last target
                stop();
                info("Finished all lookat targets.");
                return;
            }
        }

        BlockPos target = targets.get(currentIndex);
        Vec3d targetVec = new Vec3d(target.getX() + 0.5, target.getY() + 1.0, target.getZ() + 0.5);
        Vec3d eyes = mc.player.getEyePos();

        double dx = targetVec.x - eyes.x;
        double dy = targetVec.y - eyes.y;
        double dz = targetVec.z - eyes.z;
        double horizontalDistance = Math.sqrt(dx * dx + dz * dz);

        // Calculate yaw (horizontal angle)
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        
        // Calculate pitch (vertical angle)
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontalDistance));
        
        // Normalize yaw to [-180, 180]
        yaw = normalizeAngle(yaw);
        
        // Apply the rotation
        mc.player.setYaw(yaw);
        mc.player.setHeadYaw(yaw);
        mc.player.setPitch(pitch);

        // Check if we're close enough to current target (5 blocks radius)
        double distanceSq = mc.player.squaredDistanceTo(targetVec);
        if (distanceSq <= 25.0) { // 5^2 = 25
            // Special message for spiral mode when transitioning between squares
            if (mode.equals("spiral") && currentIndex + 1 < targets.size()) {
                // Check if we're moving to a new square (every 5th point completes a square)
                if (currentIndex % 5 == 4 && currentIndex + 1 < targets.size()) {
                    BlockPos nextTarget = targets.get(currentIndex + 1);
                    int nextSize = Math.max(Math.abs(nextTarget.getX()), Math.abs(nextTarget.getZ()));
                    if (nextSize > 0) {
                        info("Completed " + nextSize + "x" + nextSize + " square. Moving to next square.");
                    } else {
                        info("Reached center (0,0). Restarting spiral.");
                    }
                }
            }
            
            currentIndex++;
            
            // If we've reached the end and we're in loop mode, it will be handled at the top of next tick
        }
    }
    
    private float normalizeAngle(float angle) {
        angle %= 360.0f;
        if (angle > 180.0f) {
            angle -= 360.0f;
        } else if (angle < -180.0f) {
            angle += 360.0f;
        }
        return angle;
    }
    
    private void stop() {
        running = false;
        loopMode = false;
        paused = false;
        mode = "normal";
        targets.clear();
        savedState.clear();
        currentIndex = 0;
        savedIndex = 0;
        loopCount = 0;
        
        // Unsubscribe from events to prevent memory leaks
        if (registered) {
            MeteorClient.EVENT_BUS.unsubscribe(this);
            registered = false;
        }
    }
}