package dev.starship.benchmark;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.system.MemoryUtil;

/**
 * A correctness check only. All GPU readbacks are in the test mod and never used during timing runs.
 * A second process with partial updates disabled is the reference for the same scene and camera.
 */
final class MeshComparison {
    private static final String[] SHOTS = {"base", "single", "multi", "buried", "cut", "glass", "light",
            "repair", "machines", "transfer", "restored"};
    private static final String MODE = System.getProperty("spacebenchmark.mesh");
    private static final StringBuilder LOG = new StringBuilder();
    private static int pending = -1, captured;
    private static int before;

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }

    private static void put(ServerLevel level, BlockPos at, Block block) {
        check(level.setBlockAndUpdate(at, block.defaultBlockState()), "Unchanged " + at + " " + block);
    }

    private static void edit(ServerLevel level, Chamber room, int stage) {
        var wall = room.target(12).above();
        var hopper = room.target(7).below().west(3);
        var chest = hopper.above();
        switch (stage) {
            case 0 -> room.verify(level);
            case 1 -> put(level, wall, Blocks.BLUE_CONCRETE);
            case 2 -> {
                for (int x : new int[]{1, 2, 4, 6}) put(level, wall.west(x), Blocks.ORANGE_CONCRETE);
                put(level, wall.east(), Blocks.GOLD_BLOCK);
            }
            case 3 -> put(level, wall.south(), Blocks.RED_CONCRETE);
            case 4 -> put(level, wall, Blocks.AIR);
            case 5 -> put(level, wall, Blocks.GLASS);
            case 6 -> put(level, wall, Blocks.SEA_LANTERN);
            case 7 -> {
                put(level, wall.south(), Blocks.SMOOTH_QUARTZ);
                for (int x : new int[]{-1, 0, 1, 2, 4, 6}) put(level, wall.west(x), Blocks.SMOOTH_QUARTZ);
                room.verify(level);
            }
            case 8 -> {
                put(level, hopper, Blocks.HOPPER);
                put(level, chest, Blocks.CHEST);
                ((Container) level.getBlockEntity(chest)).setItem(0, new ItemStack(Items.GOLD_INGOT, 16));
                before = 0;
            }
            case 9, 10 -> {
                var top = (Container) level.getBlockEntity(chest);
                var bottom = (Container) level.getBlockEntity(hopper);
                int count = bottom.countItem(Items.GOLD_INGOT);
                check(count > before && top.countItem(Items.GOLD_INGOT) + count == 16, "Hopper stalled or duplicated");
                before = count;
                if (stage == 10) {
                    top.clearContent();
                    bottom.clearContent();
                    put(level, chest, Blocks.AIR);
                    put(level, hopper, Blocks.AIR);
                    room.verify(level);
                }
            }
        }
    }

    static void tick(Minecraft mc, Chamber room, int step) throws IOException {
        var server = mc.getSingleplayerServer();
        int phase = step / 16;
        if (step % 16 == 0) {
            check(captured == phase, "No frame for previous edit " + phase);
            if (phase == SHOTS.length) {
                Files.writeString(Path.of("meshes.txt"), LOG);
                Files.writeString(Path.of("result.txt"), "PASS starship " + MODE
                        + " uploaded meshes captured=" + captured + " hopper=" + before + " conserved=16");
                mc.stop();
                return;
            }
            server.submit(() -> edit(server.overworld(), room, phase)).join();
        }
        if (step % 16 == 10) pending = phase;
    }

    private static Object read(Class<?> type, Object instance, String field) throws ReflectiveOperationException {
        var f = type.getDeclaredField(field);
        f.setAccessible(true);
        return f.get(instance);
    }

    private static String hash(VertexBuffer buffer) throws ReflectiveOperationException, NoSuchAlgorithmException {
        int id = (int) read(VertexBuffer.class, buffer, "vertexBufferId");
        int previous = GL11C.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, id);
        try {
            int size = GL15C.glGetBufferParameteri(GL15C.GL_ARRAY_BUFFER, GL15C.GL_BUFFER_SIZE);
            int stride = DefaultVertexFormat.NEW_ENTITY.getVertexSize();
            check(size > 0 && size <= 64 * 1024 * 1024 && stride == 36 && size % stride == 0, "Unexpected format");
            var data = MemoryUtil.memAlloc(size);
            try {
                GL15C.glGetBufferSubData(GL15C.GL_ARRAY_BUFFER, 0L, data);
                // Last byte of NEW_ENTITY is padding. It does not have a defined value.
                for (int i = stride - 1; i < size; i += stride) data.put(i, (byte) 0);
                var digest = MessageDigest.getInstance("SHA-256");
                digest.update(data);
                return HexFormat.of().formatHex(digest.digest());
            } finally {
                MemoryUtil.memFree(data);
            }
        } finally {
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, previous);
        }
    }

    static void capture() throws IOException {
        if (pending < 0) return;
        var mc = Minecraft.getInstance();
        String name = SHOTS[pending];
        try {
            Class<?> caches = Class.forName("dev.starship.client.CabinMeshes");
            var live = (Map<?, ?>) read(caches, null, "LIVE");
            check(live.size() == 1, "Unexpected ship count " + live.size());
            var parts = (Object[]) read(caches, live.values().iterator().next(), "parts");
            check(parts.length == 8, "Incomplete hangar");
            var stats = Class.forName("dev.starship.client.MeshStats").getDeclaredMethod("report");
            stats.setAccessible(true);
            LOG.append(name).append(" gl45=").append(GL.getCapabilities().OpenGL45)
                    .append(' ').append(stats.invoke(null));
            for (int i = 0; i < parts.length; i++) {
                var buffer = (VertexBuffer) read(parts[i].getClass(), parts[i], "vertices");
                check(buffer != null && !buffer.isInvalid(), "Missing part " + i);
                LOG.append(" page").append(i).append('=').append(hash(buffer));
            }
            LOG.append('\n');
        } catch (ReflectiveOperationException | NoSuchAlgorithmException error) {
            throw new IllegalStateException("Cannot inspect test buffers", error);
        }
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(Path.of("mesh-" + name + ".png"));
        }
        check(GL11C.glGetError() == GL11C.GL_NO_ERROR, "GL failure at " + name);
        captured++;
        pending = -1;
    }

    private MeshComparison() {}
}
