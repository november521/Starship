package dev.starship.client.ui;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/** The glass, projected models, icons, and gauge digits share one texture and two vanilla GUI shaders. */
public final class Console {
    public static final int INK = 0xff042d49, HUD = 0xdd032443, SURFACE = 0xa6085086, EDGE = 0x6c95e8ff,
            MUTED = 0xffb0e4fb, DIM = 0xff81acca, WHITE = 0xfff8feff, CYAN = 0xff73f6ff,
            VIOLET = 0xffe0d7ff, AMBER = 0xffffbd63, TEAL = 0xff62ffda;
    public static final String DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ-+./°:<>ms";

    public enum Glow { BACKDROP, ACTIVE, BUTTON, WAYPOINT, WARNING, BOW }

    private static final class Atlas {
        private static final RenderStateShard.TextureStateShard TEXTURE = new RenderStateShard.TextureStateShard(
                ResourceLocation.fromNamespaceAndPath("starship", "textures/gui/console.png"), true, false);
        static final RenderType TINT = layer("starship_console", DefaultVertexFormat.POSITION_TEX_COLOR,
                new RenderStateShard.ShaderStateShard(GameRenderer::getPositionTexColorShader));
        static final RenderType SOFT = layer("starship_glass", DefaultVertexFormat.POSITION_TEX,
                new RenderStateShard.ShaderStateShard(GameRenderer::getPositionTexShader));

        private static RenderType layer(String name, VertexFormat format, RenderStateShard.ShaderStateShard shader) {
            return RenderType.create(name, format, VertexFormat.Mode.QUADS, 65536, RenderType.CompositeState.builder()
                    .setShaderState(shader).setTextureState(TEXTURE)
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setCullState(RenderStateShard.NO_CULL).createCompositeState(false));
        }
    }

    private final GuiGraphics g;
    public final Font font;
    private RenderType layer;
    private VertexConsumer batch;
    private Matrix4f matrix;

    public Console(GuiGraphics g, Font font) { this.g = g; this.font = font; }

    private void use(RenderType type) {
        if (layer == type) return;
        layer = type;
        matrix = g.pose().last().pose();
        batch = g.bufferSource().getBuffer(type);
    }

    private void vertex(float x, float y, float u, float v, int color) {
        use(Atlas.TINT);
        batch.addVertex(matrix, x, y, 0).setUv(u / 1024f, v / 1024f).setColor(color);
    }

    public void flush() {
        if (batch != null) {
            g.flush();
            layer = null;
            batch = null;
        }
    }

    private void vertex(float x, float y, int color) { vertex(x, y, 1016, 1016, color); }

    public void fill(Rect r, int color) { fill(r.x(), r.y(), r.w(), r.h(), color); }

    public void fill(float x, float y, float w, float h, int color) {
        if (w <= 0 || h <= 0) return;
        vertex(x, y, color); vertex(x, y + h, color);
        vertex(x + w, y + h, color); vertex(x + w, y, color);
    }

    public void line(float x, float y, float toX, float toY, float thickness, int color) {
        float dx = toX - x, dy = toY - y;
        float length = (float)Math.sqrt(dx * dx + dy * dy);
        if (length == 0) return;
        float u = -dy * thickness / (2 * length), v = dx * thickness / (2 * length);
        vertex(x - u, y - v, color); vertex(x + u, y + v, color);
        vertex(toX + u, toY + v, color); vertex(toX - u, toY - v, color);
    }

    /** Textures are addressed in source pixels. No direct state changes or per-sprite draw calls. */
    public void art(float x, float y, float w, float h, float u, float v, float sw, float sh, int tint) {
        quad(x, y, w, h, u, v, sw, sh, tint, tint);
    }

    private void quad(float x, float y, float w, float h, float u, float v, float sw, float sh, int top, int bottom) {
        if (w <= 0 || h <= 0) return;
        vertex(x, y, u, v, top); vertex(x, y + h, u, v + sh, bottom);
        vertex(x + w, y + h, u + sw, v + sh, bottom); vertex(x + w, y, u + sw, v, top);
    }

