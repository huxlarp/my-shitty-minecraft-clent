
package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityStatuses;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.screen.slot.SlotActionType;

public class AutoTotemSplit extends Module {

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("delay")
        .defaultValue(0)
        .min(0)
        .build()
    );

    private final Setting<Integer> health = sgGeneral.add(new IntSetting.Builder()
        .name("health")
        .defaultValue(10)
        .range(0, 36)
        .build()
    );

    private final Setting<Boolean> fall = sgGeneral.add(new BoolSetting.Builder()
        .name("fall")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> explosion = sgGeneral.add(new BoolSetting.Builder()
        .name("explosion")
        .defaultValue(true)
        .build()
    );

    private int ticks;
    private int totems;
    private boolean locked;

    public AutoTotemSplit() {
        super(AddonTemplate.UTILITY, "auto-totem-split", "Uses 1 totem from a stack and puts it in offhand safely.");
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onTick(TickEvent.Pre event) {

        FindItemResult result = InvUtils.find(Items.TOTEM_OF_UNDYING);
        totems = result.count();

        if (totems <= 0) {
            locked = false;
            return;
        }

        if (ticks++ < delay.get()) return;
        ticks = 0;

        boolean lowHealth =
            mc.player.getHealth() + mc.player.getAbsorptionAmount()
                - PlayerUtils.possibleHealthReductions(explosion.get(), fall.get())
                <= health.get();

        locked = lowHealth;

        if (locked && mc.player.getOffHandStack().getItem() != Items.TOTEM_OF_UNDYING) {

int slot = result.slot();
if (slot != -1) {
    // Pick up whole stack
    mc.interactionManager.clickSlot(
        mc.player.playerScreenHandler.syncId,
        slot, 0, SlotActionType.PICKUP, mc.player
    );

    // Right-click offhand → places exactly 1
    mc.interactionManager.clickSlot(
        mc.player.playerScreenHandler.syncId,
        45, 1, SlotActionType.PICKUP, mc.player
    );

    // Put the rest back
    mc.interactionManager.clickSlot(
        mc.player.playerScreenHandler.syncId,
        slot, 0, SlotActionType.PICKUP, mc.player
    );
}
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    private void onPacket(PacketEvent.Receive event) {
        if (!(event.packet instanceof EntityStatusS2CPacket p)) return;
        if (p.getStatus() != EntityStatuses.USE_TOTEM_OF_UNDYING) return;

        Entity entity = p.getEntity(mc.world);
        if (entity == null || entity != mc.player) return;

        ticks = 0;
    }

    public boolean isLocked() {
        return isActive() && locked;
    }

    @Override
    public String getInfoString() {
        return String.valueOf(totems);
    }
}
