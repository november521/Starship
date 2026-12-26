package dev.starship.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.NavIntent;
import dev.starship.cabin.NavIntent.Action;
import dev.starship.cabin.NavIntent.Target;
import dev.starship.core.geometry.Pose;
import dev.starship.cruise.CruiseCourse;
import dev.starship.cruise.JumpSequence;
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
                .then(Commands.literal("start").executes(ctx -> navigate(ctx.getSource(), Action.CRUISE, Target.OPEN, 0, 0)))
                .then(Commands.literal("stop").executes(ctx -> navigate(ctx.getSource(), Action.STOP, Target.OPEN, 0, 0)))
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

    static LiteralArgumentBuilder<CommandSourceStack> jump() {
        return Commands.literal("jump")
                .executes(ctx -> navigate(ctx.getSource(), Action.JUMP, Target.AHEAD, 4096, 0))
                .then(Commands.argument("distance", IntegerArgumentType.integer(JumpSequence.MIN_DISTANCE, CruiseCourse.MAX_DISTANCE))
                        .executes(ctx -> navigate(ctx.getSource(), Action.JUMP, Target.AHEAD,
                                IntegerArgumentType.getInteger(ctx, "distance"), 0)))
                .then(Commands.literal("to").then(Commands.argument("x", IntegerArgumentType.integer())
                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                .executes(ctx -> navigate(ctx.getSource(), Action.JUMP, Target.POSITION,
                                        IntegerArgumentType.getInteger(ctx, "x"), IntegerArgumentType.getInteger(ctx, "z"))))))
                .then(Commands.literal("cancel").executes(ctx -> navigate(ctx.getSource(), Action.STOP, Target.OPEN, 0, 0)));
    }

    private static int navigate(CommandSourceStack source, Action action, Target target, int x, int z) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        var cabin = CabinEntity.current(player);
        if (cabin == null || !cabin.plan().starship()) {
            source.sendFailure(Component.translatable("starship.nav.seat"));
            return 0;
        }
        return cabin.navigate(player, NavIntent.of(cabin, player, action, target, x, z,
                cabin.highReady() ? CruiseCourse.HIGH : CruiseCourse.FAST, false, null, "")) ? 1 : 0;
    }

    private static int execute(CommandSourceStack source, Function<Pose, Pose> destination) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        var cabin = CabinEntity.current(player);
        if (cabin != null && cabin.plan().starship()) {
            if (destination == null) return navigate(source, Action.STOP, Target.OPEN, 0, 0);
            source.sendFailure(Component.translatable("starship.nav.migrate"));
            return 0;
        }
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
