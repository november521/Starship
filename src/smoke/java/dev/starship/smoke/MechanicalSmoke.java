package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Exercise the full backing grid and a real predicted player while in flight. */
final class MechanicalSmoke {
    private static final Cell APERTURE = new Cell(0, 0, -32);
    private static final Cell HATCH = new Cell(0, 0, -31);
    private static final Cell SEAM = new Cell(7, 0, 30);
    private static final Cell FAR = new Cell(8, 0, 30);
    private static final Cell POWER = new Cell(6, 1, 30);
    private static final BlockState EAST = Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST);
    private static UUID id;
    private static int tick, row, moving;
    private static boolean running;
    private static double before, after;
    private static Cell foot;

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException("Mechanics client " + tick + " " + message);
    }

    private static void put(CabinEntity ship, Cell c, BlockState state) {
        check(ship.level().setBlockAndUpdate(ship.storage(c), state), "write " + c + " " + state);
    }

    private static void verify(CabinEntity ship, boolean extended) {
        var map = ship.blocks();
        check(map.get(APERTURE).is(Blocks.DIAMOND_BLOCK) && !map.get(HATCH).getValue(PistonBaseBlock.EXTENDED),
                "opening lost its block");
        check(map.get(extended ? FAR : SEAM).is(Blocks.GOLD_BLOCK)
                && (extended ? map.get(SEAM).is(Blocks.PISTON_HEAD) : !map.containsKey(FAR)), "column seam");
        check(map.get(extended ? foot : new Cell(-1, 0, row)).is(Blocks.QUARTZ_BLOCK), "player piston");
        check(ship.visual(FAR) == null && ship.visual(foot) == null, "lingering block entity");
    }

    static void step(Minecraft mc, int time) throws IOException {
        tick = time;
        var p = mc.player;
        var server = mc.getSingleplayerServer();
        var uid = p.getUUID();
        var ship = CabinClient.active();
        if (time == 18) {
            id = server.submit(() -> {
                var player = server.getPlayerList().getPlayer(uid);
                var level = server.overworld();
                var carrier = Starship.CABIN.get().create(level);
                carrier.moveTo(.5, -40, .5, 0, 0);
                check(carrier.prepareDock(player, CabinPlan.OPEN_HANGAR) && level.addFreshEntity(carrier)
                        && carrier.board(player), "spawn");
                return carrier.getUUID();
            }).join();
        }
        if (time < 52) return;
        check(ship != null && ship.getUUID().equals(id), "not aboard");
        if (time == 52) {
            p.setYRot(ship.heading());
            p.setXRot(0);
            mc.options.keyUp.setDown(true);
            mc.options.keySprint.setDown(true);
            running = true;
        }
        if (running && ship.feet(p).z() > 27.65) {
            running = false;
            mc.options.keyUp.setDown(false);
            mc.options.keySprint.setDown(false);
        }
        if (time == 190) {
            check(!running, "short walk " + ship.feet(p));
            FreedomSmoke.use(mc, ship, new Cell(0, 1, 32), 1.5);
        }
        if (time == 208) {
            check(ship.isPilot(p), "right click did not claim helm");
            p.connection.sendCommand("starship g0 rig");
            p.connection.sendCommand("starship g0 orbit");
        }
        if (time == 226) {
            before = ship.feet(p).z();
            row = (int) Math.floor(before);
            foot = new Cell(0, 0, row);
            p.setYRot(ship.heading() - 67);
            p.setXRot(10);
            server.submit(() -> {
                var s = (CabinEntity) server.overworld().getEntity(id);
                check(s.running() && s.activeRoom(), "idle ship");
                check(s.storage(SEAM).getX() >> 4 != s.storage(FAR).getX() >> 4, "expected column seam");
                put(s, HATCH, EAST.setValue(PistonBaseBlock.FACING, Direction.NORTH));
                put(s, APERTURE, Blocks.DIAMOND_BLOCK.defaultBlockState());
                put(s, new Cell(0, 1, -31), Blocks.REDSTONE_BLOCK.defaultBlockState());
                put(s, new Cell(6, 0, 30), EAST);
                put(s, SEAM, Blocks.GOLD_BLOCK.defaultBlockState());
                put(s, POWER, Blocks.REDSTONE_BLOCK.defaultBlockState());
                put(s, new Cell(-2, 0, row), EAST);
                put(s, new Cell(-1, 0, row), Blocks.QUARTZ_BLOCK.defaultBlockState());
                put(s, new Cell(-2, 1, row), Blocks.REDSTONE_BLOCK.defaultBlockState());
            }).join();
        }
        if (time >= 226 && time < 287) {
            if (ship.visual(FAR) instanceof PistonMovingBlockEntity piston) {
                check(piston.getMovedState().is(Blocks.GOLD_BLOCK), "lost moving model");
                if (piston.getProgress(1) > piston.getProgress(0)) moving++;
            }
        }
        if (time == 251) {
            verify(ship, true);
            var a = ship.feet(p);
            after = a.x();
            check(after > .7999 && after < .83 && Math.abs(a.z() - before) < .02, "prediction " + a);
            server.submit(() -> {
                var s = (CabinEntity) server.overworld().getEntity(id);
                verify(s, true);
                double x = s.feet(server.getPlayerList().getPlayer(uid)).x();
                check(Math.abs(x - after) < 1e-5, "server x=" + x + " client x=" + after);
            }).join();
            ClientSmoke.shot(mc, "piston-orbit");
        }
        if (time == 268) server.submit(() -> {
            var s = (CabinEntity) server.overworld().getEntity(id);
            put(s, POWER, Blocks.AIR.defaultBlockState());
            put(s, new Cell(-2, 1, row), Blocks.AIR.defaultBlockState());
        }).join();
        if (time == 294) {
            verify(ship, false);
            check(moving > 0, "no visual half-step");
            check(Math.abs(after - ship.feet(p).x()) < 1e-5, "pulled pilot");
            server.submit(() -> verify((CabinEntity) server.overworld().getEntity(id), false)).join();
            Files.writeString(Path.of("result.txt"), "PASS open hangar, walk, right-click helm, rotating piston, "
                    + "protected hatch, column seam, return, client/server x=" + after + " z=" + before
                    + " interpolated half-steps=" + moving);
            mc.stop();
        }
    }

    private MechanicalSmoke() {}
}
