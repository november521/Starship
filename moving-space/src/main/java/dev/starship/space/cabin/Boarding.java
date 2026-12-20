package dev.starship.space.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.util.function.Predicate;

/** Find supported feet, including after players have covered the original deck with a second floor. */
public final class Boarding {
    private static final int[] COLUMNS = {0, 1, -1, 2, -2, 3, -3};
    private static final int[] ROWS = {-2, -1, 0, 1, 2, 3, -3, -4};

    public static Walker find(Deck deck, Point saved, Predicate<Box> occupied) {
        if (saved != null) {
            Walker restored = candidate(deck, saved, !deck.fits(saved), occupied);
            // A saved jump may be airborne. Resume from the saved position and let gravity act.
            if (restored != null) return restored;
        }
        for (int pass = 0; pass < 2; pass++) {
            boolean crouched = pass != 0;
            for (int z : ROWS) for (int x : COLUMNS) {
                var at = new Point(x, 0, z + .5);
                Walker body = candidate(deck, at, crouched, occupied);
                if (body != null) return body;
            }
            for (int z : ROWS) for (int x : COLUMNS) {
                for (int y = 0; y < Deck.HEIGHT - 1; y++) {
                    for (var part : deck.shape(new Cell(x, y, z)).solid()) {
                        var at = new Point(x, y + part.maxY(), z + .5);
                        Walker body = candidate(deck, at, crouched, occupied);
                        if (body != null && body.supported()) return body;
                    }
                }
            }
        }
        return null;
    }

    private static Walker candidate(Deck deck, Point feet, boolean crouch, Predicate<Box> occupied) {
        if (!deck.fits(feet.x(), feet.y(), feet.z(), Walker.RADIUS, crouch ? Walker.CROUCH_HEIGHT : Walker.HEIGHT))
            return null;
        var body = new Walker(feet);
        body.step(deck, crouch ? Walker.SNEAK : 0, 0);
        return occupied.test(body.bounds()) ? null : body;
    }

    private Boarding() {}
}
