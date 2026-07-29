package com.hux.addonds;

import com.hux.addonds.modules.ClientWorldBorderBypass;
import com.hux.addonds.modules.MassInstaMine;
import com.hux.addonds.modules.SkinBlink;
import com.mojang.logging.LogUtils;
import meteordevelopment.meteorclient.addons.GithubRepo;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.item.Items;
import org.slf4j.Logger;

public class HuxsAddonds extends MeteorAddon {
    public static final Logger LOG = LogUtils.getLogger();

    public static final Category ADDONDS = new Category("Huxs Addonds", Items.COMPASS.getDefaultStack());
    public static final Category MISC = ADDONDS;
    public static final Category MINING = ADDONDS;
    public static final Category UTILITY = ADDONDS;

    @Override
    public void onInitialize() {
        LOG.info("Initializing Huxs Addonds");

        Modules.get().add(new ClientWorldBorderBypass());
        Modules.get().add(new SkinBlink());
        Modules.get().add(new MassInstaMine());
    }

    @Override
    public void onRegisterCategories() {
        Modules.registerCategory(ADDONDS);
    }

    @Override
    public String getPackage() {
        return "com.hux.addonds";
    }

    @Override
    public GithubRepo getRepo() {
        return new GithubRepo("hux", "huxs-addonds");
    }
}
