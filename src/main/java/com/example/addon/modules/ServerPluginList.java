package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import com.mojang.brigadier.tree.CommandNode;
import meteordevelopment.meteorclient.events.game.ReceiveMessageEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;

import java.util.Set;
import java.util.TreeSet;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ServerPluginList extends Module {
    private static final Pattern PLUGINS_LINE = Pattern.compile("(?i).*plugins?\\s*\\(?\\d*\\)?\\s*:?\\s*(.+)");
    private static final Map<String, String> COMMAND_FINGERPRINTS = new HashMap<>();
    private static final Map<String, String> CHAT_FINGERPRINTS = new HashMap<>();

    static {
        COMMAND_FINGERPRINTS.put("lp", "LuckPerms");
        COMMAND_FINGERPRINTS.put("luckperms", "LuckPerms");
        COMMAND_FINGERPRINTS.put("we", "WorldEdit");
        COMMAND_FINGERPRINTS.put("worldedit", "WorldEdit");
        COMMAND_FINGERPRINTS.put("/calc", "WorldEdit");
        COMMAND_FINGERPRINTS.put("rg", "WorldGuard");
        COMMAND_FINGERPRINTS.put("region", "WorldGuard");
        COMMAND_FINGERPRINTS.put("co", "CoreProtect");
        COMMAND_FINGERPRINTS.put("coreprotect", "CoreProtect");
        COMMAND_FINGERPRINTS.put("viaver", "ViaVersion");
        COMMAND_FINGERPRINTS.put("viaversion", "ViaVersion");
        COMMAND_FINGERPRINTS.put("protocol", "ProtocolLib or ProtocolSupport");
        COMMAND_FINGERPRINTS.put("spark", "spark");
        COMMAND_FINGERPRINTS.put("tab", "TAB");
        COMMAND_FINGERPRINTS.put("vault", "Vault");
        COMMAND_FINGERPRINTS.put("cmil", "CMI");
        COMMAND_FINGERPRINTS.put("cmi", "CMI");
        COMMAND_FINGERPRINTS.put("essentials", "EssentialsX");
        COMMAND_FINGERPRINTS.put("home", "EssentialsX/CMI-like homes");
        COMMAND_FINGERPRINTS.put("sethome", "EssentialsX/CMI-like homes");
        COMMAND_FINGERPRINTS.put("tpa", "EssentialsX/CMI-like teleport");
        COMMAND_FINGERPRINTS.put("tpaccept", "EssentialsX/CMI-like teleport");
        COMMAND_FINGERPRINTS.put("bal", "EssentialsX/CMI-like economy");
        COMMAND_FINGERPRINTS.put("balance", "EssentialsX/CMI-like economy");
        COMMAND_FINGERPRINTS.put("pay", "EssentialsX/CMI-like economy");
        COMMAND_FINGERPRINTS.put("ah", "AuctionHouse/AuctionMaster-like auction");
        COMMAND_FINGERPRINTS.put("auction", "AuctionHouse/AuctionMaster-like auction");
        COMMAND_FINGERPRINTS.put("shop", "ShopGUIPlus/ChestShop-like shop");
        COMMAND_FINGERPRINTS.put("rtp", "RandomTeleport/wilderness-like teleport");
        COMMAND_FINGERPRINTS.put("wild", "RandomTeleport/wilderness-like teleport");
        COMMAND_FINGERPRINTS.put("claim", "GriefPrevention/Lands-like claims");
        COMMAND_FINGERPRINTS.put("claims", "GriefPrevention/Lands-like claims");
        COMMAND_FINGERPRINTS.put("lands", "Lands");
        COMMAND_FINGERPRINTS.put("towny", "Towny");
        COMMAND_FINGERPRINTS.put("mcmmo", "mcMMO");
        COMMAND_FINGERPRINTS.put("jobs", "Jobs Reborn");
        COMMAND_FINGERPRINTS.put("quest", "Quests plugin");
        COMMAND_FINGERPRINTS.put("quests", "Quests plugin");
        COMMAND_FINGERPRINTS.put("citizens", "Citizens");
        COMMAND_FINGERPRINTS.put("npc", "Citizens-like NPC plugin");
        COMMAND_FINGERPRINTS.put("hologram", "Holograms plugin");
        COMMAND_FINGERPRINTS.put("holograms", "Holograms plugin");
        COMMAND_FINGERPRINTS.put("litebans", "LiteBans");
        COMMAND_FINGERPRINTS.put("ban", "Ban/permission plugin, not specific");
        COMMAND_FINGERPRINTS.put("mute", "Mute/permission plugin, not specific");

        CHAT_FINGERPRINTS.put("luckperms", "LuckPerms");
        CHAT_FINGERPRINTS.put("worldedit", "WorldEdit");
        CHAT_FINGERPRINTS.put("worldguard", "WorldGuard");
        CHAT_FINGERPRINTS.put("coreprotect", "CoreProtect");
        CHAT_FINGERPRINTS.put("viaversion", "ViaVersion");
        CHAT_FINGERPRINTS.put("protocolsupport", "ProtocolSupport");
        CHAT_FINGERPRINTS.put("essentials", "EssentialsX");
        CHAT_FINGERPRINTS.put("you have to wait", "Teleport cooldown plugin");
        CHAT_FINGERPRINTS.put("to teleport again", "Teleport cooldown plugin");
        CHAT_FINGERPRINTS.put("wants to teleport to you", "TPA plugin, likely EssentialsX/CMI");
        CHAT_FINGERPRINTS.put("type /tpaccept", "TPA plugin, likely EssentialsX/CMI");
        CHAT_FINGERPRINTS.put("auction", "Auction plugin");
        CHAT_FINGERPRINTS.put("claim", "Claims plugin");
        CHAT_FINGERPRINTS.put("lands", "Lands");
        CHAT_FINGERPRINTS.put("towny", "Towny");
        CHAT_FINGERPRINTS.put("mcmmo", "mcMMO");
        CHAT_FINGERPRINTS.put("jobs", "Jobs Reborn");
        CHAT_FINGERPRINTS.put("quest", "Quests plugin");
        CHAT_FINGERPRINTS.put("combat tagged", "CombatLogX/PvPManager-like combat tag");
        CHAT_FINGERPRINTS.put("you are now in combat", "CombatLogX/PvPManager-like combat tag");
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> requestPluginsCommand = sgGeneral.add(new BoolSetting.Builder()
            .name("request-plugins-command")
            .description("Runs /plugins when enabled. This only works if the server allows that command.")
            .defaultValue(false)
            .build()
    );

    private final Setting<Boolean> listCommandNamespaces = sgGeneral.add(new BoolSetting.Builder()
            .name("list-command-namespaces")
            .description("Lists plugin-like namespaces exposed by server commands, such as plugin:command.")
            .defaultValue(true)
            .build()
    );

    private final Setting<Boolean> inferFromCommands = sgGeneral.add(new BoolSetting.Builder()
            .name("infer-from-commands")
            .description("Guesses likely plugins from public command names sent to your client.")
            .defaultValue(true)
            .build()
    );

    private final Setting<Boolean> inferFromChat = sgGeneral.add(new BoolSetting.Builder()
            .name("infer-from-chat")
            .description("Guesses likely plugins from visible chat messages.")
            .defaultValue(true)
            .build()
    );

    private final Setting<Integer> autoRequestDelay = sgGeneral.add(new IntSetting.Builder()
            .name("auto-request-delay")
            .description("Ticks to wait after enable before sending /plugins.")
            .defaultValue(20)
            .min(0)
            .max(200)
            .sliderRange(0, 100)
            .build()
    );

    private int ticks;
    private boolean requested;
    private final Set<String> seenChatGuesses = new TreeSet<>();
    private final List<String> pendingOutput = new ArrayList<>();

    public ServerPluginList() {
        super(AddonTemplate.UTILITY, "server-plugin-list", "Lists and guesses plugins from public client-visible server info.");
    }

    @Override
    public void onActivate() {
        ticks = 0;
        requested = false;
        seenChatGuesses.clear();
        pendingOutput.clear();
        if (listCommandNamespaces.get()) listExposedCommandNamespaces();
        if (inferFromCommands.get()) listCommandFingerprints();
    }

    @EventHandler
    private void onTick(meteordevelopment.meteorclient.events.world.TickEvent.Pre event) {
        flushPendingOutput();

        if (!requestPluginsCommand.get() || requested || mc.player == null) return;
        if (ticks++ < autoRequestDelay.get()) return;

        requested = true;
        info("Requesting /plugins. If the server hides it, Minecraft will show the server's normal denial message.");
        mc.player.networkHandler.sendChatCommand("plugins");
    }

    @EventHandler
    private void onMessage(ReceiveMessageEvent event) {
        if (event.getMessage() == null) return;

        String raw = event.getMessage().getString();
        String clean = stripFormatting(raw);
        if (clean.startsWith("[Meteor]") || clean.startsWith("[Server Plugin List]")) return;
        if (inferFromChat.get()) inferFromChat(clean);

        Matcher matcher = PLUGINS_LINE.matcher(clean);
        if (!matcher.matches()) return;

        String plugins = matcher.group(1).trim();
        if (plugins.isEmpty()) return;

        queueOutput("Server exposed plugins: " + plugins);
    }

    private void listExposedCommandNamespaces() {
        if (mc.player == null || mc.player.networkHandler == null) return;

        Set<String> namespaces = new TreeSet<>();
        for (CommandNode<?> node : mc.player.networkHandler.getCommandDispatcher().getRoot().getChildren()) {
            String name = node.getName();
            int colon = name.indexOf(':');
            if (colon > 0) namespaces.add(name.substring(0, colon));
        }

        if (namespaces.isEmpty()) {
            info("No plugin namespaces are exposed in the server command tree.");
        } else {
            info("Exposed command namespaces: %s", String.join(", ", namespaces));
        }
    }

    private void listCommandFingerprints() {
        if (mc.player == null || mc.player.networkHandler == null) return;

        Set<String> guesses = new TreeSet<>();
        Set<String> exposedCommands = new TreeSet<>();
        collectCommandNames(mc.player.networkHandler.getCommandDispatcher().getRoot(), exposedCommands, 0);

        for (String rawName : exposedCommands) {
            String name = rawName.toLowerCase();
            int colon = name.indexOf(':');
            if (colon > 0) {
                String namespace = name.substring(0, colon);
                if (!namespace.equals("minecraft") && !namespace.equals("bukkit")) {
                    guesses.add(namespace + " (exposed namespace)");
                }
                name = name.substring(colon + 1);
            }

            String guess = COMMAND_FINGERPRINTS.get(name);
            if (guess != null) guesses.add(guess + " (command: " + rawName + ")");
        }

        if (guesses.isEmpty()) {
            info("No useful plugin fingerprints found in the public command tree.");
        } else {
            info("Client-visible plugin guesses: %s", String.join(", ", guesses));
        }
    }

    private void collectCommandNames(CommandNode<?> node, Set<String> names, int depth) {
        if (depth > 1) return;

        for (CommandNode<?> child : node.getChildren()) {
            names.add(child.getName());
            if (depth == 0) collectCommandNames(child, names, depth + 1);
        }
    }

    private void inferFromChat(String message) {
        String lower = message.toLowerCase();
        for (Map.Entry<String, String> entry : CHAT_FINGERPRINTS.entrySet()) {
            if (!lower.contains(entry.getKey())) continue;
            String guess = entry.getValue() + " (chat clue: \"" + entry.getKey() + "\")";
            if (seenChatGuesses.add(guess)) queueOutput("Client-visible plugin guess: " + guess);
        }
    }

    private void queueOutput(String message) {
        if (pendingOutput.size() >= 20) pendingOutput.remove(0);
        pendingOutput.add(message);
    }

    private void flushPendingOutput() {
        if (pendingOutput.isEmpty()) return;

        List<String> copy = new ArrayList<>(pendingOutput);
        pendingOutput.clear();
        for (String message : copy) info(message);
    }

    private String stripFormatting(String text) {
        return text == null ? "" : text.replaceAll("(?i)\\u00A7[0-9A-FK-OR]", "");
    }
}
