package dev.starship.command;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.starship.core.simulation.ShipSimulation.Role;
import dev.starship.platform.ShipAccess;
import dev.starship.ship.ShipEntity;
import java.util.Comparator;
import java.util.function.Supplier;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class ShipCommands {
    private static final int SEARCH_RADIUS = 64;
    private final Supplier<EntityType<ShipEntity>> shipType;

    public ShipCommands(Supplier<EntityType<ShipEntity>> shipType) {
        this.shipType = shipType;
    }

    public void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("starship").requires(ShipAccess::commands)
                .then(Commands.literal("spawn").executes(ctx -> spawn(ctx.getSource())))
                .then(Commands.literal("pilot").executes(ctx -> board(ctx.getSource(), Role.PILOT)))
                .then(Commands.literal("cabin").executes(ctx -> board(ctx.getSource(), Role.PASSENGER)))
                .then(CruiseCommands.tree())
                .then(Commands.literal("remove").executes(ctx -> remove(ctx.getSource()))));
    }

    private static int fail(CommandSourceStack source, String key) {
        source.sendFailure(Component.translatable(key));
        return 0;
    }

    private static int success(CommandSourceStack source, String key) {
        source.sendSuccess(() -> Component.translatable(key), false);
        return 1;
    }

    private int spawn(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!ShipAccess.operate(player)) return fail(source, "starship.creative");
        var level = player.serverLevel();
        ShipEntity ship = shipType.get().create(level);
        if (ship == null) return fail(source, "starship.create_failed");
        var at = player.position().add(Vec3.directionFromRotation(0, player.getYRot()).scale(26));
        ship.moveTo(at.x, player.getY() + 4, at.z, player.getYRot() + 90, 0);
        if (!ship.canSpawn()) return fail(source, "starship.space");
        if (!level.addFreshEntity(ship)) return fail(source, "starship.create_failed");
        return success(source, "starship.spawned");
    }

    private static ShipEntity nearest(ServerPlayer player) {
        if (player.getVehicle() instanceof ShipEntity mounted) return mounted;
        return player.serverLevel().getEntitiesOfClass(ShipEntity.class, player.getBoundingBox().inflate(SEARCH_RADIUS))
                .stream().filter(ship -> ship.distanceToSqr(player) <= SEARCH_RADIUS * SEARCH_RADIUS)
                .min(Comparator.comparingDouble(ship -> ship.distanceToSqr(player))).orElse(null);
    }

    private static int board(CommandSourceStack source, Role role) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!ShipAccess.operate(player)) return fail(source, "starship.creative");
        ShipEntity ship = nearest(player);
        if (ship == null) return fail(source, "starship.missing");
        if (!ship.board(player, role)) return fail(source, "starship.occupied");
        return success(source, role == Role.PILOT ? "starship.pilot" : "starship.cabin");
    }

    private static int remove(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!ShipAccess.operate(player)) return fail(source, "starship.creative");
        ShipEntity ship = nearest(player);
        if (ship == null) return fail(source, "starship.missing");
        if (ship.isVehicle()) return fail(source, "starship.not_empty");
        if (ship.readOnly()) return fail(source, "starship.read_only");
        ship.discard();
        return success(source, "starship.removed");
    }
}
