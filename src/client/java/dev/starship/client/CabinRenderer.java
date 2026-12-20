package dev.starship.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.starship.cabin.CabinEntity;
import dev.starship.space.cabin.CellShape;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Static panels baked once per renderer. The 7 x 8 x 3 playable volume is entirely inside them. */
final class CabinRenderer extends EntityRenderer<CabinEntity> {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final int PEARL = 0xffe5eff6, TRIM = 0xff253748, LIGHT = 0xff94f5ff, GLASS = 0x245dcde6;
    private record Panel(ModelPart.Cube cube, int color) {}
    private final List<Panel> shell = new ArrayList<>(), windows = new ArrayList<>();
    private final BlockRenderDispatcher blocks;

    CabinRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        blocks = ctx.getBlockRenderDispatcher();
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
            box(TRIM, -3.5, 0, z - .22, 3.5, 3, z + .22);
            box(PEARL, -3.45, .07, z - .23, 3.45, 2.92, z + .23);
            box(TRIM, -1.14, 0, z - .24, 1.14, 2.63, z + .24);
            for (int side : new int[]{-1, 1}) {
                double door = side * .54;
                box(PEARL, door - .52, .03, z - .25, door + .52, 2.55, z + .25);
                box(LIGHT, door - .39, 2.25, z - .26, door + .39, 2.30, z + .26);
            }
            double rail = sign * 2.65;
            box(TRIM, rail - .18, 2.96, -4, rail + .18, 3, 4);
            box(LIGHT, rail - .11, 2.95, -3.8, rail + .11, 2.96, 3.8);
            box(LIGHT, rail - .03, .001, -3.9, rail + .03, .004, 3.9);
        }
    }

    private void box(int color, double x, double y, double z, double a, double b, double c) {
        var cube = new ModelPart.Cube(0, 0, (float)x * 16, (float)y * 16, (float)z * 16,
                (float)(a - x) * 16, (float)(b - y) * 16, (float)(c - z) * 16, 0, 0, 0, false,
                512, 512, EnumSet.allOf(Direction.class));
        (color == GLASS ? windows : shell).add(new Panel(cube, color));
    }

    @Override public ResourceLocation getTextureLocation(CabinEntity entity) { return WHITE; }

    @Override public void render(CabinEntity cabin, float yaw, float partial, PoseStack stack,
                                 MultiBufferSource buffers, int light) {
        stack.pushPose();
        stack.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partial, cabin.yRotO, cabin.heading())));
        int inside = LightTexture.pack(13, LightTexture.sky(light));
        var solid = buffers.getBuffer(RenderType.entityCutout(WHITE));
        for (var p : shell) p.cube.compile(stack.last(), solid, p.color == LIGHT ? LightTexture.FULL_BRIGHT : inside,
                OverlayTexture.NO_OVERLAY, p.color);
        cabin.blocks().forEach((cell, state) -> {
            stack.pushPose();
            stack.translate(cell.x() - .5, cell.y(), cell.z());
            var machine = state.hasBlockEntity() ? cabin.visual(cell) : null;
            var renderer = machine == null ? null : Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(machine);
            int emission = state.getLightEmission(cabin.level(), machine == null ? cabin.blockPosition() : machine.getBlockPos());
            int lightAtCell = LightTexture.pack(Math.max(13, emission), LightTexture.sky(light));
            if (renderer == null || state.getRenderShape() == RenderShape.MODEL) {
                var model = machine == null ? ModelData.EMPTY : machine.getModelData();
                blocks.renderSingleBlock(state, stack, buffers, lightAtCell, OverlayTexture.NO_OVERLAY, model, null);
            }
            if (renderer != null)
                renderer.render(machine, partial, stack, buffers, lightAtCell, OverlayTexture.NO_OVERLAY);
            stack.popPose();
        });
        var glass = buffers.getBuffer(RenderType.entityTranslucentCull(WHITE));
        for (var p : windows) p.cube.compile(stack.last(), glass, light, OverlayTexture.NO_OVERLAY, p.color);
        outline(cabin, stack, buffers);
        stack.popPose();
    }

    private void outline(CabinEntity cabin, PoseStack stack, MultiBufferSource buffers) {
        var mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || mc.options.hideGui || mc.screen != null || !cabin.contains(p)) return;
        var preview = cabin.preview(p, mc.options.keyShift.isDown());
        if (preview == null) return;
        var lines = buffers.getBuffer(RenderType.lines());
        for (var part : preview.shape().outline()) {
            var box = CellShape.translate(preview.cell(), part);
            var aabb = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
            LevelRenderer.renderLineBox(stack, lines, aabb.inflate(.003), preview.placement() ? .15f : .98f, .87f, 1f, .94f);
        }
    }
}
