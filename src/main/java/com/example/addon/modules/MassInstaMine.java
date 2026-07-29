package com.example.addon.modules;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ShearsItem;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.TeleportConfirmC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import com.example.addon.AddonTemplate;

import java.util.ArrayList;
import java.util.List;

public class MassInstaMine extends Module {

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("Render");
    
    public enum listModes {
        whitelist, blacklist
    }
    
    private final Setting<listModes> listmode = sgGeneral.add(new EnumSetting.Builder<listModes>()
            .name("List Mode")
            .description("Whether to break or not break the block list.")
            .defaultValue(listModes.blacklist)
            .build());
    
    private final Setting<List<Block>> skippableBlox = sgGeneral.add(new BlockListSetting.Builder()
            .name("Blocks to Skip")
            .description("Skips instamining this block.")
            .visible(() -> listmode.get() == listModes.blacklist)
            .build()
    );
    
    private final Setting<List<Block>> nonskippableBlox = sgGeneral.add(new BlockListSetting.Builder()
            .name("Blocks to Break")
            .description("Only instamine this block.")
            .visible(() -> listmode.get() == listModes.whitelist)
            .build()
    );
    
    private final Setting<Integer> radius = sgGeneral.add(new IntSetting.Builder()
            .name("Mine Radius")
            .description("The radius around the player to mine blocks (1-6)")
            .defaultValue(4)
            .sliderRange(1, 6)
            .min(1)
            .max(6)
            .build()
    );
    
    private final Setting<Integer> height = sgGeneral.add(new IntSetting.Builder()
            .name("Mine Height")
            .description("The height range to mine (1-6 above and below)")
            .defaultValue(2)
            .sliderRange(1, 6)
            .min(1)
            .max(6)
            .build()
    );
    
