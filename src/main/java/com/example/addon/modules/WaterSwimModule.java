package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.meteorclient.events.world.TickEvent;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.entity.EntityPose;

import java.util.HashMap;
import java.util.Map;

public class WaterSwimModule extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    
    private final Setting<Boolean> clientSide = sgGeneral.add(new BoolSetting.Builder()
        .name("client-side")
        .description("Only affects your client side (visual only, not server)")
        .defaultValue(true)
        .build()
    );
    
    // Store original blocks to restore them when module turns off
    private final Map<BlockPos, OriginalBlock> originalBlocks = new HashMap<>();
    private boolean waterActive = false;
    private BlockPos lastCenterPos = null;
    
    private static class OriginalBlock {
        net.minecraft.block.BlockState state;
        OriginalBlock(net.minecraft.block.BlockState state) {
            this.state = state;
        }
    }
    
    public WaterSwimModule() {
        super(AddonTemplate.MOVEMENT, "water-swim", "Turns blocks around you into water and makes you swim.");
    }
    
    @Override
    public void onActivate() {
        if (mc.world == null || mc.player == null) return;
        waterActive = true;
        originalBlocks.clear();
        lastCenterPos = null;
        
        replaceBlocksWithWater();
        
        // Force swimming pose
        mc.player.setSwimming(true);
        mc.player.setPose(EntityPose.SWIMMING);
        
        // Send packet to update pose for others (only if not client-side)
        if (!clientSide.get() && mc.getNetworkHandler() != null) {
            sendSwimPacket();
        }
    }
    
    @Override
    public void onDeactivate() {
        if (mc.world == null) return;
        waterActive = false;
        
        restoreOriginalBlocks();
        
        // Stop forcing swimming when disabled
        if (mc.player != null) {
            mc.player.setSwimming(false);
            mc.player.setPose(EntityPose.STANDING);
        }
        
        originalBlocks.clear();
        lastCenterPos = null;
        
        // Send packet to restore normal pose
        if (!clientSide.get() && mc.getNetworkHandler() != null && mc.player != null) {
            sendStandingPacket();
        }
    }
    
    private void sendSwimPacket() {
        if (mc.player == null || mc.getNetworkHandler() == null) return;
        
        // In 1.21.11, LookAndOnGround requires: yaw, pitch, onGround, horizontalCollision
        PlayerMoveC2SPacket.LookAndOnGround packet = new PlayerMoveC2SPacket.LookAndOnGround(
            mc.player.getYaw(),
            mc.player.getPitch(),
            false,  // onGround - false makes server think you're in air/water
            false   // horizontalCollision
        );
        mc.getNetworkHandler().sendPacket(packet);
    }
    
    private void sendStandingPacket() {
        if (mc.player == null || mc.getNetworkHandler() == null) return;
        
        PlayerMoveC2SPacket.LookAndOnGround packet = new PlayerMoveC2SPacket.LookAndOnGround(
            mc.player.getYaw(),
            mc.player.getPitch(),
            true,   // onGround - true for standing
            false   // horizontalCollision
        );
        mc.getNetworkHandler().sendPacket(packet);
    }
    
    private void replaceBlocksWithWater() {
        if (mc.player == null || mc.world == null) return;
        
        BlockPos center = mc.player.getBlockPos();
        
        // If we haven't moved to a new position, don't update
        if (center.equals(lastCenterPos)) return;
        
        // Restore old area blocks that are no longer in the new area
        if (lastCenterPos != null) {
            restoreOldAreaBlocks(lastCenterPos, center);
        }
        
        // Add water to new area
        for (int x = -5; x <= 4; x++) {
            for (int y = -5; y <= 4; y++) {
                for (int z = -5; z <= 4; z++) {
                    BlockPos pos = center.add(x, y, z);
                    
                    // Don't replace blocks above player's head + 2 to avoid suffocation
                    if (pos.getY() > mc.player.getY() + 2) {
                        continue;
                    }
                    
                    // Store original block if not already stored
                    if (!originalBlocks.containsKey(pos)) {
                        originalBlocks.put(pos, new OriginalBlock(mc.world.getBlockState(pos)));
                    }
                    
                    // Replace with water - use flag 0 for client-side, 3 for server
                    int flag = clientSide.get() ? 0 : 3;
                    mc.world.setBlockState(pos, Blocks.WATER.getDefaultState(), flag);
                }
            }
        }
        
        lastCenterPos = center;
    }
    
    private void restoreOldAreaBlocks(BlockPos oldCenter, BlockPos newCenter) {
        if (mc.world == null) return;
        
        // Check all blocks in the old 10x10x10 area
        for (int x = -5; x <= 4; x++) {
            for (int y = -5; y <= 4; y++) {
                for (int z = -5; z <= 4; z++) {
                    BlockPos pos = oldCenter.add(x, y, z);
                    
                    // Check if this position is NOT in the new area
                    boolean inNewArea = false;
                    for (int nx = -5; nx <= 4; nx++) {
                        for (int ny = -5; ny <= 4; ny++) {
                            for (int nz = -5; nz <= 4; nz++) {
                                BlockPos newAreaPos = newCenter.add(nx, ny, nz);
                                if (pos.equals(newAreaPos)) {
                                    inNewArea = true;
                                    break;
                                }
                            }
                            if (inNewArea) break;
                        }
                        if (inNewArea) break;
                    }
                    
                    // If not in new area, restore original block
                    if (!inNewArea && originalBlocks.containsKey(pos)) {
                        OriginalBlock original = originalBlocks.get(pos);
                        if (mc.world.getBlockState(pos).getBlock() == Blocks.WATER) {
                            int flag = clientSide.get() ? 0 : 3;
                            mc.world.setBlockState(pos, original.state, flag);
                        }
                        originalBlocks.remove(pos);
                    }
                }
            }
        }
    }
    
    private void restoreOriginalBlocks() {
        if (mc.world == null) return;
        
        int flag = clientSide.get() ? 0 : 3;
        for (Map.Entry<BlockPos, OriginalBlock> entry : originalBlocks.entrySet()) {
            BlockPos pos = entry.getKey();
            OriginalBlock original = entry.getValue();
            
            // Only restore if it's still water
            if (mc.world.getBlockState(pos).getBlock() == Blocks.WATER) {
                mc.world.setBlockState(pos, original.state, flag);
            }
        }
        
        originalBlocks.clear();
    }
    
    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;
        
        if (waterActive) {
            // Force swimming pose/state when module is active
            mc.player.setSwimming(true);
            mc.player.setPose(EntityPose.SWIMMING);
            
            // Update water area to follow player
            replaceBlocksWithWater();
            
            // Periodically resend packet to maintain swimming pose for others
            if (!clientSide.get() && mc.getNetworkHandler() != null && mc.player.age % 20 == 0) {
                sendSwimPacket();
            }
        }
    }
}