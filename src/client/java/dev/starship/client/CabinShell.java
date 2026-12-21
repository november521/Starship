package dev.starship.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.starship.cabin.CabinPlan;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

/** Immutable panels shared by every craft of the same size, outside the editable grid. */
final class CabinShell {
    static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final int PEARL = 0xffe5eff6, TRIM = 0xff253748, LIGHT = 0xff94f5ff, GLASS = 0x245dcde6;
    private record Panel(ModelPart.Cube cube, int color) {}
    // Shared across hulls, with no world references. Freed on resource reload and world unload.
    private static final EnumMap<CabinPlan, VertexBuffer[]> MODELS = new EnumMap<>(CabinPlan.class);
    private final MeshDraw renderer = new MeshDraw();
    private final CabinPlan plan;
    private final List<Panel> shell = new ArrayList<>(), windows = new ArrayList<>();

    CabinShell(CabinPlan plan) {
        this.plan = plan;
        if (plan == CabinPlan.HANGAR || plan == CabinPlan.OPEN_HANGAR) hangar();
        else cabin();
        if (plan.opening != null) controls();
    }

    private void hangar() {
        box(TRIM, -15.94, -.46, -32.4, 15.94, -.045, 32.4);
        box(PEARL, -15.91, 8, -32.33, 15.91, 8.38, 32.33);
        for (int z = -32; z < 32; z += 4) {
            box(PEARL, -15.5, -.045, z + .012, 15.5, 0, z + 3.988);
            for (int sign : new int[]{-1, 1}) {
                double x = sign * 3.1;
                box(TRIM, x - .09, 0, z + .02, x + .09, .003, z + 3.98);
                box(LIGHT, x - .035, .003, z + .2, x + .035, .006, z + 3.8);
            }
        }
        for (int sign : new int[]{-1, 1}) {
            double x = 15.72 * sign;
            box(PEARL, x - .22, -.04, -32, x + .22, 1, 32);
            box(TRIM, x - .22, 1, -32, x + .22, 1.16, 32);
            box(GLASS, x - .014, 1.16, -32, x + .014, 6.84, 32);
            box(TRIM, x - .22, 6.84, -32, x + .22, 7, 32);
            box(PEARL, x - .22, 7, -32, x + .22, 8.3, 32);
            for (int z = -32; z <= 32; z += 8) {
                box(TRIM, x - .21, 1.16, z - .15, x + .21, 6.84, z + .15);
                box(PEARL, x - .22, 1.16, z - .09, x + .22, 6.84, z + .09);
            }
            for (double lane : new double[]{3.1, 11.25}) {
                double at = sign * lane;
                box(TRIM, at - .34, 7.976, -32, at + .34, 8, 32);
                for (int z = -32; z < 32; z += 8)
                    box(LIGHT, at - .13, 7.965, z + .35, at + .13, 7.975, z + 7.65);
            }
            if (sign < 0 && plan.opening != null) {
                hatch();
                continue;
            }
            double end = sign * 32.26;
            box(TRIM, -15.94, -.04, end - .21, 15.94, 8.32, end + .21);
            box(PEARL, -15.5, 0, end - .23, 15.5, 7.85, end + .23);
            box(TRIM, -4.7, 0, end - .24, 4.7, 6.35, end + .24);
            for (int half : new int[]{-1, 1}) {
                double at = half * 2.15;
                box(PEARL, at - 2.12, .03, end - .25, at + 2.12, 5.98, end + .25);
                box(LIGHT, at - 1.8, 5.45, end - .26, at + 1.8, 5.55, end + .26);
            }
        }
        // Cyan deck bars mark the exact Z boundaries between backing columns.
        for (int z = -24; z <= 24; z += 16)
            for (int side : new int[]{-1, 1}) {
                double middle = side * 9.3;
                box(LIGHT, middle - 6.05, 0, z - .05, middle + 6.05, .007, z + .05);
            }
    }

    private void cabin() {
        box(TRIM, -3.8, -.45, -4.3, 3.8, -.04, 4.3);
        box(PEARL, -3.8, 3, -4.3, 3.8, 3.4, 4.3);
        for (int z = -4; z < 4; z++) box(PEARL, -3.5, -.04, z + .009, 3.5, 0, z + .991);
        for (int sign : new int[]{-1, 1}) {
            double x = sign * 3.72, z = sign * 4.22;
            box(PEARL, x - .22, -.05, -4, x + .22, .64, 4);
            box(PEARL, x - .22, 2.56, -4, x + .22, 3.28, 4);
            box(GLASS, x - .02, .64, -4, x + .02, 2.56, 4);
            for (int rib : new int[]{-4, 0, 4})
                box(TRIM, x - .18, .64, rib - .09, x + .18, 2.56, rib + .09);
            if (sign < 0 && plan.opening != null) hatch();
            else {
                box(TRIM, -3.5, 0, z - .22, 3.5, 3, z + .22);
                box(PEARL, -3.45, .07, z - .23, 3.45, 2.92, z + .23);
                box(TRIM, -1.14, 0, z - .24, 1.14, 2.63, z + .24);
                for (int side : new int[]{-1, 1}) {
                    double door = side * .54;
                    box(PEARL, door - .52, .03, z - .25, door + .52, 2.55, z + .25);
                    box(LIGHT, door - .39, 2.25, z - .26, door + .39, 2.30, z + .26);
                }
            }
            double rail = sign * 2.65;
            box(TRIM, rail - .18, 2.96, -4, rail + .18, 3, 4);
            box(LIGHT, rail - .11, 2.95, -3.8, rail + .11, 2.96, 3.8);
            box(LIGHT, rail - .03, .001, -3.9, rail + .03, .004, 3.9);
        }
    }

