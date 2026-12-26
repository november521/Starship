package dev.starship.client;

/** Counts actual submitted quads in the integrated client, including Iris' separate shadow map. */
public final class GungnirDraws {
    private static int rooms, frames, solid, largestMain, smallestMain = Integer.MAX_VALUE;

    public static void watch() {
        HullView.observer = (shadow, room, submitted, total) -> {
            if (shadow && submitted != total)
                throw new IllegalStateException("Culled shadow geometry " + submitted + "/" + total);
            if (total < 10000) return; // transparent window pass
            solid = total;
            if (shadow) {
                if ((rooms & (1 << room)) == 0)
                    System.out.println("G1 shadow opaque faces=" + submitted + " room=" + room);
                rooms |= 1 << room;
                frames++;
            } else {
                largestMain = Math.max(largestMain, submitted);
                smallestMain = Math.min(smallestMain, submitted);
            }
        };
    }

    public static String result(boolean iris) {
        if (solid == 0 || largestMain == 0 || largestMain >= solid || smallestMain >= largestMain)
            throw new IllegalStateException("Main-view culling not exercised");
        if (iris && rooms != 31) throw new IllegalStateException("Expected exterior and D1..4 shadow views, got " + rooms);
        return "main=" + smallestMain + ".." + largestMain + "/" + solid + " shadowFrames=" + frames
                + " shadowViews=" + Integer.bitCount(rooms);
    }

    private GungnirDraws() {}
}
