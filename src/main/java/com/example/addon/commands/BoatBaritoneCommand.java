package com.example.addon.commands;

import com.example.addon.modules.BoatBaritoneElytra;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.command.CommandSource;

public class BoatBaritoneCommand extends Command {
    public BoatBaritoneCommand() {
        super("boatbaritone", "Sets a Baritone elytra path target for automatic boat steering.", "boatelytra", "bboat");
    }

    @Override
    public void build(LiteralArgumentBuilder<CommandSource> builder) {
        builder.then(literal("stop").executes(context -> {
            BoatBaritoneElytra module = getModule();
            if (module == null) return SINGLE_SUCCESS;

            module.stopCommandPath();
            return SINGLE_SUCCESS;
        }));

        builder.then(literal("status").executes(context -> {
            BoatBaritoneElytra module = getModule();
            if (module == null) return SINGLE_SUCCESS;

            info(module.getCommandStatus());
            return SINGLE_SUCCESS;
        }));

        builder.then(argument("x", DoubleArgumentType.doubleArg())
            .then(argument("z", DoubleArgumentType.doubleArg())
                .executes(context -> {
                    BoatBaritoneElytra module = getModule();
                    if (module == null) return SINGLE_SUCCESS;

                    enableIfNeeded(module);
                    double x = DoubleArgumentType.getDouble(context, "x");
                    double z = DoubleArgumentType.getDouble(context, "z");
                    module.startCommandPath(x, z);
                    return SINGLE_SUCCESS;
                })
            )
            .then(argument("y", DoubleArgumentType.doubleArg())
                .then(argument("z", DoubleArgumentType.doubleArg())
                    .executes(context -> {
                        BoatBaritoneElytra module = getModule();
                        if (module == null) return SINGLE_SUCCESS;

                        enableIfNeeded(module);
                        double x = DoubleArgumentType.getDouble(context, "x");
                        double y = DoubleArgumentType.getDouble(context, "y");
                        double z = DoubleArgumentType.getDouble(context, "z");
                        module.startCommandPath(x, y, z);
                        return SINGLE_SUCCESS;
                    })
                )
            )
        );
    }

    private BoatBaritoneElytra getModule() {
        BoatBaritoneElytra module = BoatBaritoneElytra.INSTANCE;
        if (module == null) module = Modules.get().get(BoatBaritoneElytra.class);

        if (module == null) {
            error("boat-baritone-elytra module was not found.");
            return null;
        }

        return module;
    }

    private void enableIfNeeded(BoatBaritoneElytra module) {
        if (!module.isActive()) module.toggle();
    }
}
