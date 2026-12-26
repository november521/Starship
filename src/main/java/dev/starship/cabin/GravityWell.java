package dev.starship.cabin;

import dev.starship.core.geometry.Point;
import java.util.WeakHashMap;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;

/** One transfer at a time through the D4 glass well. A short effect also expires on its own. */
final class GravityWell {
    private static final int DURATION = 100;
    private final WeakHashMap<ServerPlayer, Boolean> released = new WeakHashMap<>();
    private ServerPlayer rider;
    private MobEffectInstance effect;
    private int expires;
    private Vec3 approach;

    private boolean ownsEffect() {
        // Vanilla can update an existing instance in place when another source renews it.
        return rider.getEffect(MobEffects.LEVITATION) == effect && effect.getAmplifier() == 3
                && !effect.isInfiniteDuration() && effect.getDuration() <= expires - rider.tickCount + 1;
    }

    void clear(CabinEntity ship) {
        if (rider == null) return;
        if (ownsEffect()) rider.removeEffect(MobEffects.LEVITATION);
        rider = null;
        approach = null;
        effect = null;
        ship.wellRider(-1);
    }

    private static Point local(CabinEntity ship, ServerPlayer p) {
        return ship.pose().local(new Point(p.getX(), p.getY(), p.getZ()));
    }

    static Vec3 guide(CabinEntity ship, Player p, Vec3 motion) {
        var pad = ship.pose().world(GungnirDeck.WELL);
        double dx = pad.x() - p.getX(), dz = pad.z() - p.getZ();
        double radius = Math.hypot(dx, dz);
        double gap = pad.y() - p.getY();
        if (radius > 3 || gap > 12.1 || gap < -.75) return motion;
        double pull = GungnirDeck.wellPull(radius);
        double up = radius > 1.3 && gap < 2.3 ? 0 : GungnirDeck.wellRise(gap, motion.y);
        return new Vec3(dx * pull, up, dz * pull);
    }

    private static Point landing(Point at) {
        double radius = GungnirDeck.radius(at);
        double k = radius > GungnirDeck.WELL_OFFSET ? GungnirDeck.WELL_OFFSET / radius : 1;
        var pad = GungnirDeck.WELL;
        return new Point(pad.x() + (at.x() - pad.x()) * k, pad.y(), pad.z() + (at.z() - pad.z()) * k);
    }

    /** Roll back only a rider still in the opening. Never undo an unrelated teleport,
     * death or dimension change. Keep glass clearance until the player is out. */
    private void abort(CabinEntity ship, ServerPlayer p, Point at) {
        if (p.level() == ship.level() && p.isAlive() && !p.hasDisconnected() && !p.isPassenger()
                && CabinEntity.current(p) == null && at.y() > -2.1 && at.y() <= .03
                && GungnirDeck.radius(at) < 1.4 && approach != null) {
            var box = p.getBoundingBox().move(approach.subtract(p.position()));
            if (p.level().getWorldBorder().isWithinBounds(box) && p.level().noCollision(p, box)) {
                p.setDeltaMovement(Vec3.ZERO);
                p.resetFallDistance();
                CabinEntity.teleportKeepingLook(p, approach.x, approach.y, approach.z);
            }
        }
        clear(ship);
        released.put(p, true);
    }

    private static net.minecraft.world.phys.BlockHitResult ground(CabinEntity ship) {
        var at = ship.pose().world(GungnirDeck.WELL);
        Vec3 from = new Vec3(at.x(), at.y() - .3, at.z());
        return ship.level().clip(new ClipContext(from, from.add(0, -11.71, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, ship));
    }

    /** Only incoming riders and beam length use the short ground trace. */
    void tick(CabinEntity ship) {
        if (ship.running()) ship.wellDepth(0);
        else if (ship.tickCount == 1 || ship.tickCount % 10 == 0) {
            var hit = ground(ship);
            double depth = ship.getY() - hit.getLocation().y;
            ship.wellDepth(depth < 4 ? 0 : (float) Math.min(12, depth));
        }
        if (!released.isEmpty())
            released.keySet().removeIf(p -> p.level() != ship.level() || GungnirDeck.radius(local(ship, p)) > 2.5);
        var p = rider;
        if (p == null) return;
        var at = local(ship, p);
        if (ship.running() || p.level() != ship.level() || p.isRemoved() || p.hasDisconnected()
                || p.isPassenger() || !ship.admits(p) || !ownsEffect()
                || GungnirDeck.radius(at) > 3 || at.y() < -12.1 || at.y() > .75
                || p.tickCount > expires - 5 || CabinEntity.current(p) != null) {
            abort(ship, p, at);
            return;
        }
        p.resetFallDistance();
        if (at.y() >= -.001) {
            var feet = new Point(at.x(), GungnirDeck.WELL.y(), at.z());
            if (GungnirDeck.exit(feet) && ship.joinAt(p, feet)) clear(ship);
            else abort(ship, p, at);
            return;
        }
        if (at.y() > -2.5 && !ship.freePad(landing(at))) {
            abort(ship, p, at);
            return;
        }
        p.serverLevel().sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY(), p.getZ(),
                3, .38, .1, .38, .018);
        // Vanilla movement reports are authoritative for the approach. Do not send a
        // delayed velocity correction every tick on top of the local levitation step.
        p.setDeltaMovement(guide(ship, p, p.getDeltaMovement()));
    }

    boolean sample(CabinEntity ship, ServerPlayer player, Point at) {
        if (rider == player) return true;
        if (released.containsKey(player) && at.y() < 1) return false;
        var contact = GungnirDeck.contact(at);
        if (contact != null) return ship.joinAt(player, contact);
        if (ship.running() || rider != null || ship.wellDepth() == 0
                || GungnirDeck.radius(at) > GungnirDeck.CAPTURE_RADIUS || at.y() < -ship.wellDepth() - .08
                || at.y() > -2 || player.hasEffect(MobEffects.LEVITATION) || !ship.freePad(landing(at)))
            return false;
        var lift = new MobEffectInstance(MobEffects.LEVITATION, DURATION, 3, false, false, true);
        if (!player.addEffect(lift)) return false;
        if (player.getAbilities().flying) {
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
        }
        approach = player.position();
        rider = player;
        effect = lift;
        expires = player.tickCount + DURATION;
        ship.wellRider(player.getId());
        player.setDeltaMovement(guide(ship, player, player.getDeltaMovement()));
        player.hurtMarked = true;
        return true;
    }

    void release(ServerPlayer p) { released.put(p, true); }
}
