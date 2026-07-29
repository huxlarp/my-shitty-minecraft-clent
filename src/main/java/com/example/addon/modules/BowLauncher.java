package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.item.Items;
import net.minecraft.util.math.Vec3d;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;

public class BowLauncher extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    // ==================== OPERATION MODE ====================
    public enum OperationMode {
        Command("Command - Use .vclip command"),
        Spoof("Spoof - Spoof position packets with jump packet option"),
        Elytra("Elytra - Fly forward with configurable release point");

        private final String title;
        OperationMode(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    private final Setting<OperationMode> operationMode = sgGeneral.add(new EnumSetting.Builder<OperationMode>()
        .name("operation-mode")
        .description("How to perform the teleport")
        .defaultValue(OperationMode.Elytra)
        .build()
    );

    // ==================== VCLIP MODE SETTINGS ====================
    public enum VClipMode {
        Single("Single - One teleport"),
        Double("Double - Teleport up then down");

        private final String title;
        VClipMode(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    private final Setting<VClipMode> vclipMode = sgGeneral.add(new EnumSetting.Builder<VClipMode>()
        .name("vclip-mode")
        .description("Single or double teleport")
        .defaultValue(VClipMode.Double)
        .build()
    );

    private final Setting<Boolean> vclipEnabled = sgGeneral.add(new BoolSetting.Builder()
        .name("vclip-enabled")
        .description("Enable teleport before arrow release")
        .defaultValue(true)
        .build()
    );

    // ==================== COMMAND MODE SETTINGS ====================
    private final Setting<Double> cmdVclipAmount = sgGeneral.add(new DoubleSetting.Builder()
        .name("cmd-vclip-amount")
        .description("How many blocks to teleport up (command mode)")
        .defaultValue(0.5)
        .min(0.1)
        .max(10)
        .sliderRange(0.1, 5)
        .visible(() -> vclipEnabled.get() && vclipMode.get() == VClipMode.Single && operationMode.get() == OperationMode.Command)
        .build()
    );

    private final Setting<Double> cmdVclipUpAmount = sgGeneral.add(new DoubleSetting.Builder()
        .name("cmd-vclip-up-amount")
        .description("How many blocks to teleport up first (command mode)")
        .defaultValue(0.5)
        .min(0.1)
        .max(10)
        .sliderRange(0.1, 5)
        .visible(() -> vclipEnabled.get() && vclipMode.get() == VClipMode.Double && operationMode.get() == OperationMode.Command)
        .build()
    );

    private final Setting<Double> cmdVclipDownAmount = sgGeneral.add(new DoubleSetting.Builder()
        .name("cmd-vclip-down-amount")
        .description("How many blocks to teleport down after shooting (command mode)")
        .defaultValue(0.5)
        .min(0.1)
        .max(10)
        .sliderRange(0.1, 5)
        .visible(() -> vclipEnabled.get() && vclipMode.get() == VClipMode.Double && operationMode.get() == OperationMode.Command)
        .build()
    );

    private final Setting<String> vclipCommand = sgGeneral.add(new StringSetting.Builder()
        .name("vclip-command")
        .description("The VClip command to use (e.g. .vclip, /vclip)")
        .defaultValue(".vclip")
        .visible(() -> operationMode.get() == OperationMode.Command)
        .build()
    );

    // ==================== SPOOF MODE SETTINGS ====================
    private final Setting<Double> spoofUpAmount = sgGeneral.add(new DoubleSetting.Builder()
        .name("spoof-up-amount")
        .description("How many blocks to spoof going up (from current position)")
        .defaultValue(5.0)
        .min(0.1)
        .max(50)
        .sliderRange(1.0, 20)
        .visible(() -> operationMode.get() == OperationMode.Spoof)
        .build()
    );

    private final Setting<Double> spoofDownAmount = sgGeneral.add(new DoubleSetting.Builder()
        .name("spoof-down-amount")
        .description("How many blocks to spoof going down after shooting")
        .defaultValue(5.0)
        .min(0.1)
        .max(50)
        .sliderRange(1.0, 20)
        .visible(() -> operationMode.get() == OperationMode.Spoof && vclipMode.get() == VClipMode.Double)
        .build()
    );

    private final Setting<Boolean> releaseOnWayDown = sgGeneral.add(new BoolSetting.Builder()
        .name("release-on-way-down")
        .description("Release the arrow on the way down")
        .defaultValue(true)
        .visible(() -> operationMode.get() == OperationMode.Spoof && vclipMode.get() == VClipMode.Double)
        .build()
    );

    private final Setting<Integer> spoofTicks = sgGeneral.add(new IntSetting.Builder()
        .name("spoof-ticks")
        .description("Number of ticks to spread the spoof over (0 = instant)")
        .defaultValue(0)
        .min(0)
        .max(10)
        .sliderRange(0, 5)
        .visible(() -> operationMode.get() == OperationMode.Spoof)
        .build()
    );

    // ==================== JUMP PACKET SETTINGS (FOR SPOOF MODE) ====================
    private final Setting<Boolean> useJumpPacket = sgGeneral.add(new BoolSetting.Builder()
        .name("use-jump-packet")
        .description("Send jump packet for extreme speed (uses current position + amount)")
        .defaultValue(true)
        .visible(() -> operationMode.get() == OperationMode.Spoof)
        .build()
    );

    private final Setting<Integer> jumpPacketCount = sgGeneral.add(new IntSetting.Builder()
        .name("jump-packet-count")
        .description("How many jump packets to send (more = faster)")
        .defaultValue(20)
        .min(1)
        .max(100)
        .sliderRange(5, 50)
        .visible(() -> operationMode.get() == OperationMode.Spoof && useJumpPacket.get())
        .build()
    );

    private final Setting<Integer> jumpSpeed = sgGeneral.add(new IntSetting.Builder()
        .name("jump-speed")
        .description("Jump speed in blocks per second (1000+ = extreme)")
        .defaultValue(5000)
        .min(100)
        .max(50000)
        .sliderRange(1000, 20000)
        .visible(() -> operationMode.get() == OperationMode.Spoof && useJumpPacket.get())
        .build()
    );

    private final Setting<Double> releaseVelocity = sgGeneral.add(new DoubleSetting.Builder()
        .name("release-velocity")
        .description("Release arrow when reaching this velocity (blocks/sec)")
        .defaultValue(3000)
        .min(100)
        .max(50000)
        .sliderRange(1000, 20000)
        .visible(() -> operationMode.get() == OperationMode.Spoof && useJumpPacket.get())
        .build()
    );

    private final Setting<Boolean> instantTeleport = sgGeneral.add(new BoolSetting.Builder()
        .name("instant-teleport")
        .description("Teleport instantly to target height")
        .defaultValue(false)
        .visible(() -> operationMode.get() == OperationMode.Spoof && useJumpPacket.get())
        .build()
    );

    private final Setting<Boolean> lookDown = sgGeneral.add(new BoolSetting.Builder()
        .name("look-down")
        .description("Look straight down during jump for maximum speed")
        .defaultValue(true)
        .visible(() -> operationMode.get() == OperationMode.Spoof && useJumpPacket.get())
        .build()
    );

    // ==================== ELYTRA MODE SETTINGS ====================
    private final Setting<Double> elytraForwardAmount = sgGeneral.add(new DoubleSetting.Builder()
        .name("elytra-forward-amount")
        .description("How many blocks to move forward total")
        .defaultValue(1.0)
        .min(0.1)
        .max(10.0)
        .sliderRange(0.5, 2.0)
        .visible(() -> operationMode.get() == OperationMode.Elytra)
        .build()
    );

    private final Setting<Double> elytraReleasePoint = sgGeneral.add(new DoubleSetting.Builder()
        .name("elytra-release-point")
        .description("Release arrow at this point (0 = start, 0.2 = 20% of the way, 1 = end)")
        .defaultValue(0.2)
        .min(0.0)
        .max(1.0)
        .sliderRange(0.0, 1.0)
        .visible(() -> operationMode.get() == OperationMode.Elytra)
        .build()
    );

    private final Setting<Integer> elytraSpeed = sgGeneral.add(new IntSetting.Builder()
        .name("elytra-speed")
        .description("Speed multiplier for elytra flight (higher = faster)")
        .defaultValue(20)
        .min(5)
        .max(100)
        .sliderRange(10, 50)
        .visible(() -> operationMode.get() == OperationMode.Elytra)
        .build()
    );

    private final Setting<Integer> elytraPacketCount = sgGeneral.add(new IntSetting.Builder()
        .name("elytra-packet-count")
        .description("Number of packets to send for the movement")
        .defaultValue(40)
        .min(10)
        .max(200)
        .sliderRange(20, 80)
        .visible(() -> operationMode.get() == OperationMode.Elytra)
        .build()
    );

    private final Setting<Boolean> autoEquipElytra = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-equip-elytra")
        .description("Automatically equip elytra when starting")
        .defaultValue(true)
        .visible(() -> operationMode.get() == OperationMode.Elytra)
        .build()
    );

    private final Setting<Boolean> restoreChestplate = sgGeneral.add(new BoolSetting.Builder()
        .name("restore-chestplate")
        .description("Restore original chestplate after shooting")
        .defaultValue(true)
        .visible(() -> operationMode.get() == OperationMode.Elytra && autoEquipElytra.get())
        .build()
    );

    private final Setting<Boolean> stayInAir = sgGeneral.add(new BoolSetting.Builder()
        .name("stay-in-air")
        .description("Stay in the air after flying forward (don't return to start)")
        .defaultValue(true)
        .visible(() -> operationMode.get() == OperationMode.Elytra)
        .build()
    );

    // ==================== VELOCITY SETTINGS ====================
    private final Setting<Boolean> addVelocity = sgGeneral.add(new BoolSetting.Builder()
        .name("add-velocity")
        .description("Add velocity to the movement for natural feel")
        .defaultValue(true)
        .build()
    );

    private final Setting<Double> velocityStrength = sgGeneral.add(new DoubleSetting.Builder()
        .name("velocity-strength")
        .description("How strong the velocity effect is (0.1-2.0)")
        .defaultValue(0.5)
        .min(0.1)
        .max(2.0)
        .sliderRange(0.2, 1.0)
        .visible(() -> addVelocity.get())
        .build()
    );

    // ==================== COMMON SETTINGS ====================
    private final Setting<Integer> releaseDelay = sgGeneral.add(new IntSetting.Builder()
        .name("release-delay")
        .description("Delay after teleport before releasing arrow (ticks)")
        .defaultValue(1)
        .min(0)
        .max(10)
        .sliderRange(0, 5)
        .build()
    );

    private final Setting<Integer> downDelay = sgGeneral.add(new IntSetting.Builder()
        .name("down-delay")
        .description("Delay after shooting before teleporting down (ticks)")
        .defaultValue(1)
        .min(0)
        .max(10)
        .sliderRange(0, 5)
        .visible(() -> vclipMode.get() == VClipMode.Double && operationMode.get() != OperationMode.Elytra)
        .build()
    );

    private final Setting<Boolean> cancelOriginalPacket = sgGeneral.add(new BoolSetting.Builder()
        .name("cancel-original")
        .description("Cancel the original release packet and send our own")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> spamPreventionTicks = sgGeneral.add(new IntSetting.Builder()
        .name("spam-prevention")
        .description("Minimum ticks between captures")
        .defaultValue(5)
        .min(1)
        .max(20)
        .sliderRange(2, 10)
        .build()
    );

    private final Setting<Boolean> debug = sgGeneral.add(new BoolSetting.Builder()
        .name("debug")
        .description("Show debug messages")
        .defaultValue(false)
        .build()
    );

    // State tracking
    private boolean isBowDrawn = false;
    private int lastCaptureTick = 0;
    private int currentTick = 0;
    
    // Store the captured release packet
    private PlayerActionC2SPacket capturedReleasePacket = null;
    private int releaseTimer = -1;
    private int downTimer = -1;
    
    // Spoof mode state
    private double originalY = 0;
    private double targetY = 0;
    private double currentSpoofY = 0;
    private boolean isSpoofing = false;
    private boolean hasReleasedArrow = false;
    private int spoofProgress = 0;
    private int totalSpoofTicks = 0;
    private boolean isGoingDown = false;
    
    // Jump packet state
    private double currentVelocity = 0;
    
    // Elytra mode state
    private Vec3d originalPos = null;
    private Vec3d targetPos = null;
    private Vec3d releasePos = null;
    private boolean isElytraFlying = false;
    private int elytraProgress = 0;
    private int totalElytraPackets = 0;
    private boolean hasReachedReleasePoint = false;
    private ItemStack originalChestplate = null;
    private int elytraSlot = -1;
    private boolean hasReachedTarget = false;

    public BowLauncher() {
        super(AddonTemplate.MOVEMENT, "bow-launcher", "Elytra flight with configurable arrow release point");
    }

    @Override
    public void onActivate() {
        resetState();
        if (debug.get()) {
            info("BowLauncher activated - Mode: " + operationMode.get());
        }
    }

    private void resetState() {
        capturedReleasePacket = null;
        releaseTimer = -1;
        downTimer = -1;
        isBowDrawn = false;
        lastCaptureTick = 0;
        currentTick = 0;
        originalY = 0;
        targetY = 0;
        currentSpoofY = 0;
        isSpoofing = false;
        hasReleasedArrow = false;
        spoofProgress = 0;
        totalSpoofTicks = 0;
        isGoingDown = false;
        currentVelocity = 0;
        
        // Elytra state reset
        originalPos = null;
        targetPos = null;
        releasePos = null;
        isElytraFlying = false;
        elytraProgress = 0;
        totalElytraPackets = 0;
        hasReachedReleasePoint = false;
        hasReachedTarget = false;
    }

    @Override
    public void onDeactivate() {
        // Stop spoofing and restore position
        if (isSpoofing && mc.player != null) {
            mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                mc.player.getX(), originalY, mc.player.getZ(), mc.player.isOnGround(), mc.player.isOnGround()
            ));
        }

        if (mc.player != null) {
            mc.player.setVelocity(0, 0, 0);
            if (mc.player.isUsingItem()) {
                mc.player.stopUsingItem();
            }
        }

        // Disabling should drop any delayed release instead of firing it after toggle-off.
        capturedReleasePacket = null;

        // Restore original chestplate
        restoreChestplate();
        
        resetState();
    }

    private void restoreChestplate() {
        if (mc.player == null || originalChestplate == null || !restoreChestplate.get()) return;
        
        mc.player.equipStack(EquipmentSlot.CHEST, originalChestplate);
        originalChestplate = null;
        
        if (debug.get()) {
            info("Restored original chestplate");
        }
    }

    private void equipElytra() {
        if (mc.player == null) return;
        
        // Save current chestplate
        originalChestplate = mc.player.getEquippedStack(EquipmentSlot.CHEST).copy();
        
        // Find elytra in inventory
        elytraSlot = -1;
        for (int i = 0; i < mc.player.getInventory().size(); i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.getItem() == Items.ELYTRA) {
                elytraSlot = i;
                break;
            }
        }
        
        if (elytraSlot != -1) {
            ItemStack elytraStack = mc.player.getInventory().getStack(elytraSlot).copy();
            mc.player.equipStack(EquipmentSlot.CHEST, elytraStack);
            mc.player.getInventory().setStack(elytraSlot, ItemStack.EMPTY);
            
            if (debug.get()) {
                info("Equipped elytra from slot " + elytraSlot);
            }
        } else {
            if (debug.get()) {
                info("No elytra found in inventory");
            }
        }
    }

    private void enableElytra() {
        if (mc.player == null) return;
        
        mc.player.networkHandler.sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));;
        
        if (debug.get()) {
            info("Elytra enabled");
        }
    }

    private void sendVClipCommand(double amount) {
        String command = vclipCommand.get() + " " + amount;
        ChatUtils.sendPlayerMsg(command);
        if (debug.get()) {
            info("Sent command: " + command);
        }
    }

    private double easeInOut(double t) {
        return t < 0.5 ? 2 * t * t : 1 - Math.pow(-2 * t + 2, 2) / 2;
    }

    private void sendPositionPacket(double y) {
        if (mc.player == null) return;
        
        if (addVelocity.get()) {
            double velocity = (y - currentSpoofY) * 20 * velocityStrength.get();
            currentVelocity = Math.abs(velocity);
            
            if (debug.get() && currentVelocity > 0) {
                info("Velocity: " + (int)currentVelocity + " blocks/sec");
            }
            
            mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                mc.player.getX(), y, mc.player.getZ(), mc.player.isOnGround(), mc.player.isOnGround()
            ));
            
            mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                mc.player.getYaw(), mc.player.getPitch(), mc.player.isOnGround(), mc.player.isOnGround()
            ));
            
            currentSpoofY = y;
        } else {
            mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                mc.player.getX(), y, mc.player.getZ(), mc.player.isOnGround(), mc.player.isOnGround()
            ));
            currentSpoofY = y;
        }
    }

    private void sendJumpPacket(double targetY) {
        if (mc.player == null) return;
        
        double startY = mc.player.getY();
        double jumpAmount = targetY - startY;
        int packetCount = jumpPacketCount.get();
        
        if (instantTeleport.get()) {
            mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                mc.player.getX(), targetY, mc.player.getZ(), false, false
            ));
            
            if (lookDown.get()) {
                mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                    mc.player.getYaw(), -90.0f, false, false
                ));
            }
            
            currentVelocity = jumpSpeed.get() * 2;
            currentSpoofY = targetY;
            
            if (debug.get()) {
                info(String.format("INSTANT JUMP: from %.2f to %.2f (%.2f blocks)",
                    startY, targetY, jumpAmount));
            }
        } else {
            for (int i = 0; i < packetCount; i++) {
                double progress = (double) (i + 1) / packetCount;
                double currentY = startY + (jumpAmount * progress);
                
                mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                    mc.player.getX(), currentY, mc.player.getZ(), false, false
                ));
                
                if (lookDown.get() && i % 3 == 0) {
                    mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                        mc.player.getYaw(), -90.0f, false, false
                    ));
                }
            }
            
            currentVelocity = jumpSpeed.get();
            currentSpoofY = targetY;
            
            if (debug.get()) {
                info(String.format("PROGRESSIVE JUMP: from %.2f to %.2f (%.2f blocks) with %d packets",
                    startY, targetY, jumpAmount, packetCount));
            }
        }
        


    }

    private void sendElytraPacket(Vec3d pos) {
        if (mc.player == null) return;
        
        // Send position packet
        mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
            pos.x, pos.y, pos.z,
            false, false
        ));
        
        // Send look packet - keep looking forward
        mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
            mc.player.getYaw(), mc.player.getPitch(),
            false, false
        ));
        
        if (debug.get() && elytraProgress % 10 == 0) {
            info("Elytra position: (" + String.format("%.2f", pos.x) + ", " + 
                 String.format("%.2f", pos.y) + ", " + String.format("%.2f", pos.z) + 
                 ") - Progress: " + String.format("%.1f", (double) elytraProgress / totalElytraPackets * 100) + " percent");
        }
    }

    private void startElytraFlight() {
        if (mc.player == null) return;
        
        originalPos = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        
        // Calculate forward direction based on player's look direction (ignore pitch for horizontal movement)
        float yaw = mc.player.getYaw();
        
        double rad = Math.toRadians(yaw);
        double x = -Math.sin(rad) * elytraForwardAmount.get();
        double z = Math.cos(rad) * elytraForwardAmount.get();
        
        targetPos = new Vec3d(
            originalPos.x + x,
            originalPos.y, // Keep same Y level
            originalPos.z + z
        );
        
        // Calculate release position based on percentage
        releasePos = new Vec3d(
            originalPos.x + x * elytraReleasePoint.get(),
            originalPos.y,
            originalPos.z + z * elytraReleasePoint.get()
        );
        
        isElytraFlying = true;
        elytraProgress = 0;
        totalElytraPackets = elytraPacketCount.get();
        hasReachedReleasePoint = false;
        hasReachedTarget = false;
        
        // Enable elytra flight
        enableElytra();
        
        if (debug.get()) {
            info("Starting elytra flight: from (" + String.format("%.2f", originalPos.x) + ", " + 
                 String.format("%.2f", originalPos.y) + ", " + String.format("%.2f", originalPos.z) + 
                 ") to (" + String.format("%.2f", targetPos.x) + ", " + 
                 String.format("%.2f", targetPos.y) + ", " + String.format("%.2f", targetPos.z) + ")");
            info("Release point at " + String.format("%.1f", elytraReleasePoint.get() * 100) + 
                 " percent: (" + String.format("%.2f", releasePos.x) + ", " + 
                 String.format("%.2f", releasePos.y) + ", " + String.format("%.2f", releasePos.z) + ")");
            info("Distance: " + String.format("%.2f", originalPos.distanceTo(targetPos)) + " blocks");
        }
    }

    private void updateElytra() {
        if (!isElytraFlying || mc.player == null || targetPos == null || originalPos == null) {
            return;
        }
        
        elytraProgress++;
        
        if (elytraProgress <= totalElytraPackets && !hasReachedTarget) {
            // Calculate current position with easing
            double progress = (double) elytraProgress / totalElytraPackets;
            double eased = easeInOut(progress);
            
            Vec3d currentPos = new Vec3d(
                originalPos.x + (targetPos.x - originalPos.x) * eased,
                originalPos.y + (targetPos.y - originalPos.y) * eased,
                originalPos.z + (targetPos.z - originalPos.z) * eased
            );
            
            sendElytraPacket(currentPos);
            
            // Calculate velocity
            if (elytraProgress > 1) {
                double distancePerTick = originalPos.distanceTo(currentPos) / elytraProgress;
                currentVelocity = distancePerTick * 20 * (elytraSpeed.get() / 10.0);
            }
            
            // Check if we've reached or passed the release point
            if (!hasReachedReleasePoint && capturedReleasePacket != null && !hasReleasedArrow) {
                // Calculate progress along the path
                double traveledX = currentPos.x - originalPos.x;
                double traveledZ = currentPos.z - originalPos.z;
                double targetX = targetPos.x - originalPos.x;
                double targetZ = targetPos.z - originalPos.z;
                
                double pathProgress;
                if (Math.abs(targetX) > 0.01 || Math.abs(targetZ) > 0.01) {
                    double traveledDist = Math.sqrt(traveledX * traveledX + traveledZ * traveledZ);
                    double totalDist = Math.sqrt(targetX * targetX + targetZ * targetZ);
                    pathProgress = traveledDist / totalDist;
                } else {
                    pathProgress = eased;
                }
                
                // If we've reached or passed the release point percentage
                if (pathProgress >= elytraReleasePoint.get()) {
                    releaseArrow();
                    hasReachedReleasePoint = true;
                    
                    if (debug.get()) {
                        info("Released arrow at " + String.format("%.1f", pathProgress * 100) + " percent of the path");
                    }
                }
            }
        }
        
        if (elytraProgress >= totalElytraPackets && !hasReachedTarget) {
            hasReachedTarget = true;
            
            // We've reached the target
            if (capturedReleasePacket != null && !hasReleasedArrow) {
                releaseArrow();
            }
            
            if (debug.get()) {
                info("Reached target position - staying in air");
            }
            
            // If we don't want to stay in air, return to original position
            if (!stayInAir.get()) {
                downTimer = downDelay.get();
            }
        }
    }

    private void returnToOriginalPos() {
        if (mc.player == null || originalPos == null) return;
        
        if (debug.get()) {
            info("Returning to original position");
        }
        
        // Send packets to return to original position
        for (int i = 0; i < 5; i++) {
            mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                originalPos.x, originalPos.y, originalPos.z,
                mc.player.isOnGround(), mc.player.isOnGround()
            ));
        }
        
        isElytraFlying = false;
        originalPos = null;
        targetPos = null;
        releasePos = null;
    }

    private void startSpoof(double yOffset, boolean goingDown) {
        if (mc.player == null) return;
        
        double startY = mc.player.getY();
        double newTargetY = startY + yOffset;
        
        if (debug.get()) {
            info("Starting spoof: Current Y=" + String.format("%.2f", startY) + 
                 ", Target Y=" + String.format("%.2f", newTargetY) + 
                 ", Offset=" + String.format("%.2f", yOffset) + 
                 ", GoingDown=" + goingDown);
        }
        
        if (!isSpoofing) {
            originalY = startY;
            isSpoofing = true;
            spoofProgress = 0;
            isGoingDown = goingDown;
        }
        
        targetY = newTargetY;
        currentSpoofY = startY;
        
        if (useJumpPacket.get()) {
            sendJumpPacket(targetY);
            if (!goingDown) {
            }
        } else {
            if (spoofTicks.get() <= 0) {
                currentSpoofY = targetY;
                sendPositionPacket(currentSpoofY);
                if (!goingDown) {
                }
            } else {
                totalSpoofTicks = spoofTicks.get();
            }
        }
    }

    private void updateSpoof() {
        if (!isSpoofing || mc.player == null) return;
        
        if (useJumpPacket.get()) {
            if (currentVelocity >= releaseVelocity.get() && capturedReleasePacket != null && !hasReleasedArrow) {
                releaseArrow();
            }
            return;
        }
        
        if (totalSpoofTicks == 0) return;
        
        spoofProgress++;
        
        if (spoofProgress <= totalSpoofTicks) {
            double progress = (double) spoofProgress / totalSpoofTicks;
            double eased = easeInOut(progress);
            double newY = originalY + (targetY - originalY) * eased;
            sendPositionPacket(newY);
            
            if (spoofProgress >= totalSpoofTicks && !isGoingDown) {
            }
        }
    }

    private void releaseArrow() {
        if (capturedReleasePacket == null || mc.player == null) return;
        
        mc.player.networkHandler.sendPacket(capturedReleasePacket);
        hasReleasedArrow = true;
        
        if (debug.get()) {
            info("Released arrow at velocity " + (int)currentVelocity + " blocks/sec");
        }
        
        // Set timer to go down/return only if not staying in air
        if (operationMode.get() == OperationMode.Elytra) {
            if (!stayInAir.get()) {
                downTimer = downDelay.get();
            }
        } else if (vclipMode.get() == VClipMode.Double) {
            downTimer = downDelay.get();
        }
    }

    @EventHandler
    private void onPacketSend(PacketEvent.Send event) {
        if (!isActive()) return;
        if (mc.player == null) return;

        // Track when player starts drawing the bow
        if (event.packet instanceof PlayerInteractItemC2SPacket) {
            PlayerInteractItemC2SPacket packet = (PlayerInteractItemC2SPacket) event.packet;
            
            if (packet.getHand() == Hand.MAIN_HAND && mc.player.getMainHandStack().getItem() instanceof net.minecraft.item.BowItem) {
                isBowDrawn = true;
                
                // For Elytra mode, equip elytra when starting to draw
                if (operationMode.get() == OperationMode.Elytra && autoEquipElytra.get()) {
                    equipElytra();
                }
                
                if (debug.get()) {
                    info("Started drawing bow");
                }
            } else if (packet.getHand() == Hand.OFF_HAND && mc.player.getOffHandStack().getItem() instanceof net.minecraft.item.BowItem) {
                isBowDrawn = true;
                
                // For Elytra mode, equip elytra when starting to draw
                if (operationMode.get() == OperationMode.Elytra && autoEquipElytra.get()) {
                    equipElytra();
                }
                
                if (debug.get()) {
                    info("Started drawing bow (offhand)");
                }
            }
        }

        // THIS IS THE RELEASE PACKET WE WANT TO HOLD!
        if (event.packet instanceof PlayerActionC2SPacket) {
            PlayerActionC2SPacket packet = (PlayerActionC2SPacket) event.packet;
            
            if (packet.getAction() == PlayerActionC2SPacket.Action.RELEASE_USE_ITEM) {
                if (isBowDrawn) {
                    if (currentTick - lastCaptureTick < spamPreventionTicks.get()) {
                        if (debug.get()) {
                            info("Ignoring release due to spam prevention");
                        }
                        return;
                    }

                    if (debug.get()) {
                        info("Captured RELEASE_USE_ITEM PACKET");
                        info("Current position: X=" + String.format("%.2f", mc.player.getX()) + 
                             " Y=" + String.format("%.2f", mc.player.getY()) + 
                             " Z=" + String.format("%.2f", mc.player.getZ()));
                    }

                    if (cancelOriginalPacket.get()) {
                        event.cancel();
                    }
                    
                    capturedReleasePacket = packet;
                    lastCaptureTick = currentTick;
                    hasReleasedArrow = false;
                    
                    if (vclipEnabled.get()) {
                        if (operationMode.get() == OperationMode.Command) {
                            if (vclipMode.get() == VClipMode.Single) {
                                sendVClipCommand(cmdVclipAmount.get());
                                releaseTimer = releaseDelay.get();
                            } else {
                                sendVClipCommand(cmdVclipUpAmount.get());
                                releaseTimer = releaseDelay.get();
                            }
                        } else if (operationMode.get() == OperationMode.Spoof) {
                            if (vclipMode.get() == VClipMode.Single) {
                                startSpoof(spoofUpAmount.get(), false);
                                releaseTimer = releaseDelay.get();
                                
                                if (debug.get()) {
                                    info("Single mode: Spoofing up " + String.format("%.2f", spoofUpAmount.get()) + 
                                         " blocks from current position");
                                }
                            } else {
                                startSpoof(spoofUpAmount.get(), false);
                                
                                if (debug.get()) {
                                    info("Double mode: Spoofing up " + String.format("%.2f", spoofUpAmount.get()) + 
                                         " blocks from current position");
                                }
                                
                                if (releaseOnWayDown.get()) {
                                    releaseTimer = releaseDelay.get();
                                } else {
                                    releaseTimer = 0;
                                }
                            }
                        } else if (operationMode.get() == OperationMode.Elytra) {
                            // ELYTRA MODE
                            startElytraFlight();
                            
                            // Simple string concatenation - NO PERCENT SIGN IN STRING
                            info("Flying forward " + String.format("%.2f", elytraForwardAmount.get()) + 
                                 " blocks, releasing at " + String.format("%.1f", elytraReleasePoint.get() * 100) + 
                                 " percent");
                        }
                    }
                    
                    isBowDrawn = false;
                }
            }
        }
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (!isActive()) return;
        if (mc.player == null) return;

        currentTick++;

        if (operationMode.get() == OperationMode.Elytra) {
            updateElytra();
        } else {
            updateSpoof();
        }

        if (!mc.player.isUsingItem()) {
            isBowDrawn = false;
        }

        if (releaseTimer > 0) {
            releaseTimer--;
        }
        
        if (releaseTimer == 0 && capturedReleasePacket != null && !hasReleasedArrow) {
            releaseArrow();
            releaseTimer = -1;
        }
        
        if (downTimer > 0) {
            downTimer--;
        }
        
        if (downTimer == 0) {
            if (operationMode.get() == OperationMode.Command) {
                sendVClipCommand(-cmdVclipDownAmount.get());
                if (debug.get()) {
                    info("VCLIPPED DOWN");
                }
            } else if (operationMode.get() == OperationMode.Spoof) {
                if (vclipMode.get() == VClipMode.Double) {
                    if (releaseOnWayDown.get()) {
                        startSpoof(0, true);
                        if (debug.get()) {
                            info("SPOOFED BACK TO ORIGINAL");
                        }
                    } else {
                        startSpoof(-spoofDownAmount.get(), true);
                        if (debug.get()) {
                            info("SPOOFED DOWN " + String.format("%.2f", spoofDownAmount.get()) + " blocks");
                        }
                    }
                }
            } else if (operationMode.get() == OperationMode.Elytra) {
                returnToOriginalPos();
                if (debug.get()) {
                    info("RETURNED TO ORIGINAL POSITION");
                }
                
                // Restore original chestplate after returning
                restoreChestplate();
            }
            downTimer = -1;
            capturedReleasePacket = null;
        }

        if (useJumpPacket.get() && currentVelocity >= releaseVelocity.get() && 
            capturedReleasePacket != null && !hasReleasedArrow) {
            releaseArrow();
        }
    }
}
