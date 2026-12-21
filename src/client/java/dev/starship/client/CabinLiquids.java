package dev.starship.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.starship.cabin.CabinEntity;
import dev.starship.core.geometry.Cell;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.world.level.block.state.BlockState;

/** Reuse native liquid slopes, flowing UVs, overlays and fluid extensions on the moving model. */
final class CabinLiquids implements VertexConsumer {
    private VertexConsumer target;
    private PoseStack.Pose pose;
    private int x, y, z, light;

    void draw(CabinEntity ship, Cell cell, BlockState state, BlockRenderDispatcher blocks,
              PoseStack stack, MultiBufferSource buffers, int packed) {
        var pos = ship.storage(cell);
        if (pos == null) return;
        var fluid = state.getFluidState();
        x = pos.getX() & 15;
        y = pos.getY() & 15;
        z = pos.getZ() & 15;
        light = packed;
        pose = stack.last();
        target = buffers.getBuffer(RenderType.translucentMovingBlock());
        try {
            blocks.renderLiquid(pos, ship.level(), this, state, fluid);
        } finally {
            target = null;
            pose = null;
        }
    }

    @Override public VertexConsumer addVertex(float a, float b, float c) {
        target.addVertex(pose, a - x, b - y, c - z);
        return this;
    }

    @Override public VertexConsumer setColor(int r, int g, int b, int a) {
        target.setColor(r, g, b, a);
        return this;
    }

    @Override public VertexConsumer setUv(float u, float v) {
        target.setUv(u, v);
        return this;
    }

    @Override public VertexConsumer setUv1(int u, int v) {
        target.setUv1(u, v);
        return this;
    }

    @Override public VertexConsumer setUv2(int u, int v) {
        target.setLight(light);
        return this;
    }

    @Override public VertexConsumer setNormal(float a, float b, float c) {
        target.setNormal(pose, a, b, c);
        return this;
    }
}
