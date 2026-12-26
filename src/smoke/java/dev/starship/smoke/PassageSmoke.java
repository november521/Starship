package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinColumns;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.DeckResidents;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class PassageSmoke {
    private static final Cell PLATE = new Cell(2, 0, 3);
    private static CabinEntity hull;
    private static Entity ball, stand;
    private static Vec3 reverse;
    private static Vec3 outside;

    private static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException("Passage " + reason);
    }

    private static Vec3 at(double x, double y, double z) {
        var p = hull.pose().world(new Point(x, y, z));
        return new Vec3(p.x(), p.y(), p.z());
    }

    private static void spawn(ServerLevel level) {
        hull = Starship.CABIN.get().create(level);
        hull.moveTo(.5, -32, .5, 37, 0);
        check(hull.prepare(false, CabinPlan.OPEN_HANGAR) && level.addFreshEntity(hull) && hull.prepareUse(), "open bay");
        double edge = hull.plan().opening.edge();
        ball = EntityType.SNOWBALL.create(level);
        ball.setNoGravity(true);
        ball.setPos(at(0, 2, edge - 2));
        reverse = at(0, 0, 0).subtract(at(0, 0, .6));
        ball.setDeltaMovement(reverse.scale(-1));
        check(level.addFreshEntity(ball) && !DeckResidents.aboard(ball), "premature capture");
        check(level.setBlockAndUpdate(hull.storage(PLATE), Blocks.STONE_PRESSURE_PLATE.defaultBlockState()), "plate");
        stand = EntityType.ARMOR_STAND.create(level);
        stand.setPos(at(2, .25, 3.5));
        check(level.addFreshEntity(stand) && DeckResidents.aboard(stand), "world spawn");
    }

    private static void test(ServerLevel level, int tick) {
        switch (tick) {
            case 50 -> spawn(level);
            case 59 -> {
                check(DeckResidents.aboard(ball) && ball.isAlive(), "missed aperture " + ball);
                ball.setDeltaMovement(reverse);
                check(level.getBlockState(hull.storage(PLATE)).getValue(BlockStateProperties.POWERED), "plate inactive");
                outside = at(23, 3, 0);
                stand.setNoGravity(true);
                stand.setDeltaMovement(Vec3.ZERO);
                stand.setPos(outside);
            }
            case 79 -> {
                check(!DeckResidents.aboard(ball) && ball.isAlive(), "exit failed");
                check(!DeckResidents.aboard(stand) && stand.position().distanceTo(outside) < .001, "teleport reversed");
                check(hull.residentMetrics().active() == 0 && level.getEntitiesOfClass(Entity.class,
                        new AABB(hull.storage(PLATE))).isEmpty(), "stale references");
                ball.discard();
                stand.discard();
            }
            case 98 -> {
                check(!level.getBlockState(hull.storage(PLATE)).getValue(BlockStateProperties.POWERED), "plate stuck");
                hull.discard();
                check(CabinColumns.of(level).size() == 0, "leaked storage");
            }
        }
    }

    static void step(Minecraft mc, int tick) throws IOException {
        if (tick == 15) mc.player.connection.sendCommand("tp @s 0 -24 0 0 0");
        if (tick == 50 || tick == 59 || tick == 79 || tick == 98) {
            var server = mc.getSingleplayerServer();
            server.submit(() -> test(server.overworld(), tick)).join();
        }
        if (tick == 110) {
            Files.writeString(Path.of("result.txt"), "PASS 37 degree gangway, external projectile entry and exit, "
                    + "native pressure plate, external teleport, release and cleanup");
            mc.stop();
        }
    }

    private PassageSmoke() {}
}
