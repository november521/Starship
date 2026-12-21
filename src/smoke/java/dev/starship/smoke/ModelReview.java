package dev.starship.smoke;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.starship.Starship;
import dev.starship.core.geometry.Cell;
import dev.starship.ship.ShipEntity;
import dev.starship.storage.DecorCodec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/** Optional repeatable camera track. Only called by ClientSmoke in its own disposable world. */
final class ModelReview {
    private static final String NAME = System.getProperty("starship.modelViews", "");
    private static final Path DIR = Path.of("views", NAME);
    private static final StringBuilder results = new StringBuilder("view,quads,median_us,p95_us,samples\n");
    private static ShipEntity vessel;
    private static int index;
    private static int next;
    private static final int FRAMES = 100;
    private static final int WARMUP = 45;

    // Model stations and elevations match Gungnir/hull.py. The camera is in eye coordinates.
    record View(String id, int fov, double x, double y, double h, double tx, double ty,
                double th, boolean sample, boolean dark) {}

    private static final List<View> VIEWS = List.of(
            new View("bow", 35, -10, -76, 33.62, 41, 0, 1, true, false),
            new View("profile", 38, 60, -116, 2, 60, 0, 2, true, false),
            new View("far", 50, 10, -128, 34, 51, 0, 0, true, false),
            new View("keel", 37, 22, -92, -48, 50, 0, 0, true, false),
            new View("stern", 41, 139, -67, 34, 85, 0, 2, true, false),
            new View("drive", 50, 138, -9, 4.9, 117, 0, .2, true, false),
            new View("array", 54, 53, -16, 14.8, 73, 0, 8, true, false),
            new View("bays", 55, 51, -25, 3, 75, -10, -.2, true, false),
            new View("prow", 54, -9, -14.25, 3.3, 9, 0, .8, true, false),
            new View("night", 35, -10, -76, 33.62, 41, 0, 1, false, true),
            new View("aft-night", 38, 135, -51, 22, 101, 0, 0, false, true),
            new View("helm", 77, 71.5, 0, 10.12, 59, 0, 8.14, true, false),
            new View("bridge", 77, 76.3, 0, 10.12, 70, 0, 9.46, true, false),
            new View("chart", 64, 55.08, -.643, 3.151, 51.43, .11, 3.018, true, false),
            new View("lounge", 63, 64.21, -1.316, 3.12, 59.41, 2.275, 2.751, true, false),
            new View("crew", 62, 65.67, 1.05, 3.121, 70.99, -1.46, 2.786, true, false),
            new View("lift", 68, 74.183, 1.28, 3.12, 76.424, -2.197, 2.604, true, false),
            new View("studio", 65, 80.06, -.573, 3.12, 88.65, .33, 2.481, true, false),
            new View("hangar", 64, 46.953, -2.564, -.886, 53.51, .14, -2.062, true, false),
            new View("freight", 65, 72.397, .796, -1.88, 65, -.65, -2.18, true, false),
            new View("reactor", 67, 84.29, -.692, -1.88, 89.467, .31, -1.748, true, false),
            new View("lookout", 62, 76.43, 0, -8.88, 81.997, .05, -10.58, true, false),
            new View("zenith", 68, 81.57, .07, -8.88, 81.93, 0, -12, true, false),
            new View("quarters-night", 64, 64.21, -1.316, 3.12, 59.41, 2.275, 2.751, false, true),
            new View("belly", 54, 72, -19, -25, 82, 0, -9.35, true, false),
            new View("bridge-night", 77, 76.3, 0, 10.12, 70, 0, 9.46, false, true),
            new View("side-glass", 70, 60.3, -9.5, 3.36, 61.97, -.15, 3.08, true, false),
            new View("sill", 74, 60.43, 6.92, 3.18, 59.51, 1.1, 2.86, true, false),
            new View("from-below", 72, 81.97, .019, -14.77, 81.75, .057, -9, true, false),
            new View("starboard", 51, 88, 49.7, -11.49, 68, 1.13, -.72, true, false),
            new View("drives-back", 58, 116.61, 12.9, -4.01, 118.5, 4.7, .41, true, false),
            new View("bridge-glass", 74, 67.65, .058, 10.02, 72.4, .011, 9.76, true, false),
            new View("tender", 70, 60.7, -1.45, -1.48, 55.23, .11, -2.01, true, false),
            new View("diagnostics", 66, 80.47, -2.088, -1.707, 81.57, 3.88, -1.729, true, false),
            new View("dorsal", 40, 60, -1.1, 109, 60, 0, 1, true, false),
            new View("ventral", 43, 60, .67, -97, 60, 0, 1, true, false),
            new View("fore-axis", 40, -34, .05, 3.5, 60, 0, .02, true, false),
            new View("aft-axis", 42, 156, -.011, 1.2, 60, 0, .51, true, false),
            new View("diagonal", 41, -12, 72, 72, 60, 0, 0, true, false),
            new View("glancing", 45, 135, 43, -46, 76, .2, .16, true, false),
            new View("mess-port", 42, 51, -25, 3.2, 60, 0, 3.1, true, false),
            new View("mess-starboard", 42, 51, 25, 3.2, 60, 0, 3.1, true, false),
            new View("chart-port", 40, 60, -25, 3.2, 51, 0, 3.1, true, false),
            new View("chart-starboard", 40, 60, 25, 3.2, 51, 0, 3.1, true, false),
            new View("mess-out", 74, 60, 0, 3.12, 51, -25, 3.05, true, false),
            new View("chart-out", 74, 53.93, .16, 3.12, 60, 25, 3.05, true, false),
            new View("laden-bow", 35, -10, -76, 33.62, 41, 0, 1, true, false),
            new View("laden-helm", 77, 71.5, 0, 10.12, 59, 0, 8.14, true, false),
            new View("laden-lounge", 63, 64.21, -1.316, 3.12, 59.41, 2.275, 2.751, true, false),
            new View("laden-studio", 72, 79.88, 0, 3.12, 88.65, 0, 2.781, true, false),
            new View("laden-hangar", 64, 46.953, -2.564, -.886, 53.51, .14, -2.062, true, false),
            new View("laden-freight", 69, 72.397, 0, -1.88, 65, -.05, -1.992, true, false),
            new View("laden-lookout", 62, 76.43, 0, -8.88, 81.997, .05, -10.58, true, false),
            new View("laden-below", 72, 81.97, .019, -14.77, 81.75, .057, -9, true, false));

