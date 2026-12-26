package probe;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static probe.InstalledCheck.check;

/** Exercise an installed JAR alongside other navigation and collision mixins, without linking to it. */
final class DeckResidentsCheck {
    static final boolean ENABLED = Boolean.getBoolean("probe.deckResidents");
    private static Mob walker;
    private static BlockPos start;
    private static double best = Double.POSITIVE_INFINITY;

    private static Vec3 world(Entity hull, double x, double z) {
        double yaw = Math.toRadians(hull.getYRot());
        return hull.position().add(x * Math.cos(yaw) - z * Math.sin(yaw), 1, z * Math.cos(yaw) + x * Math.sin(yaw));
    }

    static void step(ServerLevel level, int tick) {
        Entity hull = level.getEntity(ClientCheck.deckId);
        if (tick == 84) {
            try {
                var cell = Class.forName("dev.starship.core.geometry.Cell");
                var at = cell.getConstructor(int.class, int.class, int.class).newInstance(-4, 1, -23);
                start = (BlockPos) hull.getClass().getMethod("storage", cell).invoke(hull, at);
            } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
            walker = EntityType.SHEEP.create(level);
            walker.setPos(Vec3.atBottomCenterOf(start));
            check(level.addFreshEntity(walker) && walker.position().distanceTo(world(hull, -4, -22.5)) < .02,
                    "Resident spawn projection");
            check(level.getEntitiesOfClass(Mob.class, new AABB(start)).contains(walker), "Resident local query");
        }
        if (tick == 93) {
            var point = world(hull, 4, -22.5);
            var nav = walker.getNavigation();
            check(nav.moveTo(point.x, point.y, point.z, 1.4) && nav.getPath() != null && nav.getPath().canReach(),
                    "Resident native path");
        }
        check(walker.isAlive() && Math.abs(walker.getY() - hull.getY() - 1) < .01, "Resident lost deck " + walker);
        best = Math.min(best, walker.position().distanceTo(world(hull, 4, -22.5)));
        if (tick == 165) {
            check(best < 1.7, "Resident route, closest " + best);
            walker.discard();
            check(!level.getEntitiesOfClass(Mob.class, new AABB(start).inflate(12)).contains(walker), "Stale binding");
        }
    }

    static String report() { return "native resident path during orbit, closest=" + best + " "; }
    private DeckResidentsCheck() {}
}
