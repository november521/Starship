package dev.starship.client;

import dev.starship.cruise.Voyage;
import dev.starship.navigation.CruiseReadout;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** A compact route strip, independent of the world camera and its shaders. */
final class CruiseHud {
    private static final int WHITE = 0xFFF1FAFF;
    private static final int MUTED = 0xFFABC3D2;
    private static final int CYAN = 0xFF7DE6F4;

    static void draw(GuiGraphics gui, Font font, CruiseReadout trip, boolean pilot) {
        int w = Math.min(gui.guiWidth() - 20, 280);
        int x = (gui.guiWidth() - w) / 2;
        int y = 10;
        int left = x + 10;
        int right = x + w - 10;
        boolean flying = trip.ticks() > 0;
        int accent = flying ? CYAN : 0xFFFFD089;
        gui.fill(x, y, x + w, y + 55, 0xE0081523);
        gui.fill(x, y, x + 2, y + 55, accent);
        String key = "starship.cruise." + trip.phase().name().toLowerCase(Locale.ROOT);
        gui.drawString(font, Component.translatable(key), left, y + 7, accent, false);
        String stats = flying ? trip.speed() + " m/s   " + (int) Math.ceil(trip.remaining()) + " m   "
                + (trip.ticks() + 19) / 20 + " s" : "X " + Math.round(trip.x()) + "   Z " + Math.round(trip.z());
        gui.drawString(font, stats, right - font.width(stats), y + 7, WHITE, false);

        int marker = left + (int) Math.round((right - left) * (1 - trip.remaining() / trip.distance()));
        gui.fill(left, y + 26, right, y + 28, 0xFF415668);
        gui.fill(left, y + 26, marker, y + 28, accent);
        for (int i = 0; i <= 8; i++) {
            int at = left + (right - left) * i / 8;
            gui.fill(at, y + 24, at + 1, y + 30, at <= marker ? accent : MUTED);
        }
        gui.fill(marker - 2, y + 23, marker + 3, y + 31, WHITE);
        var detail = flying
                ? Component.literal("X " + Math.round(trip.x()) + "   Z " + Math.round(trip.z()))
                : Component.translatable("starship.cruise.hold");
        gui.drawString(font, detail, left, y + 38, MUTED, false);
        if (pilot && trip.phase() != Voyage.Phase.SYNCING) {
            var hint = Component.translatable("starship.cruise.abort", ClientEvents.BRAKE.getTranslatedKeyMessage());
            gui.drawString(font, hint, right - font.width(hint), y + 38, WHITE, false);
        }
    }

    private CruiseHud() {}
}
