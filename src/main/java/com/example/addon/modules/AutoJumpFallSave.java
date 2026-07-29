package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.util.math.BlockPos;

public class AutoJumpFallSave extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    
    private final Setting<Double> jumpHeight = sgGeneral.add(new DoubleSetting.Builder()
        .name("jump-height")
        .description("How many blocks above ground to jump (e.g., 3 = jump when 3 blocks above ground).")
        .defaultValue(3.0)
        .min(0.5)
        .max(10.0)
        .build()
    );
    
    private final Setting<Boolean> onlyIfFalling = sgGeneral.add(new BoolSetting.Builder()
        .name("only-if-falling")
        .description("Only jump if you're falling from a height.")
        .defaultValue(true)
        .build()
    );
    
    private final Setting<Double> minFallHeight = sgGeneral.add(new DoubleSetting.Builder()
        .name("min-fall-height")
        .description("Minimum fall distance required to trigger the jump.")
        .defaultValue(3.0)
        .min(1.0)
        .max(20.0)
        .visible(() -> onlyIfFalling.get())
        .build()
    );
    
    private final Setting<Boolean> autoDisable = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-disable")
        .description("Automatically disable module after saving you from a fall.")
        .defaultValue(false)
        .build()
    );
    
    private boolean hasJumped = false;
    private double fallStartY = 0;
    private boolean wasFalling = false;
    
    public AutoJumpFallSave() {
        super(AddonTemplate.MOVEMENT, "auto-jump-fall-save", "Automatically jumps when X blocks above ground while falling.");
    }
    
    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;
        
        // Check if player is falling (velocity Y is negative)
        boolean isFalling = mc.player.getVelocity().y < 0;
        
        // Track fall start height
        if (onlyIfFalling.get()) {
            if (isFalling && !wasFalling) {
                // Just started falling
                fallStartY = mc.player.getY();
                hasJumped = false;
            } else if (!isFalling) {
                // Not falling, reset
                fallStartY = 0;
                hasJumped = false;
            }
            wasFalling = isFalling;
        }
        
        // Run 3 checks per tick = 60 checks per second
        for (int i = 0; i < 3; i++) {
            checkAndJump();
        }
    }
    
    private void checkAndJump() {
        if (mc.player == null || mc.world == null) return;
        if (hasJumped) return; // Only jump once per fall
        
        // Check if player is falling
        boolean isFalling = mc.player.getVelocity().y < 0;
        
        if (isFalling) {
            // Calculate distance to ground
            double distanceToGround = getDistanceToGround();
            
            // Check if we should jump
            boolean shouldJump = false;
            
            if (onlyIfFalling.get()) {
                // Calculate total fall distance
                double fallDistance = fallStartY - mc.player.getY();
                
                // Only jump if falling from sufficient height
                if (fallDistance >= minFallHeight.get() && distanceToGround <= jumpHeight.get() && distanceToGround > 0) {
                    shouldJump = true;
                }
            } else {
                // Jump at specified height regardless of fall distance
                if (distanceToGround <= jumpHeight.get() && distanceToGround > 0) {
                    shouldJump = true;
                }
            }
            
            if (shouldJump) {
                performJump();
            }
        }
    }
    
    private double getDistanceToGround() {
        double playerY = mc.player.getY();
        int groundY = findGroundLevel((int) Math.floor(playerY - 0.5));
        
        if (groundY != -1) {
            // Return distance from player's feet to the block above ground
            return playerY - (groundY + 1);
        }
        
        return Double.MAX_VALUE;
    }
    
    private int findGroundLevel(int startY) {
        if (mc.player == null || mc.world == null) return -1;
        
        // Search downward for first non-air block
        for (int y = startY; y > startY - 30; y--) {
            BlockPos checkPos = new BlockPos((int) mc.player.getX(), y, (int) mc.player.getZ());
            if (!mc.world.getBlockState(checkPos).isAir()) {
                return y;
            }
        }
        return -1;
    }
    
    private void performJump() {
        if (mc.player == null) return;
        if (mc.player.isOnGround()) return; // Don't jump if on ground
        
        // Execute the jump
        mc.player.jump();
        hasJumped = true;
        
        // Optional: Send a message to chat
        if (autoDisable.get()) {
            if (isActive()) toggle();
        }
    }
    
    @Override
    public void onActivate() {
        hasJumped = false;
        fallStartY = 0;
        wasFalling = false;
        super.onActivate();
    }
    
    @Override
    public void onDeactivate() {
        hasJumped = false;
        super.onDeactivate();
    }
}
