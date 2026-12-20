package dev.starship.client;

import dev.starship.cabin.BreakDelta;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.CabinAddress;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.BlockHitResult;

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

    public static Focus submit(ServerboundPlayerActionPacket packet) {
        var ship = CabinClient.active();
        if (ship == null) return null;
        var pos = packet.getPos();
        var cell = ship.cellAt(pos);
        if (cell == null) return null;
        switch (packet.getAction()) {
            case START_DESTROY_BLOCK -> {
                var state = ship.blocks().get(cell);
                if (state == null) return null;
                CabinClient.send(ship, CabinInput.BREAK, pos);
                return new Focus(ship.getId(), ship.epoch(), ship.session(Minecraft.getInstance().player), state.getBlock());
            }
            case STOP_DESTROY_BLOCK -> CabinClient.send(ship, CabinInput.FINISH, pos);
            case ABORT_DESTROY_BLOCK -> CabinClient.send(ship, CabinInput.ABORT, null);
            default -> throw new IllegalArgumentException("Not a block action");
        }
        return null;
    }

    public static void progress(int breaker, BlockPos pos, int stage) {
        var ship = CabinClient.active();
        if (ship == null) return;
        var cell = ship.cellAt(pos);
        if (cell == null) return;
        var state = ship.blocks().get(cell);
        if (state != null) ship.damage.predict(ship, breaker, cell, state, stage);
    }

    public static BlockPos soundAt(BlockPos pos) {
        if (!reserved(pos)) return pos;
        var ship = CabinClient.active();
        if (ship == null) return pos;
        var cell = ship.cellAt(pos);
        if (cell == null) return pos;
        var world = ship.pose().world(new Point(cell.x(), cell.y() + .5, cell.z() + .5));
        return BlockPos.containing(world.x(), world.y(), world.z());
    }

    public static void hit(BlockPos pos) {
        var ship = CabinClient.active();
        var mc = Minecraft.getInstance();
        if (ship == null || !(mc.hitResult instanceof BlockHitResult hit) || !pos.equals(hit.getBlockPos())) return;
        var cell = ship.cellAt(pos);
        if (cell == null) return;
        var spot = hit.getLocation();
        var state = ship.blocks().get(cell);
        if (state != null) dust(ship.pose().world(new Point(cell.x() + spot.x - pos.getX() - .5,
                cell.y() + spot.y - pos.getY(), cell.z() + spot.z - pos.getZ())), state, 1);
    }

    private CabinDigging() {}

    static void broken(CabinEntity ship, BreakDelta event) {
        Cell cell = event.cell();
        var at = ship.pose().world(new Point(cell.x(), cell.y() + .5, cell.z() + .5));
        var mc = Minecraft.getInstance();
        var pos = ship.storage(cell);
        if (pos == null) return;
        var sound = event.state().getSoundType(mc.level, pos, mc.level.getEntity(event.breaker()));
        mc.level.playLocalSound(at.x(), at.y(), at.z(), sound.getBreakSound(), SoundSource.BLOCKS,
                (sound.getVolume() + 1) * .5f, sound.getPitch() * .8f, false);
        dust(at, event.state(), 32);
    }

    private static void dust(Point at, BlockState state, int count) {
        var level = Minecraft.getInstance().level;
        var dust = new BlockParticleOption(ParticleTypes.BLOCK, state);
        var random = level.random;
        for (int i = 0; i < count; i++) {
            double dx = random.nextDouble() - .5, dy = random.nextDouble() - .5, dz = random.nextDouble() - .5;
            double scale = count == 1 ? .12 : .9;
            level.addParticle(dust, at.x() + dx * scale, at.y() + dy * scale, at.z() + dz * scale,
                    dx * .12, dy * .12 + .02, dz * .12);
        }
    }
}
