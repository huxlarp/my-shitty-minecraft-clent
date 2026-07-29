/*
 * Adapted for the current com.example.addon project.
 * Original module concept from THM Addons:
 * https://github.com/Leonn170709/THM-Addons
 */

package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.PacketListSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.network.PacketUtils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.common.CommonPongC2SPacket;
import net.minecraft.network.packet.c2s.common.KeepAliveC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.TeleportConfirmC2SPacket;
import net.minecraft.network.packet.c2s.play.VehicleMoveC2SPacket;

import java.util.HashSet;
import java.util.Set;

/**
 * Limits non-essential outgoing packets per client tick.
 *
 * Movement packets needed by BoatBaritoneElytra are bypassed by default:
 * - PlayerMoveC2SPacket and every subclass: Elytra look/forward movement
 * - VehicleMoveC2SPacket: direct boat/horse/pig movement
 * - ClientCommandC2SPacket: sprint/sneak/fall-flying commands
 * - PlayerInputC2SPacket when present: normal ridden-mob controls
 */
public class PaketLimiter extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    public final Setting<Integer> limit = sgGeneral.add(new IntSetting.Builder()
        .name("packet-limit")
        .description("Maximum non-bypassed packets per tick. Set to 0 to disable only the rate limit.")
        .defaultValue(23)
        .min(0)
        .sliderRange(0, 1000)
        .build()
    );

    public final Setting<Set<Class<? extends Packet<?>>>> bypass = sgGeneral.add(new PacketListSetting.Builder()
        .name("bypass")
        .description("C2S packet types that do not count toward the limiter.")
        .filter(packetClass -> PacketUtils.getC2SPackets().contains(packetClass))
        .build()
    );

    public final Setting<Set<Class<? extends Packet<?>>>> alwaysBlock = sgGeneral.add(new PacketListSetting.Builder()
        .name("always-block")
        .description("C2S packet types that are always cancelled, including when packet-limit is 0.")
        .filter(packetClass -> PacketUtils.getC2SPackets().contains(packetClass))
        .build()
    );

    private int sentThisTick;

    public PaketLimiter() {
        super(
            AddonTemplate.UTILITY,
            "paket-limiter",
            "Limits outgoing packets while bypassing packets required by the vehicle and Elytra pathing module."
        );
    }

    @Override
    public void onActivate() {
        sentThisTick = 0;

        // Do not overwrite a user's custom lists.
        if (bypass.get().isEmpty() && alwaysBlock.get().isEmpty()) {
            applyPresets();
        }
    }

    /**
     * Applies presets compatible with BoatBaritoneElytra.
     * This method does not toggle the module, so it is safe to call from setup code.
     */
    public void applyPresets() {
        Set<Class<? extends Packet<?>>> bypassPackets = new HashSet<>();

        // The base type is enough because matchesPacketType uses isInstance().
        bypassPackets.add(PlayerMoveC2SPacket.class);
        bypassPackets.add(VehicleMoveC2SPacket.class);
        bypassPackets.add(TeleportConfirmC2SPacket.class);
        bypassPackets.add(KeepAliveC2SPacket.class);
        bypassPackets.add(CommonPongC2SPacket.class);
        bypassPackets.add(ClientCommandC2SPacket.class);

        // Riding input moved/changed between Minecraft versions. Add it when this
        // mapping exposes the class without creating a hard compile dependency.
        addPacketBySimpleName(bypassPackets, "PlayerInputC2SPacket");

        // Some newer versions send an end-of-client-tick packet. It is timing
        // critical and should never be dropped if present in the current mappings.
        addPacketBySimpleName(bypassPackets, "ClientTickEndC2SPacket");

        Set<Class<? extends Packet<?>>> blockedPackets = new HashSet<>();
        blockedPackets.add(HandSwingC2SPacket.class);

        bypass.set(bypassPackets);
        alwaysBlock.set(blockedPackets);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        sentThisTick = 0;
    }

    @EventHandler(priority = EventPriority.HIGHEST + 2)
    private void onSendPacket(PacketEvent.Send event) {
        Packet<?> packet = event.packet;

        // Always-block must take priority over bypass and must still work when
        // packet-limit is zero.
        if (matchesPacketType(alwaysBlock.get(), packet)) {
            event.cancel();
            return;
        }

        if (matchesPacketType(bypass.get(), packet)) return;

        int max = limit.get();
        if (max <= 0) return;

        if (sentThisTick >= max) {
            event.cancel();
            return;
        }

        sentThisTick++;
    }

    /**
     * Uses inheritance-aware matching. Selecting PlayerMoveC2SPacket therefore
     * also matches PositionAndOnGround, LookAndOnGround, and Full.
     */
    private boolean matchesPacketType(Set<Class<? extends Packet<?>>> packetTypes, Packet<?> packet) {
        for (Class<? extends Packet<?>> packetType : packetTypes) {
            if (packetType.isInstance(packet)) return true;
        }

        return false;
    }

    /**
     * Adds version-dependent packet classes without importing them directly.
     */
    private void addPacketBySimpleName(
        Set<Class<? extends Packet<?>>> destination,
        String simpleName
    ) {
        for (Class<? extends Packet<?>> packetClass : PacketUtils.getC2SPackets()) {
            if (packetClass.getSimpleName().equals(simpleName)) {
                destination.add(packetClass);
                return;
            }
        }
    }
}
