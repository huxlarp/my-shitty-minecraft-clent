package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

public class PlayerPosAlerts extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> includeSelf = sgGeneral.add(new BoolSetting.Builder()
            .name("include-self")
            .description("Also logs your own position changes.")
            .defaultValue(false)
            .build()
    );

    private final Setting<Boolean> exactDoubles = sgGeneral.add(new BoolSetting.Builder()
            .name("exact-doubles")
            .description("Prints full decimal positions instead of rounded block positions.")
            .defaultValue(true)
            .build()
    );

    private final Setting<Double> minChange = sgGeneral.add(new DoubleSetting.Builder()
            .name("min-change")
            .description("Smallest position change to report. Use 0 to report every tiny change.")
            .defaultValue(0.0)
            .min(0.0)
            .max(5.0)
            .sliderRange(0.0, 1.0)
            .build()
    );

    private final Setting<Integer> maxMessagesPerTick = sgGeneral.add(new IntSetting.Builder()
            .name("max-messages-per-tick")
            .description("Caps chat spam if lots of players move at once.")
            .defaultValue(8)
            .min(1)
            .max(100)
            .sliderRange(1, 20)
            .build()
    );

    private final Map<UUID, Vec3d> lastPositions = new HashMap<>();

    public PlayerPosAlerts() {
        super(AddonTemplate.UTILITY, "player-pos-alerts", "Logs any loaded player position change received by the client.");
    }

    @Override
    public void onActivate() {
        lastPositions.clear();
    }

    @Override
    public void onDeactivate() {
        lastPositions.clear();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.world == null || mc.player == null) {
            lastPositions.clear();
            return;
        }

        int sent = 0;
        for (AbstractClientPlayerEntity player : mc.world.getPlayers()) {
            if (player == null || player.isRemoved()) continue;
            if (!includeSelf.get() && player == mc.player) continue;

            UUID uuid = player.getUuid();
            Vec3d now = player.getPos();
            Vec3d previous = lastPositions.put(uuid, now);
            if (previous == null) continue;

            double distanceChanged = previous.distanceTo(now);
            if (distanceChanged < minChange.get()) continue;

            info("%s moved %s -> %s delta=%.5f",
                    player.getGameProfile().getName(),
                    formatPos(previous),
                    formatPos(now),
                    distanceChanged);

            sent++;
            if (sent >= maxMessagesPerTick.get()) break;
        }

        pruneMissingPlayers();
    }

    private void pruneMissingPlayers() {
        Iterator<UUID> iterator = lastPositions.keySet().iterator();
        while (iterator.hasNext()) {
            UUID uuid = iterator.next();
            boolean stillLoaded = false;
            for (AbstractClientPlayerEntity player : mc.world.getPlayers()) {
                if (player.getUuid().equals(uuid)) {
                    stillLoaded = true;
                    break;
                }
            }
            if (!stillLoaded) iterator.remove();
        }
    }

    private String formatPos(Vec3d pos) {
        if (exactDoubles.get()) return String.format("%.5f %.5f %.5f", pos.x, pos.y, pos.z);
        return String.format("%d %d %d", (int) Math.floor(pos.x), (int) Math.floor(pos.y), (int) Math.floor(pos.z));
    }
}
