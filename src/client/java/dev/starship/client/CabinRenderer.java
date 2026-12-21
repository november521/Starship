package dev.starship.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import com.mojang.math.Axis;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.space.cabin.CellShape;
import java.util.EnumMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.model.data.ModelData;

/** The shell is shared across ships. The editable grid and its machines belong to a single space. */
final class CabinRenderer extends EntityRenderer<CabinEntity> {
    private final EnumMap<CabinPlan, CabinShell> shells = new EnumMap<>(CabinPlan.class);
    private final BlockRenderDispatcher blocks;
    private final CabinLiquids liquids = new CabinLiquids();

    CabinRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        blocks = ctx.getBlockRenderDispatcher();
    }

    @Override public ResourceLocation getTextureLocation(CabinEntity entity) { return CabinShell.WHITE; }

    @Override public void render(CabinEntity cabin, float yaw, float partial, PoseStack stack,
                                 MultiBufferSource buffers, int light) {
        stack.pushPose();
        stack.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partial, cabin.yRotO, cabin.heading())));
        int inside = LightTexture.pack(13, LightTexture.sky(light));
        var shell = shells.computeIfAbsent(cabin.plan(), CabinShell::new);
        shell.opaque(stack, buffers, inside);
        CabinMeshes.render(cabin, blocks, stack, (cell, state) -> {
            if (cabin.hidden(cell)) return;
            stack.pushPose();
            stack.translate(cell.x() - .5, cell.y(), cell.z());
            var machine = state.hasBlockEntity() ? cabin.visual(cell) : null;
            var renderer = machine == null ? null : Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(machine);
            var surface = cabin.surface();
            int lightAtCell = surface == null ? inside : LightTexture.pack(surface.lightAt(cell), 0);
            if (!state.getFluidState().isEmpty())
                liquids.draw(cabin, cell, state, blocks, stack, buffers, lightAtCell);
            if (renderer == null || state.getRenderShape() == RenderShape.MODEL) {
                var model = machine == null ? ModelData.EMPTY : machine.getModelData();
                blocks.renderSingleBlock(state, stack, buffers, lightAtCell, OverlayTexture.NO_OVERLAY, model, null);
            }
            if (renderer != null) {
                var stage = cabin.damage.stageAt(cell);
                var target = buffers;
                if (stage >= 0) {
                    var decal = decal(stack, stage);
                    target = layer -> {
                        var base = buffers.getBuffer(layer);
                        return layer.affectsCrumbling() ? VertexMultiConsumer.create(decal, base) : base;
                    };
                }
                renderer.render(machine, partial, stack, target, lightAtCell, OverlayTexture.NO_OVERLAY);
            }
            stack.popPose();
        });
        cracks(cabin, stack);
        shell.glass(stack, buffers, light);
        outline(cabin, stack, buffers);
        stack.popPose();
    }

    private static VertexConsumer decal(PoseStack stack, int stage) {
        var batch = Minecraft.getInstance().renderBuffers().crumblingBufferSource();
        return new SheetedDecalTextureGenerator(batch.getBuffer(ModelBakery.DESTROY_TYPES.get(stage)), stack.last(), 1f);
    }

    // The overlay is local to the moving frame. Updating a crack never rebuilds the ship's mesh.
    private void cracks(CabinEntity cabin, PoseStack stack) {
        for (var crack : cabin.damage.cracks()) {
            var cell = crack.cell();
            var pos = cabin.storage(cell);
            var state = cabin.blocks().get(cell);
            if (cabin.hidden(cell) || state != crack.state() || state.getRenderShape() != RenderShape.MODEL || pos == null) continue;
            var machine = state.hasBlockEntity() ? cabin.visual(cell) : null;
            stack.pushPose();
            stack.translate(cell.x() - .5, cell.y(), cell.z());
            blocks.renderBreakingTexture(state, pos, cabin.level(), stack, decal(stack, crack.stage()),
                    machine == null ? ModelData.EMPTY : machine.getModelData());
            stack.popPose();
        }
    }

    private void outline(CabinEntity cabin, PoseStack stack, MultiBufferSource buffers) {
        var mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || mc.options.hideGui || mc.screen != null || !cabin.contains(p)) return;
        var hit = CabinClient.hovered(cabin);
        if (hit == null) return;
        var outline = cabin.selection(hit.block()).outline();
        if (outline.isEmpty()) return;
        var lines = buffers.getBuffer(RenderType.lines());
        for (var part : outline) {
            var box = CellShape.translate(hit.block(), part);
            var aabb = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
            LevelRenderer.renderLineBox(stack, lines, aabb.inflate(.002), 0, 0, 0, .4f);
        }
    }
}
