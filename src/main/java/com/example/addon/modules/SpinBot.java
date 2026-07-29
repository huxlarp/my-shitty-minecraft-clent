package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import java.util.Random;
import java.util.ArrayDeque;
import java.util.Queue;

public class SpinBot extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgSpin = settings.createGroup("Spin Settings");
    private final SettingGroup sgBow = settings.createGroup("Bow Compatibility");
    private final SettingGroup sgBypass = settings.createGroup("Anti-Cheat Bypass");

    // ==================== GENERAL SETTINGS ====================
    private final Setting<Boolean> spinEnabled = sgGeneral.add(new BoolSetting.Builder()
        .name("spin-enabled")
        .description("Enable head spinning")
        .defaultValue(true)
        .build()
    );

    private final Setting<Mode> spinMode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("spin-mode")
        .description("How to spin the head")
        .defaultValue(Mode.CSGO)
        .build()
    );

    private final Setting<Integer> spinSpeed = sgGeneral.add(new IntSetting.Builder()
        .name("spin-speed")
        .description("Speed of spinning (degrees per tick)")
        .defaultValue(15)
        .min(1)
        .max(90)
        .sliderRange(5, 45)
        .visible(() -> spinMode.get() == Mode.Constant || spinMode.get() == Mode.CSGO)
        .build()
    );

    private final Setting<Boolean> spinPitch = sgGeneral.add(new BoolSetting.Builder()
        .name("spin-pitch")
        .description("Also spin the pitch (up/down)")
        .defaultValue(false)
        .build()
    );

    private final Setting<Integer> pitchRange = sgGeneral.add(new IntSetting.Builder()
        .name("pitch-range")
        .description("Range of pitch movement (0-90)")
        .defaultValue(20)
        .min(5)
        .max(90)
        .sliderRange(10, 45)
        .visible(() -> spinPitch.get())
        .build()
    );

    // ==================== SPIN MODE SETTINGS ====================
    public enum Mode {
        CSGO("CSGO - Constant spin"),
        Random("Random - Random movements"),
        Constant("Constant - Smooth rotation"),
        Jitter("Jitter - Quick back and forth"),
        Wave("Wave - Sine wave motion");

        private final String title;
        Mode(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    private final Setting<Integer> randomChangeInterval = sgSpin.add(new IntSetting.Builder()
        .name("random-change-interval")
        .description("How often to change random direction (ticks)")
        .defaultValue(15)
        .min(5)
        .max(50)
        .sliderRange(10, 30)
        .visible(() -> spinMode.get() == Mode.Random)
        .build()
    );

    private final Setting<Integer> jitterIntensity = sgSpin.add(new IntSetting.Builder()
        .name("jitter-intensity")
        .description("How intense the jitter is (degrees)")
        .defaultValue(20)
        .min(5)
        .max(90)
        .sliderRange(10, 45)
        .visible(() -> spinMode.get() == Mode.Jitter)
        .build()
    );

    private final Setting<Integer> waveSpeed = sgSpin.add(new IntSetting.Builder()
        .name("wave-speed")
        .description("Speed of wave motion")
        .defaultValue(3)
        .min(1)
        .max(10)
        .sliderRange(1, 5)
        .visible(() -> spinMode.get() == Mode.Wave)
        .build()
    );

    private final Setting<Integer> waveAmplitude = sgSpin.add(new IntSetting.Builder()
        .name("wave-amplitude")
        .description("Amplitude of wave motion (degrees)")
        .defaultValue(60)
        .min(10)
        .max(180)
        .sliderRange(20, 90)
        .visible(() -> spinMode.get() == Mode.Wave)
        .build()
    );

    // ==================== BOW COMPATIBILITY SETTINGS ====================
    private final Setting<Boolean> bowCompatibility = sgBow.add(new BoolSetting.Builder()
        .name("bow-compatibility")
        .description("Allow normal bow shooting while spinning")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> pauseOnBowDraw = sgBow.add(new BoolSetting.Builder()
        .name("pause-on-bow-draw")
        .description("Pause spinning when drawing bow")
        .defaultValue(true)
        .visible(() -> bowCompatibility.get())
        .build()
    );

    private final Setting<Integer> bowDrawTimeout = sgBow.add(new IntSetting.Builder()
        .name("bow-draw-timeout")
        .description("Max ticks to wait for bow draw")
        .defaultValue(30)
        .min(10)
        .max(100)
        .sliderRange(15, 50)
        .visible(() -> bowCompatibility.get() && pauseOnBowDraw.get())
        .build()
    );

    // ==================== ANTI-CHEAT BYPASS SETTINGS ====================
    private final Setting<BypassMode> bypassMode = sgBypass.add(new EnumSetting.Builder<BypassMode>()
        .name("bypass-mode")
        .description("How to bypass anti-cheat")
        .defaultValue(BypassMode.Smooth)
        .build()
    );

    public enum BypassMode {
        Smooth("Smooth - Gradual rotation changes"),
        Incremental("Incremental - Small step changes"),
        Adaptive("Adaptive - Adjusts based on server response"),
        Legit("Legit - Looks more natural");
        
        private final String title;
        BypassMode(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    private final Setting<Integer> maxRotationChange = sgBypass.add(new IntSetting.Builder()
        .name("max-rotation-change")
        .description("Maximum rotation change per packet (degrees)")
        .defaultValue(15)
        .min(5)
        .max(45)
        .sliderRange(10, 30)
        .build()
    );

    private final Setting<Boolean> sendPositionPackets = sgBypass.add(new BoolSetting.Builder()
        .name("send-position-packets")
        .description("Send position with rotation (more legit)")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> packetDelay = sgBypass.add(new IntSetting.Builder()
        .name("packet-delay")
        .description("Delay between spin packets (ticks)")
        .defaultValue(1)
        .min(1)
        .max(5)
        .sliderRange(1, 3)
        .build()
    );

    private final Setting<Boolean> interpRotation = sgBypass.add(new BoolSetting.Builder()
        .name("interpolate-rotation")
        .description("Interpolate between rotations smoothly")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> interpSteps = sgBypass.add(new IntSetting.Builder()
        .name("interpolation-steps")
        .description("Number of steps for interpolation")
        .defaultValue(3)
        .min(1)
        .max(10)
        .sliderRange(2, 5)
        .visible(() -> interpRotation.get())
        .build()
    );

    private final Setting<Boolean> debug = sgGeneral.add(new BoolSetting.Builder()
        .name("debug")
        .description("Show debug messages")
        .defaultValue(false)
        .build()
    );

    // ==================== STATE TRACKING ====================
    private Random random = new Random();
    
    // Rotation state
    private float targetYaw = 0;
    private float targetPitch = 0;
    private float currentYaw = 0;
    private float currentPitch = 0;
    private float clientYaw = 0;
    private float clientPitch = 0;
    private int spinTick = 0;
    private float wavePhase = 0;
    private float jitterOffset = 0;
    
    // Bow state
    private boolean isDrawingBow = false;
    private int bowDrawTicks = 0;
    private float savedYaw = 0;
    private float savedPitch = 0;
    
    // Bypass state
    private boolean isSendingPacket = false;
    private int packetCounter = 0;
    private Queue<float[]> rotationQueue = new ArrayDeque<>();
    private float lastSentYaw = 0;
    private float lastSentPitch = 0;
    private int rubberbandCount = 0;
    private int adaptiveSpeed = 15;

    public SpinBot() {
        super(AddonTemplate.COMBAT, "spin-bot", "Advanced spinbot with anti-cheat bypass");
    }

    @Override
    public void onActivate() {
        resetState();
        
        if (mc.player != null) {
            clientYaw = mc.player.getYaw();
            clientPitch = mc.player.getPitch();
            currentYaw = clientYaw;
            currentPitch = clientPitch;
            targetYaw = clientYaw;
            targetPitch = clientPitch;
            lastSentYaw = clientYaw;
            lastSentPitch = clientPitch;
            savedYaw = clientYaw;
            savedPitch = clientPitch;
        }
        
        if (debug.get()) {
            info("SpinBot activated - Mode: " + spinMode.get() + ", Bypass: " + bypassMode.get());
        }
    }

    private void resetState() {
        spinTick = 0;
        wavePhase = 0;
        jitterOffset = 0;
        isDrawingBow = false;
        bowDrawTicks = 0;
        isSendingPacket = false;
        packetCounter = 0;
        rotationQueue.clear();
        rubberbandCount = 0;
        adaptiveSpeed = 15;
    }

    @Override
    public void onDeactivate() {
        resetState();

        if (mc.player != null && mc.player.networkHandler != null) {
            mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                mc.player.getYaw(),
                mc.player.getPitch(),
                mc.player.isOnGround(),
                mc.player.horizontalCollision
            ));
        }
    }

    // ==================== ROTATION CALCULATION ====================
    private void updateTargetRotation() {
        if (!spinEnabled.get() || (isDrawingBow && pauseOnBowDraw.get())) {
            targetYaw = savedYaw;
            targetPitch = savedPitch;
            return;
        }

        switch (spinMode.get()) {
            case CSGO:
                // Constant rotation
                targetYaw += spinSpeed.get();
                if (targetYaw >= 360) targetYaw -= 360;
                if (targetYaw < 0) targetYaw += 360;
                
                if (spinPitch.get()) {
                    targetPitch = (float) (Math.sin(Math.toRadians(targetYaw * 2)) * pitchRange.get());
                }
                break;
                
            case Constant:
                targetYaw += spinSpeed.get();
                if (targetYaw >= 360) targetYaw -= 360;
                break;
                
            case Random:
                if (spinTick % randomChangeInterval.get() == 0) {
                    targetYaw = random.nextInt(360);
                    if (spinPitch.get()) {
                        targetPitch = random.nextInt(pitchRange.get() * 2) - pitchRange.get();
                    }
                }
                break;
                
            case Jitter:
                if (spinTick % 2 == 0) {
                    jitterOffset = (random.nextFloat() - 0.5f) * jitterIntensity.get() * 2;
                }
                targetYaw = clientYaw + jitterOffset;
                if (targetYaw < 0) targetYaw += 360;
                if (targetYaw >= 360) targetYaw -= 360;
                break;
                
            case Wave:
                wavePhase += waveSpeed.get() * 0.1f;
                if (wavePhase > 360) wavePhase -= 360;
                float waveOffset = (float) (Math.sin(Math.toRadians(wavePhase)) * waveAmplitude.get());
                targetYaw = clientYaw + waveOffset;
                if (targetYaw < 0) targetYaw += 360;
                if (targetYaw >= 360) targetYaw -= 360;
                
                if (spinPitch.get()) {
                    targetPitch = (float) (Math.cos(Math.toRadians(wavePhase)) * pitchRange.get());
                }
                break;
        }

        // Clamp pitch
        targetPitch = MathHelper.clamp(targetPitch, -90, 90);
    }

    // ==================== BYPASS METHODS ====================
    private float getMaxStep() {
        switch (bypassMode.get()) {
            case Smooth:
                return maxRotationChange.get();
            case Incremental:
                return maxRotationChange.get() / 2;
            case Adaptive:
                return adaptiveSpeed;
            case Legit:
                return maxRotationChange.get() / 3;
            default:
                return maxRotationChange.get();
        }
    }

    private float getRotationStep(float current, float target, float maxStep) {
        float diff = MathHelper.wrapDegrees(target - current);
        if (Math.abs(diff) <= maxStep) {
            return target;
        } else {
            return current + (diff > 0 ? maxStep : -maxStep);
        }
    }

    private void buildRotationQueue() {
        rotationQueue.clear();
        
        if (!interpRotation.get()) {
            // Single step
            float stepYaw = getRotationStep(currentYaw, targetYaw, getMaxStep());
            float stepPitch = getRotationStep(currentPitch, targetPitch, getMaxStep() / 2);
            rotationQueue.add(new float[]{stepYaw, stepPitch});
            currentYaw = stepYaw;
            currentPitch = stepPitch;
        } else {
            // Interpolated steps
            float startYaw = currentYaw;
            float startPitch = currentPitch;
            float endYaw = targetYaw;
            float endPitch = targetPitch;
            
            float yawDiff = MathHelper.wrapDegrees(endYaw - startYaw);
            float pitchDiff = endPitch - startPitch;
            
            for (int i = 1; i <= interpSteps.get(); i++) {
                float progress = (float) i / interpSteps.get();
                float interpYaw = startYaw + (yawDiff * progress);
                float interpPitch = startPitch + (pitchDiff * progress);
                
                // Normalize yaw
                interpYaw = ((interpYaw % 360) + 360) % 360;
                
                rotationQueue.add(new float[]{interpYaw, interpPitch});
            }
            
            currentYaw = endYaw;
            currentPitch = endPitch;
        }
    }

    private void sendRotationPacket(float yaw, float pitch) {
        if (mc.player == null) return;
        
        isSendingPacket = true;
        
        // Ensure yaw is normalized
        yaw = ((yaw % 360) + 360) % 360;
        
        if (sendPositionPackets.get()) {
            // Send full packet with position
            mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.Full(
                mc.player.getX(),
                mc.player.getY(),
                mc.player.getZ(),
                yaw,
                pitch,
                mc.player.isOnGround(),
                mc.player.isOnGround()
            ));
        } else {
            // Send look-only packet
            mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                yaw,
                pitch,
                mc.player.isOnGround(),
                mc.player.isOnGround()
            ));
        }
        
        lastSentYaw = yaw;
        lastSentPitch = pitch;
        
        if (debug.get() && spinTick % 40 == 0) {
            info(String.format("Sent rotation: Yaw=%.1f, Pitch=%.1f", yaw, pitch));
        }
        
        isSendingPacket = false;
    }

    // ==================== DETECT RUBBERBANDING ====================
    private boolean checkRubberband() {
        if (mc.player == null) return false;
        
        // Check if we're being rubberbanded (position suddenly changes)
        float yawDiff = Math.abs(MathHelper.wrapDegrees(mc.player.getYaw() - lastSentYaw));
        float pitchDiff = Math.abs(mc.player.getPitch() - lastSentPitch);
        
        if (yawDiff > 45 || pitchDiff > 30) {
            rubberbandCount++;
            if (rubberbandCount > 3) {
                // Server is forcing our rotation back - reduce speed
                adaptiveSpeed = Math.max(5, adaptiveSpeed - 2);
                rubberbandCount = 0;
                
                if (debug.get()) {
                    info("Rubberband detected! Reducing speed to " + adaptiveSpeed);
                }
                return true;
            }
        } else {
            rubberbandCount = Math.max(0, rubberbandCount - 1);
            // Gradually increase speed if no rubberbanding
            if (rubberbandCount == 0 && adaptiveSpeed < maxRotationChange.get()) {
                adaptiveSpeed++;
            }
        }
        
        return false;
    }

    // ==================== EVENT HANDLERS ====================
    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (!isActive()) return;
        if (mc.player == null) return;



        // Update client view (what you see)
        clientYaw = mc.player.getYaw();
        clientPitch = mc.player.getPitch();

        // Check for rubberbanding
        if (bypassMode.get() == BypassMode.Adaptive) {
            checkRubberband();
        }

        // Handle bow drawing
        if (isDrawingBow && pauseOnBowDraw.get()) {
            bowDrawTicks++;
            if (bowDrawTicks > bowDrawTimeout.get()) {
                isDrawingBow = false;
                bowDrawTicks = 0;
            }
            
            // When drawing bow, send your real rotation
            if (packetCounter % packetDelay.get() == 0) {
                sendRotationPacket(clientYaw, clientPitch);
            }
            packetCounter++;
            return;
        }

        // Calculate target rotation
        updateTargetRotation();

        // Build rotation queue based on bypass settings
        buildRotationQueue();

        // Send queued rotations
        while (!rotationQueue.isEmpty() && packetCounter % packetDelay.get() == 0) {
            float[] rot = rotationQueue.poll();
            sendRotationPacket(rot[0], rot[1]);
        }

        // If queue is empty, send current target
        if (rotationQueue.isEmpty() && packetCounter % packetDelay.get() == 0) {
            sendRotationPacket(targetYaw, targetPitch);
        }

        packetCounter++;
        spinTick++;
    }

    @EventHandler
    private void onPacketSend(PacketEvent.Send event) {
        if (!isActive()) return;
        if (mc.player == null) return;
        if (isSendingPacket) return;

        // Track bow usage
        if (event.packet instanceof PlayerInteractItemC2SPacket) {
            PlayerInteractItemC2SPacket packet = (PlayerInteractItemC2SPacket) event.packet;
            
            if (isBow(packet.getHand()) && pauseOnBowDraw.get() && bowCompatibility.get()) {
                if (debug.get()) {
                    info("Drawing bow - saving aim");
                }
                isDrawingBow = true;
                bowDrawTicks = 0;
                savedYaw = mc.player.getYaw();
                savedPitch = mc.player.getPitch();
            }
        }

        if (event.packet instanceof PlayerActionC2SPacket) {
            PlayerActionC2SPacket packet = (PlayerActionC2SPacket) event.packet;
            
            if (packet.getAction() == PlayerActionC2SPacket.Action.RELEASE_USE_ITEM && isDrawingBow) {
                if (debug.get()) {
                    info("Bow released");
                }
                isDrawingBow = false;
                bowDrawTicks = 0;
            }
        }

        // Cancel game rotation packets
        if (event.packet instanceof PlayerMoveC2SPacket) {
            PlayerMoveC2SPacket packet = (PlayerMoveC2SPacket) event.packet;
            
            if (packet.changesLook() && spinEnabled.get() && !isDrawingBow) {
                event.cancel();
                
                // Still send position if needed
                if (packet.changesPosition()) {
                    mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                        mc.player.getX(),
                        mc.player.getY(),
                        mc.player.getZ(),
                        mc.player.isOnGround(),
                        mc.player.isOnGround()
                    ));
                }
            }
        }
    }

    private boolean isBow(Hand hand) {
        return (hand == Hand.MAIN_HAND && mc.player.getMainHandStack().getItem() instanceof net.minecraft.item.BowItem) ||
               (hand == Hand.OFF_HAND && mc.player.getOffHandStack().getItem() instanceof net.minecraft.item.BowItem);
    }
}
