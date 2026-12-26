package dev.starship.client;

import dev.starship.cabin.CabinEntity;

/** Read-only counters. Deliberately absent from the distribution. */
public final class FlightGroundProbe {
    public static int dh() { return FlightGround.dhColumns(); }
    public static int local() { return FlightGround.localColumns(); }
    public static int frames() { return FlightGround.frames(); }
    public static int tiles() { return FlightGround.tileCount(); }
    public static int view(CabinEntity ship) { return FlightGround.limit(ship); }
    public static boolean advanced() { return FlightBackdrop.available() && FlightWake.available(); }
    public static int uploads() { return FlightBackdrop.uploads(); }
    public static int lift() { return FlightGround.motion().lift(); }
    public static float coverage(float f) { return FlightGround.motion().coverage(f); }
    public static float power(float f) { return FlightGround.motion().power(f); }
    public static double x(float f) { return FlightGround.motion().x(f); }
    public static double z(float f) { return FlightGround.motion().z(f); }
    private FlightGroundProbe() {}
}
