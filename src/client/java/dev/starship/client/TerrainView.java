package dev.starship.client;

import dev.starship.cabin.CabinEntity;
import dev.starship.cruise.CruiseCourse;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/** A few read-only probes of terrain the native renderer actually has in view.
 * Avoid requesting rebuilds, loading any chunks or treating intentionally culled sections as holes. */
final class TerrainView {
    private final Minecraft mc;
    private final Frustum frustum;
    private final double x, z, cameraX, cameraZ;
    private final int reach, cameraSection, renderDistance;
    private int visible, missing, near, holes;
    private int limit = CruiseCourse.FAST;

    private TerrainView(Minecraft mc) {
        this.mc = mc;
        frustum = mc.levelRenderer.getFrustum();
        x = mc.player.getX();
        z = mc.player.getZ();
        renderDistance = mc.options.getEffectiveRenderDistance();
        reach = Math.min(160, Math.max(16, renderDistance * 16 - 12));
        var camera = mc.gameRenderer.getMainCamera().getPosition();
        cameraSection = Mth.floor(camera.y) >> 4;
        cameraX = camera.x;
        cameraZ = camera.z;
    }

    private void sample(double tx, double tz, double distance, boolean path) {
        int bx = Mth.floor(tx), bz = Mth.floor(tz);
        var chunk = mc.level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
        if (chunk == null) {
            if (path) limit = Math.min(limit, Math.max(0, (int)distance - 24));
            if (distance <= 64) holes++;
            else if (distance <= 128) missing++;
            return;
        }
        // The chase camera trails the cockpit by up to 89 blocks. A section well
        // behind the camera's fog boundary should not slow an otherwise clear flight.
        double dx = (bx & ~15) + 8 - cameraX, dz = (bz & ~15) + 8 - cameraZ;
        if (dx * dx + dz * dz > Mth.square(renderDistance * 16 + 12)) return;
        int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, bx & 15, bz & 15);
        if (y < mc.level.getMinBuildHeight() || frustum == null) return;
        // SectionOcclusionGraph never visits a section beyond the vertical render
        // distance. At high altitude, waiting for that mesh can deadlock the whole crew.
        // Still require its terrain column above, just as when looking the other way.
        if (Math.abs((y >> 4) - cameraSection) > renderDistance) return;
        // A section is the unit of mesh compilation. Only count samples inside the actual
        // frustum; looking back, up or down from a bridge must not force a permanent hold.
        int x0 = bx & ~15, y0 = y & ~15, z0 = bz & ~15;
        if (!frustum.isVisible(new AABB(x0, y0, z0, x0 + 16, y0 + 16, z0 + 16))) return;
        visible++;
        if (mc.levelRenderer.isSectionCompiled(new BlockPos(bx, y, bz))) return;
        missing++;
        if (distance <= 112) near++;
    }

    private void probe(float yaw, boolean path) {
        double angle = Math.toRadians(yaw);
        double ux = -Math.sin(angle), uz = Math.cos(angle);
        for (int d = 16; d <= reach; d += 16) {
            double cx = x + ux * d, cz = z + uz * d;
            sample(cx, cz, d, path);
            if (d % 32 == 0 && d + 8 <= reach) {
                double lane = Math.min(d * .5, 32);
                sample(cx + uz * lane, cz - ux * lane, d, false);
                sample(cx - uz * lane, cz + ux * lane, d, false);
            }
        }
    }

    private static TerrainView read(Minecraft mc, CabinEntity ship) {
        var v = new TerrainView(mc);
        v.sample(v.x, v.z, 0, true);
        v.probe(ship.bow(), true);
        var camera = mc.gameRenderer.getMainCamera();
        if (Math.abs(Mth.wrapDegrees(camera.getYRot() - ship.bow())) > 20) v.probe(camera.getYRot(), false);
        return v;
    }

    static int limit(Minecraft mc, CabinEntity ship) {
        var v = read(mc, ship);
        if (v.limit == 0 || v.holes >= 3 || v.near >= 3 && v.missing * 3 >= v.visible * 2) return 0;
        if (v.near >= 2 || v.holes > 0 || v.missing >= 4) return Math.min(v.limit, 12);
        if (v.near > 0 || v.missing >= 2) return Math.min(v.limit, 24);
        if (v.missing > 0) return Math.min(v.limit, 40);
        return Math.min(v.limit, Math.max(16, v.reach - 24));
    }

    /** At altitude the survey remains visible. Only wait for real tracking at the
     * deck and the hull origin, not nine by nine low-altitude terrain meshes. */
    static boolean highArrival(Minecraft mc, CabinEntity ship) {
        if (!ship.nearby(mc.player, 6) || !ship.highReady()) return false;
        var chunks = mc.level.getChunkSource();
        var p = mc.player.chunkPosition();
        var h = ship.chunkPosition();
        return chunks.getChunkNow(p.x, p.z) != null && chunks.getChunkNow(h.x, h.z) != null;
    }

    static boolean ready(Minecraft mc, CabinEntity ship) {
        if (!ship.nearby(mc.player, 6)) return false;
        var p = mc.player.chunkPosition();
        int radius = Math.clamp(mc.options.getEffectiveRenderDistance() - 1, 1, 4);
        for (int dx = -radius; dx <= radius; dx++)
            for (int dz = -radius; dz <= radius; dz++)
                if (mc.level.getChunkSource().getChunkNow(p.x + dx, p.z + dz) == null) return false;
        var v = read(mc, ship);
        return v.near == 0 && v.holes == 0 && v.missing <= 1;
    }
}