    private static int tint(int from, int to, float amount) {
        if (from == to) return from;
        int t = Math.round(amount * 256);
        int a = ((from >>> 24) * (256-t) + (to >>> 24) * t) & 0xff00;
        int rb = (((from & 0xff00ff) * (256-t) + (to & 0xff00ff) * t) >>> 8) & 0xff00ff;
        int green = (((from & 0xff00) * (256-t) + (to & 0xff00) * t) >>> 8) & 0xff00;
        return (a << 16) | rb | green;
    }

    /** Stretch the inside of a soft frame, keeping rounded corners circular at every GUI scale. */
    private void slices(Rect r, float radius, int u, int v, int size, int sourceEdge, int top, int bottom) {
        float edge = Math.min(radius, Math.min(r.w(), r.h()) * .5f);
        for (int i = 0; i < 3; i++) {
            float y = i == 0 ? 0 : i == 1 ? edge : r.h() - edge;
            float h = i == 1 ? r.h() - 2 * edge : edge;
            if (h <= 0) continue;
            int sy = v + (i == 0 ? 0 : i == 1 ? sourceEdge : size - sourceEdge);
            int sh = i == 1 ? size - 2 * sourceEdge : sourceEdge;
            int first = tint(top, bottom, y / r.h()), last = tint(top, bottom, (y + h) / r.h());
            quad(r.x(), r.y() + y, edge, h, u, sy, sourceEdge, sh, first, last);
            quad(r.x() + edge, r.y() + y, r.w() - edge * 2, h, u + sourceEdge, sy,
                    size - 2 * sourceEdge, sh, first, last);
            quad(r.right() - edge, r.y() + y, edge, h, u + size - sourceEdge, sy, sourceEdge, sh, first, last);
        }
    }

    public void round(Rect r, float radius, int tint) { round(r, radius, tint, tint); }

    public void round(Rect r, float radius, int top, int bottom) {
        slices(r, radius, 786, 115, 108, 53, top, bottom);
    }

    public void disc(float x, float y, float radius, int tint) {
        art(x - radius, y - radius, radius * 2, radius * 2, 901, 2, 108, 108, tint);
    }

    // position_tex_color discards alpha below 0.1 in 1.21.1. The plain textured pass
    // keeps the faint edges of pre-coloured lights without global uniform changes.
    public void soft(float x, float y, float w, float h, float u, float v, float sw, float sh) {
        use(Atlas.SOFT);
        batch.addVertex(matrix, x, y, 0).setUv(u / 1024, v / 1024);
        batch.addVertex(matrix, x, y + h, 0).setUv(u / 1024, (v + sh) / 1024);
        batch.addVertex(matrix, x + w, y + h, 0).setUv((u + sw) / 1024, (v + sh) / 1024);
        batch.addVertex(matrix, x + w, y, 0).setUv((u + sw) / 1024, v / 1024);
    }

    public void glow(float x, float y, float w, float h, Glow glow) {
        int i = glow.ordinal();
        soft(x - w / 2, y - h / 2, w, h, 768 + i % 2 * 128, 512 + i / 2 * 128, 128, 128);
    }

    public void icon(Glyph glyph, float x, float y, float size, int color) {
        int i = glyph.ordinal();
        art(x - size / 2, y - size / 2, size, size, (i % 21) * 48, 928 + i / 21 * 48, 48, 48, color);
    }

    public void arrow(float x, float y, double angle, float half, int tint) {
        float ux = half * (float)Math.cos(Math.toRadians(angle)), uy = half * (float)Math.sin(Math.toRadians(angle));
        int u = (Glyph.ARROW.ordinal() % 21) * 48, v = 928 + Glyph.ARROW.ordinal() / 21 * 48;
        vertex(x-ux+uy, y-uy-ux, u, v, tint); vertex(x-ux-uy, y-uy+ux, u, v+48, tint);
        vertex(x+ux-uy, y+uy+ux, u+48, v+48, tint); vertex(x+ux+uy, y+uy-ux, u+48, v, tint);
    }

    public void progress(Rect r, float fraction, int color) {
        round(r, 2, EDGE);
        int w = Math.round(Math.clamp(fraction, 0f, 1f) * r.w());
        if (w > 0) round(r.left(w), 2, color);
    }

