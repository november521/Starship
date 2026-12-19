package dev.starship.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.starship.core.geometry.Cell;
import dev.starship.ship.ShipEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** A non-interactive, one-cell outline in the hull's existing translucent pass. */
final class PlacementGuide {
    private static final float WHITE = 4f / 1024;
    private static final int TINT = 0x1647CAE9;
    private static final int CORNER = 0xE678F4FF;
    private static final float WIDTH = .958f;
    private static final float LEG = .181f;
    private static final float THICKNESS = .021f;
    private static Cell target;
    private static int shipId;

    static void tick(Minecraft mc) {
        target = null;
        var rider = mc.player;
        if (rider == null || mc.options.hideGui || mc.screen != null
                || !mc.options.getCameraType().isFirstPerson() || rider.getMainHandItem().isEmpty()
                || !(rider.getVehicle() instanceof ShipEntity ship) || ship.spec().decks().size() == 1) return;
        shipId = ship.getId();
        target = ship.previewPlacement(rider).orElse(null);
    }

    static void draw(ShipEntity ship, PoseStack stack, VertexConsumer buffer) {
        Cell at = target;
        if (at == null || ship.getId() != shipId) return;
        stack.pushPose();
        stack.translate(at.x() - .479, at.y() + ship.spec().deck().floor() + .024, at.z() + .021);
        for (int side = 0; side < 6; side++) {
            rectangle(stack.last(), buffer, side, 0, 0, WIDTH, WIDTH, TINT);
            for (int i = 0; i < 4; i++) {
                float u = (i & 1) == 0 ? 0 : WIDTH - LEG;
                float v = (i & 2) == 0 ? 0 : WIDTH - LEG;
                float x = (i & 1) == 0 ? 0 : WIDTH - THICKNESS;
                float y = (i & 2) == 0 ? 0 : WIDTH - THICKNESS;
                rectangle(stack.last(), buffer, side, u, y, u + LEG, y + THICKNESS, CORNER);
                rectangle(stack.last(), buffer, side, x, v, x + THICKNESS, v + LEG, CORNER);
            }
        }
        stack.popPose();
    }

    private static void rectangle(PoseStack.Pose pose, VertexConsumer out, int side,
                                  float x, float y, float r, float t, int color) {
        vertex(pose, out, side, x, y, color);
        vertex(pose, out, side, r, y, color);
        vertex(pose, out, side, r, t, color);
        vertex(pose, out, side, x, t, color);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, int side, float u, float v, int color) {
        var vertex = switch (side) {
            case 0 -> out.addVertex(pose, 0, v, u);
            case 1 -> out.addVertex(pose, WIDTH, u, v);
            case 2 -> out.addVertex(pose, u, 0, v);
            case 3 -> out.addVertex(pose, v, WIDTH, u);
            case 4 -> out.addVertex(pose, v, u, 0);
            case 5 -> out.addVertex(pose, u, v, WIDTH);
            default -> throw new IllegalArgumentException("Invalid outline side");
        };
        vertex.setColor(color).setUv(WHITE, WHITE).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }

    private PlacementGuide() {}
}
