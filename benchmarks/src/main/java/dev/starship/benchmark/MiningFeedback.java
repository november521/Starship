package dev.starship.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Observe the same public client events and live particles for all engines, including vanilla terrain. */
final class MiningFeedback {
    private static final Set<Particle> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final List<String> sounds = new ArrayList<>(), rows = new ArrayList<>();
    private static final List<Particle> born = new ArrayList<>();

    private static void sound(PlaySoundEvent event) {
        var sound = event.getSound();
        if (sound == null) return;
        var path = sound.getLocation().getPath();
        if (!path.startsWith("block.") || !path.endsWith(".break") && !path.endsWith(".hit")) return;
        var eye = Minecraft.getInstance().player.getEyePosition();
        if (eye.distanceToSqr(sound.getX(), sound.getY(), sound.getZ()) > 36) return;
        sounds.add(String.format(Locale.ROOT, "%s@%.3f,%.3f,%.3f", path,
                sound.getX() - eye.x, sound.getY() - eye.y, sound.getZ() - eye.z));
    }

    static void observe(Minecraft mc, Chamber room, int tick, int serverMask) throws IOException {
        if (tick == 0) {
            NeoForge.EVENT_BUS.addListener(MiningFeedback::sound);
            rows.add("tick\tserver\tclient\tdepth\tstage\tswing\tnewTerrain\tminY\tmaxY\tsoundRequests");
        }
        born.clear();
        mc.particleEngine.iterateParticles(p -> {
            if (p instanceof TerrainParticle && seen.add(p) && p.getPos().distanceToSqr(mc.player.getEyePosition()) <= 36)
                born.add(p);
        });
        var player = mc.player;
        int client = 0, depth = -1;
        for (int z = 0; z < 3; z++) {
            var target = room.target(z);
            if (!mc.level.isEmptyBlock(target)) client |= 1 << z;
            if (mc.hitResult instanceof BlockHitResult block && block.getType() == HitResult.Type.BLOCK
                    && block.getBlockPos().equals(target)) depth = z;
        }
        double min = Double.NaN, max = Double.NaN;
        if (!born.isEmpty()) {
            min = Double.POSITIVE_INFINITY;
            max = Double.NEGATIVE_INFINITY;
            for (var p : born) {
                double y = p.getPos().y - player.getY() - 1;
                min = Math.min(min, y);
                max = Math.max(max, y);
            }
        }
        rows.add(String.format(Locale.ROOT, "%d\t%d\t%d\t%d\t%d\t%d\t%d\t%.4f\t%.4f\t%s",
                tick, serverMask, client, depth, mc.gameMode.getDestroyStage(), player.swingTime, born.size(),
                min, max, String.join(" ", sounds)));
        sounds.clear();
        if (tick % 20 == 0) Files.write(Path.of("feedback.tsv"), rows);
    }

    private MiningFeedback() {}
}