    static boolean enabled() { return !NAME.isEmpty(); }

    static void step(Minecraft mc, int tick) throws IOException {
        var p = mc.player;
        if (tick == 10 || tick == 40) {
            mc.options.cloudStatus().set(CloudStatus.OFF);
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.connection.sendCommand("gamerule doDaylightCycle false");
            p.connection.sendCommand("gamerule doWeatherCycle false");
            p.connection.sendCommand("time set 2000");
            p.connection.sendCommand("tp @s 0 88 0 0 0");
        }
        if (tick == 64) p.connection.sendCommand("starship spawn gungnir");
        if (tick < 90) return;
        if (vessel == null) {
            var ships = mc.level.getEntitiesOfClass(ShipEntity.class, p.getBoundingBox().inflate(64));
            if (ships.size() != 1 || ships.getFirst().getType() != Starship.GUNGNIR.get()) {
                throw new IllegalStateException("Missing Gungnir in model review");
            }
            vessel = ships.getFirst();
            Files.createDirectories(DIR);
        }
        if (tick < next || index / 2 > VIEWS.size()) return;
        if (index % 2 == 0 && index / 2 == VIEWS.size()) {
            index += 2;
            Files.writeString(DIR.resolve("submission.csv"), results);
            Files.writeString(Path.of("result.txt"), "PASS model review " + NAME);
            System.out.println("MODEL REVIEW PASS " + DIR);
            mc.stop();
            return;
        }
        View view = VIEWS.get(index / 2);
        Vec3 camera = vessel.position().add(view.x - 60, view.h, -view.y);
        if (index % 2 == 0) {
            if (view.id.equals("laden-bow")) furnish(mc);
            Vec3 delta = new Vec3(view.tx - view.x, view.th - view.h, view.y - view.ty);
            double yaw = Math.toDegrees(Math.atan2(-delta.x, delta.z));
            double pitch = Math.toDegrees(-Math.atan2(delta.y, delta.horizontalDistance()));
            p.connection.sendCommand("time set " + (view.dark ? 18000 : 2000));
            mc.options.fov().set(view.fov);
            p.connection.sendCommand(String.format(Locale.ROOT, "tp @s %.5f %.5f %.5f %.5f %.5f",
                    camera.x, camera.y - p.getEyeHeight(), camera.z, yaw, pitch));
            next = tick + 27;
        } else {
            if (view.id.startsWith("laden-") && vessel.decorations().size() != 410)
                throw new IllegalStateException("Incomplete fixture load " + vessel.decorations().size());
            if (vessel.isRemoved() || p.getEyePosition().distanceTo(camera) > .1)
                throw new IllegalStateException("Lost camera for " + view.id + " " + p.getEyePosition() + " vs " + camera);
            try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                image.writeToFile(DIR.resolve(view.id + ".png"));
            }
            if (view.sample) measure(mc, view);
            next = tick + 3;
        }
        index++;
    }

    /** Deliberately fill every approved slot on the test vessel via its real save/sync path. */
    private static void furnish(Minecraft mc) {
        var id = vessel.getUUID();
        var server = mc.getSingleplayerServer();
        if (server == null) throw new IllegalStateException("No review server");
        server.submit(() -> {
            var ship = (ShipEntity) server.overworld().getEntity(id);
            if (ship == null || ship.isVehicle()) throw new IllegalStateException("Not the empty review vessel");
            var blocks = new HashMap<Cell, String>();
            for (int x = -5; x <= 5; x++) {
                for (int y = -22; y <= 4; y++) {
                    for (int z = -38; z <= 15; z++) {
                        var key = new Cell(x, y, z);
                        if (ship.spec().accepts(key)) blocks.put(key, "minecraft:bookshelf");
                    }
                }
            }
            if (blocks.size() != 410) throw new IllegalStateException("Capacity " + blocks.size());
            var tag = ship.saveWithoutId(new CompoundTag());
            tag.put("Decor", DecorCodec.encode(blocks));
            ship.load(tag);
        }).join();
    }

    /** Real entity renderer and vanilla buffer. No GPU submission, world rendering or screenshot time. */
    private static void measure(Minecraft mc, View view) {
        var renderer = mc.getEntityRenderDispatcher().getRenderer(vessel);
        long[] times = new long[FRAMES];
        int vertices = 0;
        var eye = mc.gameRenderer.getMainCamera().getPosition();
        var pose = new PoseStack();
        pose.mulPose(mc.gameRenderer.getMainCamera().rotation().conjugate(new org.joml.Quaternionf()));
        pose.translate(vessel.getX() - eye.x, vessel.getY() - eye.y, vessel.getZ() - eye.z);
        try (var arena = new ByteBufferBuilder(12 << 20)) {
            for (int i = -WARMUP; i < FRAMES; i++) {
                var sink = new BufferBuilder(arena, VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
                long start = System.nanoTime();
                renderer.render(vessel, 90, 1, pose, ignored -> sink, LightTexture.FULL_BRIGHT);
                try (var data = sink.buildOrThrow()) {
                    if (i >= 0) times[i] = System.nanoTime() - start;
                    vertices = data.drawState().vertexCount();
                }
            }
        }
        Arrays.sort(times);
        String row = String.format(Locale.ROOT, "%s,%d,%.2f,%.2f,%d%n", view.id, vertices / 4,
                times[FRAMES / 2] / 1000., times[FRAMES * 95 / 100 - 1] / 1000., FRAMES);
        results.append(row);
        System.out.print("SUBMISSION " + row);
    }
    private ModelReview() {}
}
