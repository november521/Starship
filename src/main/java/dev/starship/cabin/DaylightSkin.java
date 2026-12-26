package dev.starship.cabin;

import dev.starship.core.design.DaylightSpec;
import dev.starship.core.geometry.Box;
import dev.starship.space.cabin.RoofProfile;
import java.util.List;
import java.util.function.Consumer;

/** Shared DLT1 shell. Only the side slider and the three treads move. */
final class DaylightSkin {
    private static final HullSkin SKIN = new HullSkin("daylight", DaylightDeck.ENVELOPE);
    static final RoofProfile ROOF = SKIN.roof;
    private static final Box CLOSED = door(0, 0);
    private static final Box OPEN = door(DaylightSpec.HATCH_TRAVEL.x(), DaylightSpec.HATCH_TRAVEL.z());
    private static final List<Box> STEPS = List.of(step(0), step(1), step(2));

    private static Box door(double x, double z) {
        double center = DaylightDeck.HATCH_Z + z;
        return new Box(x + 3.875, -.0625, center - 1.0625, x + 4.195, 3.0625, center + 1.0625);
    }

    private static Box step(int i) {
        double x = 4 + .375 * i;
        // Lower the outside tread by 1/32 so a vanilla 0.6 step reaches it from level ground.
        double top = -.328125 * i;
        return new Box(x, top - .24, DaylightDeck.HATCH_Z - 1, x + .375, top, DaylightDeck.HATCH_Z + 1);
    }

    static void query(Box area, boolean open, Consumer<Box> out) {
        SKIN.query(area, out);
        var hatch = open ? OPEN : CLOSED;
        if (area.intersects(hatch)) out.accept(hatch);
        if (open) for (var step : STEPS) if (area.intersects(step)) out.accept(step);
    }

    private DaylightSkin() {}
}
