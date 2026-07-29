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
import net.minecraft.entity.Entity;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.VehicleMoveC2SPacket;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.Queue;

public class YMinus66Return extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private enum Phase {
        Down,
        Hold,
        Return
    }

    private final Setting<Double> targetY = sgGeneral.add(new DoubleSetting.Builder()
        .name("target-y")
        .description("Absolute Y level to move to before returning.")
        .defaultValue(-66.0)
        .range(-1000.0, 1000.0)
        .sliderRange(-128.0, 320.0)
        .build()
    );

    private final Setting<Double> maxStep = sgGeneral.add(new DoubleSetting.Builder()
        .name("max-step")
        .description("Maximum vertical distance per movement packet. 0 uses the smallest safe step.")
        .defaultValue(150.0)
        .range(0.0, 1000.0)
        .sliderRange(1.0, 150.0)
        .build()
    );

    private final Setting<Integer> packetsPerTick = sgGeneral.add(new IntSetting.Builder()
        .name("packets-per-tick")
        .description("How many movement packets to send each client tick. 0 acts like 1.")
        .defaultValue(4)
        .range(0, 1000)
        .sliderRange(1, 20)
        .build()
    );

    private final Setting<Integer> stayTicks = sgGeneral.add(new IntSetting.Builder()
        .name("stay-ticks")
        .description("How many client ticks to stay at the target Y before returning.")
        .defaultValue(1)
        .range(0, 1000)
        .sliderRange(0, 40)
        .build()
    );

    private final Setting<Boolean> supportVehicles = sgGeneral.add(new BoolSetting.Builder()
        .name("support-vehicles")
        .description("Move the ridden entity with VehicleMoveC2SPacket when riding a boat, mob, minecart, etc.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> syncLocalPosition = sgGeneral.add(new BoolSetting.Builder()
        .name("sync-local-position")
        .description("Also update the local client position while packets are sent.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> autoDisable = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-disable")
        .description("Turn the module off when the down-and-return path is complete.")
        .defaultValue(true)
        .build()
    );

    private final Queue<Vec3d> path = new ArrayDeque<>();
    private Vec3d startPos;
    private Vec3d holdPos;
    private float startYaw;
    private float startPitch;
    private int totalPackets;
    private int sentPackets;
    private int remainingStayTicks;
    private Phase phase;

    public YMinus66Return() {
        super(AddonTemplate.MOVEMENT, "y-minus-66-return", "Moves to the target Y and returns to the starting position using normal movement packets.");
    }

    @Override
    public void onActivate() {
        if (mc.player == null || mc.getNetworkHandler() == null) {
            toggle();
            return;
        }

        startPos = mc.player.getPos();
        holdPos = new Vec3d(startPos.x, targetY.get(), startPos.z);
        startYaw = mc.player.getYaw();
        startPitch = mc.player.getPitch();
        sentPackets = 0;
        remainingStayTicks = 0;
        phase = Phase.Down;
        path.clear();

        addLine(startPos, holdPos);
        totalPackets = path.size();

        info("Queued %d movement packet(s): start %.2f %.2f %.2f -> Y %.2f, stay %d tick(s), then return.",
            totalPackets, startPos.x, startPos.y, startPos.z, targetY.get(), stayTicks.get());
    }

    @Override
    public void onDeactivate() {
        path.clear();
        startPos = null;
        holdPos = null;
        totalPackets = 0;
        sentPackets = 0;
        remainingStayTicks = 0;
        phase = null;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;

        if (phase == Phase.Hold) {
            if (holdPos != null) sendMove(holdPos);
            remainingStayTicks--;
            if (remainingStayTicks <= 0) {
                phase = Phase.Return;
                if (holdPos != null && startPos != null) addLine(holdPos, startPos);
                totalPackets += path.size();
                info("Returning to start with %d queued movement packet(s).", path.size());
            }
            return;
        }

        int sentThisTick = 0;
        int limit = Math.max(1, packetsPerTick.get());
        while (sentThisTick < limit && !path.isEmpty()) {
            Vec3d pos = path.poll();
            sendMove(pos);
            sentPackets++;
            sentThisTick++;
        }

        if (path.isEmpty()) {
            if (phase == Phase.Down && startPos != null && holdPos != null) {
                remainingStayTicks = stayTicks.get();
                if (remainingStayTicks > 0) {
                    phase = Phase.Hold;
                    info("Holding at Y %.2f for %d tick(s).", targetY.get(), remainingStayTicks);
                    return;
                }
                phase = Phase.Return;
                addLine(holdPos, startPos);
                totalPackets += path.size();
                return;
            }

            if (startPos != null && syncLocalPosition.get()) {
                mc.player.setPosition(startPos.x, startPos.y, startPos.z);
            }
            info("Finished Y %.2f pulse. Sent %d/%d movement packet(s).", targetY.get(), sentPackets, totalPackets);
            if (autoDisable.get()) toggle();
        }
    }

    private void addLine(Vec3d from, Vec3d to) {
        double distance = Math.abs(to.y - from.y);
        double step = Math.max(0.25, maxStep.get());
        int steps = Math.max(1, (int) Math.ceil(distance / step));

        for (int i = 1; i <= steps; i++) {
            double t = (double) i / steps;
            path.add(new Vec3d(
                lerp(from.x, to.x, t),
                lerp(from.y, to.y, t),
                lerp(from.z, to.z, t)
            ));
        }
    }

    private double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private void sendMove(Vec3d pos) {
        Entity vehicle = mc.player.getVehicle();
        if (supportVehicles.get() && vehicle != null) {
            if (syncLocalPosition.get()) {
                vehicle.setPosition(pos.x, pos.y, pos.z);
                mc.player.setPosition(pos.x, pos.y, pos.z);
            }
            mc.player.networkHandler.sendPacket(VehicleMoveC2SPacket.fromVehicle(vehicle));
            return;
        }

        if (syncLocalPosition.get()) {
            mc.player.setPosition(pos.x, pos.y, pos.z);
        }

        mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.Full(
            pos.x,
            pos.y,
            pos.z,
            startYaw,
            startPitch,
            mc.player.isOnGround(),
            mc.player.horizontalCollision
        ));
    }
}
