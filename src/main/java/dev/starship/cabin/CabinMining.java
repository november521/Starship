package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.Deck;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/**
 * One active vanilla dig for a crew member. The client proposes a start, release or finish.
 * Only the native server game mode may mine a block or decide when it is ready.
 */
public final class CabinMining {
    public interface Native {
        int starship$progress(BlockPos pos);
        void starship$clear(BlockPos pos);
    }

    private final ServerPlayer player;
    private Cell cell;
    private BlockPos pos;
    private Direction face;
    private ItemStack tool;
    private BlockState state;
    private int stage, finishUntil, epoch;
    private CabinInput pending;

    CabinMining(ServerPlayer player) { this.player = player; }

    private Native mode() { return (Native) player.gameMode; }

    boolean active() { return cell != null; }

    void pair(CabinEntity ship, Consumer<CustomPacketPayload> builder) {
        if (active() && stage >= 0 && ship.epoch() == epoch)
            builder.accept(new BreakDelta(ship.getId(), ship.getUUID(), epoch, player.getId(), cell, state, stage));
    }

    void start(CabinEntity ship, CabinInterior interior, Deck.Hit hit, CabinInput input) {
        cancel(ship);
        var room = interior.room();
        if (room == null || !room.grid.size.contains(hit.block()) || hit.adjacent() == null) {
            input.reject(player);
            return;
        }
        var original = room.state(hit.block());
        var direction = CabinInteraction.face(hit);
        if (original.isAir() || direction == null) {
            input.reject(player);
            return;
        }
        pending = input.prediction() > 0 ? input : null;
        cell = hit.block();
        pos = room.pos(cell);
        face = direction;
        state = original;
        epoch = ship.epoch();
        stage = -1;
        finishUntil = -1;
        tool = player.getMainHandItem().copy();
        action(ship, Action.START_DESTROY_BLOCK);
        if (room.state(cell).getBlock() != original.getBlock()) {
            complete(ship, interior);
        } else if (mode().starship$progress(pos) < 0 || player.isCreative()) {
            clear(ship);
        } else if (pending != null) {
            // Client expected instant mining but the authoritative tool/footing did not allow it.
            cancel(ship);
        } else {
            // A left click may toggle a property such as lit redstone ore.
            state = room.state(cell);
            update(ship);
        }
    }

    void finish(CabinEntity ship, Deck.Hit hit, CabinInput input) {
        if (!active() || !cell.equals(hit.block()) || finishUntil >= 0) {
            input.reject(player);
            return;
        }
        pending = input.prediction() > 0 ? input : null;
        finishUntil = ship.tickCount + 3;
    }

    void tick(CabinEntity ship, CabinInterior interior, float yaw, float pitch) {
        if (!active()) return;
        var room = interior.room();
        var hit = ship.look(player, yaw, pitch);
        if (room == null || ship.travelling() || epoch != ship.epoch() || player.isCreative()
                || player.containerMenu != player.inventoryMenu || player.isUsingItem() || hit == null
                || !cell.equals(hit.block()) || !room.state(cell).is(state.getBlock())
                || tool.shouldCauseBlockBreakReset(player.getMainHandItem())) {
            cancel(ship);
            return;
        }
        if (state != room.state(cell)) {
            state = room.state(cell);
            stage = -1;
        }
        int actual = mode().starship$progress(pos);
        if (actual < 0) { clear(ship); return; }
        if (finishUntil >= 0) {
            // Vanilla accepts STOP at 70% and checks the actual speed again in the game mode.
            // Keep a short grace period below that, never a detached delayed destroy.
            if (actual >= 7) {
                action(ship, Action.STOP_DESTROY_BLOCK);
                if (room.state(cell).getBlock() != state.getBlock()) complete(ship, interior);
                else cancel(ship);
                return;
            }
            if (ship.tickCount > finishUntil) { cancel(ship); return; }
        }
        update(ship);
    }

    private void update(CabinEntity ship) {
        int next = Math.clamp(mode().starship$progress(pos), 0, 9);
        if (stage == next) return;
        stage = next;
        BreakDelta.send(ship, player, cell, state, stage);
    }

    void cancel(CabinEntity ship) {
        if (!active()) return;
        try {
            if (ship.workshop() != null && player.level() == ship.level() && !player.hasDisconnected()
                    && mode().starship$progress(pos) >= 0) action(ship, Action.ABORT_DESTROY_BLOCK);
        } finally {
            clear(ship);
        }
    }

    private void action(CabinEntity ship, Action action) {
        CabinMenus.scoped(ship, player, () -> {
            player.gameMode.handleBlockBreakAction(pos, action, face, ship.level().getMaxBuildHeight(), 0);
            return true;
        });
    }

    private void complete(CabinEntity ship, CabinInterior interior) {
        pending = null;
        BreakDelta.send(ship, player, cell, state, BreakDelta.BROKEN);
        stage = -1;
        clear(ship);
        interior.publish(false);
    }

    private void clear(CabinEntity ship) {
        if (!active()) return;
        mode().starship$clear(pos);
        if (pending != null) {
            pending.reject(player);
            pending = null;
        }
        if (stage >= 0) BreakDelta.send(ship, player, cell, state, BreakDelta.CLEAR);
        cell = null;
        pos = null;
        state = null;
        tool = null;
    }
}
