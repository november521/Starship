package dev.starship.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import com.mojang.math.Axis;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.GungnirDeck;
import java.io.IOException;
import java.io.UncheckedIOException;
import dev.starship.space.cabin.CellShape;
import java.util.EnumMap;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.BlockItem;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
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
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;

/** The shell is shared across ships. The editable grid and its machines belong to a single space. */
final class CabinRenderer extends EntityRenderer<CabinEntity> {
    // Vanilla renders weather after entities. The panes depth-test against opaque frames,
    // but must not fill the depth buffer in front of the rain visible beyond the windows.
    private static final RenderType PANES = panes("starship_glazing", ShipRenderer.ATLAS);
    private static final RenderType DAYLIGHT_PANES = panes("starship_daylight_glazing", CabinShell.WHITE);

    private static RenderType panes(String name, ResourceLocation texture) {
        return RenderType.create(name, DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS, 1536, true, true, RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_CULL_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setLightmapState(RenderStateShard.LIGHTMAP)
                    .setOverlayState(RenderStateShard.OVERLAY)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .createCompositeState(true));
    }

    private final EnumMap<CabinPlan, CabinShell> shells = new EnumMap<>(CabinPlan.class);
    private final BlockRenderDispatcher blocks;
    private final HullMesh gungnir;
    private final ShipMesh daylight;
    private final CabinLiquids liquids = new CabinLiquids();

    CabinRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        blocks = ctx.getBlockRenderDispatcher();
        try (var input = ctx.getResourceManager().open(ResourceLocation.fromNamespaceAndPath("starship", "models/gungnir.bin.gz"));
             var second = ctx.getResourceManager().open(ResourceLocation.fromNamespaceAndPath("starship", "models/daylight.bin.gz"))) {
            gungnir = HullMesh.read(input);
            daylight = ShipMesh.read(second).withCabinLighting();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot open G1 hull", e);
        }
    }

    @Override public ResourceLocation getTextureLocation(CabinEntity entity) { return CabinShell.WHITE; }

    @Override public void render(CabinEntity cabin, float yaw, float partial, PoseStack stack,
                                 MultiBufferSource buffers, int light) {
        FlightGround.render(cabin, partial, stack, buffers);
        stack.pushPose();
        float facing = Mth.rotLerp(partial, cabin.yRotO, cabin.heading());
        stack.mulPose(Axis.YP.rotationDegrees(-facing));
        var view = cabin.plan() == CabinPlan.GUNGNIR ? new HullView(cabin, facing, partial) : null;
        if (view != null) hull(view, stack, buffers, light, false);
        int inside = LightTexture.pack(13, LightTexture.sky(light));
        var shell = cabin.plan().starship() ? null : shells.computeIfAbsent(cabin.plan(), CabinShell::new);
        boolean shadow = view != null ? view.shadow() : cabin.plan() == CabinPlan.DAYLIGHT && ShadowPass.active();
        if (view != null) {
            if (!view.shadow()) GravityBeam.draw(cabin, stack, buffers, partial);
        } else if (shell != null) shell.opaque(stack, buffers, inside);
        else daylight(cabin, stack, buffers, light, false, shadow);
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
        if (!shadow && NavClient.stream(cabin)) {
            stack.pushPose();
            boolean large = cabin.plan() == CabinPlan.GUNGNIR;
            if (large) {
                stack.translate(-2.5, 9, -.5);
                stack.mulPose(Axis.YP.rotationDegrees(-90));
                stack.scale(3.25f, 3.5f, 3.05f);
            }
            if (!Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
                // Leave the entire chase camera inside the tunnel, including front view.
                stack.scale(6, 7, 3);
            }
            CruiseSky.draw(stack.last(), buffers.getBuffer(RenderType.entityCutoutNoCull(CabinShell.WHITE)),
                    cabin.tickCount + partial);
            stack.popPose();
        }
        cracks(cabin, stack);
        if (shell != null) shell.glass(stack, buffers, light);
        if (view != null) hull(view, stack, buffers, light, true);
        if (cabin.plan() == CabinPlan.DAYLIGHT) daylight(cabin, stack, buffers, light, true, shadow);
        if (!shadow) outline(cabin, stack, buffers);
        stack.popPose();
    }

    /** Show the same exterior at the server's frozen stop while the physical
     * hull is still being transferred. No new entity, interior, shadow or light. */
    void hovering(CabinEntity ship, Vec3 at, float partial, PoseStack stack, MultiBufferSource.BufferSource buffers) {
        var mc = Minecraft.getInstance();
        var eye = mc.gameRenderer.getMainCamera().getPosition();
        var frustum = mc.levelRenderer.getFrustum();
        var bounds = ship.getBoundingBoxForCulling().move(at.subtract(ship.position()));
        if (frustum != null && !frustum.isVisible(bounds)) return;
        int light = LightTexture.pack(0, 15);
        stack.pushPose();
        stack.translate(at.x - eye.x, at.y - eye.y, at.z - eye.z);
        stack.mulPose(Axis.YP.rotationDegrees(-ship.heading()));
        if (ship.plan() == CabinPlan.GUNGNIR) {
            var view = new HullView(ship, ship.heading(), partial, at);
            hull(view, stack, buffers, light, false);
            hull(view, stack, buffers, light, true);
            buffers.endBatch(PANES);
        } else {
            daylight(ship, stack, buffers, light, false, false);
            daylight(ship, stack, buffers, light, true, false);
            buffers.endBatch(DAYLIGHT_PANES);
        }
        stack.popPose();
    }

    private void daylight(CabinEntity cabin, PoseStack stack, MultiBufferSource buffers, int light,
                          boolean glass, boolean shadow) {
        var layer = !glass ? RenderType.entityCutout(CabinShell.WHITE)
                : shadow ? RenderType.entityTranslucentCull(CabinShell.WHITE) : DAYLIGHT_PANES;
        var out = buffers.getBuffer(layer);
        boolean open = cabin.hatchOpen();
        int quads = 0;
        int inside = LightTexture.pack(cabin.surface() == null ? 13 : cabin.surface().ambient(), 0);
        for (var part : glass ? daylight.glass() : daylight.solid()) {
            int packed = (part.flags() & ShipMesh.INTERIOR) != 0 ? inside : light;
            quads += ShipRenderer.draw(part, stack, out, packed, open);
        }
        if (HullView.MEASURE && !glass && HullView.observer != null) {
            int expected = daylight.solid().stream().filter(p -> open || (p.flags() & ShipMesh.STAIR) == 0)
                    .mapToInt(p -> p.indices().length / 4).sum();
            HullView.observer.accept(shadow, open ? -2 : -3, quads, expected);
        }
    }

    private void hull(HullView view, PoseStack stack, MultiBufferSource buffers, int light, boolean glass) {
        var origin = GungnirDeck.ORIGIN;
        stack.pushPose();
        stack.translate(origin.x(), origin.y(), origin.z());
        stack.mulPose(Axis.YP.rotationDegrees(-90));
        var layer = !glass ? RenderType.entityCutout(ShipRenderer.ATLAS)
                : view.shadow() ? RenderType.entityTranslucentCull(ShipRenderer.ATLAS) : PANES;
        view.draw(glass ? gungnir.glass() : gungnir.solid(), stack.last(), buffers.getBuffer(layer), light);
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

    /** Mark the intended grid face on the real (often fractional) floor, wall or ceiling.
     * This is clearance guidance. Vanilla still validates the actual held item's shape. */
    private static void footprint(CabinPlan plan, PoseStack stack, MultiBufferSource buffers, dev.starship.space.cabin.Deck.Hit hit) {
        var c = hit.adjacent();
        var face = hit.block();
        var at = hit.contact();
        double dx = c.x() - face.x(), dy = c.y() - face.y(), dz = c.z() - face.z();
        double x = dx == 0 ? c.x() : at.x() + dx * .026;
        double y = dy == 0 ? c.y() + .5 : at.y() + dy * .026;
        double z = dz == 0 ? c.z() + .5 : at.z() + dz * .026;
        double w = dx == 0 ? .476 : .002, h = dy == 0 ? .476 : .002, d = dz == 0 ? .476 : .002;
        var frame = new AABB(x - w, y - h, z - d, x + w, y + h, z + d);
        boolean free = plan.editable(c.x(), c.y(), c.z());
        LevelRenderer.renderLineBox(stack, buffers.getBuffer(RenderType.lines()), frame,
                free ? .24f : 1f, free ? .89f : .55f, free ? 1f : .23f, .87f);
    }

    private void outline(CabinEntity cabin, PoseStack stack, MultiBufferSource buffers) {
        var mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || mc.options.hideGui || mc.screen != null || !cabin.contains(p)) return;
        var hit = CabinClient.hovered(cabin);
        if (hit == null) return;
        if (cabin.plan().starship() && !p.isSecondaryUseActive()) {
            var chair = cabin.plan().chair(hit);
            if (chair != null) {
                var lines = buffers.getBuffer(RenderType.lines());
                for (var part : chair.parts()) {
                    var box = new AABB(part.minX(), part.minY(), part.minZ(), part.maxX(), part.maxY(), part.maxZ());
                    LevelRenderer.renderLineBox(stack, lines, box.inflate(.002), .22f, .90f, 1f, .72f);
                }
                return;
            }
        }
        var outline = cabin.selection(hit.block()).outline();
        if (outline.isEmpty()) {
            if (cabin.plan().starship() && hit.adjacent() != null
                    && (p.getMainHandItem().getItem() instanceof BlockItem || p.getOffhandItem().getItem() instanceof BlockItem))
                footprint(cabin.plan(), stack, buffers, hit);
            return;
        }
        var lines = buffers.getBuffer(RenderType.lines());
        for (var part : outline) {
            var box = CellShape.translate(hit.block(), part);
            var aabb = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
            LevelRenderer.renderLineBox(stack, lines, aabb.inflate(.002), 0, 0, 0, .4f);
        }
    }
}