    private void controls() {
        double z = plan.size.halfLength();
        box(TRIM, -.5, 1, z - .07, .5, 2, z - .04);
        box(LIGHT, -.43, 1.08, z - .075, .43, 1.92, z - .07);
        box(TRIM, -.4, 1.11, z - .08, .4, 1.89, z - .075);
        for (int i = 0; i < 4; i++) {
            double x = .06 * i;
            box(LIGHT, -x - .06, 1.58 - x, z - .085, -x + .01, 1.69 - x, z - .08);
            box(LIGHT, x - .01, 1.58 - x, z - .085, x + .06, 1.69 - x, z - .08);
        }
        box(LIGHT, -.06, 1.26, z - .085, .06, 1.59, z - .08);
    }

    private void hatch() {
        var door = plan.opening;
        double edge = door.edge(), width = door.halfWidth(), top = door.height();
        double side = plan.size.halfWidth(), ceiling = plan.size.height();
        box(PEARL, -side, 0, edge + .02, -width, ceiling, edge + .48);
        box(PEARL, width, 0, edge + .02, side, ceiling, edge + .48);
        if (top < ceiling) box(PEARL, -width, top, edge + .02, width, ceiling, edge + .48);
        box(TRIM, -width, -.5, edge, width, 0, edge + .5);
        box(LIGHT, -width + .14, -.11, edge - .001, width - .14, .006, edge + .055);
        for (int sign : new int[]{-1, 1}) {
            double x = sign * (width + .13);
            box(TRIM, x - .13, .01, edge + .01, x + .13, top, edge + .49);
            box(LIGHT, x - .035, .14, edge, x + .035, top - .14, edge + .5);
        }
        box(TRIM, -width - .26, top, edge + .01, width + .26, top + .21, edge + .49);
        box(LIGHT, -width + .1, top + .07, edge, width - .1, top + .12, edge + .5);
    }

    private void box(int color, double x, double y, double z, double a, double b, double c) {
        var cube = new ModelPart.Cube(0, 0, (float)x * 16, (float)y * 16, (float)z * 16,
                (float)(a - x) * 16, (float)(b - y) * 16, (float)(c - z) * 16, 0, 0, 0, false,
                512, 512, EnumSet.allOf(Direction.class));
        (color == GLASS ? windows : shell).add(new Panel(cube, color));
    }

    static void releaseModels() {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(CabinShell::releaseModels);
            return;
        }
        for (var models : MODELS.values())
            for (var buffer : models) if (buffer != null) buffer.close();
        MODELS.clear();
    }

    void opaque(PoseStack stack, MultiBufferSource buffers, int light) {
        var layer = RenderType.entityCutout(WHITE);
        if (!MeshDraw.ENABLED) {
            panels(stack, buffers.getBuffer(layer), light);
            return;
        }
        // Interior block light is always 13. Maximum 16 sky levels per plan, instantiated on demand.
        int sky = LightTexture.sky(light);
        var models = MODELS.computeIfAbsent(plan, p -> new VertexBuffer[16]);
        if (models[sky] == null) {
            try (var storage = new ByteBufferBuilder(64 * 1024)) {
                var builder = MeshDraw.builder(storage);
                panels(new PoseStack(), builder, light);
                models[sky] = MeshDraw.upload(builder.buildOrThrow());
                if (MeshStats.ENABLED) MeshStats.shellBakes++;
            }
        }
        var model = models[sky];
        renderer.draw(layer, stack, () -> {
            model.bind();
            model.draw();
        });
        if (MeshStats.ENABLED) MeshStats.shellDraws++;
    }

    private void panels(PoseStack stack, VertexConsumer solid, int light) {
        for (var p : shell) p.cube.compile(stack.last(), solid, p.color == LIGHT ? LightTexture.FULL_BRIGHT : light,
                OverlayTexture.NO_OVERLAY, p.color);
    }

    void glass(PoseStack stack, MultiBufferSource buffers, int light) {
        var glass = buffers.getBuffer(RenderType.entityTranslucentCull(WHITE));
        for (var p : windows) p.cube.compile(stack.last(), glass, light, OverlayTexture.NO_OVERLAY, p.color);
    }
}
