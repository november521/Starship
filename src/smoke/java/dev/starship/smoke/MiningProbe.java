package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.client.CabinFragment;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Count actual particles once by identity. Sound requests can be measured even in a muted test. */
final class MiningProbe {
    private final Set<Particle> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Particle> burst = Collections.newSetFromMap(new IdentityHashMap<>());
    private final CabinEntity ship;
    private final Cell cell;
    private final boolean solo;
    private int hits, breaks, clouds, chips, floorSamples, trackingSamples;
    private boolean predicted, listening = true;
    private float heading;
    private double error, turn;

    MiningProbe(Minecraft mc, CabinEntity ship, Cell cell, boolean solo) {
        this.ship = ship;
        this.cell = cell;
        this.solo = solo;
        mc.particleEngine.iterateParticles(seen::add);
        NeoForge.EVENT_BUS.addListener(this::sound);
    }

    private static void check(boolean ok, String problem) {
        if (!ok) throw new IllegalStateException("Mining feedback: " + problem);
    }

    private static Point local(Pose pose, Vec3 world) {
        return pose.local(new Point(world.x, world.y, world.z));
    }

    private void sound(PlaySoundEvent event) {
        var sound = event.getSound();
        if (!listening || sound == null || ship.isRemoved()) return;
        switch (sound.getLocation().getPath()) {
            case "block.stone.hit" -> hits++;
            case "block.stone.break" -> {
                breaks++;
                predicted = ship.hidden(cell);
                if (predicted) check(ship.blocks().containsKey(cell) && ship.selection(cell).outline().isEmpty(),
                        "prediction mutated mirror or kept the outline");
            }
            default -> { return; }
        }
        var at = ship.pose().local(new Point(sound.getX(), sound.getY(), sound.getZ()));
        check(Math.abs(at.x() - cell.x()) < .0001 && Math.abs(at.y() - cell.y() - .5) < .0001
                && Math.abs(at.z() - cell.z() - .5) < .0001, "off-centre sound " + at + " for " + cell);
    }

    boolean sample(Minecraft mc) {
        var born = new java.util.ArrayList<Particle>();
        mc.particleEngine.iterateParticles(p -> {
            if (p instanceof CabinFragment && seen.add(p)) born.add(p);
        });
        if (born.size() == 1) {
            chips++;
            var at = local(ship.pose(), born.getFirst().getPos());
            if (solo) check(Math.abs(at.z() - cell.z() + .1) < .0001, "chip off struck face " + at);
        } else if (!born.isEmpty()) {
            check(born.size() == 64, "burst=" + born.size());
            clouds++;
            heading = ship.heading();
            long occupied = 0;
            for (var p : born) {
                var at = local(ship.pose(), p.getPos());
                int x = subcell(at.x() - cell.x() + .5);
                int y = subcell(at.y() - cell.y());
                int z = subcell(at.z() - cell.z());
                occupied |= 1L << (16 * x + 4 * y + z);
                burst.add(p);
            }
            check(occupied == -1L, "missing native shape samples");
        }
        // In the middle of a turn the fragment's interpolated centre must equal the local midpoint.
        var mid = new Pose((ship.getX() + ship.xOld) * .5, (ship.getY() + ship.yOld) * .5,
                (ship.getZ() + ship.zOld) * .5, Mth.rotLerp(.5f, ship.yRotO, ship.heading()));
        var before = new Pose(ship.xOld, ship.yOld, ship.zOld, ship.yRotO);
        for (var fragment : burst) {
            if (!fragment.isAlive()) continue;
            var a = local(before, fragment.getRenderBoundingBox(0).getCenter());
            var b = local(ship.pose(), fragment.getPos());
            var midPoint = local(mid, fragment.getRenderBoundingBox(.5f).getCenter());
            error = Math.max(error, Math.max(Math.abs((a.x() + b.x()) * .5 - midPoint.x()),
                    Math.abs((a.z() + b.z()) * .5 - midPoint.z())));
            check(b.y() >= -.00001, "fragment below deck " + b);
            if (b.y() < .0001) floorSamples++;
            turn = Math.max(turn, Math.abs(Mth.wrapDegrees(ship.heading() - heading)));
            trackingSamples++;
        }
        return born.size() == 64;
    }

    private static int subcell(double relative) {
        int i = Mth.floor(relative * 4);
        check(i >= 0 && i < 4 && Math.abs(relative - (i + .5) / 4) < .0001, "spawn " + relative);
        return i;
    }

    String finish() { return finish(false); }

    String finish(boolean observer) {
        listening = false;
        check(clouds == 1 && breaks == 1 && (observer ? !predicted && chips == 0 && hits == 0 : chips > 0 && hits > 0),
                "clouds=" + clouds + " breaks=" + breaks + " chips=" + chips + " hits=" + hits);
        check(error < .00001 && trackingSamples >= 64, "interpolation " + error);
        check(!ship.hidden(cell), "pending removal survived state update");
        if (solo) check(predicted && turn > 0 && floorSamples > 0, "no moving prediction or floor contact");
        return "burst=64 sound=1 predicted=" + predicted + " chips=" + chips + " hits=" + hits
                + " floorSamples=" + floorSamples + " turn=" + turn + " samples=" + trackingSamples
                + " midpointError=" + error;
    }
}
