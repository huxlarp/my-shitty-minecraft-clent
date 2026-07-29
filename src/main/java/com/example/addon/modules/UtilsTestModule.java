package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import com.example.addon.utils.BlockInteractor;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;

import net.minecraft.block.Blocks;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

public class UtilsTestModule extends Module {
    private final SettingGroup sgGeneral = this.settings.getDefaultGroup();

    public enum Mode { USE_ITEM, PLACE_BLOCK, MINE_BLOCK }
    public enum Target { FEET, BELOW_FEET, LOOK_AT, CUSTOM_ABSOLUTE }

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode").description("What to do.").defaultValue(Mode.PLACE_BLOCK).build()
    );
    private final Setting<Target> target = sgGeneral.add(new EnumSetting.Builder<Target>()
        .name("target").description("Where to act.").defaultValue(Target.BELOW_FEET).build()
    );
    private final Setting<Integer> x = sgGeneral.add(new IntSetting.Builder()
        .name("x").description("Absolute world X.").defaultValue(0).sliderRange(-30000000, 30000000)
        .noSlider().visible(() -> target.get() == Target.CUSTOM_ABSOLUTE).build()
    );
    private final Setting<Integer> y = sgGeneral.add(new IntSetting.Builder()
        .name("y").description("Absolute world Y.").defaultValue(64).sliderRange(-64, 320)
        .visible(() -> target.get() == Target.CUSTOM_ABSOLUTE).build()
    );
    private final Setting<Integer> z = sgGeneral.add(new IntSetting.Builder()
        .name("z").description("Absolute world Z.").defaultValue(0).sliderRange(-30000000, 30000000)
        .noSlider().visible(() -> target.get() == Target.CUSTOM_ABSOLUTE).build()
    );

    private int delay;

    public UtilsTestModule() {
        super(AddonTemplate.UTILITY, "utils-test", "Tests BlockInteractor with flexible targeting.");
    }

    @Override
    public void onActivate() {
        delay = 0;
        mc.player.sendMessage(Text.literal("[UtilsTest] ON | mode=" + mode.get() + " target=" + target.get()), false);
    }

    private BlockPos getTargetPos() {
        if (mc.player == null) return BlockPos.ORIGIN;
        return switch (target.get()) {
            case FEET            -> mc.player.getBlockPos();
            case BELOW_FEET      -> mc.player.getBlockPos().down();
            // Look-at: the block the player is currently looking at
            case LOOK_AT         -> mc.player.getBlockPos().offset(mc.player.getHorizontalFacing());
            // Absolute world coordinates — type the exact X Y Z you want
            case CUSTOM_ABSOLUTE -> new BlockPos(x.get(), y.get(), z.get());
        };
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        if (delay-- > 0) return;

        BlockPos pos = getTargetPos();

        switch (mode.get()) {
            case USE_ITEM -> {
                BlockInteractor.use(Items.ENDER_PEARL);
                delay = 40;
            }
            case PLACE_BLOCK -> {
                boolean replaceable = mc.world.getBlockState(pos).isReplaceable();
                mc.player.sendMessage(Text.literal("[UtilsTest] PLACE pos=" + pos + " replaceable=" + replaceable), false);
                BlockInteractor.place(pos, Direction.UP, Blocks.OBSIDIAN);
                delay = 40;
            }
            case MINE_BLOCK -> {
                String block = mc.world.getBlockState(pos).getBlock().toString();
                mc.player.sendMessage(Text.literal("[UtilsTest] MINE pos=" + pos + " block=" + block), false);
                BlockInteractor.mine(pos);
                delay = 5;
            }
        }
    }
}
