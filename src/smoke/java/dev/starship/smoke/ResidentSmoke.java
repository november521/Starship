package dev.starship.smoke;

import dev.starship.cabin.CabinColumns;
import dev.starship.cabin.CabinEntity;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;

final class ResidentSmoke {
    private static final Cell EGG = new Cell(1, 0, 2), STAND = new Cell(-1, 0, 2);
    private static final Path SAVE = Path.of("residents-world.txt");
    private static UUID id, pig, stand;
    private static int arrived;
    private static double maxError;
    private static Mob walker;
    private static double closest = 100, detour;
    private static int nodes;
    private static Entity thrown;
    private static int hits;

    private static void impact(ProjectileImpactEvent event) {
        if (event.getProjectile() != thrown) return;
        var hull = ship((ServerLevel) thrown.level());
        check(event.getRayTraceResult() instanceof BlockHitResult hit
                && hit.getBlockPos().equals(hull.storage(new Cell(0, 1, 8)))
                && hit.getLocation().distanceToSqr(thrown.position()) < 3, "wrong impact " + event.getRayTraceResult());
        ++hits;
    }

    private static void shoot(ServerLevel level) {
        var hull = ship(level);
        NeoForge.EVENT_BUS.addListener(ResidentSmoke::impact);
        thrown = EntityType.SNOWBALL.create(level);
        var from = hull.pose().world(new Point(5, 1.65, 8.5));
        var to = hull.pose().world(new Point(0, 1.65, 8.5));
        thrown.setPos(from.x(), from.y(), from.z());
        thrown.setDeltaMovement(new Vec3(to.x()-from.x(), 0, to.z()-from.z()).scale(.25));
        check(level.addFreshEntity(thrown), "projectile admission");
    }

    private static void obstacle(ServerLevel level) {
        var hull = ship(level);
        for (int z = 7; z <= 9; z++) for (int y = 0; y < 2; y++)
            check(level.setBlockAndUpdate(hull.storage(new Cell(0,y,z)), Blocks.STONE.defaultBlockState()), "wall");
        walker = EntityType.COW.create(level);
        var from = hull.pose().world(new Point(-5, 0, 8.5));
        walker.setPos(from.x(), from.y(), from.z());
        check(level.addFreshEntity(walker), "admission");
    }

    private static void navigate(ServerLevel level, int tick) {
        var hull = ship(level);
        if (tick == 131) {
            var to = hull.pose().world(new Point(5, 0, 8.5));
            var nav = walker.getNavigation();
            check(nav.moveTo(to.x(), to.y(), to.z(), 1.35), "no path " + at(hull,walker) + " ground=" + walker.onGround());
            var path = nav.getPath();
            check(path != null && path.canReach(), "unreachable " + path);
            nodes = path.getNodeCount();
        }
        var p = at(hull, walker);
        check(p.y() > -.001 && p.y() < 1 && (Math.abs(p.x()) >= .949 || Math.abs(p.z()-8.5) >= 1.949),
                "walked through wall " + p);
        detour = Math.max(detour, Math.abs(p.z() - 8.5));
        closest = Math.min(closest, Math.hypot(p.x() - 5, p.z() - 8.5));
        if (tick == 227) {
            check(detour >= 1.949 && closest < 1.6, "failed route " + p + " closest " + closest + " detour " + detour);
            walker.discard();
        }
    }
    private static final String NAME = "Orbital resident";

    private static void check(boolean value, String message) {
        if (!value) throw new IllegalStateException("Resident " + message);
    }

    static String reopen(Minecraft mc) throws IOException {
        var lines = Files.readAllLines(SAVE);
        String name = lines.getFirst();
        check(name.matches("FlightTest-[0-9]+"), "unsafe fixture");
        id = UUID.fromString(lines.get(1));
        pig = UUID.fromString(lines.get(2));
        stand = UUID.fromString(lines.get(3));
        mc.createWorldOpenFlows().openWorld(name, () -> { throw new IllegalStateException("load failed"); });
        return name;
    }

    private static Point at(CabinEntity ship, Entity entity) {
        check(entity != null && entity.isAlive() && entity.isAddedToLevel(), "missing entity " + entity);
        check(!CabinColumns.reserved(entity.chunkPosition().toLong()), "storage leak");
        return ship.pose().local(new Point(entity.getX(), entity.getY(), entity.getZ()));
    }

    private static CabinEntity ship(ServerLevel level) {
        return (CabinEntity) level.getEntity(id);
    }

    private static <T extends Entity> T one(ServerLevel level, Class<T> type) {
        var entities = level.getEntitiesOfClass(type, ship(level).getBoundingBox().inflate(10));
        check(entities.size() == 1, "expected one " + type + " in world, got " + entities);
        return entities.getFirst();
    }

