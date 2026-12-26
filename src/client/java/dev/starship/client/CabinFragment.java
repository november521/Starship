package dev.starship.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.starship.cabin.CabinEntity;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * TerrainParticle keeps its native power, size, sprite, lifetime, gravity and contact with blocks in
 * the mirror. Project only the final quad and its culling box. This also handles the first frame,
 * when the ship may have moved since the input but a new particle has not ticked yet.
 */
public final class CabinFragment extends TerrainParticle {
    private final CabinEntity ship;
    private final Cell cell;
    private final int epoch;
    private final double baseX, baseY, baseZ;

    public CabinFragment(ClientLevel level, double x, double y, double z, double dx, double dy, double dz,
                         BlockState state, BlockPos pos, CabinEntity ship, Cell cell) {
        super(level, x, y, z, dx, dy, dz, state, pos);
        this.ship = ship;
        this.cell = cell;
        epoch = ship.epoch();
        baseX = pos.getX() + .5 - cell.x();
        baseY = pos.getY() - cell.y();
        baseZ = pos.getZ() - cell.z();
    }

    @Override public void tick() {
        if (ship.isRemoved() || epoch != ship.epoch()) remove();
        else super.tick();
    }

    private Point world(float partial) {
        var local = new Point(Mth.lerp(partial, xo, x) - baseX, Mth.lerp(partial, yo, y) - baseY,
                Mth.lerp(partial, zo, z) - baseZ);
        return CabinClient.renderPose(ship, partial).world(local);
    }

    @Override public Vec3 getPos() {
        var point = world(1);
        return new Vec3(point.x(), point.y(), point.z());
    }

    @Override public AABB getRenderBoundingBox(float partial) {
        var at = world(partial);
        return new AABB(at.x() - 1, at.y() - 1, at.z() - 1, at.x() + 1, at.y() + 1, at.z() + 1);
    }

    // Optimized particle renderers can consume x/y/z directly in SingleQuadParticle.render and
    // bypass the camera overload of renderRotatedQuad. Our physics must keep those fields local.
    // Enter at render itself and pass the final camera-relative centre to the vertex emitter.
    @Override public void render(VertexConsumer out, Camera camera, float partial) {
        if (ship.isRemoved() || epoch != ship.epoch()) return;
        var rotation = camera.rotation();
        if (roll != 0) rotation = new Quaternionf(rotation).rotateZ(Mth.lerp(partial, oRoll, roll));
        var eye = camera.getPosition();
        var at = world(partial);
        renderRotatedQuad(out, rotation, (float) (at.x() - eye.x), (float) (at.y() - eye.y),
                (float) (at.z() - eye.z), partial);
    }

    @Override public int getLightColor(float partial) {
        var surface = ship.surface();
        return LightTexture.pack(surface == null ? 13 : surface.lightAt(cell), 0);
    }
}
