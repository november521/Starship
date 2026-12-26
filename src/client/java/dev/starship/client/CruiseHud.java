package dev.starship.client;

import static dev.starship.client.ui.Console.*;

import dev.starship.client.ui.Console;
import dev.starship.client.ui.FlightStrip;
import dev.starship.client.ui.Rect;
import dev.starship.cruise.Voyage;
import dev.starship.navigation.CruiseReadout;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Legacy ShipEntity voyage, styled with the same geometry as the G1 helm. */
final class CruiseHud {
    static void draw(GuiGraphics gui, Font font, CruiseReadout trip, boolean pilot) {
        var ui = new Console(gui, font);
        int w = Math.min(gui.guiWidth() - 16, 272);
        var surface = new Rect((gui.guiWidth() - w) / 2, 6, w, 47);
        var data = surface.inset(9, 0);
        boolean flying = trip.ticks() > 0;
        int accent = flying ? CYAN : AMBER;
        FlightStrip.glass(ui, surface, accent);
        String key = "starship.cruise." + trip.phase().name().toLowerCase(Locale.ROOT);
        var position = Component.literal("X " + Math.round(trip.x()) + "   Z " + Math.round(trip.z()));
        var stats = flying ? Component.literal(trip.speed() + " m/s   " + (int)Math.ceil(trip.remaining()) + " m   "
                + (trip.ticks() + 19) / 20 + " s") : position;
        ui.progress(data.row(22, 2), (float)(1 - trip.remaining() / trip.distance()), accent);
        var top = data.row(2, 18);
        int tail = Math.min(font.width(stats), data.w() * 3 / 5);
        ui.left(Component.translatable(key), top.left(top.w() - tail - 5), accent);
        ui.right(stats, top.end(tail), WHITE);
        var bottom = data.row(26, 18);
        var hint = pilot && trip.phase() != Voyage.Phase.SYNCING
                ? Component.translatable("starship.cruise.abort", ClientEvents.BRAKE.getTranslatedKeyMessage()) : Component.empty();
        tail = Math.min(font.width(hint), data.w() / 2);
        ui.left(flying ? position : Component.translatable("starship.cruise.hold"), bottom.left(data.w() - tail - 5), MUTED);
        ui.right(hint, bottom.end(tail), WHITE);
    }

    private CruiseHud() {}
}
