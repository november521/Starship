package dev.starship.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.DaylightDeck;
import dev.starship.cabin.GungnirDeck;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.platform.ShipAccess;
import java.util.Comparator;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;

final class CabinCommands {
    static LiteralArgumentBuilder<CommandSourceStack> starships() {
        var node = Commands.literal("g1");
        node.then(Commands.literal("daylight").executes(ctx -> run(ctx.getSource(), "daylight")));
        node.then(Commands.literal("gungnir").executes(ctx -> run(ctx.getSource(), "gungnir")));
        for (String action : List.of("stop", "status")) {
            node.then(Commands.literal(action).executes(ctx -> {
                var source = ctx.getSource();
                var cabin = CabinEntity.current(source.getPlayerOrException());
                if (cabin == null || !cabin.plan().starship()) {
                    source.sendFailure(Component.translatable("starship.g1.aboard"));
                    return 0;
                }
                return run(source, action);
            }));
        }
        return node;
    }

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        var node = Commands.literal("g0").executes(ctx -> help(ctx.getSource()));
        node.then(Commands.literal("help").executes(ctx -> help(ctx.getSource())));
        for (String action : List.of("spawn", "hangar", "dock", "dock_hangar", "fixed", "board", "leave", "line", "orbit", "stop", "course", "rig",
                "load", "transfer", "cancel", "status"))
            node.then(Commands.literal(action).executes(ctx -> run(ctx.getSource(), action)));
        return node;
    }

    private static int help(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("starship.g0.help.enter", Component.keybind("key.starship.panel")), false);
        source.sendSuccess(() -> Component.translatable("starship.g0.help.walk", Component.keybind("key.jump"),
                Component.keybind("key.sneak"), Component.keybind("key.sprint"), Component.keybind("key.forward")), false);
        source.sendSuccess(() -> Component.translatable("starship.g0.help.build", Component.keybind("key.use"),
                Component.keybind("key.sneak"), Component.keybind("key.attack")), false);
        source.sendSuccess(() -> Component.translatable("starship.g0.help.flight"), false);
        source.sendSuccess(() -> Component.translatable("starship.g0.help.rig"), false);
        return 1;
    }

    private static int run(CommandSourceStack source, String action) throws CommandSyntaxException {
        ServerPlayer p = source.getPlayerOrException();
        var ship = CabinEntity.current(p);
        if (!ShipAccess.operate(p) || p.isPassenger() && (ship == null || !ship.seated(p))) {
            source.sendFailure(Component.translatable("starship.creative"));
            return 0;
        }
        var level = p.serverLevel();
        boolean success;
        if (action.equals("gungnir") || action.equals("daylight")) {
            boolean daylight = action.equals("daylight");
            var plan = daylight ? CabinPlan.DAYLIGHT : CabinPlan.GUNGNIR;
            if (ship != null || !p.onGround() || p.getAbilities().flying) {
                source.sendFailure(Component.translatable("starship.g1.ground"));
                return 0;
            }
            ship = Starship.CABIN.get().create(level);
            if (ship == null) return 0;
            // Place the player on the approach axis of the model's actual entrance.
            float yaw = Mth.wrapDegrees(p.getYRot() - (daylight ? 90 : 0));
            var offset = daylight ? new Point(-10, DaylightDeck.RISE, -DaylightDeck.HATCH_Z)
                    : new Point(-GungnirDeck.WELL.x(), GungnirDeck.RISE, 6 - GungnirDeck.WELL.z());
            var center = new Pose(p.getX(), p.getY(), p.getZ(), yaw).world(offset);
            ship.moveTo(center.x(), center.y(), center.z(), yaw, 0);
            if (!ship.prepareDock(p, plan) || !level.addFreshEntity(ship)) {
                ship.discard();
                source.sendFailure(Component.translatable("starship.g1.clearance"));
                return 0;
            }
            if (!ShipAccess.hasFlightKey(p)) {
                var key = Starship.FLIGHT_KEY.get().getDefaultInstance();
                var inventory = p.getInventory();
                int slot = inventory.getItem(8).isEmpty() ? 8 : inventory.getFreeSlot();
                if (slot >= 0) inventory.setItem(slot, key);
                else p.drop(key, false);
                p.inventoryMenu.broadcastChanges();
            }
            source.sendSuccess(() -> Component.translatable(daylight
                    ? "starship.g1.daylight.ready" : "starship.g1.ready"), false);
            return 1;
        }
        if (ship == null && (action.equals("dock") || action.equals("dock_hangar"))) {
            var plan = action.equals("dock_hangar") ? CabinPlan.OPEN_HANGAR : CabinPlan.DOCK;
            ship = Starship.CABIN.get().create(level);
            if (ship == null) return 0;
            float yaw = Mth.wrapDegrees(p.getYRot());
            var center = new Pose(p.getX(), p.getY(), p.getZ(), yaw)
                    .world(new Point(0, .5, plan.size.halfLength() + 4));
            ship.moveTo(center.x(), center.y(), center.z(), yaw, 0);
            success = p.onGround() && !p.getAbilities().flying && ship.prepareDock(p, plan) && level.addFreshEntity(ship);
            if (!success) ship.discard();
        } else if (ship == null && (action.equals("spawn") || action.equals("hangar") || action.equals("fixed"))) {
            ship = Starship.CABIN.get().create(level);
            if (ship == null) return 0;
            ship.moveTo(p.getX(), p.getY() + 6, p.getZ(), Mth.wrapDegrees(p.getYRot()), 0);
            var plan = action.equals("hangar") ? CabinPlan.HANGAR : CabinPlan.TRIAL;
            success = ship.prepare(action.equals("fixed"), plan) && level.addFreshEntity(ship) && ship.board(p);
            if (!success) ship.discard();
        } else if (ship == null && action.equals("board")) {
            ship = level.getEntitiesOfClass(CabinEntity.class, p.getBoundingBox().inflate(64)).stream()
                    .min(Comparator.comparingDouble(p::distanceToSqr)).orElse(null);
            success = ship != null && ship.board(p);
        } else if (ship != null && action.equals("status")) {
            var body = ship.motion(p);
            var pos = body.feet();
            var feet = String.format(java.util.Locale.ROOT, "%.3f, %.3f, %.3f", pos.x(), pos.y(), pos.z());
            var movement = !body.supported() ? "air" : body.crouching() ? "sneak" : body.sprinting() ? "sprint"
                    : body.vx() != 0 || body.vz() != 0 ? "walk" : "still";
            var state = Component.translatable("starship.g0.state." + movement);
            var status = ship.plan().starship()
                    ? Component.translatable("starship.g1.status", Component.translatable(ship.plan() == CabinPlan.DAYLIGHT
                            ? "starship.g1.daylight.title" : "starship.g1.title"), ship.getStringUUID(), feet, state, ship.blocks().size())
                    : Component.translatable("starship.g0.status", ship.getStringUUID(), feet, state, ship.blocks().size(), ship.epoch());
            source.sendSuccess(() -> status, false);
            return 1;
        } else success = ship != null && ship.control(p, action);
        if (!success && ship != null && action.equals("course")) {
            source.sendFailure(Component.translatable("starship.g0.course_blocked"));
            return 0;
        }
        if (success) {
            source.sendSuccess(() -> action.equals("spawn") || action.equals("hangar") || action.equals("fixed") || action.equals("board")
                    ? Component.translatable("starship.g0." + action, Component.keybind("key.starship.panel"))
                    : Component.translatable("starship.g0." + action), false);
            return 1;
        }
        source.sendFailure(Component.translatable("starship.g0.failed"));
        return 0;
    }

    private CabinCommands() {}
}
