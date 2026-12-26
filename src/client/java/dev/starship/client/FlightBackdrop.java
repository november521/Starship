package dev.starship.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.core.geometry.Pose;
import dev.starship.cruise.SurfaceTile;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.opengl.GL11;

import static dev.starship.client.FlightGrid.*;

/** One mesh for the entire flight. The two real survey resolutions share edges.
 * Depth testing uses the completed world's buffer, after shader-pack lighting but
 * before vanilla clears depth for the hand. The hull remains in the normal pipeline. */
final class FlightBackdrop {
    private static final ResourceLocation FIELDS = ResourceLocation.fromNamespaceAndPath(Starship.ID, "textures/flight/fields.png");
    private static final int MASK = 128;
    private static ShaderInstance shader;
    private static VertexBuffer mesh;
    private static DynamicTexture map, silhouette;
    private static CabinPlan shape;
    private static final Window fine = new Window(), coarse = new Window();
    private static int uploads;

    static int uploads() { return uploads; }
    static void invalidate() { fine.reset(); coarse.reset(); }
    static void invalidate(SurfaceTile tile) {
        (tile.distant() ? coarse : fine).changed(tile.x(), tile.z());
    }
    static boolean available() { return shader != null; }

    static void register(RegisterShadersEvent event) {
        try {
            var id = ResourceLocation.fromNamespaceAndPath(Starship.ID, "flight_surface");
            event.registerShader(new ShaderInstance(event.getResourceProvider(), id, DefaultVertexFormat.POSITION),
                    loaded -> shader = loaded);
        } catch (IOException e) {
            shader = null;
            LogUtils.getLogger().warn("Flight shader unavailable, using basic terrain", e);
        }
    }

    static void close() {
        if (mesh != null) mesh.close();
        if (map != null) map.close();
        if (silhouette != null) silhouette.close();
        shape = null;
        mesh = null;
        map = silhouette = null;
        invalidate();
        uploads = 0;
    }

    private static void vertex(BufferBuilder builder, int i, int j) {
        builder.addVertex(offset(i), 0, offset(j));
    }

    // Two repeated vertices bridge consecutive rows without a diagonal.
    private static VertexBuffer createGrid() {
        var grid = new VertexBuffer(VertexBuffer.Usage.STATIC);
        try (var scratch = new ByteBufferBuilder(1 << 20)) {
            var data = new BufferBuilder(scratch, VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION);
            for (int j = -HALF; j < HALF; j++) {
                if (j != -HALF) vertex(data, -HALF, j);
                for (int i = -HALF; i <= HALF; i++) {
                    vertex(data, i, j);
                    vertex(data, i, j + 1);
                }
                if (j != HALF - 1) vertex(data, HALF, j + 1);
            }
            grid.bind();
            grid.upload(data.buildOrThrow());
        } finally {
            VertexBuffer.unbind();
        }
        return grid;
    }

    private static void copy(Long2ObjectOpenHashMap<SurfaceTile> data, Window window, int dx) {
        if (!window.dirty()) return;
        var pixels = map.getPixels();
        for (int j = window.top; j < window.bottom; j++) for (int i = window.left; i < window.right; i++) {
            var tile = data.get(SurfaceTile.key(i + window.x, j + window.z));
            int[] a = tile == null ? null : tile.samples();
            for (int n = 0; n < SurfaceTile.AREA; n++) {
                pixels.setPixelRGBA(dx + i * SurfaceTile.N + n % SurfaceTile.N,
                        j * SurfaceTile.N + n / SurfaceTile.N, a == null ? 0 : a[n]);
            }
        }
        int x = dx + window.left * SurfaceTile.N, y = window.top * SurfaceTile.N;
        pixels.upload(0, x, y, x, y, (window.right - window.left) * SurfaceTile.N,
                (window.bottom - window.top) * SurfaceTile.N, false, false);
        window.clean();
        uploads++;
    }

