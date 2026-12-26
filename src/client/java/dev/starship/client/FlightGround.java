package dev.starship.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.GroundPacket;
import dev.starship.cabin.NavMode;
import dev.starship.cabin.ShipDescent;
import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.GungnirSpec;
import dev.starship.core.geometry.Pose;
import dev.starship.cruise.CruiseCourse;
import dev.starship.cruise.SurfaceTile;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;

/** One view for the local crew member. Sample positions are world-fixed and the
 * camera displacement comes exclusively from successive server flight positions.
 * No mutation of the camera, chunk cache, fog, shadow pass or shader uniforms. */
final class FlightGround {
    // The vertices are compressed toward the camera to fit the vanilla fog
    // range. A lit entity shader would receive a huge near-field hull shadow
    // at these false depths. Use vanilla's unlit shader with ordinary depth
    // writes and no additive blend. The ship still casts its own real shadows.
    private static final RenderType LAND = terrain(false), HORIZON = terrain(true);

    private static RenderType terrain(boolean fade) {
        var state = RenderType.CompositeState.builder()
                .setShaderState(RenderStateShard.RENDERTYPE_EYES_SHADER)
                .setTextureState(new RenderStateShard.TextureStateShard(CabinShell.WHITE, false, false));
        if (fade) state.setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY);
        return RenderType.create(fade ? "starship_horizon" : "starship_ground", DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.QUADS, 262144, false, fade, state.createCompositeState(false));
    }

    private static final int HALF = FlightGrid.HALF;
    private static final int SIDE = HALF * 2 + 1;
    private static final int COUNT = SIDE * SIDE;
    private static final Long2ObjectOpenHashMap<SurfaceTile> tiles = new Long2ObjectOpenHashMap<>();
    private static final Long2ObjectOpenHashMap<SurfaceTile> far = new Long2ObjectOpenHashMap<>();
    private static final int[] AXIS = new int[SIDE];
    static {
        for (int i = 0; i < SIDE; i++) AXIS[i] = FlightGrid.offset(i - HALF);
    }
    // The CPU fallback needs seven full grids only when its shader is unavailable.
    private static float[] vx, vy, vz, slopes;
    private static int[] color, baseColor, heights;
    private static int gridX, gridZ;
    private static boolean dirty = true;
    private static CabinEntity owner;
    private static int leg, cx, cz;
    private static Pose last, now;
    private static boolean visible, attempted, descent;
    private static float blend = 1, previousBlend = 1;
    private static final FlightMotion motion = new FlightMotion();
    private static boolean airborne;
    private static DhSurface dh;
    private static int dhColumns, localColumns, rendered;
    static int dhColumns() { return dhColumns; }
    static int localColumns() { return localColumns; }
    static int frames() { return rendered; }
    static int tileCount() { return tiles.size() + far.size(); }
    static FlightMotion motion() { return motion; }

    static void release(net.minecraft.world.level.LevelAccessor level) {
        if (owner != null && owner.level() != level) return;
        if (dh != null) dh.close();
        dh = null;
        owner = null;
        last = now = null;
        visible = descent = attempted = airborne = false;
        tiles.clear();
        far.clear();
        motion.reset();
        FlightBackdrop.close();
        vx = vy = vz = slopes = null;
        color = baseColor = heights = null;
    }

    static float power(CabinEntity ship, float partial) {
        return ship != null && ship == owner && !descent ? motion.power(partial) : 0;
    }

    static float bank(CabinEntity ship, float partial) {
        return ship != null && ship == owner && !descent ? motion.bank(partial) : 0;
    }

    static float progress(CabinEntity ship, float partial) {
        return ship == owner && ship.leg() == leg && !descent ? motion.progress(partial) : -1;
    }

    static void tick(Minecraft mc, CabinEntity ship) {
        previousBlend = blend;
        // A high exit can put the old anchor thousands of metres behind the
        // player. Hold this one local map while the destination starts rendering.
        if (ship == null && visible && owner != null && now != null && mc.player != null
                && owner.level() == mc.level && ShipDescent.recent(mc.player, owner.getUUID(), 480)
                && !mc.player.isInWaterOrBubble() && !mc.player.getAbilities().flying
                && (!mc.player.onGround() || ShipDescent.recent(mc.player, owner.getUUID(), 8))) {
            if (Math.abs(mc.player.getX() - now.x()) > 512 || Math.abs(mc.player.getZ() - now.z()) > 512) {
                if (ShipDescent.recent(mc.player, owner.getUUID(), 8)) return;
                blend = 0;
            }
            descent = true;
            if (dh != null) dh.close();
            dh = null;
            var feet = mc.player.blockPosition();
            var chunk = mc.level.getChunkSource().getChunkNow(feet.getX() >> 4, feet.getZ() >> 4);
            if (chunk != null) {
                int surface = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,
                        feet.getX() & 15, feet.getZ() & 15);
                // Start the handoff over the landing column. Finish with the
                // outer ring, which is usually the last part to be meshed.
                int near = Math.clamp(mc.options.getEffectiveRenderDistance() * 9, 48, 110);
                float desired = Math.clamp((feet.getY() - surface - 16f) / (near - 16f), 0, 1);
                desired += .32f * desired * (1 - desired);
                blend = Math.min(blend, Math.max(blend - .095f, desired));
            }
            if (blend > 0) return;
        }
        descent = false;
        blend = 1;
        if (owner != ship || ship != null && ship.leg() != leg && ship.navigation() != NavMode.MANUAL) {
            // Preserve a completed local survey when R immediately starts a second leg.
            if (owner != ship || !visible || ship == null || ship.navigation().jump()) {
                airborne = false;
                motion.reset();
                FlightBackdrop.invalidate();
                tiles.clear();
                dirty = true;
                far.clear();
                visible = false;
            }
            if (dh != null) dh.close();
            dh = null;
            attempted = false;
            dhColumns = localColumns = rendered = 0;
            owner = ship;
            last = now = null;
            motion.remaining(-1);
            leg = ship == null ? 0 : ship.leg();
        }
        if (ship == null) return;
        GroundPacket packet;
        while ((packet = ship.pollSurface()) != null) {
            if (packet.leg() != leg) continue;
            var t = packet.tile();
            if (t.distant()) {
                far.put(t.key(), t);
                invalidate(t);
                continue;
            }
            // An integrated client can see the very packet instance still being
            // encoded for a remote crewmate. Keep client refinements private.
            t = new SurfaceTile(t.x(), t.z(), t.samples().clone());
            tiles.put(t.key(), t);
            invalidate(t);
            if (!attempted) {
                attempted = true;
                dh = DhSurface.open(mc.level);
            }
            if (dh != null) dh.request(t.x(), t.z());
            merge(mc, t, null);
        }
        if (dh != null) {
            if (ship.navigation() == NavMode.MANUAL) {
                dh.close();
                dh = null;
            } else for (int i = 0; i < 12; i++) {
                var detail = dh.poll();
                if (detail == null) break;
                var t = tiles.get(detail.key());
                if (t != null) { merge(mc, t, detail); invalidate(t); }
            }
        }
        var at = ship.navigationPose();
        var mode = ship.navigation();
        if (mode == NavMode.MANUAL) {
            var spec = ship.plan() == CabinPlan.DAYLIGHT ? DaylightSpec.INSTANCE : GungnirSpec.INSTANCE;
            motion.observe(at, ship.bow(), spec.limits());
        } else motion.clearManual();
        motion.remaining(mode.cruise() ? ship.navigationRange() : -1);
        boolean flying = mode.overflight();
        // Navigation also transmits actual speed while slowing for terrain or a stop.
        double speed = mode.cruise() ? ship.navigationValue() * .005 : 0;
        float turn = mode == NavMode.TURN ? Mth.wrapDegrees(ship.heading() - ship.yRotO) : 0;
        if (tiles.isEmpty()) {
            motion.step(at.x(), at.z(), speed, false, 0, turn);
            return;
        }
        last = now == null || Math.hypot(at.x() - now.x(), at.z() - now.z()) > 128 ? at : now;
        now = at;
        int x = SurfaceTile.index(at.x()), z = SurfaceTile.index(at.z());
        if (x != cx || z != cz) {
            cx = x;
            cz = z;
            trim(tiles, x, z);
            trim(far, Math.floorDiv(x, SurfaceTile.FAR), Math.floorDiv(z, SurfaceTile.FAR));
        }
        double height = at.y() - ship.cruiseAltitude();
        if (flying || (mode == NavMode.CLIMB || mode == NavMode.TURN) && height >= -62) {
            if (!airborne) airborne = horizon(x, z) && covered(x, z, 4);
        } else if (mode.jump() || height < -68 || !covered(x, z, 2)) airborne = false;
        float target = airborne ? Math.clamp((float)(height + 62) / 48, 0, 1) : 0;
        motion.step(at.x(), at.z(), speed, flying, target, turn);
        visible = !mode.jump() && (airborne || motion.coverage(0) > 0);
    }

    /** Current full chunks win over persistent DH data. Both win over the
     * generator approximation. All writes to the draw grid occur on this thread. */
    private static void merge(Minecraft mc, SurfaceTile t, SurfaceTile detail) {
        for (int i = 0; i < SurfaceTile.AREA; i++) {
            int x = t.x() * SurfaceTile.SIZE + i % SurfaceTile.N * SurfaceTile.STEP;
            int z = t.z() * SurfaceTile.SIZE + i / SurfaceTile.N * SurfaceTile.STEP;
            var chunk = mc.level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk != null) {
                if (detail != null) continue;
                int y = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
                if (y < mc.level.getMinBuildHeight()) continue;
                var block = chunk.getBlockState(new net.minecraft.core.BlockPos(x, y, z));
                var biome = chunk.getNoiseBiome(x >> 2, y >> 2, z >> 2).value();
                int sample = DhSurface.material(block, biome, x, y + 1, z);
                if (sample != 0) {
                    t.samples()[i] = sample;
                    localColumns++;
                }
            } else if (detail != null && detail.samples()[i] != 0) {
                t.samples()[i] = detail.samples()[i];
                dhColumns++;
            }
        }
    }

    private static void invalidate(SurfaceTile t) {
        FlightBackdrop.invalidate(t);
        int span = t.distant() ? SurfaceTile.SIZE * SurfaceTile.FAR : SurfaceTile.SIZE;
        int radius = t.distant() ? 1952 : 544;
        if (Math.abs(t.x() * span + span / 2 - gridX) <= radius + span / 2
                && Math.abs(t.z() * span + span / 2 - gridZ) <= radius + span / 2) dirty = true;
    }

    private static void trim(Long2ObjectOpenHashMap<SurfaceTile> grid, int x, int z) {
        grid.values().removeIf(t -> Math.abs(t.x() - x) > SurfaceTile.RETAIN || Math.abs(t.z() - z) > SurfaceTile.RETAIN);
    }

    private static boolean horizon(int x, int z) {
        return covered(far, Math.floorDiv(x, SurfaceTile.FAR), Math.floorDiv(z, SurfaceTile.FAR), 5);
    }

    private static boolean covered(int x, int z, int radius) { return covered(tiles, x, z, radius); }

    private static boolean covered(Long2ObjectOpenHashMap<SurfaceTile> grid, int x, int z, int radius) {
        for (int dx = -radius; dx <= radius; dx++)
            for (int dz = -radius; dz <= radius; dz++)
                if (dx*dx + dz*dz <= radius*radius && !grid.containsKey(SurfaceTile.key(x + dx, z + dz))) return false;
        return true;
    }

    /** A missing ordinary chunk no longer limits the flight. Check the ground
     * under the crew and one and two seconds ahead on the actual route. */
    static int limit(CabinEntity ship) {
        if (!airborne || ship != owner || !horizon(cx, cz) || !covered(cx, cz, 4)) return 0;
        double angle = Math.toRadians(ship.bow());
        for (int seconds = 1; seconds <= 2; seconds++) {
            int d = CruiseCourse.HIGH * seconds;
            if (ship.navigationRange() >= 0) d = Math.min(d, ship.navigationRange());
            int x = SurfaceTile.index(now.x() - Math.sin(angle) * d);
            int z = SurfaceTile.index(now.z() + Math.cos(angle) * d);
            if (!covered(x, z, 3)) return seconds == 1 ? 64 : 128;
        }
        return CruiseCourse.HIGH;
    }

    private static int sample(Long2ObjectOpenHashMap<SurfaceTile> grid, int x, int z) {
        var t = grid.get(SurfaceTile.key(Math.floorDiv(x, SurfaceTile.N), Math.floorDiv(z, SurfaceTile.N)));
        return t == null ? SurfaceTile.EMPTY : t.samples()[Math.floorMod(x, SurfaceTile.N)
                + Math.floorMod(z, SurfaceTile.N) * SurfaceTile.N];
    }

    private static int relief(int x, int z, double radius) {
        if (radius < 512) {
            int data = sample(tiles, x >> 3, z >> 3);
            if (data != 0) return data;
        }
        int sx = x >> 5, sz = z >> 5;
        int a = sample(far, sx, sz);
        if (a == 0 || ((x | z) & 31) == 0) return a;
        int b = sample(far, sx + 1, sz), c = sample(far, sx, sz + 1), d = sample(far, sx + 1, sz + 1);
        if (b == 0 || c == 0 || d == 0) return a;
        double u = (x & 31) / 32.0, v = (z & 31) / 32.0;
        int h = (int)Math.round(Mth.lerp2(u, v, SurfaceTile.y(a), SurfaceTile.y(b), SurfaceTile.y(c), SurfaceTile.y(d)));
        return SurfaceTile.pack(h, SurfaceTile.color(v < .5 ? u < .5 ? a : b : u < .5 ? c : d));
    }

    // Heights, colours and normals are independent of the player's look direction.
    // Re-sample at cell crossings or when a new tile contributes to this grid.
    private static void rebuild(int x, int z) {
        if (vx == null) {
            vx = new float[COUNT]; vy = new float[COUNT]; vz = new float[COUNT]; slopes = new float[COUNT];
            color = new int[COUNT]; baseColor = new int[COUNT]; heights = new int[COUNT];
            dirty = true;
        }
        if (!dirty && gridX == x && gridZ == z) return;
        gridX = x;
        gridZ = z;
        dirty = false;
        for (int j = 0, k = 0; j < SIDE; j++) for (int i = 0; i < SIDE; i++, k++) {
            int sx = x + AXIS[i], sz = z + AXIS[j];
            double r = Math.sqrt(AXIS[i] * AXIS[i] + AXIS[j] * AXIS[j]);
            int data = r > 1936 ? 0 : relief(sx, sz, r);
            if (data == SurfaceTile.EMPTY) {
                heights[k] = Integer.MIN_VALUE;
                continue;
            }
            int h = SurfaceTile.y(data);
            heights[k] = h;
            baseColor[k] = SurfaceTile.color(data);
            int step = r < 500 ? 8 : 32;
            int west = relief(sx - step, sz, r), north = relief(sx, sz - step, r);
            int slope = west == 0 || north == 0 ? 0 : SurfaceTile.y(west) + SurfaceTile.y(north) - 2 * h;
            slopes[k] = Math.clamp(.92f + slope * .23f / step, .54f, 1.12f);
        }
    }

    static void render(CabinEntity ship, float partial, PoseStack stack, MultiBufferSource source) {
        if (FlightBackdrop.available() || !visible || descent || ship != owner || now == null || ShadowPass.active()) return;
        if (CabinClient.active() == ship) landscape(ship, partial, stack, source);
    }

    static void falling(net.neoforged.neoforge.client.event.RenderLevelStageEvent event) {
        if (!visible || event.getStage() != net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_ENTITIES
                || ShadowPass.active()) return;
        var mc = Minecraft.getInstance();
        if (owner == null || owner.level() != mc.level || mc.player == null || mc.getCameraEntity() != mc.player
                || CabinClient.active() != null || now == null) return;
        // Packets can arrive between the last tick and this frame.
        if (!descent) {
            if (!ShipDescent.recent(mc.player, owner.getUUID(), 8)
                    || Math.abs(mc.player.getX() - now.x()) > 512 || Math.abs(mc.player.getZ() - now.z()) > 512) return;
            descent = true;
        }
        var buffers = mc.renderBuffers().bufferSource();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var hover = ShipDescent.hovering(mc.player, owner.getUUID());
        if (hover != null && mc.player.distanceToSqr(hover) < 192 * 192) {
            var real = mc.level.getEntity(owner.getId());
            if ((real == null || real.distanceToSqr(hover) > 192 * 192)
                    && mc.getEntityRenderDispatcher().getRenderer(owner) instanceof CabinRenderer renderer)
                renderer.hovering(owner, hover, partial, event.getPoseStack(), buffers);
        }
        if (FlightBackdrop.available()) return;
        landscape(owner, partial, event.getPoseStack(), buffers);
        buffers.endBatch(LAND);
        buffers.endBatch(HORIZON);
    }

    static void afterWorld(net.neoforged.neoforge.client.event.RenderLevelStageEvent event) {
        if (owner == null || event.getStage() != net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_LEVEL
                || ShadowPass.active()) return;
        var mc = Minecraft.getInstance();
        if (owner.level() != mc.level || mc.player == null || mc.getCameraEntity() != mc.player) return;
        if (descent ? CabinClient.active() != null : CabinClient.active() != owner) return;
        float f = event.getCamera().getPartialTickTime();
        if (visible && now != null && FlightBackdrop.available()) surface(event, f);
        if (!descent) FlightWake.draw(event, owner, f, power(owner, f));
    }

    private static void surface(net.neoforged.neoforge.client.event.RenderLevelStageEvent event, float f) {
        var camera = event.getCamera().getPosition();
        var hull = descent ? now : CabinClient.renderPose(owner, f);
        double ox = descent ? 0 : camera.x - hull.x();
        double oz = descent ? 0 : camera.z - hull.z();
        boolean virtual = !descent && owner.navigation().overflight();
        double x = virtual ? motion.x(f) + ox : camera.x + (descent ? 0 : motion.residualX(f));
        double z = virtual ? motion.z(f) + oz : camera.z + (descent ? 0 : motion.residualZ(f));
        float alpha = motion.coverage(f);
        if (alpha <= 0) return;
        FlightBackdrop.draw(event, owner, f, hull, x, z, ox, oz, alpha,
                descent ? Mth.lerp(f, previousBlend, blend) : -1, tiles, far);
        rendered++;
    }

    private static void landscape(CabinEntity ship, float partial, PoseStack stack, MultiBufferSource source) {
        var mc = Minecraft.getInstance();
        if (mc.getCameraEntity() != mc.player) return;
        var eye = mc.gameRenderer.getMainCamera();
        var camera = eye.getPosition();
        var hull = descent ? now : CabinClient.renderPose(ship, partial);
        double ox = descent ? 0 : camera.x - hull.x();
        double oy = descent ? 0 : camera.y - hull.y();
        double oz = descent ? 0 : camera.z - hull.z();
        double x = descent ? camera.x : Mth.lerp(partial, last.x(), now.x()) + ox;
        double z = descent ? camera.z : Mth.lerp(partial, last.z(), now.z()) + oz;
        double y = camera.y;
        int x0 = Mth.floor(x) & ~31, z0 = Mth.floor(z) & ~31;
        rebuild(x0, z0);
        var sky = mc.level.getSkyColor(camera, partial);
        float reach = Math.clamp(mc.options.getEffectiveRenderDistance() * 11, 58, 152);
        var shade = new FlightShade(ship.plan().roof(), hull.yaw(), mc.level.getSunAngle(partial),
                mc.level.getSkyDarken(partial), mc.level.getRainLevel(partial), ShadowPass.shaders());
        var look = eye.getLookVector();
        var left = eye.getLeftVector();
        var up = eye.getUpVector();
        var projection = com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix();
        float tanX = Math.abs(1 / projection.m00()), tanY = Math.abs(1 / projection.m11());
        int skyColor = (int)(sky.x * 255) << 16 | (int)(sky.y * 255) << 8 | (int)(sky.z * 255);
        for (int j = 0, k = 0; j < SIDE; j++) for (int i = 0; i < SIDE; i++, k++) {
            int sx = x0 + AXIS[i], sz = z0 + AXIS[j];
            double dx = sx - x, dz = sz - z;
            double radius = Math.sqrt(dx * dx + dz * dz);
            color[k] = 0;
            if (radius > 1888 || heights[k] == Integer.MIN_VALUE) continue;
            float haze = (float)Math.clamp((radius - 180) / 1450, 0, 1);
            double dy = (heights[k] - y) * Math.clamp((1824 - radius) / 460, 0, 1);
            double forward = dx * look.x() + dy * look.y() + dz * look.z();
            if (forward < -96 || Math.abs(dx * left.x() + dy * left.y() + dz * left.z()) > (forward + 128) * tanX + 96
                    || Math.abs(dx * up.x() + dy * up.y() + dz * up.z()) > (forward + 128) * tanY + 96) continue;
            // Project short of vanilla fog, preserving directions and depth order.
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double scale = Math.min(1, reach * (.86 / distance + .14 / 2000));
            vx[k] = (float)(ox + dx * scale);
            vy[k] = (float)(oy + dy * scale);
            vz[k] = (float)(oz + dz * scale);
            int alpha = Math.clamp((int)((1810 - radius) * .46), 1, 255);
            if (descent) alpha = Math.max(1, (int)(alpha * FlightShade.coverage(blend, radius, -dy)));
            float light = descent ? 1 : shade.light(dx + ox, dz + oz, hull.y() - heights[k]);
            color[k] = alpha << 24 | shade.colour(baseColor[k], slopes[k] * light, skyColor,
                    haze * haze * (3 - 2 * haze));
        }
        rendered++;
        draw(source.getBuffer(LAND), stack.last(), false);
        draw(source.getBuffer(HORIZON), stack.last(), true);
    }

    private static void draw(VertexConsumer out, PoseStack.Pose pose, boolean fade) {
        for (int j = 0; j < SIDE - 1; j++) for (int i = 0; i < SIDE - 1; i++) {
            int k = i + j * SIDE;
            if (color[k] == 0 || color[k+1] == 0 || color[k+SIDE] == 0 || color[k+SIDE+1] == 0) continue;
            boolean distant = (color[k] & color[k+1] & color[k+SIDE] & color[k+SIDE+1]) >>> 24 != 255;
            if (distant != fade) continue;
            vertex(out, pose, k, color[k]);
            vertex(out, pose, k + SIDE, color[k+SIDE]);
            vertex(out, pose, k + SIDE + 1, color[k+SIDE+1]);
            vertex(out, pose, k + 1, color[k+1]);
        }
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, int k, int rgb) {
        out.addVertex(pose, vx[k], vy[k], vz[k]).setColor(rgb).setUv(.5f, .5f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.pack(0, 15)).setNormal(pose, 0, 1, 0);
    }
    private FlightGround() {}
}
