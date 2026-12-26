package dev.starship.client.ui;

import dev.starship.cruise.CruiseCourse;
import dev.starship.cruise.JumpSequence;

/** Pure client-side geometry for the preview only. The server resolves the submitted target again. */
public record RoutePreview(double x, double z, double distance, int bearing) {
    public static RoutePreview ahead(double x, double z, float bow, String input) {
        try {
            double metres = Double.parseDouble(input), angle = Math.toRadians(bow);
            if (!Double.isFinite(metres) || metres < 0) return null;
            // Do not invert projected X/Z to reconstruct the length of a maximum-range oblique leg.
            return new RoutePreview(x - metres * Math.sin(angle), z + metres * Math.cos(angle),
                    metres, heading(bow));
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    public static RoutePreview coordinates(double x, double z, String targetX, String targetZ) {
        try {
            return to(x, z, Double.parseDouble(targetX), Double.parseDouble(targetZ));
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    public static RoutePreview to(double x, double z, double tx, double tz) {
        double d = Math.hypot(tx - x, tz - z);
        if (!Double.isFinite(d)) return null;
        int bearing = Math.floorMod((int)Math.round(Math.toDegrees(Math.atan2(tx - x, z - tz))), 360);
        return new RoutePreview(tx, tz, d, bearing);
    }

    public static int heading(float bow) { return Math.floorMod(Math.round(bow + 180), 360); }
    public static String digits(int angle) { return (angle < 10 ? "00" : angle < 100 ? "0" : "") + angle; }
    public static String degrees(int angle) { return digits(angle) + "°"; }

    /** Use the same rounding at negative half-tenths on the HUD, in the editor and on the chart. */
    public static String decimal(double value) {
        long n = Math.round(Math.abs(value) * 10);
        return (value < 0 && n != 0 ? "-" : "") + n / 10 + "." + n % 10;
    }

    public String rangeLabel() {
        long metres = Math.round(distance);
        if (metres == 8 && !cruise()) return "< 8";
        if (metres == JumpSequence.MIN_DISTANCE && !jump()) return "< " + metres;
        if (metres == CruiseCourse.MAX_DISTANCE && !cruise()) return "> " + metres;
        return Long.toString(metres);
    }

    public boolean cruise() { return distance >= 8 - 1e-7 && distance <= CruiseCourse.MAX_DISTANCE + 1e-7; }
    public boolean jump() { return cruise() && distance >= JumpSequence.MIN_DISTANCE - 1e-7; }
}
