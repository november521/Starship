package dev.starship.smoke;

import static dev.starship.smoke.NavigationSmoke.*;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.NavMode;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.cruise.CruiseCourse;
import dev.starship.cruise.JumpSequence;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;

/** Exercise both inclusive range boundaries via the actual menu on oblique headings. */
final class NavigationRange {
    private static int phase, since, frames;
    private static Point feet;
    private static Pose home;
    private static double previous, roundTrip;
    private static final int MAX = CruiseCourse.MAX_DISTANCE, MIN = JumpSequence.MIN_DISTANCE;
    private static final StringBuilder report = new StringBuilder();

    private static void next(int tick) {
        since = tick;
        phase++;
        frames = 0;
    }

    private static void disabled(Minecraft mc, String value, boolean cruise) {
        input(mc, 0, value);
        check(!press(mc, cruise ? "engage" : "confirm"),
                "admitted out-of-range " + value);
    }

    static void run(Minecraft mc, CabinEntity ship, int tick) throws IOException {
        var mode = ship.navigation();
        int age = tick - since;
        check(age < 800 && ship.driving(mc.player), "range timeout or lost seat " + phase);
        cargo(ship);
        if (feet == null) feet = ship.feet(mc.player);
        check(ship.feet(mc.player).equals(feet), "range feet");
        if (phase >= 2) check(ship.heading() == home.yaw(), "changed heading");
        switch (phase) {
            case 0 -> {
                click(mc, "cruise");
                next(tick);
            }
            case 1 -> {
                if (age == 7) {
                    button(mc, "position");
                    input(mc, 0, "-29999900.5");
                    input(mc, 1, "-29999900.5");
                }
                if (age == 9) ClientSmoke.shot(mc, "nav-long-input");
                if (age == 13) {
                    // Choose bearings where hypot(project(distance)) can exceed the exact input.
                    input(mc, 0, String.valueOf(ship.getX() + 42));
                    input(mc, 1, String.valueOf(ship.getZ() + (ship.plan() == CabinPlan.GUNGNIR ? 32 : 36)));
                }
                if (age == 16) button(mc, "engage");
                if (mode == NavMode.TURN) frames++;
                if (age < 28 || mode != NavMode.MANUAL) return;
                check(frames > 0 && ship.epoch() == 0, "oblique turn");
                // Vanilla suppresses very small final relative moves. Use the authoritative
                // destination for distance checks, and compare both ends independently.
                fixture(mc, p -> home = CabinEntity.current(p).pose());
                check(Math.hypot(ship.getX() - home.x(), ship.getZ() - home.z()) < .004, "client endpoint");
                var angle = Math.toRadians(ship.bow());
                double x = home.x() - MAX * Math.sin(angle), z = home.z() + MAX * Math.cos(angle);
                roundTrip = Math.hypot(x - home.x(), z - home.z());
                System.out.println("G5 range projection " + roundTrip + " bow=" + ship.bow() + " home=" + home);
                tickets(mc, true);
                click(mc, "cruise");
                next(tick);
            }
            case 2 -> {
                if (age == 7) {
                    button(mc, "points");
                    input(mc, 0, "Origin");
                }
                if (age == 12) button(mc, "save");
                if (age == 22) {
                    check(ship.pilotBook().size() == 1, "range mark");
                    button(mc, "ahead");
                    disabled(mc, "7.99", true);
                    disabled(mc, "127.99", false);
                    disabled(mc, "1000001", true);
                    disabled(mc, "1000001", false);
                    input(mc, 0, String.valueOf(MAX));
                }
                if (age == 25) ClientSmoke.shot(mc, "nav-max");
                if (age < 30) return;
                button(mc, "confirm");
                next(tick);
            }
            case 3, 5, 7 -> {
                int transfer = (phase - 1) / 2;
                int expected = phase == 3 ? MAX : phase == 5 ? 0 : MIN;
                double distance = forward(ship, home);
                check(Math.min(Math.abs(distance - previous), Math.abs(distance - expected)) < .01,
                        "intermediate " + distance);
                if (mode.stream()) frames++;
                if (age == 30) {
                    check(mode == NavMode.CHARGE && ship.navigationRange() == (phase == 7 ? MIN : MAX),
                            "range denied or incorrect HUD " + expected + " displayed=" + ship.navigationRange());
                    if (phase == 3) ClientSmoke.shot(mc, "nav-max-charge");
                }
                if (age < 45 || mode != NavMode.MANUAL) return;
                check(ship.epoch() == transfer && Math.abs(distance - expected) < .001 && frames >= 24,
                        "range arrival " + distance + " phase=" + phase);
                fixture(mc, p -> {
                    var actual = CabinEntity.current(p);
                    check(actual.epoch() == transfer && Math.abs(forward(actual, home) - expected) < .001,
                            "server range mismatch");
                });
                tickets(mc, true);
                report.append(" leg").append(transfer).append('=').append(distance).append(" stream=").append(frames);
                System.out.println("G5 range transfer " + transfer + " offset=" + distance + " frames=" + frames);
                previous = distance;
                click(mc, "cruise");
                next(tick);
            }
            case 4, 6, 8 -> {
                if (age == 9) {
                    if (phase == 4) button(mc, "points");
                    else input(mc, 0, phase == 6 ? String.valueOf(MIN) : "8");
                }
                if (phase == 4 && age == 12) ClientSmoke.shot(mc, "nav-million");
                if (age < 16) return;
                button(mc, phase == 8 ? "engage" : "confirm");
                next(tick);
            }
            case 9 -> {
                if (mode.cruise()) frames++;
                if (age < 25 || mode != NavMode.MANUAL) return;
                double shortLeg = forward(ship, home) - MIN;
                check(frames > 0 && Math.abs(shortLeg - 8) < .004 && ship.epoch() == 3, "8-block leg " + shortLeg);
                fixture(mc, p -> check(Math.abs(forward(CabinEntity.current(p), home) - MIN - 8) < 1e-6, "short server leg"));
                tickets(mc, true);
                Files.writeString(Path.of("result.txt"), "PASS " + System.getProperty("starship.g0") + " oblique bow="
                        + ship.bow() + " projected=" + roundTrip + " rejected 7.99/127.99/1000001, full range + return via mark + min"
                        + report + " short cruise=" + shortLeg + " seat, feet, altitude, heading, gold, zero leases " + ship.getUUID());
                mc.stop();
            }
        }
    }

    private NavigationRange() {}
}
