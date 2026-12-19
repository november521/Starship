package dev.starship.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.starship.core.geometry.Pose;
import dev.starship.cruise.CruiseDrive;
import dev.starship.platform.ShipAccess;
import dev.starship.ship.ShipEntity;
import java.util.function.Function;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

final class CruiseCommands {
    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return Commands.literal("cruise")
                .executes(ctx -> execute(ctx.getSource(), origin -> CruiseDrive.ahead(origin, 4096)))
                .then(Commands.argument("distance", IntegerArgumentType.integer(1))
                        .executes(ctx -> execute(ctx.getSource(), origin -> CruiseDrive.ahead(origin,
                                IntegerArgumentType.getInteger(ctx, "distance")))))
                .then(Commands.literal("to").then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                .executes(ctx -> execute(ctx.getSource(), origin -> new Pose(
                                        IntegerArgumentType.getInteger(ctx, "x"), origin.y(),
                                        IntegerArgumentType.getInteger(ctx, "z"), origin.yaw()))))))
                .then(Commands.literal("cancel").executes(ctx -> execute(ctx.getSource(), null)));
    }

    private static int execute(CommandSourceStack source, Function<Pose, Pose> destination) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!ShipAccess.operate(player) || !(player.getVehicle() instanceof ShipEntity ship) || !ship.isPilot(player)) {
            source.sendFailure(Component.translatable("starship.cruise.pilot"));
            return 0;
        }
        if (destination != null) return ship.startCruise(player, destination.apply(ship.pose())) ? 1 : 0;
        if (ship.cancelCruise(player)) return 1;
        source.sendFailure(Component.translatable("starship.cruise.cannot_cancel"));
        return 0;
    }

    private CruiseCommands() {}
}
