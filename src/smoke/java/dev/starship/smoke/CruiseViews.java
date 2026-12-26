package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.NavMode;
import dev.starship.client.FlightGroundProbe;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/** Repeatable real camera positions for sky, ship occlusion and the landing handoff. */
final class CruiseViews {
    private static int shot;
    private static final int[] METRES = {80, 545, 1060, 1770, 2450, 3100, 3730, 4090, 4450, 4720, 5070, 5650, 6075};
    private static final String[] NAMES = {"start","bridge","wake","bank","below","side","aft","bow","sea",
            "keel","horizon","approach","brake"};

    static void point(Minecraft mc, CabinEntity ship, double d, int age, boolean reel) throws IOException {
        if (reel) {
            // A continuous orbit is test input only. The game never takes control of mouse aim.
            double t = Math.min(d / 6144, 1);
            mc.player.setYRot(ship.bow() + (float)(47 - 124 * (.5 - .5 * Math.cos(Math.PI * t))));
            mc.player.setXRot((float)(12 + 12 * Math.sin(t * 6.283185)));
            return;
        }
        if (age == 62) ClientSmoke.shot(mc, "climb");
        if (ship.navigation() == NavMode.TURN && age == 145) ClientSmoke.shot(mc, "turn");
        if (ship.navigation() != NavMode.HIGH) return;
        boolean cockpit = d >= 250 && d < 685;
        mc.options.setCameraType(cockpit ? CameraType.FIRST_PERSON : CameraType.THIRD_PERSON_BACK);
        float yaw = cockpit ? 0 : d < 700 ? 47 : d < 1180 ? 25 : d < 2650 ? 47
                : d < 3250 ? -81 : d < 3970 ? -8 : d < 4220 ? 161 : d < 4600 ? -43 : d < 4860 ? -63 : 54;
        mc.player.setYRot(ship.bow() + yaw);
        mc.player.setXRot(cockpit ? 4 : d < 1180 ? 7 : d < 2090 ? 16 : d < 2650 ? 37
                : d < 3250 ? 3 : d < 3970 ? 9 : d < 4220 ? 5 : d < 4600 ? 30 : d < 4860 ? -35 : 6);
        if (shot < METRES.length && d >= METRES[shot]) ClientSmoke.shot(mc, "view-" + NAMES[shot++]);
    }

    private static final StringBuilder descent = new StringBuilder("age,altitude,coverage,terrainFrames,lift\n");
    private static int fullDescent;
    private static float opacity = 1;
    private static int lastBand = 5, rest;
    private static KeyMapping lower;

    /** Exercise the real manual control after R/B on an already mapped endpoint. */
    static boolean descend(Minecraft mc, CabinEntity ship, int age) throws IOException {
        if (lower == null) {
            lower = java.util.Arrays.stream(mc.options.keyMappings)
                    .filter(k -> k.getName().equals("key.starship.descend")).findFirst().orElseThrow();
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            mc.player.setYRot(ship.bow() + 47);
            mc.player.setXRot(26);
            NavigationSmoke.check(FlightGroundProbe.coverage(1) == 1, "no high view at hover");
            lower.setDown(true);
        }
        float alpha = FlightGroundProbe.coverage(1);
        double y = ship.getY();
        int lift = FlightGroundProbe.lift();
        NavigationSmoke.check(lift >= -6 && lift <= 0, "descent meter " + lift);
        if (lift == -6) fullDescent++;
        descent.append(age).append(',').append(y).append(',').append(alpha).append(',')
                .append(FlightGroundProbe.frames()).append(',').append(lift).append('\n');
        NavigationSmoke.check(age < 650 && ship.driving(mc.player) && ship.navigation() == NavMode.MANUAL,
                "manual descent " + y);
        NavigationSmoke.check(alpha <= opacity && opacity-alpha < .043, "abrupt blend " + opacity + " to " + alpha);
        opacity = alpha;
        int band = (int)Math.ceil(alpha*4);
        if (band < lastBand) {
            ClientSmoke.shot(mc,"manual-" + band);
            lastBand = band;
        }
        if (y > ship.cruiseAltitude() - 84) return false;
        lower.setDown(false);
        if (++rest < 45) return false;
        NavigationSmoke.check(alpha == 0 && lastBand == 0, "stale synthetic terrain at " + y);
        NavigationSmoke.check(fullDescent > 100 && lift == 0, "unstable descent meter " + fullDescent + " " + lift);
        Files.writeString(Path.of("descent.csv"), descent);
        return true;
    }

    private CruiseViews() {}
}
