package dev.starship.platform;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

/** Prototype policy shared by commands, incoming packets and pilot permission changes. */
public final class ShipAccess {
    private static final int LEVEL = 2;

    public static boolean commands(CommandSourceStack source) {
        return source.hasPermission(LEVEL);
    }

    /** The experiment requires a trusted player for both game modes. The helm remains creative-only. */
    public static boolean aboard(ServerPlayer player) {
        return player.isAlive() && player.hasPermissions(LEVEL)
                && (player.isCreative() || player.gameMode.getGameModeForPlayer() == net.minecraft.world.level.GameType.SURVIVAL);
    }

    public static boolean operate(ServerPlayer player) {
        return player.isAlive() && player.isCreative() && player.hasPermissions(LEVEL);
    }

    private ShipAccess() {}
}
