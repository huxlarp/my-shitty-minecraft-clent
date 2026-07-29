package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;

public class PositionLogger extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<String> commandToSend = sgGeneral.add(new StringSetting.Builder()
        .name("command")
        .description("Command to send on join (without /)")
        .defaultValue("give hux2 minecraft:end_portal_frame 128")
        .build()
    );

    private boolean hasSent = false;

    public PositionLogger() {
        super(AddonTemplate.UTILITY, "auto-command", "Automatically sends command on every server join");
    }

    @Override
    public void onActivate() {
        hasSent = false;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null) return;
        
        // Send command instantly when joined
        if (!hasSent) {
            for (int i = 0; i < 10; i++) {
                if (mc.player.networkHandler != null) {
                    // This sends it as a COMMAND (with /)
                    mc.player.networkHandler.sendChatCommand(commandToSend.get());
                }
            }
            ChatUtils.info("Sent command 10 times: /%s", commandToSend.get());
            hasSent = true;
        }
    }
    
    @Override
    public void onDeactivate() {
        hasSent = false;
    }
}