    private final Setting<Boolean> swing = sgGeneral.add(new BoolSetting.Builder()
            .name("Swing Hand")
            .description("Swing hand when instamining.")
            .defaultValue(true)
            .build()
    );
    
    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
            .name("rotate")
            .description("Faces the blocks being mined server side.")
            .defaultValue(true)
            .build()
    );

    private final Setting<Boolean> dontMineBelowFeet = sgGeneral.add(new BoolSetting.Builder()
            .name("dont-mine-below-feet")
            .description("Prevents Mass Insta Mine from mining blocks below your current feet level.")
            .defaultValue(false)
            .build()
    );

    private final Setting<Boolean> render = sgRender.add(new BoolSetting.Builder()
            .name("render")
            .description("Renders a block overlay on the blocks being broken.")
            .defaultValue(true)
            .build()
    );
    
    private final Setting<ShapeMode> shape = sgRender.add(new EnumSetting.Builder<ShapeMode>()
            .name("shape-mode")
            .description("How the shapes are rendered.")
            .defaultValue(ShapeMode.Both)
            .build()
    );
    
    private final Setting<SettingColor> sColor = sgRender.add(new ColorSetting.Builder()
            .name("side-color")
            .description("The color of the sides of the blocks being rendered.")
            .defaultValue(new SettingColor(204, 0, 0, 10))
            .build()
    );
    
    private final Setting<SettingColor> lColor = sgRender.add(new ColorSetting.Builder()
            .name("line-color")
            .description("The color of the lines of the blocks being rendered.")
            .defaultValue(new SettingColor(204, 0, 0, 255))
            .build()
    );

    private final List<BlockPos> blocksToBreak = new ArrayList<>();
    private Direction direction;
    private boolean shouldMine = false;
    private boolean hasSentBurst = false;
    private int mineTimer = 0;
    private BlockPos lastMinedPos = null;

    public MassInstaMine() {
        super(AddonTemplate.MINING, "mass-insta-mine", "Mines all blocks around you when you mine one block");
    }

    @Override
    public void onActivate() {
        reset();
    }

    @Override
    public void onDeactivate() {
        reset();
    }
    
    private void reset() {
        shouldMine = false;
        hasSentBurst = false;
        mineTimer = 0;
        blocksToBreak.clear();
        lastMinedPos = null;
        direction = null;
    }
    
    private void findBlocksToMine() {
        if (mc.player == null || mc.world == null) return;
        
        blocksToBreak.clear();
        
        BlockPos playerPos = mc.player.getBlockPos();
        int r = radius.get();
        int h = height.get();
        
        // Get all blocks in radius around player
        for (int x = -r; x <= r; x++) {
            for (int y = -h; y <= h; y++) {
                for (int z = -r; z <= r; z++) {
                    BlockPos pos = playerPos.add(x, y, z);
                    
                    // Check if block is within reach distance (6 blocks)
                    double distance = Math.sqrt(mc.player.squaredDistanceTo(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
                    if (distance <= 6.0 && shouldBreak(pos)) {
                        blocksToBreak.add(pos);
                    }
                }
            }
        }
        
        // Sort blocks TOP-DOWN (highest Y to lowest Y)
        blocksToBreak.sort((a, b) -> {
            int yCompare = Integer.compare(b.getY(), a.getY());
            if (yCompare != 0) return yCompare;
            
            double distA = Math.sqrt(mc.player.squaredDistanceTo(a.getX() + 0.5, a.getY() + 0.5, a.getZ() + 0.5));
            double distB = Math.sqrt(mc.player.squaredDistanceTo(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5));
            return Double.compare(distA, distB);
        });
    }
    
    private boolean shouldBreak(BlockPos pos) {
        if (mc.world == null || mc.player == null) return false;
        if (dontMineBelowFeet.get() && pos.getY() < mc.player.getBlockY()) return false;
        
        // Don't break bedrock or air
        if (mc.world.getBlockState(pos).getBlock() == Blocks.BEDROCK) return false;
        if (mc.world.getBlockState(pos).isAir()) return false;
        
        // Check if chunk is loaded
        ChunkPos chunkPos = new ChunkPos(pos);
        if (!mc.world.getChunkManager().isChunkLoaded(chunkPos.x, chunkPos.z)) return false;
        
        Block block = mc.world.getBlockState(pos).getBlock();

        // Check block list
        boolean listCheck;
        if (listmode.get() == listModes.whitelist) {
            listCheck = nonskippableBlox.get().contains(block);
        } else {
            listCheck = !skippableBlox.get().contains(block);
        }
        
        if (!listCheck) return false;

        // Check if we can break with current tool
        boolean toolCheck;
        if (mc.player.getAbilities().creativeMode || !isTool(mc.player.getMainHandStack())) {
            toolCheck = BlockUtils.canBreak(pos);
        } else {
            toolCheck = mc.player.getMainHandStack().isSuitableFor(mc.world.getBlockState(pos));
        }

        return toolCheck;
    }
    
    public static boolean isTool(ItemStack itemStack) {
        return itemStack.isIn(ItemTags.AXES) || itemStack.isIn(ItemTags.HOES) || 
               itemStack.isIn(ItemTags.PICKAXES) || itemStack.isIn(ItemTags.SHOVELS) || 
               itemStack.getItem() instanceof ShearsItem;
    }
    
    private void sendBreakPackets() {
        if (mc.getNetworkHandler() == null) return;
        
        // Use the stored direction or default to UP
        Direction useDirection = direction != null ? direction : Direction.UP;
        
        // Send break packets for all blocks
        for (BlockPos pos : blocksToBreak) {
            if (mc.world != null && !mc.world.getBlockState(pos).isAir() && shouldBreak(pos)) {
                // Send START packet
                mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(
                    PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, pos, useDirection));
                
                // Swing hand if enabled
                if (swing.get()) {
                    mc.getNetworkHandler().sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
                    if (mc.player != null) {
                        mc.player.swingHand(Hand.MAIN_HAND);
                    }
                }
                
                // Rotate if enabled (only for the block we're looking at)
                if (rotate.get() && pos.equals(lastMinedPos)) {
                    Rotations.rotate(Rotations.getYaw(pos), Rotations.getPitch(pos));
                }
                
                // Send STOP packet
                mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(
                    PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, pos, useDirection));
            }
        }
    }

    @EventHandler
    private void onSendPacket(PacketEvent.Send event) {
        if (mc.player == null) return;
        
        // Allow essential packets
        if (event.packet instanceof PlayerMoveC2SPacket ||
            event.packet instanceof TeleportConfirmC2SPacket ||
            event.packet instanceof ClientStatusC2SPacket) {
            return;
        }
        
        // Detect when player starts mining a block
        if (event.packet instanceof PlayerActionC2SPacket) {
            PlayerActionC2SPacket actionPacket = (PlayerActionC2SPacket) event.packet;
            if (actionPacket.getAction() == PlayerActionC2SPacket.Action.START_DESTROY_BLOCK) {
                // Store direction and position
                direction = actionPacket.getDirection();
                lastMinedPos = actionPacket.getPos();
                
                // If not already mining, start the mass mine
                if (!shouldMine) {
                    shouldMine = true;
                    hasSentBurst = false;
                    mineTimer = 0;
                    
                    // Find all blocks to mine around the player
                    findBlocksToMine();
                }
            }
            return;
        }
        
        // Allow hand swing packets
        if (event.packet instanceof HandSwingC2SPacket) {
            return;
        }
    }
    
    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) {
            reset();
            return;
        }
        
        // Handle mining state
        if (shouldMine) {
            // Remove already broken blocks
            blocksToBreak.removeIf(pos -> mc.world.getBlockState(pos).isAir());
            
            // Stop mining if no blocks left
            if (blocksToBreak.isEmpty()) {
                shouldMine = false;
                hasSentBurst = false;
                return;
            }
            
            // Send all break packets in one tick
            if (!hasSentBurst) {
                hasSentBurst = true;
                sendBreakPackets();
                
                // Schedule reset after 5 ticks to allow blocks to break
                mineTimer = 5;
            }
        }
        
        // Reset after timer expires
        if (mineTimer > 0) {
            mineTimer--;
            if (mineTimer == 0) {
                shouldMine = false;
                hasSentBurst = false;
                blocksToBreak.clear();
            }
        }
    }
    
    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!render.get() || !shouldMine || blocksToBreak.isEmpty() || mc.world == null || mc.player == null) return;
        
        for (BlockPos pos : blocksToBreak) {
            if (shouldBreak(pos) && !mc.world.getBlockState(pos).isAir()) {
                event.renderer.box(pos, sColor.get(), lColor.get(), shape.get(), 0);
            }
        }
    }
}