    private static float advance(char c) {
        return switch (c) { case ' ', '.', ':' -> .44f; case '°' -> .63f; default -> .87f; };
    }

    /** Gauge digits are independent from vanilla font spacing and stay aligned as the speed changes. */
    public void digits(String text, Rect area, int color, float height, float align) {
        float units = 0;
        for (int i = 0; i < text.length(); i++) units += advance(text.charAt(i));
        if (units == 0 || area.w() <= 0) return;
        height = Math.min(height, area.w() / units);
        float x = area.x() + (area.w() - height * units) * align;
        float y = area.cy() - height * 2 / 3;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            float w = height * advance(c);
            int k = DIGITS.indexOf(c);
            if (k >= 0) art(x + w / 2 - height * 11 / 24, y, height * 22 / 24, height * 32 / 24,
                    22 * k, 896, 22, 32, color);
            x += w;
        }
    }

    public void frame(ConsoleLayout layout, int width, int height, Component title, String model,
                      Component role, int heading) {
        Rect f = layout.frame(), h = layout.header();
        fill(0, 0, width, height, 0x6201182d);
        round(f.inset(-3,-3), 21, 0x46021c33);
        slices(f, 18, 560, 0, 224, 48, 0xffffffff, 0xffffffff);
        soft(f.x() + 13, f.y() - 5, f.w() * .53f, 13, 0, 448, 448, 64);
        soft(f.right() - f.w() * .39f, f.bottom() - 5, f.w() * .33f, 8, 0, 448, 448, 64);
        art(h.x()+1, h.cy()-10, 19, 19, 448, 0, 112, 112, WHITE);
        fill(h.x(), h.bottom()+2, h.w(), .65f, 0x69abebff);
        String course = RoutePreview.degrees(heading);
        var dial = h.span(h.w() - 77, 49);
        arrow(dial.x()+5, dial.cy(), heading, 6, CYAN);
        digits(course, dial.after(15), WHITE, 9.5f, .5f);
        var label = title.copy().withStyle(ChatFormatting.BOLD);
        int titleWidth = Math.min(h.w() / 3, Math.round(font.width(label)*1.12f)+2);
        int start = titleWidth + 33;
        int end = dial.x() - h.x() - 10;
        int textWidth = Math.min(end-start, font.width(role));
        if (!model.isEmpty() && end-start-textWidth >= model.length()*5+10) {
            fill(h.x()+start-2, h.cy()-5, .8f, 10, EDGE);
            digits(model, h.span(start+6, end-start-textWidth-10), CYAN, 5.6f, 0);
        }
        if (textWidth > 0) {
            fill(dial.x()-5, h.cy()-5, .7f, 10, EDGE);
            right(role, h.span(end-textWidth-1, textWidth), MUTED);
        }
        text(label, h.span(24, titleWidth), WHITE, 0, 1.12f);
        var rail=layout.rail();
        if (rail.w()>0) {
            round(rail, rail.w()*.45f, 0x55063158, 0x8c001f42);
            line(rail.right()+3,rail.y()+9,rail.right()+3,rail.bottom()-9,.6f,0x2b9defff);
        }
        flush();
    }

    public void left(Component value, Rect box, int color) { text(value, box, color, 0, 1); }
    public void center(Component value, Rect box, int color) { text(value, box, color, .5f, 1); }
    public void right(Component value, Rect box, int color) { text(value, box, color, 1, 1); }

    /** Fallback to a fractional scale only for unusually long labels and small windows. */
    private void text(Component value, Rect box, int color, float align, float requested) {
        flush();
        int width = font.width(value);
        if (box.w() < 1 || width == 0) return;
        float scale = Math.min(requested, (float)box.w() / width);
        int x = box.x() + Math.round((box.w() - width*scale) * align);
        if (scale == 1) {
            g.drawString(font, value, x, box.y() + (box.h()-8)/2, color, false);
            return;
        }
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, box.cy()-4*scale, 0);
        pose.scale(scale,scale,1);
        g.drawString(font, value, 0, 0, color, false);
        pose.popPose();
    }
}
