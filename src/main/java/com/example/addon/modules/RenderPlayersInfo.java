package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import org.joml.Vector3d;

public class RenderPlayersInfo extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> showSelf = sgGeneral.add(new BoolSetting.Builder()
            .name("show-self")
            .description("Shows your own nametag too.")
            .defaultValue(false)
            .build()
    );

    private final Setting<Boolean> showDistance = sgGeneral.add(new BoolSetting.Builder()
            .name("show-distance")
            .description("Shows distance from you.")
            .defaultValue(true)
            .build()
    );

    private final Setting<Double> scale = sgGeneral.add(new DoubleSetting.Builder()
            .name("scale")
            .description("Text scale.")
            .defaultValue(1.0)
            .min(0.5)
            .max(4.0)
            .sliderRange(0.5, 2.0)
            .build()
    );

    private final Setting<SettingColor> color = sgGeneral.add(new ColorSetting.Builder()
            .name("color")
            .description("Nametag text color.")
            .defaultValue(new SettingColor(80, 220, 255, 255))
            .build()
    );

    public RenderPlayersInfo() {
        super(AddonTemplate.UTILITY, "render-players-info", "Shows visible players in render distance with their position.");
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        if (mc.world == null || mc.player == null) return;

        for (AbstractClientPlayerEntity player : mc.world.getPlayers()) {
            if (player == null || player.isRemoved()) continue;
            if (!showSelf.get() && player == mc.player) continue;

            double x = player.getX();
            double y = player.getY() + player.getHeight() + 0.45;
            double z = player.getZ();

            Vector3d tagPos = new Vector3d(x, y, z);
            if (!NametagUtils.to2D(tagPos, scale.get())) continue;

            String text = formatPlayerLine(player);
            TextRenderer textRenderer = TextRenderer.get();
            NametagUtils.begin(tagPos, event.drawContext);
            textRenderer.begin(1.0, false, true);
            double width = textRenderer.getWidth(text, true);
            textRenderer.render(text, -width / 2.0, 0, new Color(color.get()), true);
            textRenderer.end();
            NametagUtils.end(event.drawContext);
        }
    }

    private String formatPlayerLine(AbstractClientPlayerEntity player) {
        int x = player.getBlockX();
        int y = player.getBlockY();
        int z = player.getBlockZ();
        String name = player.getGameProfile() != null ? player.getGameProfile().getName() : player.getName().getString();

        if (!showDistance.get()) return String.format("%s | %d %d %d", name, x, y, z);

        double distance = mc.player == null ? 0.0 : mc.player.distanceTo(player);
        return String.format("%s | %d %d %d | %.1fm", name, x, y, z, distance);
    }

}
