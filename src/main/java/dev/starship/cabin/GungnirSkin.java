package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.space.cabin.RoofProfile;
import java.util.function.Consumer;

final class GungnirSkin {
    private static final HullSkin SKIN = new HullSkin("gungnir", GungnirDeck.ENVELOPE);
    static final RoofProfile ROOF = SKIN.roof;

    static void query(Box area, Consumer<Box> out) { SKIN.query(area, out); }

    private GungnirSkin() {}
}