    private static void verify(ServerLevel level) {
        var hull = ship(level);
        var animal = (Mob) level.getEntity(pig);
        var decoration = level.getEntity(stand);
        var p = at(hull, animal);
        var s = at(hull, decoration);
        maxError = Math.max(maxError, Math.hypot(s.x() + 1, s.z() - 2.5));
        check(maxError < .001 && Math.abs(s.y()) < .001 && Math.abs(p.y()) < .001, "deck height " + s + ", " + p);
        check(animals(level, hull) == 1 && animal.hasCustomName() && NAME.equals(animal.getCustomName().getString()), "name or query");
    }

    private static int animals(ServerLevel level, CabinEntity hull) {
        return level.getEntitiesOfClass(Mob.class, new AABB(hull.storage(EGG)).inflate(2)).size();
    }

    static void step(Minecraft mc, int tick, boolean reload, String world) throws IOException {
        var server = mc.getSingleplayerServer();
        var p = mc.player;
        var cabin = CabinClient.active();
        if (reload) {
            if (tick == 60) {
                check(cabin != null && cabin.getUUID().equals(id), "ship on load");
                p.connection.sendCommand("starship g0 orbit");
            }
            if (tick >= 83 && tick <= 157) server.submit(() -> verify(server.overworld())).join();
            if (tick == 165) {
                Files.writeString(Path.of("result.txt"), "PASS cold restart, same pig and armor stand UUID, name, floor, turn error=" + maxError);
                mc.stop();
            }
            return;
        }
        switch (tick) {
            case 15 -> p.connection.sendCommand("tp @s 0 -24 0 0 0");
            case 35 -> p.connection.sendCommand("starship g0 hangar");
            case 45 -> p.connection.sendCommand("gamemode survival");
            case 49 -> WorkshopSmoke.hold(mc, "minecraft:item_frame 2");
            case 56 -> FreedomSmoke.use(mc, cabin, new Cell(0,0,1), 0);
            case 65 -> {
                check(p.getMainHandItem().is(Items.ITEM_FRAME) && p.getMainHandItem().getCount() == 2,
                        "unsupported anchor consumed");
                id = cabin.getUUID();
                WorkshopSmoke.hold(mc, "minecraft:pig_spawn_egg 2");
            }
            case 80 -> FreedomSmoke.use(mc, cabin, EGG, 0);
            case 88 -> {
                check(p.getMainHandItem().getCount() == 1, "egg cost " + p.getMainHandItem());
                server.submit(() -> {
                    var level = server.overworld();
                    var animal = one(level, Pig.class);
                    pig = animal.getUUID();
                    animal.setCustomName(Component.literal(NAME));
                    animal.setNoAi(true);
                    check(animals(level, ship(level)) == 1, "local query");
                }).join();
                WorkshopSmoke.hold(mc, "minecraft:armor_stand 2");
            }
            case 102 -> FreedomSmoke.use(mc, cabin, STAND, 0);
            case 112 -> {
                check(p.getMainHandItem().getCount() == 1, "stand cost " + p.getMainHandItem());
                p.connection.sendCommand("gamemode creative");
            }
            case 119 -> {
                server.submit(() -> {
                    var level = server.overworld();
                    stand = one(level, ArmorStand.class).getUUID();
                    obstacle(level);
                    verify(level);
                }).join();
                WorkshopSmoke.hold(mc, "minecraft:air");
                p.connection.sendCommand("starship g0 orbit");
            }
            case 137 -> server.submit(() -> shoot(server.overworld())).join();
            case 149 -> server.submit(() -> check(hits == 1 && thrown.isRemoved(), "impact count " + hits)).join();
            case 184 -> ClientSmoke.shot(mc, "residents");
            case 239 -> p.connection.sendCommand("starship g0 stop");
            case 259 -> p.connection.sendCommand("starship g0 transfer");
        }
        if (tick >= 131 && tick <= 227) server.submit(() -> navigate(server.overworld(), tick)).join();
        if (tick >= 140 && tick < 230) {
            server.submit(() -> verify(server.overworld())).join();
            var entities = mc.level.getEntitiesOfClass(ArmorStand.class, p.getBoundingBox().inflate(10));
            check(entities.size() == 1, "client lost stand");
            var at = at(cabin, entities.getFirst());
            check(Math.hypot(at.x()+1, at.z()-2.5) < .02 && Math.abs(at.y()) < .02, "client drift " + at);
        }
        if (tick > 270) {
            check(tick < 1200, "transfer stalled");
            if (cabin != null && cabin.epoch() == 1
                    && server.submit(() -> !ship(server.overworld()).travelling()).join() && ++arrived == 30) {
                server.submit(() -> verify(server.overworld())).join();
                Files.write(SAVE, List.of(world, id.toString(), pig.toString(), stand.toString()));
                Files.writeString(Path.of("result.txt"), "PASS survival inventory frame/egg/stand=2/1/1, spawn egg, armor stand, native snowball impact, 90 turning samples, local query, 4096 transfer, error=" + maxError
                        + ", native AI nodes=" + nodes + " detour=" + detour + " closest=" + closest);
                mc.stop();
            }
        }
    }

    private ResidentSmoke() {}
}
