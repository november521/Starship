package dev.starship.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.starship.ship.ShipEntity;
import dev.starship.cabin.GungnirDeck;
import net.minecraft.world.entity.Entity;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** One view of a rigid, level hull. All decisions are in station-local space. */
final class HullView {
    private static final boolean REFERENCE = Boolean.getBoolean("starship.fullHull");
    private static final boolean KEEP_TRIM = Boolean.getBoolean("starship.keepTrim");
    private static final boolean COVER = !REFERENCE && !Boolean.getBoolean("starship.skipCover");
    private static final Integer FROZEN_TICK = Integer.getInteger("starship.frozenDisplayTick");
    static final boolean MEASURE = Boolean.getBoolean("starship.smoke");
    interface DrawObserver { void accept(boolean shadow, int room, int submitted, int total); }
    static DrawObserver observer;
    private int submitted;
    private final float cycleTick;
    private final boolean useCover, shadow;
    private final Frustum frustum;
    private final HullSight sight;
    private final int compass;
    private final int speed;
    private final double x, y, z, c, s;
    private final float eyeX, eyeY, eyeZ;
    private final int room;

    HullView(Entity ship, float yaw, float partial) {
        this(ship, yaw, partial, null);
    }

    HullView(Entity ship, float yaw, float partial, Vec3 hover) {
        boolean movingSpace = !(ship instanceof ShipEntity);
        shadow = ShadowPass.active();
        var game = Minecraft.getInstance();
        var camera = game.gameRenderer.getMainCamera().getPosition();
        frustum = game.levelRenderer.getFrustum();
        // The dispatcher lerps xOld, not the network interpolation target.
        var origin = GungnirDeck.ORIGIN;
        double cos = Math.cos(Math.toRadians(yaw)), sin = Math.sin(Math.toRadians(yaw));
        x = (hover == null ? Mth.lerp((double) partial, ship.xOld, ship.getX()) : hover.x) + (movingSpace ? cos * origin.x() - sin * origin.z() : 0);
        y = (hover == null ? Mth.lerp((double) partial, ship.yOld, ship.getY()) : hover.y) + (movingSpace ? origin.y() : 0);
        z = (hover == null ? Mth.lerp((double) partial, ship.zOld, ship.getZ()) : hover.z) + (movingSpace ? sin * origin.x() + cos * origin.z() : 0);
        if (movingSpace) yaw += 90;
        c = Math.cos(Math.toRadians(yaw));
        s = Math.sin(Math.toRadians(yaw));
        eyeX = (float) ((camera.x - x) * c + (camera.z - z) * s);
        eyeY = (float) (camera.y - y);
        eyeZ = (float) ((camera.z - z) * c - (camera.x - x) * s);
        useCover = COVER && !shadow && (Math.abs(eyeX) > 15 || Math.abs(eyeY) > 16 || Math.abs(eyeZ) > 60);
        sight = new HullSight(eyeX, eyeY, eyeZ);
        compass = Math.floorMod(Math.round(yaw + 180), 360);
        double dx = ship.getX() - ship.xOld, dy = ship.getY() - ship.yOld, dz = ship.getZ() - ship.zOld;
        var trip = ship instanceof ShipEntity legacy ? legacy.cruiseStatus() : null;
        speed = trip == null ? (int) Math.round(Math.sqrt(dx*dx + dy*dy + dz*dz) * 20)
                : trip.ticks() > 0 ? trip.speed() : 0;
        room = compartment(eyeX, eyeY, eyeZ);
        cycleTick = FROZEN_TICK != null ? Math.floorMod(FROZEN_TICK, HullMotion.PERIOD)
                : Math.floorMod(ship.level().getGameTime(), HullMotion.PERIOD) + partial;
    }

    // The inset excludes boundary cameras. At windows it is safer to draw both sides.
    static int compartment(float x, float y, float z) {
        if (Math.abs(x) < 3.49 && y > 8.5 && y < 11.48 && z > -16.93 && z < -10) return 1;
        if (Math.abs(x) < 4.47 && y > 1.5 && y < 4.72 && z > -33.96 && z < 11.95) return 2;
        if (Math.abs(x) < 4.47 && y > -3.5 && y < .54 && z > -35.95 && z < 13.95) return 3;
        if (Math.abs(x) < 2.96 && y > -10.5 && y < -7.32 && z > -26.96 && z < -15.04) return 4;
        return 0;
    }

    private boolean visible(HullMesh.Batch b) {
        // Shadow maps must not use the player's room, eye, frustum, masks or distance tiers.
        if (shadow || REFERENCE) return true;
        if (!sight.visible(b, room)) return false;
        if (!KEEP_TRIM && b.tier() != 0 && b.distanceSquared(eyeX, eyeY, eyeZ) > (b.tier() == 2 ? 56*56 : 110*110)) {
            return false;
        }
        if (sight.hidden(b)) return false;
        return inFrustum((b.minX() + b.maxX()) * .5, (b.minZ() + b.maxZ()) * .5,
                (b.maxX() - b.minX()) * .5, (b.maxZ() - b.minZ()) * .5, b.minY(), b.maxY());
    }