    // Use the same footprint as rain interception. One texel is 1.5 metres.
    private static void shadow(CabinPlan plan) {
        if (silhouette == null) silhouette = new DynamicTexture(MASK, MASK, false);
        var pixels = silhouette.getPixels();
        var roof = plan.roof();
        for (int z = 0; z < MASK; z++) for (int x = 0; x < MASK; x++) {
            int coverage = 0;
            for (int j = 0; j < 3; j++) for (int i = 0; i < 3; i++) {
                if (roof.height((x - MASK / 2) * 1.5 + i * .5 + .25,
                        (z - MASK / 2) * 1.5 + j * .5 + .25) > Double.NEGATIVE_INFINITY) coverage++;
            }
            pixels.setPixelRGBA(x, z, (coverage * 255 / 9) * 0x01010101);
        }
        silhouette.upload();
        silhouette.setFilter(true, false);
        shape = plan;
    }

    static void draw(RenderLevelStageEvent event, CabinEntity ship, float partial, Pose hull, double x, double z,
                     double ox, double oz, float fade, float release,
                     Long2ObjectOpenHashMap<SurfaceTile> near, Long2ObjectOpenHashMap<SurfaceTile> far) {
        if (fade <= 0) return;
        var mc = Minecraft.getInstance();
        var eye = event.getCamera().getPosition();
        int ax = origin(x, 1), az = origin(z, 1);
        int bx = origin(x, SurfaceTile.FAR), bz = origin(z, SurfaceTile.FAR);
        if (mesh == null) mesh = createGrid();
        if (shape != ship.plan()) shadow(ship.plan());
        if (map == null) map = new DynamicTexture(2 * WIDTH, WIDTH, false);
        fine.move(ax, az);
        coarse.move(bx, bz);
        if (fine.dirty() || coarse.dirty()) {
            map.bind();
            try {
                copy(near, fine, 0);
                copy(far, coarse, WIDTH);
            } finally {
                // NativeImage partial uploads retain their crop. Don't pass
                // those offsets to a subsequent shader pack or DH texture.
                GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
                GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
                GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
            }
        }

        int gx = centre(x), gz = centre(z);
        var sky = mc.level.getSkyColor(eye, partial);
        float sun = mc.level.getSunAngle(partial);
        float rain = mc.level.getRainLevel(partial);
        double angle = Math.toRadians(hull.yaw());
        var program = shader;
        // Large coordinates never reach single-precision shader arithmetic.
        program.safeGetUniform("Origin").set((float)(gx - x), (float)(gz - z), (float)eye.y, fade);
        program.safeGetUniform("Survey").set((float)(gx - ax * SurfaceTile.SIZE), (float)(gz - az * SurfaceTile.SIZE),
                (float)(gx - bx * SurfaceTile.SIZE * SurfaceTile.FAR), (float)(gz - bz * SurfaceTile.SIZE * SurfaceTile.FAR));
        program.safeGetUniform("Weather").set(phase(x), phase(z), (mc.level.getGameTime() % 81920L + partial) * .05f, rain);
        program.safeGetUniform("Solar").set((float)-Math.sin(sun), (float)Math.cos(sun),
                mc.level.getSkyDarken(partial), ShadowPass.shaders() ? 1f : 0f);
        program.safeGetUniform("Horizon").set((float)sky.x, (float)sky.y, (float)sky.z, release);
        program.safeGetUniform("Hull").set((float)ox, (float)oz, (float)Math.cos(angle), (float)Math.sin(angle));
        // Supported noise presets share sea level 63. Flat worlds have no generated ocean.
        program.safeGetUniform("Flight").set((float)hull.y(), 63f,
                Math.max(38f, mc.gameRenderer.getDepthFar() * .88f), release < 0 ? 1f : 0f);
        program.setSampler("Terrain", map);
        program.setSampler("Fields", mc.getTextureManager().getTexture(FIELDS));
        program.setSampler("Silhouette", silhouette);

        RenderSystem.enableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        mesh.bind();
        try {
            mesh.drawWithShader(event.getModelViewMatrix(), event.getProjectionMatrix(), program);
        } finally {
            VertexBuffer.unbind();
            RenderSystem.disableBlend();
        }
    }

    private FlightBackdrop() {}
}
