package dev.starship.space.cabin;

/** A sampled immersion depth and current, in deck axes. An absent contact means a dry step. */
public record FluidContact(double depth, boolean lava, double x, double y, double z) {
    @FunctionalInterface
    public interface Sampler {
        FluidContact sample(double x, double y, double z, double radius, double height);
    }

    public FluidContact {
        if (!(depth > 0) || !Double.isFinite(depth + Math.abs(x) + Math.abs(y) + Math.abs(z)))
            throw new IllegalArgumentException("Invalid fluid contact");
    }
}
