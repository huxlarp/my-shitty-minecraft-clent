//skidded from SpearKill by etianl
package com.example.addon.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import com.example.addon.AddonTemplate;

import java.util.Comparator;
import java.util.List;

public class AimBot2 extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    
    private final Setting<Boolean> targetPlayers = sgGeneral.add(new BoolSetting.Builder()
            .name("TargetOnlyPlayers")
            .description("Only lock onto Player entities. False only targets LivingEntity.")
            .defaultValue(false)
            .build()
    );
    
    private final Setting<Boolean> seek = sgGeneral.add(new BoolSetting.Builder()
            .name("Seek Target")
            .description("Waits until you have crosshair on a target to lock on.")
            .defaultValue(true)
            .build()
    );
    
    public final Setting<Double> maxrange = sgGeneral.add(new DoubleSetting.Builder()
            .name("Targeting range")
            .description("How far in blocks that targeting is allowed.")
            .defaultValue(256)
            .min(0)
            .sliderRange(0,512)
            .build()
    );
    
    private final Setting<Boolean> onlyItem = sgGeneral.add(new BoolSetting.Builder()
            .name("Only if holding Item/s.")
            .description("Only aimbot if one of the selected items is in your Main Hand.")
            .defaultValue(false)
            .build()
    );
    
    private final Setting<List<Item>> items = sgGeneral.add(new ItemListSetting.Builder()
            .name("items")
            .description("Only aimbot if one of the selected items is in your Main Hand.")
            .visible(onlyItem::get)
            .build()
    );
    
    private final Setting<Double> smoothness = sgGeneral.add(new DoubleSetting.Builder()
            .name("Smoothness")
            .description("How smooth the aiming is. Higher = slower/smoother.")
            .defaultValue(5.0)
            .min(1.0)
            .max(20.0)
            .sliderRange(1.0, 20.0)
            .build()
    );
    
    private final Setting<Integer> yawOffset = sgGeneral.add(new IntSetting.Builder()
            .name("Yaw Offset")
            .description("Horizontal offset in degrees (-180 to 180).")
            .defaultValue(0)
            .min(-180)
            .max(180)
            .build()
    );
    
    private final Setting<Integer> pitchOffset = sgGeneral.add(new IntSetting.Builder()
            .name("Pitch Offset")
            .description("Vertical offset in degrees (-90 to 90).")
            .defaultValue(0)
            .min(-90)
            .max(90)
            .build()
    );
    
    public AimBot2() {
        super(AddonTemplate.COMBAT, "Aim Bot 2", "Smooth aiming with customizable offsets.");
    }

    private Entity crosshairTarget;
    private float currentYaw;
    private float currentPitch;
    
    @Override
    public void onActivate() {
        crosshairTarget = target();
        if (mc.player != null) {
            currentYaw = mc.player.getYaw();
            currentPitch = mc.player.getPitch();
        }
    }
    
    @Override
    public void onDeactivate() {
        crosshairTarget = null;
    }
    
    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || mc.world == null) return;
        if (onlyItem.get() && !items.get().contains(mc.player.getMainHandStack().getItem())) return;
        if (seek.get() && crosshairTarget == null) crosshairTarget = target();
        if (crosshairTarget != null && !crosshairTarget.isAlive()) crosshairTarget = null;
        if (crosshairTarget == null || !(crosshairTarget instanceof LivingEntity)) return;
        if (targetPlayers.get() && !(crosshairTarget instanceof PlayerEntity)) return;

        Vec3d playerPos = mc.player.getEyePos();
        Vec3d targetPos = crosshairTarget.getBoundingBox().getCenter();
        Vec3d toTarget = targetPos.subtract(playerPos).normalize();

        float targetYaw = (float) (Math.toDegrees(Math.atan2(toTarget.z, toTarget.x)) - 90.0);
        float targetPitch = (float) -Math.toDegrees(Math.asin(toTarget.y));
        
        // Apply offsets
        targetYaw += yawOffset.get();
        targetPitch += pitchOffset.get();
        
        // Normalize angles
        targetYaw = normalizeYaw(targetYaw);
        targetPitch = normalizePitch(targetPitch);
        
        // Smooth movement
        float smoothFactor = (float)(smoothness.get() / 10.0);
        currentYaw = lerpAngle(currentYaw, targetYaw, smoothFactor);
        currentPitch = lerp(currentPitch, targetPitch, smoothFactor);
        
        // Apply rotations
        mc.player.setYaw(currentYaw);
        mc.player.setHeadYaw(currentYaw);
        mc.player.setPitch(currentPitch);
    }

    private Entity target() {
        if (mc.player == null || mc.world == null) return null;
        
        // Check crosshair target first
        if (mc.crosshairTarget instanceof EntityHitResult hit) {
            if (!targetPlayers.get() || hit.getEntity() instanceof PlayerEntity) {
                return hit.getEntity();
            }
        }

        double maxRange = maxrange.get();
        Vec3d eyePos = mc.player.getEyePos();
        Vec3d lookVec = mc.player.getRotationVec(1.0f);

        // Get entities in range
        Box searchBox = mc.player.getBoundingBox().expand(maxRange);
        List<Entity> candidates = mc.world.getOtherEntities(mc.player, searchBox, 
            e -> e instanceof LivingEntity && e.isAlive() && e != mc.player);

        // Sort by distance
        candidates.sort(Comparator.comparingDouble(e -> eyePos.squaredDistanceTo(e.getBoundingBox().getCenter())));

        // Check cone angle
        for (Entity e : candidates) {
            if (targetPlayers.get() && !(e instanceof PlayerEntity)) continue;
            
            if (!canSeeTarget(e)) continue;
            
            Vec3d toEntity = e.getBoundingBox().getCenter().subtract(eyePos).normalize();
            double dot = lookVec.dotProduct(toEntity);
            
            // If entity is within cone (adjustable angle)
            if (dot > 0.9) { // ~25 degree cone
                return e;
            }
        }
        return null;
    }
    
    private boolean canSeeTarget(Entity target) {
        if (mc.player == null || mc.world == null) return false;

        Vec3d eyePos = mc.player.getEyePos();
        Vec3d targetCenter = target.getBoundingBox().getCenter();

        RaycastContext context = new RaycastContext(
                eyePos,
                targetCenter,
                RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE,
                mc.player
        );
        
        var result = mc.world.raycast(context);

        if (result == null || result.getType() == HitResult.Type.MISS) return true;
        return eyePos.distanceTo(result.getPos()) >= eyePos.distanceTo(targetCenter) - 0.5;
    }
    
    private float normalizeYaw(float yaw) {
        yaw %= 360;
        if (yaw < 0) yaw += 360;
        if (yaw > 180) yaw -= 360;
        return yaw;
    }
    
    private float normalizePitch(float pitch) {
        if (pitch > 90) pitch = 90;
        if (pitch < -90) pitch = -90;
        return pitch;
    }
    
    private float lerp(float from, float to, float factor) {
        return from + (to - from) * factor;
    }
    
    private float lerpAngle(float from, float to, float factor) {
        float difference = to - from;
        if (difference > 180) difference -= 360;
        if (difference < -180) difference += 360;
        return from + difference * factor;
    }
}