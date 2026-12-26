package dev.starship.client;

/** Test source set only. Read the render-thread counters from a fresh profile-enabled client. */
public final class FormationDraws {
    public static long hulls() { return MeshStats.shellDraws; }
    public static long bakes() { return MeshStats.shellBakes; }
    public static long pages() { return MeshStats.blockDraws; }
    public static long partial() { return MeshStats.patches; }
    public static long builds() { return MeshStats.rebuilds; }
    public static long bytes() { return MeshStats.uploads; }
    private FormationDraws() {}
}
