package dev.starship.client;

import dev.starship.cabin.BreakDelta;
import dev.starship.cabin.CabinColumns;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.CabinAddress;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.border.WorldBorder;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;

/** Bridge the vanilla client game mode to the verified, local-space actions. No second break timer. */
public final class CabinDigging {
    public record Focus(int id, int epoch, int session, Block block) {
        public boolean matches(BlockPos pos) {
            var ship = CabinClient.active();
            if (ship == null || id != ship.getId() || epoch != ship.epoch()
                    || session != ship.session(Minecraft.getInstance().player)) return false;
            var cell = ship.cellAt(pos);
            var state = cell == null ? null : ship.blocks().get(cell);
            return state != null && state.is(block);
        }
    }

    public static boolean reserved(BlockPos pos) {
        return CabinAddress.reserved(pos.getX() >> 4, pos.getZ() >> 4);
    }

    public static boolean within(WorldBorder border, BlockPos pos) {
        var ship = CabinClient.active();
        if (ship == null || ship.level().getWorldBorder() != border) return false;
        var c = ship.cellAt(pos);
        if (c == null) return false;
        var world = ship.pose().world(new Point(c.x(), c.y() + .5, c.z() + .5));
        return border.isWithinBounds(world.x(), world.z());
    }

    private static int nextRequest;

    public static CabinEntity shipAt(ClientLevel level, BlockPos pos) {
        if (!reserved(pos)) return null;
        var column = CabinColumns.of(level).at(pos);
        return column == null ? null : column.cabin();
    }

    public static boolean hidden(BlockPos pos) {
        var ship = CabinClient.active();
        var cell = ship == null ? null : ship.cellAt(pos);
        return cell != null && ship.hidden(cell);
    }

    public static Focus submit(ServerboundPlayerActionPacket packet, boolean completed) {
        var ship = CabinClient.active();
        if (ship == null) return null;
        var pos = packet.getPos();
        var cell = ship.cellAt(pos);
        if (cell == null) return null;
        int action = switch (packet.getAction()) {
            case START_DESTROY_BLOCK -> CabinInput.BREAK;
            case STOP_DESTROY_BLOCK -> CabinInput.FINISH;
            case ABORT_DESTROY_BLOCK -> CabinInput.ABORT;
            default -> throw new IllegalArgumentException("Not a block action");
        };
        if (action == CabinInput.ABORT) {
            CabinClient.send(ship, action, null, 0);
            return null;
        }
        var state = ship.blocks().get(cell);
        if (state == null || ship.hidden(cell)) return null;
        int request = 0;
        if (completed) {
            if (++nextRequest <= 0) nextRequest = 1;
            request = nextRequest;
        }
        // Send the original ray before hiding anything. Otherwise the local ray would already hit
        // the next block. The server alone can change the real state, durability, loot and XP.
        if (!CabinClient.send(ship, action, pos, request)) return null;
        var player = Minecraft.getInstance().player;
        if (completed && ship.predictRemoval(cell, request, player)) BreakDelta.play(ship, player, cell, state);
        return action == CabinInput.BREAK && !completed
                ? new Focus(ship.getId(), ship.epoch(), ship.session(player), state.getBlock()) : null;
    }

    public static void progress(int breaker, BlockPos pos, int stage) {
        var ship = CabinClient.active();
        if (ship == null) return;
        var cell = ship.cellAt(pos);
        if (cell == null) return;
        var state = ship.blocks().get(cell);
        if (state != null) ship.damage.predict(ship, breaker, cell, state, stage);
    }

    static void sound(PlaySoundEvent event) {
        var sound = event.getSound();
        if (!(sound instanceof SimpleSoundInstance simple) || sound.getClass() != SimpleSoundInstance.class
                || sound.getSource() != SoundSource.BLOCKS || sound.isRelative() || sound.isLooping()
                || !CabinAddress.reserved(Mth.floor(sound.getX()) >> 4, Mth.floor(sound.getZ()) >> 4)) return;
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var pos = BlockPos.containing(sound.getX(), sound.getY(), sound.getZ());
        var ship = shipAt(level, pos);
        var cell = ship == null ? null : ship.cellAt(pos);
        if (cell == null) return;
        var at = new Point(cell.x() - .5 + (sound.getX() - pos.getX()), cell.y() + (sound.getY() - pos.getY()),
                cell.z() + (sound.getZ() - pos.getZ()));
        event.setSound(new CabinBlockSound(simple, ship, at));
    }

    private CabinDigging() {}
}
