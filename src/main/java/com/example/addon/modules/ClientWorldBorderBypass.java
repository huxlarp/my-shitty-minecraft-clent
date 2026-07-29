package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.network.packet.c2s.play.UpdateSignC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.border.WorldBorder;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public class ClientWorldBorderBypass extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<Boolean> allowInteractions = sg.add(new BoolSetting.Builder()
        .name("allow-interactions")
        .description("Makes client world-border checks pass so mining/right-click packets can be tried past the border.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> resizeClientBorder = sg.add(new BoolSetting.Builder()
        .name("resize-client-border")
        .description("Also changes the client-side border size/center for visuals and some targeting checks.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Double> radius = sg.add(new DoubleSetting.Builder()
        .name("radius")
        .description("Client-side border radius from the center.")
        .defaultValue(31_000_000.0)
        .min(1.0)
        .max(100_000_000.0)
        .sliderRange(30_000_000.0, 31_000_000.0)
        .visible(resizeClientBorder::get)
        .build()
    );

    private final Setting<Double> centerX = sg.add(new DoubleSetting.Builder()
        .name("center-x")
        .description("Client-side border center X.")
        .defaultValue(0.0)
        .min(-30_000_000.0)
        .max(30_000_000.0)
        .sliderRange(-1_000_000.0, 1_000_000.0)
        .visible(resizeClientBorder::get)
        .build()
    );

    private final Setting<Double> centerZ = sg.add(new DoubleSetting.Builder()
        .name("center-z")
        .description("Client-side border center Z.")
        .defaultValue(0.0)
        .min(-30_000_000.0)
        .max(30_000_000.0)
        .sliderRange(-1_000_000.0, 1_000_000.0)
        .visible(resizeClientBorder::get)
        .build()
    );

    private final Setting<Boolean> restoreOnDisable = sg.add(new BoolSetting.Builder()
        .name("restore-on-disable")
        .description("Restores the client border values that existed when the module was enabled.")
        .defaultValue(true)
        .visible(resizeClientBorder::get)
        .build()
    );

    private final Setting<Boolean> autoEditSigns = sg.add(new BoolSetting.Builder()
        .name("auto-edit-signs")
        .description("When close to a sign, sends sign edit packets with the configured Hux marker text.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> signRange = sg.add(new IntSetting.Builder()
        .name("sign-range")
        .description("Range in blocks to scan for signs.")
        .defaultValue(4)
        .min(1)
        .max(8)
        .sliderRange(1, 8)
        .visible(autoEditSigns::get)
        .build()
    );

    private final Setting<Integer> signCooldownSeconds = sg.add(new IntSetting.Builder()
        .name("sign-cooldown-seconds")
        .description("How long to wait before trying the same sign again.")
        .defaultValue(30)
        .min(1)
        .max(600)
        .sliderRange(1, 120)
        .visible(autoEditSigns::get)
        .build()
    );

    private final Setting<Boolean> editBackSide = sg.add(new BoolSetting.Builder()
        .name("edit-back-side")
        .description("Also sends the same edit to the back side of the sign.")
        .defaultValue(true)
        .visible(autoEditSigns::get)
        .build()
    );

    private final Setting<Boolean> skipWaxedSigns = sg.add(new BoolSetting.Builder()
        .name("skip-waxed-signs")
        .description("Do not send edit packets to waxed signs.")
        .defaultValue(true)
        .visible(autoEditSigns::get)
        .build()
    );

    private final Setting<Integer> signEditDelayTicks = sg.add(new IntSetting.Builder()
        .name("sign-edit-delay-ticks")
        .description("Ticks to wait after right-clicking a sign before sending the text packet.")
        .defaultValue(3)
        .min(0)
        .max(20)
        .sliderRange(0, 10)
        .visible(autoEditSigns::get)
        .build()
    );

    private final Setting<Integer> signEditAttempts = sg.add(new IntSetting.Builder()
        .name("sign-edit-attempts")
        .description("How many times to send the sign text after opening the sign.")
        .defaultValue(3)
        .min(1)
        .max(10)
        .sliderRange(1, 5)
        .visible(autoEditSigns::get)
        .build()
    );

    private boolean capturedOriginal;
    private double originalCenterX;
    private double originalCenterZ;
    private double originalSize;
    private int ticks;
    private final Map<BlockPos, Integer> editedSigns = new HashMap<>();
    private final Map<BlockPos, PendingSignEdit> pendingSignEdits = new HashMap<>();

    public ClientWorldBorderBypass() {
        super(AddonTemplate.UTILITY, "client-world-border-bypass", "Client-side world-border interaction bypass for testing blocks past the border.");
    }

    public static boolean shouldBypassInteractions() {
        ClientWorldBorderBypass module = Modules.get().get(ClientWorldBorderBypass.class);
        return module != null && module.isActive() && module.allowInteractions.get();
    }

    @Override
    public void onActivate() {
        capturedOriginal = false;
        ticks = 0;
        editedSigns.clear();
        pendingSignEdits.clear();
        applyClientBorder();
        info("World-border interaction bypass enabled. Resize is off by default to avoid border loading lag.");
    }

    @Override
    public void onDeactivate() {
        if (!restoreOnDisable.get() || !capturedOriginal || mc.world == null) return;

        WorldBorder border = mc.world.getWorldBorder();
        border.setCenter(originalCenterX, originalCenterZ);
        border.setSize(originalSize);
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        ticks++;
        applyClientBorder();
        editNearbySigns();
    }

    private void applyClientBorder() {
        if (!resizeClientBorder.get() || mc.world == null) return;

        WorldBorder border = mc.world.getWorldBorder();
        if (!capturedOriginal) {
            originalCenterX = border.getCenterX();
            originalCenterZ = border.getCenterZ();
            originalSize = border.getSize();
            capturedOriginal = true;
        }

        border.setCenter(centerX.get(), centerZ.get());
        border.setSize(Math.max(1.0, radius.get() * 2.0));
    }

    private void editNearbySigns() {
        if (!autoEditSigns.get() || mc.world == null || mc.player == null || mc.interactionManager == null || mc.getNetworkHandler() == null) return;

        pruneEditedSignCache();
        processPendingSignEdits();

        BlockPos base = mc.player.getBlockPos();
        int range = signRange.get();
        double maxDistSq = (range + 0.75) * (range + 0.75);

        for (int y = -range; y <= range; y++) {
            for (int x = -range; x <= range; x++) {
                for (int z = -range; z <= range; z++) {
                    BlockPos pos = base.add(x, y, z);
                    if (base.getSquaredDistance(pos) > maxDistSq) continue;
                    if (editedSigns.containsKey(pos)) continue;
                    if (pendingSignEdits.containsKey(pos)) continue;

                    BlockEntity blockEntity = mc.world.getBlockEntity(pos);
                    if (!(blockEntity instanceof SignBlockEntity sign)) continue;
                    if (skipWaxedSigns.get() && sign.isWaxed()) continue;

                    requestSignEdit(pos.toImmutable());
                    return;
                }
            }
        }
    }

    private void requestSignEdit(BlockPos pos) {
        BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(pos), faceFor(pos), pos, false);
        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
        mc.player.swingHand(Hand.MAIN_HAND);
        pendingSignEdits.put(pos, new PendingSignEdit(ticks + signEditDelayTicks.get(), 0));
    }

    private void processPendingSignEdits() {
        Iterator<Map.Entry<BlockPos, PendingSignEdit>> it = pendingSignEdits.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, PendingSignEdit> entry = it.next();
            BlockPos pos = entry.getKey();
            PendingSignEdit pending = entry.getValue();
            if (ticks < pending.sendAtTick) continue;

            BlockEntity blockEntity = mc.world.getBlockEntity(pos);
            if (!(blockEntity instanceof SignBlockEntity sign) || (skipWaxedSigns.get() && sign.isWaxed())) {
                it.remove();
                editedSigns.put(pos, ticks);
                continue;
            }

            sendSignEdit(pos, true);
            if (editBackSide.get()) sendSignEdit(pos, false);

            int nextAttempt = pending.attempts + 1;
            if (nextAttempt >= signEditAttempts.get()) {
                it.remove();
                editedSigns.put(pos, ticks);
            } else {
                entry.setValue(new PendingSignEdit(ticks + Math.max(1, signEditDelayTicks.get()), nextAttempt));
            }
        }
    }

    private Direction faceFor(BlockPos pos) {
        Vec3d delta = mc.player.getEyePos().subtract(Vec3d.ofCenter(pos));
        double ax = Math.abs(delta.x);
        double ay = Math.abs(delta.y);
        double az = Math.abs(delta.z);

        if (ay >= ax && ay >= az) return delta.y >= 0 ? Direction.UP : Direction.DOWN;
        if (ax >= az) return delta.x >= 0 ? Direction.EAST : Direction.WEST;
        return delta.z >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private void sendSignEdit(BlockPos pos, boolean front) {
        String date = LocalDate.now().toString();
        mc.getNetworkHandler().sendPacket(new UpdateSignC2SPacket(
            pos,
            front,
            "stolen",
            "by",
            "hux",
            date
        ));
    }

    private void pruneEditedSignCache() {
        int cooldownTicks = Math.max(1, signCooldownSeconds.get() * 20);
        Iterator<Map.Entry<BlockPos, Integer>> it = editedSigns.entrySet().iterator();
        while (it.hasNext()) {
            if (ticks - it.next().getValue() >= cooldownTicks) it.remove();
        }
    }

    private record PendingSignEdit(int sendAtTick, int attempts) {}
}
