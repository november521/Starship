package dev.starship.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.GungnirDeck;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** Animated rings and rising guide lines inside the D4 observation well. */
final class GravityBeam {
    private static final int SIDES = 48;
    static void draw(CabinEntity ship, PoseStack stack, MultiBufferSource buffers, float partial) {
        if (ship.wellDepth() <= 0) return;
        var p = GungnirDeck.WELL;
        stack.pushPose();
        stack.translate(p.x(), 0, p.z());
        var out = buffers.getBuffer(RenderType.entityTranslucentEmissive(CabinShell.WHITE));
        var pose = stack.last();
        double t = (ship.tickCount + partial) / 60.;
        double base = -ship.wellDepth() + .035;
        double top = -1.74;
        ring(pose, out, GungnirDeck.CAPTURE_RADIUS, .095, base, 0, 0xdf62efff);
        ring(pose, out, 1.32, .04, base + .005, -t, 0xc2a9ffff);
        ring(pose, out, .64, .045, base, t, 0xd889ffff);
        ring(pose, out, 2.115, .052, top, 0, 0xa89affff);
        for (int j = 0; j < 5; j++) {
            double f = (t + j * .2) % 1;
            double r = 1.53 + f * .48;
            ring(pose, out, r, .04, base + (top - base) * f, t + j, 0x7655e9ff);
        }
        for (int i = 0; i < SIDES; i++) {
            double a = i * Math.PI * 2 / SIDES, b = (i + 1) * Math.PI * 2 / SIDES;
            vertex(pose, out, 1.52, a, base, 0x0f40dfff);
            vertex(pose, out, 1.52, b, base, 0x0f40dfff);
            vertex(pose, out, 2.01, b, top, 0x2848dfff);
            vertex(pose, out, 2.01, a, top, 0x2848dfff);
            if (i % 4 != 0) continue;
            vertex(pose, out, 1.52, a, base, 0x506efbff);
            vertex(pose, out, 1.52, a + .014, base, 0x506efbff);
            vertex(pose, out, 2.01, a + .014, top, 0x949affff);
            vertex(pose, out, 2.01, a, top, 0x949affff);
        }
        stack.popPose();
    }

    private static void ring(PoseStack.Pose pose, VertexConsumer out, double r, double w, double y, double spin, int color) {
        for (int i = 0; i < SIDES; i++) {
            if (spin != 0 && i % 12 >= 9) continue;
            double a = i * Math.PI * 2 / SIDES + spin, b = a + Math.PI * 2 / SIDES;
            vertex(pose, out, r, a, y, color);
            vertex(pose, out, r, b, y, color);
            vertex(pose, out, r - w, b, y, color);
            vertex(pose, out, r - w, a, y, color);
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, double r, double a, double y, int color) {
        out.addVertex(pose, (float)(r * Math.cos(a)), (float)y, (float)(r * Math.sin(a)))
                .setColor(color).setUv(.5f, .5f).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }
    private GravityBeam() {}
}
