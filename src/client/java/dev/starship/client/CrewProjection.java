package dev.starship.client;

import dev.starship.cabin.CabinEntity;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.space.cabin.Walker;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.Vec3;

/** Synchronize both interpolation endpoints. Ship speed and yaw must not animate a stationary passenger's legs. */
final class CrewProjection {
    final CabinEntity ship;
    private final int session;
    private final int epoch;
    private Point feet, lastWorld;
    private float body, head, pitch;
    private double stride;
    private double peak;
    private boolean supported;

    CrewProjection(CabinEntity ship, Player player) {
        this.ship = ship;
        session = ship.session(player);
        epoch = ship.epoch();
    }

    boolean applies(CabinEntity cabin, Player player) {
        return cabin == ship && session == ship.session(player) && epoch == ship.epoch();
    }

    /** A long render pause can apply several ship packets before the next player projection.
     * The previous position belongs to exactly one boarding session and one voyage epoch.
     * A teleport of the player, even if the old crew list is still present, invalidates it.
     */
    boolean atPreviousPosition(CabinEntity cabin, Player player) {
        return lastWorld != null && applies(cabin, player)
                && player.distanceToSqr(lastWorld.x(), lastWorld.y(), lastWorld.z()) < 1;
    }

    void update(Player player) {
        boolean self = player == Minecraft.getInstance().player;
        if (!self && ship.advanceRemote(player, feet == null)) {
            feet = null;
            stride = 0;
        }
        var state = ship.motion(player);
        var next = state.feet();
        var at = ship.pose().world(next);
        player.setDeltaMovement(Vec3.ZERO);
        CabinEntity.applyFooting(player, state.supported());
        player.resetFallDistance();
        if (player.isSprinting() != state.sprinting()) player.setSprinting(state.sprinting());
        player.setPose(state.crouching() ? net.minecraft.world.entity.Pose.CROUCHING : net.minecraft.world.entity.Pose.STANDING);
        player.setPos(at.x(), at.y(), at.z());
        lastWorld = at;
        float relative = self ? Mth.wrapDegrees(player.getYRot() - ship.heading()) : ship.viewYaw(player);
        if (!self) {
            player.setYRot(ship.heading() + relative);
            player.setXRot(ship.viewPitch(player));
        }
        if (feet == null || Math.abs(next.y() - feet.y()) > 3) {
            player.setOldPosAndRot();
            feet = next;
            peak = next.y();
            body = head = relative;
            pitch = player.getXRot();
        } else {
            // Camera reads xo, the player model reads xOld. Use the hull's previous pose for both.
            var old = new Pose(ship.xOld, ship.yOld, ship.zOld, ship.yRotO).world(feet);
            player.xo = player.xOld = old.x();
            player.yo = player.yOld = old.y();
            player.zo = player.zOld = old.z();
        }
        if (!self) player.xRotO = pitch;
        player.yHeadRotO = ship.yRotO + head;
        player.yBodyRotO = ship.yRotO + body;
        double dx = next.x() - feet.x(), dz = next.z() - feet.z();
        double distance = Math.hypot(dx, dz);
        float target = relative;
        if (distance > .025 && !player.swinging) {
            float along = (float) Math.toDegrees(Math.atan2(-dx, dz));
            if (Math.abs(Mth.wrapDegrees(along - relative)) > 95) along += 180;
            target += Mth.clamp(Mth.wrapDegrees(along - relative), -50, 50);
        }
        body = Mth.rotLerp(.35f, body, target);
        body = relative + Mth.clamp(Mth.wrapDegrees(body - relative), -55, 55);
        if (ship.driving(player)) {
            body = 90;
            relative = body + Mth.clamp(Mth.wrapDegrees(relative - body), -75, 75);
        }
        head = relative;
        pitch = player.getXRot();
        player.yBodyRot = ship.heading() + body;
        player.yHeadRot = ship.heading() + head;
        float walking = state.supported() ? (float) Math.min(.35, distance) : 0;
        player.walkAnimation.update(Math.min(1, walking * 4), .4f);
        player.walkDist = player.walkDistO + walking * .6f;
        player.bob = Mth.lerp(.4f, player.oBob, state.crouching() ? 0 : Math.min(.1f, walking));
        footsteps(player, state, walking);
        feet = next;
        supported = state.supported();
    }

    private void footsteps(Player player, Walker.State state, float walking) {
        var at = state.feet();
        peak = Math.max(peak, at.y());
        if (!state.supported()) return;
        boolean landing = !supported && peak - at.y() > .35;
        peak = at.y();
        if (player.isSilent() || state.crouching()) {
            stride = 0;
            return;
        }
        stride += walking;
        if (!landing && stride < 1.65) return;
        stride = 0;
        var cell = ship.supportingCell(at);
        var block = cell == null ? null : ship.blocks().get(cell);
        var pos = block == null ? null : ship.storage(cell);
        var sound = pos == null ? SoundType.METAL : block.getSoundType(ship.level(), pos, player);
        Minecraft.getInstance().level.playLocalSound(player, landing ? sound.getFallSound() : sound.getStepSound(),
                SoundSource.PLAYERS, (landing ? .24f : .15f) * sound.getVolume(), sound.getPitch());
    }
}
