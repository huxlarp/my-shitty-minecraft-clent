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
import net.minecraft.entity.EntityPose;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.math.Vec3d;

public class ElytraCrawlDesync extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Double> speed = sgGeneral.add(new DoubleSetting.Builder()
        .name("speed")
        .description("Client movement speed while holding W in crawl desync.")
        .defaultValue(1.2)
        .range(0.0, 10.0)
        .sliderRange(0.0, 5.0)
        .build()
    );

    private final Setting<Boolean> autoStart = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-start")
        .description("Start crawl desync automatically when you are elytra flying.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> forceCrawlPose = sgGeneral.add(new BoolSetting.Builder()
        .name("force-crawl-pose")
        .description("Force the client into the crawling/swimming pose while active.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> sendGroundedPackets = sgGeneral.add(new BoolSetting.Builder()
        .name("server-elytra-off")
        .description("Send grounded movement packets so the server sees elytra flight as off.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> groundedPacketTicks = sgGeneral.add(new IntSetting.Builder()
        .name("grounded-packet-ticks")
        .description("How often to resend the server-side elytra-off packet. 0 sends every tick.")
        .defaultValue(2)
        .range(0, 1000)
        .sliderRange(0, 20)
        .build()
    );

    private final Setting<Boolean> stopWhenDisabled = sgGeneral.add(new BoolSetting.Builder()
        .name("clear-pose-on-disable")
        .description("Stop forcing crawl pose when this module is disabled.")
        .defaultValue(true)
        .build()
    );

    private boolean activeDesync;

    public ElytraCrawlDesync() {
        super(AddonTemplate.MOVEMENT, "elytra-crawl-desync", "When elytra flying, crawls client-side, tells the server elytra is off, and moves W along your full look direction.");
    }

    @Override
    public void onActivate() {
        activeDesync = false;
        if (mc.player != null && (!autoStart.get() || mc.player.isGliding())) {
            startDesync();
        }
    }

    @Override
    public void onDeactivate() {
        activeDesync = false;
        if (mc.player != null && stopWhenDisabled.get()) {
            mc.player.setSwimming(false);
            mc.player.setPose(EntityPose.STANDING);
        }
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) return;

        if (!activeDesync) {
            if (autoStart.get() && mc.player.isGliding()) startDesync();
            else return;
        }

        if (forceCrawlPose.get()) {
            mc.player.setSwimming(true);
            mc.player.setPose(EntityPose.SWIMMING);
        }

        if (sendGroundedPackets.get()) {
            int every = Math.max(1, groundedPacketTicks.get());
            if (groundedPacketTicks.get() == 0 || mc.player.age % every == 0) {
                sendServerElytraOffPacket();
            }
        }

        if (mc.options.forwardKey.isPressed()) {
            Vec3d dir = mc.player.getRotationVec(1.0F);
            if (dir.lengthSquared() > 0.0) {
                mc.player.setVelocity(dir.normalize().multiply(speed.get()));
            }
        }
    }

    private void startDesync() {
        activeDesync = true;
        if (forceCrawlPose.get() && mc.player != null) {
            mc.player.setSwimming(true);
            mc.player.setPose(EntityPose.SWIMMING);
        }
        if (sendGroundedPackets.get()) sendServerElytraOffPacket();
        info("Elytra crawl desync started.");
    }

    private void sendServerElytraOffPacket() {
        if (mc.player == null || mc.getNetworkHandler() == null) return;

        mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
            mc.player.getX(),
            mc.player.getY(),
            mc.player.getZ(),
            true,
            mc.player.horizontalCollision
        ));
    }
}
