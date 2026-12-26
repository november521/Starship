package dev.starship.client;

/** Check both slider states independently in the main and Iris shadow passes. */
public final class DaylightDraws {
    private static int views, shadows, deployed, retracted;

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
