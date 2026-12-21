package dev.starship.client;

/** Opt-in totals read on the render thread, outside benchmark timing windows. */
final class MeshStats {
    static final boolean ENABLED = Boolean.getBoolean("starship.profileMeshes");
    static long rebuilds, visits, patches, cells, patchBytes, uploads, shellBakes, shellDraws, blockDraws;

    static String report() {
        return "rebuilds=" + rebuilds + " visits=" + visits + " patches=" + patches + " cells=" + cells
                + " patchBytes=" + patchBytes + " uploads=" + uploads + " shellBakes=" + shellBakes
                + " shellDraws=" + shellDraws + " blockDraws=" + blockDraws;
    }

    private MeshStats() {}
}
