package com.example.addon;
import com.example.addon.modules.ChunkMapperModule;
import com.example.addon.commands.LookAtCommand;
import com.example.addon.commands.BoatBaritoneCommand;
import com.example.addon.modules.SkinBlink;
import com.example.addon.modules.ModuleExample;
import com.example.addon.modules.MassInstaMine;
import com.example.addon.modules.AutoRefill;
import com.example.addon.modules.LiquidFiller;
import com.example.addon.modules.UtilsTestModule;
import com.example.addon.modules.AutoJumpFallSave;
import com.example.addon.modules.PaketLimiter;
import com.example.addon.modules.WaterSwimModule;
import com.example.addon.modules.PhasingModule;
import com.example.addon.modules.PositionLogger;
import com.example.addon.modules.UltraPerformanceMode;
import com.example.addon.modules.AutoBuilderPlus;
import com.example.addon.modules.AutoBuilderPlus2;
import com.example.addon.modules.Stalker;
import com.example.addon.modules.AutoTotemSplit;
import com.example.addon.modules.SpinBot;
import com.example.addon.modules.ReachMiner;
import com.example.addon.modules.BowLauncher;
import com.example.addon.modules.ItemFrameLoader;
import com.example.addon.modules.Auto5x5Builder;
import com.example.addon.modules.RegionMiner;
import com.example.addon.modules.AimBot2;
import com.example.addon.modules.YMinus66Return;
import com.example.addon.modules.ElytraCrawlDesync;
import com.example.addon.modules.BoatBaritoneElytra;
import com.example.addon.modules.HomeChestShuttle;
import com.example.addon.modules.DemonTotem;
import com.example.addon.modules.RenderPlayersInfo;
import com.example.addon.modules.ServerPluginList;
import com.example.addon.modules.PlayerPosAlerts;
import com.example.addon.modules.ServerMovementAudit;
import com.example.addon.modules.ClientWorldBorderBypass;
import com.mojang.logging.LogUtils;
import meteordevelopment.meteorclient.addons.GithubRepo;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.commands.Commands;
import meteordevelopment.meteorclient.systems.hud.HudGroup;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.item.Items;
import org.slf4j.Logger;

public class AddonTemplate extends MeteorAddon {
    public static final Logger LOG = LogUtils.getLogger();

    public static final Category MISC = new Category("Hux Misc", Items.COMPASS.getDefaultStack());
    public static final Category BUILDER = new Category("Hux Builder", Items.SCAFFOLDING.getDefaultStack());
    public static final Category MINING = new Category("Hux Mining", Items.DIAMOND_PICKAXE.getDefaultStack());
    public static final Category MOVEMENT = new Category("Hux Movement", Items.ELYTRA.getDefaultStack());
    public static final Category SERVER_6B6T = new Category("Hux 6b6t", Items.ENDER_CHEST.getDefaultStack());
    public static final Category COMBAT = new Category("Hux Combat", Items.DIAMOND_SWORD.getDefaultStack());
    public static final Category UTILITY = new Category("Hux Utility", Items.REDSTONE.getDefaultStack());

    // Legacy aliases so older module files still compile while categories get cleaned up.
    public static final Category DRCOCONUT = UTILITY;
    public static final Category fuckwithanticheat = MOVEMENT;
    public static final Category CATEGORY = MISC;
    public static final Category KRAV = BUILDER;
    public static final HudGroup HUD_GROUP = new HudGroup("DrCoconut");

    @Override
    public void onInitialize() {
        LOG.info("Initializing Hux Builder Mapper Addon");

        // Add all modules
        Modules.get().add(new AutoRefill());
        Modules.get().add(new BowLauncher());
        Modules.get().add(new Auto5x5Builder());
        Modules.get().add(new AutoBuilderPlus());
        Modules.get().add(new AutoBuilderPlus2());
        Modules.get().add(new AutoJumpFallSave());
        Modules.get().add(new PaketLimiter());
        Modules.get().add(new UltraPerformanceMode());
        Modules.get().add(new PositionLogger());
        Modules.get().add(new ChunkMapperModule());
        Modules.get().add(new PhasingModule());
        Modules.get().add(new LiquidFiller());
        Modules.get().add(new ReachMiner());
        Modules.get().add(new AutoTotemSplit());
        Modules.get().add(new UtilsTestModule());
        Modules.get().add(new MassInstaMine());
        Modules.get().add(new RegionMiner());
        Modules.get().add(new SkinBlink());
        Modules.get().add(new WaterSwimModule());
        Modules.get().add(new Stalker());
        Modules.get().add(new SpinBot());
        Modules.get().add(new ModuleExample());
        Commands.add(new LookAtCommand());
        Commands.add(new BoatBaritoneCommand());
        Modules.get().add(new ItemFrameLoader());
        Modules.get().add(new AimBot2());
        Modules.get().add(new YMinus66Return());
        Modules.get().add(new ElytraCrawlDesync());
        Modules.get().add(new BoatBaritoneElytra());
        Modules.get().add(new HomeChestShuttle());
        Modules.get().add(new DemonTotem());
        Modules.get().add(new RenderPlayersInfo());
        Modules.get().add(new ServerPluginList());
        Modules.get().add(new PlayerPosAlerts());
        Modules.get().add(new ServerMovementAudit());
        Modules.get().add(new ClientWorldBorderBypass());
    }

    @Override
    public void onRegisterCategories() {
        Modules.registerCategory(MISC);
        Modules.registerCategory(BUILDER);
        Modules.registerCategory(MINING);
        Modules.registerCategory(MOVEMENT);
        Modules.registerCategory(SERVER_6B6T);
        Modules.registerCategory(COMBAT);
        Modules.registerCategory(UTILITY);
    }

    @Override
    public String getPackage() {
        return "com.example.addon";
    }

    @Override
    public GithubRepo getRepo() {
        return new GithubRepo("huxs custom mod", "not made with chatgpy100%%%%");
    }
}
