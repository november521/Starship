package dev.starship.benchmark;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * One thick-walled connected room. All runs check every real block after assembly.
 * Each engine is loaded alone. Reflection keeps external libraries off the mod's class path.
 */
final class Chamber {
    static final String ENGINE = System.getProperty("spacebenchmark.engine");
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private final List<BlockPos> cells = new ArrayList<>();
    private final List<BlockState> states = new ArrayList<>();
    private final List<BlockPos> stored = new ArrayList<>();
    private Object body;
    private Object handle;
    private Method move;
    private Method logicalPose;
    private java.lang.reflect.Constructor<?> poseConstructor;
    private final Vector3d centre = new Vector3d();
    private final Quaterniond turn = new Quaterniond();
    private int editIndex, updates, turns, shifts;
    private final Vector3d translated = new Vector3d();
    private double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
    private boolean changed;
    private double minYaw = Double.POSITIVE_INFINITY, maxYaw = Double.NEGATIVE_INFINITY;

    Chamber() {
        for (int y = 0; y < 8; y++) for (int z = -32; z < 32; z++) for (int x = -15; x <= 15; x++) {
            if (Math.abs(x) < 8 && z >= -12 && z < 12 && y > 0 && y < 7) continue;
            if (x == 0 && y == 3 && z == 12) editIndex = cells.size();
            cells.add(new BlockPos(x, y, z));
            var material = y == 4 ? Blocks.SEA_LANTERN : y == 1 ? Blocks.GRAY_CONCRETE
                    : y == 0 || y == 7 ? Blocks.SMOOTH_STONE : Blocks.SMOOTH_QUARTZ;
            states.add(material.defaultBlockState());
        }
        if (cells.size() != 13712) throw new IllegalStateException("Invalid number of cells " + cells.size());
    }

    private static Method method(Class<?> type, String name, Class<?>... signature) throws Exception {
        var m = type.getDeclaredMethod(name, signature);
        m.setAccessible(true);
        return m;
    }

    void assemble(ServerLevel level, UUID playerId) throws Exception {
        long start = System.nanoTime();
        var player = (ServerPlayer) level.getPlayerByUUID(playerId);
        if (ENGINE.equals("starship")) assembleStarship(level, player);
        else {
            for (int i = 0; i < cells.size(); i++) {
                var pos = cells.get(i).offset(0, -60, 0);
                if (!level.setBlock(pos, states.get(i), FLAGS)) throw new IllegalStateException("Blocked at " + pos);
                stored.add(pos);
            }
            if (ENGINE.equals("sable")) assembleSable(level);
        }
        System.out.println("Chamber construction ms " + (System.nanoTime() - start) / 1e6);
        verify(level);
    }

    private void assembleStarship(ServerLevel level, ServerPlayer player) throws Exception {
        var cabin = Class.forName("dev.starship.cabin.CabinEntity");
        Method current;
        try {
            current = cabin.getMethod("current", net.minecraft.world.entity.player.Player.class);
        } catch (NoSuchMethodException olderJar) {
            // Before Alpha.19 only the server queried cabin membership.
            current = cabin.getMethod("current", ServerPlayer.class);
        }
        var ship = (Entity) current.invoke(null, player);
        if (ship == null) throw new IllegalStateException("No hangar");
        var field = cabin.getDeclaredField("interior");
        field.setAccessible(true);
        var interior = field.get(ship);
        if (!Boolean.TRUE.equals(method(interior.getClass(), "connect").invoke(interior)))
            throw new IllegalStateException("Storage unavailable");
        var room = method(cabin, "workshop").invoke(ship);
        var cell = Class.forName("dev.starship.core.geometry.Cell");
        var constructor = cell.getConstructor(int.class, int.class, int.class);
        var pos = method(room.getClass(), "pos", cell);
        cabin.getMethod("leave", ServerPlayer.class, boolean.class).invoke(ship, player, false);
        for (int i = 0; i < cells.size(); i++) {
            var at = cells.get(i);
            var local = constructor.newInstance(at.getX(), at.getY(), at.getZ());
            var p = (BlockPos) pos.invoke(room, local);
            if (!level.setBlock(p, states.get(i), FLAGS)) throw new IllegalStateException("Could not place " + at);
            stored.add(p);
        }
        method(interior.getClass(), "publish", boolean.class).invoke(interior, false);
        if (!Boolean.TRUE.equals(cabin.getMethod("board", ServerPlayer.class).invoke(ship, player)))
            throw new IllegalStateException("Cannot enter hangar");
        body = ship;
        Class<?> pose = Class.forName("dev.starship.core.geometry.Pose");
        poseConstructor = pose.getConstructor(double.class, double.class, double.class, double.class);
        move = method(cabin, "moveCabin", pose);
        centre.set(ship.getX(), ship.getY(), ship.getZ());
    }

