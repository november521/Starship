package dev.starship.benchmark;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.opengl.GL11C;

/**
 * Render-thread microbenchmark. After a real server update arrives, repeat its upload twice
 * on the same live page. Only the selection of partial vs full is simulated. The second
 * upload writes the same data. Alternate order on each material (one ABBA group, then BAAB).
 * This intentionally stalls the GPU and does not measure displayed frame times.
 */
final class MaterialComparison {
    private static final int WARM = 64, SAMPLE = 200;
    private static final boolean REVERSE = Boolean.getBoolean("spacebenchmark.reverse");
    private static final StringBuilder ROWS = new StringBuilder("iteration,mode,order,block,submit_ns,fenced_ns,bytes,visits\n");
    private static Update update;
    private static int sent, completed, started;
    private static Block expected;

    private static void check(boolean condition, String reason) {
        if (!condition) throw new IllegalStateException(reason);
    }

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        var f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static Method method(Class<?> type, String name, Class<?>... signature) throws ReflectiveOperationException {
        var m = type.getDeclaredMethod(name, signature);
        m.setAccessible(true);
        return m;
    }

    private static final class Update {
        final Object ship, part, page, cell, changes;
        final Field rebuilds, visits, patches, uploads, patchBytes;
        final Method replace, invalidate, refresh, blocks;
        final int slot;
        final Object[] args;
        Update(Minecraft mc) throws ReflectiveOperationException {
            var meshes = Class.forName("dev.starship.client.CabinMeshes");
            var live = (Map<?, ?>) field(meshes, "LIVE").get(null);
            check(live.size() == 1, "Expected one cached room");
            ship = live.keySet().iterator().next();
            blocks = method(ship.getClass(), "blocks");
            var cache = live.get(ship);
            var surface = field(meshes, "source").get(cache);
            var parts = (Object[]) field(meshes, "parts").get(cache);
            check(parts.length == 8, "Unexpected layout");
            var coordinate = Class.forName("dev.starship.core.geometry.Cell");
            cell = coordinate.getConstructor(int.class, int.class, int.class).newInstance(0, 3, 12);
            // 31x64x8, origin (-15,0,-32). x=15 and z=44 relative to min.
            part = parts[4];
            page = method(surface.getClass(), "page", int.class).invoke(surface, 4);
            slot = (int) method(page.getClass(), "slot", coordinate).invoke(page, cell);
            check(cell.equals(method(page.getClass(), "cell", int.class).invoke(page, slot)), "Wrong wall page");
            changes = field(page.getClass(), "changes").get(page);
            replace = method(changes.getClass(), "replace", int.class);
            invalidate = method(changes.getClass(), "invalidate");
            refresh = method(part.getClass(), "update", page.getClass(), ship.getClass(),
                    net.minecraft.client.renderer.block.BlockRenderDispatcher.class);
            args = new Object[]{page, ship, mc.getBlockRenderer()};
            var stats = Class.forName("dev.starship.client.MeshStats");
            rebuilds = field(stats, "rebuilds");
            visits = field(stats, "visits");
            patches = field(stats, "patches");
            uploads = field(stats, "uploads");
            patchBytes = field(stats, "patchBytes");
        }

        boolean matches(Block block) throws ReflectiveOperationException {
            return ((Map<?, ?>) blocks.invoke(ship)).get(cell) == block.defaultBlockState();
        }

        void time(int index, int order, boolean patch, Block material) throws ReflectiveOperationException {
            if (patch) replace.invoke(changes, slot);
            else invalidate.invoke(changes);
            long bakes = rebuilds.getLong(null), cells = visits.getLong(null);
            long changed = patches.getLong(null), fullSize = uploads.getLong(null), bytes = patchBytes.getLong(null);
            GL11C.glFinish();
            long start = System.nanoTime();
            refresh.invoke(part, args);
            long submit = System.nanoTime();
            GL11C.glFinish();
            long done = System.nanoTime();
            check(GL11C.glGetError() == GL11C.GL_NO_ERROR, "OpenGL failure");
            long visited = visits.getLong(null) - cells;
            long full = uploads.getLong(null) - fullSize, partial = patchBytes.getLong(null) - bytes;
            check(rebuilds.getLong(null) - bakes == (patch ? 0 : 1)
                    && patches.getLong(null) - changed == (patch ? 1 : 0), "Unexpected update type");
            check(patch ? visited == 0 && partial == 144 && full == 0
                    : visited > 0 && full > 144 && partial == 0, "Wrong amount of work");
            ROWS.append(index).append(',').append(patch ? "patch" : "page").append(',').append(order)
                    .append(',').append(material == Blocks.BLUE_CONCRETE ? "blue" : "quartz")
                    .append(',').append(submit - start).append(',').append(done - start)
                    .append(',').append(full + partial).append(',').append(visited).append('\n');
        }
    }

    static void frame() {
        if (sent == completed) return;
        try {
            if (update == null) update = new Update(Minecraft.getInstance());
            if (!update.matches(expected)) return;
            int index = completed - WARM;
            boolean first = ((completed ^ (completed >> 1)) & 1) == 0;
            if (REVERSE) first = !first;
            update.time(index, 1, first, expected);
            update.time(index, 2, !first, expected);
            completed++;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot time the actual room", e);
        }
    }

    static void tick(Minecraft mc, Chamber chamber, int step) throws IOException {
        if (step < 40) return;
        if (sent != completed) {
            check(step - started < 100, "Server edit never arrived at " + sent);
            return;
        }
        var server = mc.getSingleplayerServer();
        if (completed == WARM + SAMPLE) {
            server.submit(() -> chamber.verify(server.overworld())).join();
            Files.writeString(Path.of("material.csv"), ROWS);
            Files.writeString(Path.of("timing.txt"), "warm=" + WARM + " measured=" + SAMPLE + " reverse=" + REVERSE + "\n");
            Files.writeString(Path.of("result.txt"), "PASS starship material pairs=" + SAMPLE);
            mc.stop();
            return;
        }
        if (step - started < 2) return;
        started = step;
        expected = (sent & 1) == 0 ? Blocks.BLUE_CONCRETE : Blocks.SMOOTH_QUARTZ;
        BlockPos wall = chamber.target(12).above();
        var selected = expected;
        server.submit(() -> check(server.overworld().setBlockAndUpdate(wall, selected.defaultBlockState()), "No edit")).join();
        sent++;
    }

    private MaterialComparison() {}
}
