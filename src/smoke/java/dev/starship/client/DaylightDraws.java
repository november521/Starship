package dev.starship.client;

import dev.starship.cabin.CabinEntity;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Check Daylight's bridge panel and both slider states in the main and Iris shadow passes. */
public final class DaylightDraws {
    private static int views, shadows, deployed, retracted;

    public static void checkPanel(Screen screen, CabinEntity ship) {
        if (!(screen instanceof CabinPanel panel) || panel.ship != ship
                || !panel.getTitle().equals(Component.translatable("entity.starship.daylight"))) {
            String actual = screen == null ? "closed" : screen.getClass().getSimpleName() + " " + screen.getTitle();
            throw new IllegalStateException("Expected Daylight overview for " + ship.getUUID() + ", got " + actual);
        }
    }

    public static void watch() {
        HullView.observer = (shadow, view, submitted, expected) -> {
            if (view != -2 && view != -3) return;
            if (submitted != expected || submitted <= 0)
                throw new IllegalStateException("Incomplete Daylight hull " + submitted + "/" + expected);
            int mask = view == -2 ? 1 : 2;
            if (view == -2) deployed = submitted;
            else retracted = submitted;
            if (shadow) shadows |= mask;
            else views |= mask;
        };
    }

    public static String result(boolean iris) {
        if (views != 3 || deployed <= retracted || iris && shadows != 3)
            throw new IllegalStateException("Missing Daylight views " + views + "/" + shadows);
        return "quads open=" + deployed + " closed=" + retracted + " shadowStates=" + Integer.bitCount(shadows);
    }

    private DaylightDraws() {}
}