    private void assembleSable(ServerLevel level) throws Exception {
        var helper = Class.forName("dev.ryanhcode.sable.api.SubLevelAssemblyHelper");
        var bounds = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3i");
        var boxType = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3ic");
        var box = bounds.getConstructor(BlockPos.class, BlockPos.class).newInstance(stored.getFirst(), stored.getLast());
        var assemble = helper.getMethod("assembleBlocks", ServerLevel.class, BlockPos.class, Iterable.class, boxType);
        body = assemble.invoke(null, level, new BlockPos(0, -60, 0), stored, box);
        if (body == null) throw new IllegalStateException("Assembly failed");
        var handles = Class.forName("dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle");
        handle = handles.getMethod("of", body.getClass()).invoke(null, body);
        move = handles.getMethod("teleport", Vector3dc.class, Quaterniondc.class);
        logicalPose = body.getClass().getMethod("logicalPose");
        var pose = logicalPose.invoke(body);
        centre.set((Vector3dc) pose.getClass().getMethod("position").invoke(pose));
        var inverse = pose.getClass().getMethod("transformPositionInverse", Vec3.class);
        for (int i = 0; i < stored.size(); i++) {
            var world = stored.get(i);
            var point = (Vec3) inverse.invoke(pose, Vec3.atCenterOf(world));
            var p = BlockPos.containing(point);
            if (world.equals(p)) throw new IllegalStateException("No moving block at " + world);
            stored.set(i, p);
        }
    }

    private void transform(Vector3d at, double degrees) throws ReflectiveOperationException {
        if (ENGINE.equals("starship")) {
            move.invoke(body, poseConstructor.newInstance(at.x, at.y, at.z, degrees));
        } else {
            move.invoke(handle, at, turn.rotationY(-Math.toRadians(degrees)));
        }
    }

    void step(ServerLevel level, int stage) {
        try {
            if (stage == 1 && body != null) {
                // Shuttle along the viewing axis. Both subjects stay in generated terrain.
                double dz = 16 * Math.sin(++shifts * Math.PI / 100);
                transform(translated.set(centre).add(0, 0, dz), 0);
            } else if (stage == 2 && body != null) {
                transform(centre, ++turns * .6 % 360);
            } else if (stage == 3 && (++updates % 5) == 0) {
                changed = !changed;
                var block = changed ? Blocks.BLUE_CONCRETE : Blocks.SMOOTH_QUARTZ;
                if (!level.setBlockAndUpdate(stored.get(editIndex), block.defaultBlockState()))
                    throw new IllegalStateException("Cannot update front wall");
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    void sampleShift() {
        if (body == null || shifts % 10 != 0) return;
        try {
            double z;
            if (body instanceof Entity ship) z = ship.getZ();
            else {
                var pose = logicalPose.invoke(body);
                z = ((Vector3dc) pose.getClass().getMethod("position").invoke(pose)).z();
            }
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    void sampleAngle() {
        if (body == null || turns % 10 != 0) return;
        try {
            double yaw;
            if (body instanceof Entity ship) yaw = ship.getYRot();
            else {
                var pose = logicalPose.invoke(body);
                var orientation = (Quaterniondc) pose.getClass().getMethod("orientation").invoke(pose);
                var f = orientation.transform(new Vector3d(0, 0, 1));
                yaw = Math.toDegrees(Math.atan2(-f.x, f.z));
            }
            minYaw = Math.min(minYaw, yaw);
            maxYaw = Math.max(maxYaw, yaw);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    void finishStage(ServerLevel level, int stage) {
        if (stage == 1 && body != null) {
            System.out.println("Position samples " + shifts + " range " + minZ + " .. " + maxZ);
            if (!(maxZ - minZ > 30)) throw new IllegalStateException("Translation inactive");
            try { transform(centre, 0); }
            catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
        }
        if (stage == 2 && body != null) {
            System.out.println("Yaw samples " + turns + " range " + minYaw + " .. " + maxYaw);
            if (!(maxYaw - minYaw > 50)) throw new IllegalStateException("Rotation inactive");
        }
        if (stage == 3) {
            System.out.println("Applied wall edits " + updates / 5);
            if (updates < 50) throw new IllegalStateException("Insufficient edits");
            if (changed) level.setBlockAndUpdate(stored.get(editIndex), states.get(editIndex));
            changed = false;
        }
    }

    BlockPos target(int depth) {
        // The editable test stack is attached to the floor in front of the player's eye.
        return stored.getFirst().offset(15, 2, 32 + depth);
    }

    /** Compare feet with the bottom centre of target(-2). World origins differ between engines. */
    Vec3 offsetFromPlate(net.minecraft.world.entity.player.Player player) {
        Vec3 feet = player.position();
        try {
            if (body instanceof Entity ship) {
                // Cell x=0 is centred on the starship origin. Cell z=0 starts at it.
                if (ship.getYRot() != 0) throw new IllegalStateException("Unexpected heading");
                return feet.subtract(ship.getX(), ship.getY() + 1, ship.getZ() - 1.5);
            }
            if (body != null) {
                var pose = logicalPose.invoke(body);
                var inverse = pose.getClass().getMethod("transformPositionInverse", Vec3.class);
                feet = (Vec3) inverse.invoke(pose, feet);
            }
            return feet.subtract(Vec3.atBottomCenterOf(target(-2).below()));
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    void verify(ServerLevel level) {
        for (int i = 0; i < cells.size(); i++) {
            var pos = stored.get(i);
            var state = level.getBlockState(pos);
            if (state != states.get(i))
                throw new IllegalStateException("Changed " + cells.get(i) + " at " + pos + " to " + state);
        }
        if (body != null) {
            try {
                if (Boolean.TRUE.equals(body.getClass().getMethod("isRemoved").invoke(body)))
                    throw new IllegalStateException("Lost structure");
            } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
        }
        System.out.println("Chamber verified " + ENGINE + " " + stored.size() + " " + stored.getFirst());
    }
}
