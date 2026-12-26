package dev.starship.client;

import dev.starship.space.cabin.RoofProfile;

/** Lighting for the flight map, evaluated BEFORE the display projection. All
 * distances are world metres. The shadow is independent of the camera and of the
 * vanilla fog distance. Ordinary hull and world shadows belong to the renderer. */
final class FlightShade {
    private final RoofProfile roof;
    private final double cos, sin, drift, strength;
    private final float red, green, blue, skyGain;

    FlightShade(RoofProfile roof, double heading, double sunAngle, float daylight, float rain, boolean shaders) {
        this.roof = roof;
        double angle = Math.toRadians(heading);
        cos = Math.cos(angle);
        sin = Math.sin(angle);
        double elevation = Math.cos(sunAngle);
        // The sun rises along +X. Grazing rays leave the sampled area at dusk.
        drift = Math.sin(sunAngle) / Math.max(.10, elevation);
        strength = .32 * Math.clamp((elevation - .12) * 2.5, 0, 1) * (1 - rain);
        float warmth = (float) Math.clamp(1 - Math.abs(elevation - .14) * 2.4, 0, 1) * (1 - rain);
        // Shader packs grade unlit materials in HDR. Keep the map below
        // emissive intensity and in the scene's day/night brightness range.
        float gain = shaders ? .18f + .23f * (float)Math.max(0, elevation) : 1.15f;
        red = (.68f * daylight + .07f * warmth) * gain;
        green = (.68f * daylight - .045f * warmth) * gain;
        blue = (.65f * daylight + .09f * (1 - daylight) - .125f * warmth) * gain;
        skyGain = .66f * gain;
    }

    /** Soft footprint from the quarter-metre hull mask. Most vertices leave
     * after two comparisons. The penumbra includes half a near-grid sample. */
    float light(double dx, double dz, double gap) {
        if (strength == 0 || gap <= 0 || Math.abs(dz) > 84) return 1;
        double sx = dx - gap * drift;
        if (Math.abs(sx) > 84) return 1;
        double x = sx * cos + dz * sin, z = dz * cos - sx * sin;
        double radius = Math.clamp(3 + gap * .022, 4, 14);
        int cover = 0;
        for (int v = -2; v <= 2; v++) for (int u = -2; u <= 2; u++) {
            if (roof.height(x + u * radius * .5, z + v * radius * .5) > Double.NEGATIVE_INFINITY)
                cover += (3 - Math.abs(u)) * (3 - Math.abs(v));
        }
        return (float)(1 - strength * cover / (81 * (1 + gap / 300)));
    }

    /** The centre clears first. Leave a soft horizon behind columns that
     * are still being built, with no dependence on the player's look angle. */
    static float coverage(float blend, double radius) {
        return coverage(blend, radius, 180);
    }

    static float coverage(float blend, double radius, double aboveGround) {
        double reach = Math.clamp(.45 * aboveGround, 12, 80);
        float f = Math.clamp(2 * blend - 1 + (float)Math.min(1, radius / reach), 0, 1);
        return f * f * (3 - 2 * f);
    }

    int colour(int base, float light, int sky, float haze) {
        float s = light * (1 - haze);
        float fog = skyGain * haze;
        int r = (int)((base >> 16 & 255) * s * red + (sky >> 16 & 255) * fog);
        int g = (int)((base >> 8 & 255) * s * green + (sky >> 8 & 255) * fog);
        int b = (int)((base & 255) * s * blue + (sky & 255) * fog);
        return r << 16 | g << 8 | b;
    }
}
