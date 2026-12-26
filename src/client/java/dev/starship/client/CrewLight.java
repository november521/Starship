package dev.starship.client;

import dev.starship.cabin.CabinEntity;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Sample the same local field as the block renderers, at the rendered player's eyes. */
public final class CrewLight {
    private CrewLight() {}

    public static int sample(Player player, float partial, int original) {
        if (player.level() != Minecraft.getInstance().level || player.isRemoved() || player.isSpectator())
            return original;

        // Membership follows the subject, even for an observer outside the ship or aboard another one.
        var ship = CabinEntity.current(player);
        if (ship == null || !ship.plan().starship()) return original;
        var surface = ship.surface();
        if (surface == null) return original;

        // CrewProjection and the hull interpolate in the same frame, including during high flight.
        // Don't carry a sample across an edit, a lift, or a change of vessel.
        var local = localProbe(CabinClient.renderPose(ship, partial), player.getLightProbePosition(partial));
        int light = surface.probeLight(local.x(), local.y(), local.z());
        if (light < 0) return original;
        return LightTexture.pack(player.isOnFire() ? 15 : light, 0);
    }

    static Point localProbe(Pose pose, Vec3 probe) {
        return pose.local(new Point(probe.x, probe.y, probe.z));
    }
}
