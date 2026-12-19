package dev.starship.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.platform.ShipAccess;
import java.util.Comparator;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;

final class CabinCommands {
    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        var node = Commands.literal("g0");
        for (String action : List.of("spawn", "fixed", "board", "leave", "line", "orbit", "stop", "rig",
                "load", "transfer", "cancel", "status"))
            node.then(Commands.literal(action).executes(ctx -> run(ctx.getSource(), action)));
        return node;
    }

    private static int run(CommandSourceStack source, String action) throws CommandSyntaxException {
        ServerPlayer p = source.getPlayerOrException();
        if (!ShipAccess.operate(p) || p.isPassenger()) {
            source.sendFailure(Component.translatable("starship.creative"));
            return 0;
        }
        var ship = CabinEntity.current(p);
        var level = p.serverLevel();
        boolean success;
        if (ship == null && (action.equals("spawn") || action.equals("fixed"))) {
            ship = Starship.CABIN.get().create(level);
            if (ship == null) return 0;
            ship.moveTo(p.getX(), p.getY() + 6, p.getZ(), Mth.wrapDegrees(p.getYRot()), 0);
            success = ship.prepare(action.equals("fixed")) && level.addFreshEntity(ship) && ship.board(p);
            if (!success) ship.discard();
        } else if (ship == null && action.equals("board")) {
            ship = level.getEntitiesOfClass(CabinEntity.class, p.getBoundingBox().inflate(64)).stream()
                    .min(Comparator.comparingDouble(p::distanceToSqr)).orElse(null);
            success = ship != null && ship.board(p);
        } else if (ship != null && action.equals("status")) {
            source.sendSuccess(Component.literal("G0  " + ship.getStringUUID() + "  " + ship.feet(p)
                    + "  ground=" + ship.supported(p) + "  room=" + ship.activeRoom()
                    + "  epoch=" + ship.epoch())::copy, false);
            return 1;
        } else success = ship != null && ship.control(p, action);
        if (success) {
            source.sendSuccess(() -> Component.translatable("starship.g0." + action), false);
            return 1;
        }
        source.sendFailure(Component.translatable("starship.g0.failed"));
        return 0;
    }

    private CabinCommands() {}
}
