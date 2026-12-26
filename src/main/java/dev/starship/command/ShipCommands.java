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
    private final Supplier<EntityType<ShipEntity>> daylight;
    private final Supplier<EntityType<ShipEntity>> gungnir;

    public ShipCommands(Supplier<EntityType<ShipEntity>> daylight, Supplier<EntityType<ShipEntity>> gungnir) {
        this.daylight = daylight;
        this.gungnir = gungnir;
    }

    public void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("starship").requires(ShipAccess::commands)
                .then(Commands.literal("spawn").executes(ctx -> spawn(ctx.getSource(), daylight.get()))
                        .then(Commands.literal("daylight").executes(ctx -> spawn(ctx.getSource(), daylight.get())))
                        .then(Commands.literal("gungnir").executes(ctx -> spawn(ctx.getSource(), gungnir.get()))))
                .then(Commands.literal("pilot").executes(ctx -> board(ctx.getSource(), Role.PILOT)))
                .then(Commands.literal("cabin").executes(ctx -> board(ctx.getSource(), Role.PASSENGER)))
                .then(CruiseCommands.tree())
                .then(CruiseCommands.jump())
                .then(CabinCommands.tree())
                .then(CabinCommands.starships())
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

    private static int spawn(CommandSourceStack source, EntityType<ShipEntity> type) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!ShipAccess.operate(player)) return fail(source, "starship.creative");
        var level = player.serverLevel();
        ShipEntity ship = type.create(level);
        if (ship == null) return fail(source, "starship.create_failed");
        var hull = ship.spec().hull();
        double offset = Math.max(26, hull.maxX() + 24);
        double rise = hull.minY() < -2 ? 4 - hull.minY() : 4;
        var at = player.position().add(Vec3.directionFromRotation(0, player.getYRot()).scale(offset));
        ship.moveTo(at.x, player.getY() + rise, at.z, player.getYRot() + 90, 0);
        if (!ship.canSpawn()) return fail(source, "starship.space");
        if (!level.addFreshEntity(ship)) return fail(source, "starship.create_failed");
        source.sendSuccess(() -> Component.translatable("starship.spawned", type.getDescription()), false);
        return 1;
    }

    private static ShipEntity nearest(ServerPlayer player) {
        if (player.getVehicle() instanceof ShipEntity mounted) return mounted;
        return player.serverLevel().getEntitiesOfClass(ShipEntity.class, player.getBoundingBox().inflate(SEARCH_RADIUS))
                .stream().filter(ship -> ship.distanceToSqr(player) <= SEARCH_RADIUS * SEARCH_RADIUS)
                .min(Comparator.comparingDouble(ship -> ship.distanceToSqr(player))).orElse(null);
    }

    private static int board(CommandSourceStack source, Role role) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (dev.starship.cabin.CabinEntity.current(player) != null) return fail(source, "starship.g0.failed");
        if (!ShipAccess.operate(player)) return fail(source, "starship.creative");
        ShipEntity ship = nearest(player);
        if (ship == null) return fail(source, "starship.missing");
        if (!ship.board(player, role)) return fail(source, "starship.occupied");
        if (role == Role.PILOT) return success(source, "starship.pilot");
        return success(source, ship.spec().decks().size() > 1 ? "starship.cabin.lift" : "starship.cabin");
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