    private boolean inFrustum(double dx, double dz, double rx, double rz, double low, double high) {
        if (frustum == null) return true;
        double cx = x + dx * c - dz * s, cz = z + dz * c + dx * s;
        double hx = rx * Math.abs(c) + rz * Math.abs(s) + .16;
        double hz = rz * Math.abs(c) + rx * Math.abs(s) + .16;
        return frustum.isVisible(new AABB(cx - hx, y + low - .16, cz - hz,
                cx + hx, y + high + .16, cz + hz));
    }

    boolean decorationVisible(int cellX, double bottom, int cellZ, int covered) {
        return shadow || REFERENCE || (DecorFaces.visible(covered, eyeX - cellX, eyeY - bottom - .5, eyeZ - cellZ - .5)
                && sight.decoration(room, cellX, (float) bottom, cellZ)
                && inFrustum(cellX, cellZ + .5, .5, .5, bottom, bottom + 1));
    }

    boolean shadow() { return shadow; }

    static int cabinLight(int light) {
        return LightTexture.pack(Math.max(13, LightTexture.block(light)), 0);
    }

    /** Channels 1..3 are compass digits, 4..6 speed. Glyph 10 signals overflow. */
    static int digit(int channel, int compass, int speed) {
        int value = channel <= 3 ? compass : speed;
        if (value > 999) return 10;
        return switch (channel) {
            case 1, 4 -> value / 100;
            case 2, 5 -> value / 10 % 10;
            case 3, 6 -> value % 10;
            default -> throw new IllegalArgumentException("Invalid gauge channel");
        };
    }

    void draw(List<HullMesh.Batch> groups, PoseStack.Pose pose, VertexConsumer out, int light) {
        if (MEASURE) submitted = 0;
        for (int i = 0; i < groups.size(); i++) {
            var b = groups.get(i);
            if (visible(b)) drawBatch(b, pose, out, light);
        }
        if (MEASURE && observer != null)
            observer.accept(shadow, room, submitted, groups.stream().mapToInt(HullMesh.Batch::size).sum());
    }

    private void drawBatch(HullMesh.Batch b, PoseStack.Pose pose, VertexConsumer out, int light) {
        var m = pose.pose();
        var normal = pose.normal();
        float localX = eyeX, localZ = eyeZ;
        HullMotion motion = b.motion();
        if (motion != null) {
            float angle = motion.angle(cycleTick);
            float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
            float pivot = motion.pivot;
            localX = eyeX * cos - (eyeZ - pivot) * sin;
            localZ = eyeX * sin + (eyeZ - pivot) * cos + pivot;
            // All moving primitives are emissive with an upward light normal.
            // One transform per visible group, never one per vertex.
            m = new Matrix4f(m).translate(0, 0, pivot).rotateY(angle).translate(0, 0, -pivot);
        }
        long[] masks = b.coverage();
        int sector = useCover && masks != null ? HullCover.sector(b, eyeX, eyeY, eyeZ) : -1;
        long bit = 1L << (sector & 63);
        int offset = (sector >> 6) * b.size();
        float[] v = b.vertices();
        float[] p = b.planes();
        int[] colors = b.colors();
        boolean interior = b.deck() != 0;
        // Keep the artificial cabin lighting on irrespective of the local sky light.
        if (interior) light = cabinLight(light);
        for (int i = 0, k = 0; i < b.size(); i++, k += 4) {
            if (sector >= 0 && (masks[offset + i] & bit) != 0) continue;
            float a = p[k], e = p[k + 1], f = p[k + 2];
            if (!shadow && localX * a + eyeY * e + localZ * f < p[k + 3]) continue;
            if (MEASURE) submitted++;
            boolean glow = b.lit(i);
            int channel = b.channel(i);
            float shift = channel == 0 ? 0 : digit(channel, compass, speed) * (8f / 1024f);
            int luminosity = glow ? LightTexture.FULL_BRIGHT : light;
            // The ceiling panels supply diffuse fill inside a sealed room.
            if (glow) {
                a = f = 0;
                e = 1;
            } else if (interior) {
                a *= .6f;
                e = .77f + .23f * e;
                f *= .6f;
            }
            float nx = normal.m00() * a + normal.m10() * e + normal.m20() * f;
            float ny = normal.m01() * a + normal.m11() * e + normal.m21() * f;
            float nz = normal.m02() * a + normal.m12() * e + normal.m22() * f;
            for (int j = 0, pos = i * 20; j < 4; j++, pos += 5) {
                float vx = v[pos], vy = v[pos + 1], vz = v[pos + 2];
                float px = m.m00() * vx + m.m10() * vy + m.m20() * vz + m.m30();
                float py = m.m01() * vx + m.m11() * vy + m.m21() * vz + m.m31();
                float pz = m.m02() * vx + m.m12() * vy + m.m22() * vz + m.m32();
                out.addVertex(px, py, pz, colors[k + j], v[pos + 3] + shift, v[pos + 4],
                        OverlayTexture.NO_OVERLAY, luminosity, nx, ny, nz);
            }
        }
    }
}
