package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.option.GameOptions;
import net.minecraft.entity.player.PlayerModelPart;
import net.minecraft.network.packet.Packet;

import java.lang.reflect.Constructor;

public class SkinBlink extends Module {
    
    public enum BlinkMode {
        NORMAL,
        RANDOM        // Toggles all skin parts
    }
    
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    
    private final Setting<BlinkMode> mode = sgGeneral.add(new EnumSetting.Builder<BlinkMode>()
        .name("mode")
        .description("The blink mode to use")
        .defaultValue(BlinkMode.NORMAL)
        .build()
    );
    
    private final Setting<Integer> intervalTicks = sgGeneral.add(new IntSetting.Builder()
        .name("interval-ticks")
        .defaultValue(10)
        .min(-10)
        .build()
    );
    
    private final Setting<Boolean> blinkCape = sgGeneral.add(new BoolSetting.Builder()
        .name("blink-cape")
        .description("Whether to blink the cape as well")
        .defaultValue(true)
        .build()
    );
    private int ticks;
    private boolean show = true;
    
    public SkinBlink() {
        super(AddonTemplate.MISC, "skin-blink", "Blinks all skin layers and cape.");
    }
    
    @Override
    public void onActivate() {
        ticks = 0;
        show = true;
        info("Skin blink activated with " + mode.get().toString().toLowerCase() + " mode");
    }
    
    @Override
    public void onDeactivate() {
        // Restore all skin parts when disabling
        if (mc.options != null) {
            // Restore all parts to visible
            for (PlayerModelPart part : PlayerModelPart.values()) {
                mc.options.setPlayerModelPart(part, true);
            }
            if (blinkCape.get()) {
                mc.options.setPlayerModelPart(PlayerModelPart.CAPE, true);
            }
            sendSkinUpdate();
            info("Skin blink deactivated - all parts restored");
        }
    }
    
    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.getNetworkHandler() == null || mc.player == null) return;
        
        ticks++;
        if (ticks < intervalTicks.get()) return;
        ticks = 0;
        
        show = !show;
        
        // Update skin parts based on mode
        switch (mode.get()) {
            case NORMAL:
                updateNormalMode();
                break;
            case RANDOM:
                updateRandomMode();
                break;
        }
        
        // Send update to server
        sendSkinUpdate();
    }
    
    private void updateNormalMode() {
        // Toggle all skin parts
        for (PlayerModelPart part : PlayerModelPart.values()) {
            if (part == PlayerModelPart.CAPE && !blinkCape.get()) continue;
            mc.options.setPlayerModelPart(part, show);
        }
    }
    
    private void updateRandomMode() {
        // Randomly toggle skin parts
        for (PlayerModelPart part : PlayerModelPart.values()) {
            if (part == PlayerModelPart.CAPE && !blinkCape.get()) continue;
            mc.options.setPlayerModelPart(part, Math.random() < 0.5);
        }
    }

    private void sendSkinUpdate() {
        if (mc.getNetworkHandler() == null || mc.player == null) return;
        
        try {
            sendSkinUpdateWithReflection();
        } catch (Exception e) {
            error("Failed to send skin update: " + e.getMessage());
        }
    }
    
    private void sendSkinUpdateWithReflection() throws Exception {
        // Calculate skin parts bitmask
        int skinParts = 0;
        for (PlayerModelPart part : PlayerModelPart.values()) {
            if (mc.options.isPlayerModelPartEnabled(part)) {
                skinParts |= part.getBitFlag();
            }
        }
        
        // Try different packet class names
        String[] packetClassNames = {
            "net.minecraft.network.packet.c2s.play.ClientSettingsC2SPacket",
            "net.minecraft.network.packet.c2s.play.ClientOptionsC2SPacket",
            "net.minecraft.class_2828", // Common Yarn mapping
            "net.minecraft.class_8046"  // Common Yarn mapping for newer versions
        };
        
        for (String className : packetClassNames) {
            try {
                Class<?> packetClass = Class.forName(className);
                
                // Try different constructors
                Constructor<?>[] constructors = packetClass.getConstructors();
                for (Constructor<?> constructor : constructors) {
                    try {
                        Object packet = null;
                        Class<?>[] paramTypes = constructor.getParameterTypes();
                        
                        if (paramTypes.length == 1 && paramTypes[0].isAssignableFrom(mc.player.getClass())) {
                            // Constructor with PlayerEntity
                            packet = constructor.newInstance(mc.player);
                        } else if (paramTypes.length >= 8) {
                            // Constructor with multiple parameters (language, view distance, etc.)
                            // We'll try to create it with default values
                            Object[] params = new Object[paramTypes.length];
                            
                            for (int i = 0; i < paramTypes.length; i++) {
                                if (paramTypes[i] == String.class) {
                                    params[i] = "en_us";
                                } else if (paramTypes[i] == int.class || paramTypes[i] == Integer.class) {
                                    if (i == 1) params[i] = 8; // view distance
                                    else params[i] = skinParts; // skin parts (might be at index 4 or 5)
                                } else if (paramTypes[i] == boolean.class || paramTypes[i] == Boolean.class) {
                                    params[i] = false;
                                } else {
                                    // Try to get default value
                                    params[i] = null;
                                }
                            }
                            
                            packet = constructor.newInstance(params);
                        }
                        
                        if (packet != null) {
                            // Send the packet
                            mc.getNetworkHandler().sendPacket((Packet<?>) packet);
                            return;
                        }
                    } catch (Exception e) {
                        // Try next constructor
                    }
                }
            } catch (ClassNotFoundException e) {
                // Try next class name
            }
        }
        
        // If reflection fails, try to trigger the skin update by simulating the skin screen closing
        try {
            if (mc.options != null) {
                mc.options.write();
                
                try {
                    java.lang.reflect.Method syncMethod = GameOptions.class.getMethod("sync");
                    syncMethod.invoke(mc.options);
                } catch (NoSuchMethodException e) {
                    // Method doesn't exist in this version
                }
            }
        } catch (Exception e) {
            throw new Exception("All methods failed: " + e.getMessage());
        }
    }
}