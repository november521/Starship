package dev.starship.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.starship.ship.ShipEntity;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** Local transit scenery, seen through the actual windows. Never moves the camera or requests world data. */
final class CruiseSky {
    private static final int NIGHT = 0xFF050D20;
    private static final int HORIZON = 0xFF183953;
    private static final Star[] STARS = new Star[420];

    private record Star(float x, float y, float start, float speed, float width, int color) {}

    static {
        var random = new Random(7829);
        for (int i = 0; i < STARS.length; i++) {
            double a = random.nextDouble() * Math.PI * 2;
            float size = random.nextFloat();
            STARS[i] = new Star((float) Math.cos(a), (float) Math.sin(a), random.nextFloat(),
                    .009f + .016f * random.nextFloat(), .012f + size * size * .034f,
                    size > .82f ? 0xFFF2FBFF : size > .52f ? 0xFF9BE8FF : 0xFF679DD1);
        }
    }

    static boolean visible(ShipEntity ship) {
        var mc = Minecraft.getInstance();
        return ship.cruiseStatus() != null && mc.options.getCameraType().isFirstPerson()
                && mc.getCameraEntity() != null && mc.getCameraEntity().getVehicle() == ship;
    }

    static void draw(PoseStack.Pose pose, VertexConsumer out, float time) {
        // The opaque enclosure sits beyond the body, so the hull, furniture and riders occlude it normally.
        for (int sign = -1; sign <= 1; sign += 2) {
            float z = 23 * sign;
            float x = 7 * sign;
            float y = 1 + 6 * sign;
            vertex(pose, out, -7, -5, z, HORIZON);
            vertex(pose, out, 7, -5, z, HORIZON);
            vertex(pose, out, 7, 7, z, NIGHT);
            vertex(pose, out, -7, 7, z, NIGHT);
            vertex(pose, out, x, -5, -23, HORIZON);
            vertex(pose, out, x, -5, 23, HORIZON);
            vertex(pose, out, x, 7, 23, NIGHT);
            vertex(pose, out, x, 7, -23, NIGHT);
            int color = sign > 0 ? NIGHT : HORIZON;
            vertex(pose, out, -7, y, -23, color);
            vertex(pose, out, 7, y, -23, color);
            vertex(pose, out, 7, y, 23, color);
            vertex(pose, out, -7, y, 23, color);
        }
        for (int i = 0; i < STARS.length; i++) {
            Star s = STARS[i];
            float t = (s.start + time * s.speed) % 1;
            if (i < 240) {
                // Lateral motion along the hull, outside the furthest corner of the cabin.
                float z = 22 - 46 * t;
                float x = 6.4f * s.x;
                float y = 1 + 5.8f * s.y;
                float dx = -s.y * s.width;
                float dy = s.x * s.width;
                float tail = z + 65 * s.speed;
                vertex(pose, out, x - dx, y - dy, z, s.color);
                vertex(pose, out, x + dx, y + dy, z, s.color);
                vertex(pose, out, x + dx * .25f, y + dy * .25f, tail, NIGHT);
                vertex(pose, out, x - dx * .25f, y - dy * .25f, tail, NIGHT);
            } else {
                float z = i < 370 ? 22 : -22;
                float r = .25f + 7 * t * t;
                float inner = r * (1 - 12 * s.speed);
                float dx = -s.y * s.width;
                float dy = s.x * s.width;
                vertex(pose, out, s.x * r - dx, 1 + s.y * r - dy, z, s.color);
                vertex(pose, out, s.x * r + dx, 1 + s.y * r + dy, z, s.color);
                vertex(pose, out, s.x * inner + dx * .3f, 1 + s.y * inner + dy * .3f, z, NIGHT);
                vertex(pose, out, s.x * inner - dx * .3f, 1 + s.y * inner - dy * .3f, z, NIGHT);
            }
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z, int color) {
        out.addVertex(pose, x, y, z).setColor(color).setUv(.5f, .5f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }

    private CruiseSky() {}
}
