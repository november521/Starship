package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import java.util.ArrayList;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.Container;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Deterministic load fixture. Only the test walls use direct writes, never the double chest or circuit. */
public final class HangarChecks {
    public static final Cell CHEST = new Cell(-2, 0, 7), SECOND = new Cell(-2, 0, 8),
            LAMP = new Cell(2, 0, 7), LEVER = new Cell(2, 0, 8);
    public static final int TOTAL = 3 * 6 * 64 + 4;

    private static void check(boolean pass, String reason) {
        if (!pass) throw new IllegalStateException("Hangar: " + reason);
    }

    public static void fill(CabinEntity ship) {
        var room = ship.workshop();
        check(ship.plan() == CabinPlan.HANGAR && room != null && ship.blocks().size() == 4, "missing equipment");
        for (int x = -15; x <= -13; x++) for (int y = 0; y < 6; y++) for (int z = -32; z < 32; z++) {
            var c = new Cell(x, y, z);
            var material = y == 4 ? Blocks.SEA_LANTERN : Blocks.SMOOTH_QUARTZ;
            check(room.level.setBlock(room.pos(c), material.defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE), "failed to fill " + c);
        }
        check(room.grid.dirty.cardinality() == TOTAL - 4, "unexpected dirty set");
    }

    public static final Cell TILE = new Cell(-13, 2, 21);

    public static void edit(CabinEntity ship, boolean restore) {
        var room = ship.workshop();
        var block = restore ? Blocks.SMOOTH_QUARTZ : Blocks.BLUE_CONCRETE;
        check(room.level.setBlockAndUpdate(room.pos(TILE), block.defaultBlockState()), "edit visible tile");
    }

    public static void verify(CabinEntity ship) {
        var room = ship.workshop();
        check(room != null && ship.blocks().size() == TOTAL, "save size " + ship.blocks().size());
        check(CabinColumns.of(ship.level()).size() == 15, "column count");
        var a = room.pos(CHEST);
        var b = room.pos(SECOND);
        check(a.south().equals(b) && a.getZ() >> 4 != b.getZ() >> 4, "chests are not across a seam");
        int count = ((Container) room.machine(CHEST)).countItem(Items.EMERALD)
                + ((Container) room.machine(SECOND)).countItem(Items.EMERALD);
        check(count == 7, "inventory count " + count);
        var frames = new ArrayList<CustomPacketPayload>();
        CabinDelta.capture(ship, room.grid, true, ship.revision(), frames::add);
        check(frames.size() == 2 && ((CabinDelta) frames.getLast()).offset() == 1024, "expected two fragments");
        var assembly = new CabinDelta.Assembly();
        check(assembly.append((CabinDelta) frames.getLast()) == null, "accepted orphan fragment");
        check(assembly.append((CabinDelta) frames.getFirst()) == null, "premature partial view");
        var edits = assembly.append((CabinDelta) frames.getLast());
        check(edits != null && edits.size() == TOTAL, "lost fragment");
        check(room.grid.dirty.isEmpty(), "residual updates");
        var c = new Cell(-15, 2, -31);
        check(room.level.setBlockAndUpdate(room.pos(c), Blocks.IRON_BLOCK.defaultBlockState()), "edit");
        check(room.grid.dirty.cardinality() == 1, "dirty region too large");
        frames.clear();
        ship.sendPairingData(null, ignored -> {}); // Synchronize the layout without consuming dirty cells.
        CabinDelta.capture(ship, room.grid, false, ship.revision(), frames::add);
        var frame = (CabinDelta) frames.getFirst();
        check(frames.size() == 1 && !frame.reset() && frame.changes().size() == 1
                && frame.changes().getFirst().cell().equals(c), "single edit was not isolated");
        check(room.level.setBlockAndUpdate(room.pos(c), Blocks.SMOOTH_QUARTZ.defaultBlockState()), "restore sample");
    }

    private HangarChecks() {}
}
