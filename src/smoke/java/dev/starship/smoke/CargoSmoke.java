package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.LooseCargo;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.platform.ArrivalTickets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Moving, clipped and transferred vanilla entities, including original UUIDs after a cold restart. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
final class CargoSmoke {
    private static final Path SAVE = Path.of("cargo-save.txt");
    private static final Cell STEP = new Cell(2, 0, 1);
    private static UUID cabin, load, incoming, outgoing;
    private static int time, waits, samples, shown;
    private static double drift, oldX, oldZ;

    private static Vec3 launch, slide;
    private static double releaseSpeed, error;
    private static UUID slider;
    private static int iceSamples;

    @SubscribeEvent public static void beforeMove(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ItemEntity item) || item.level().isClientSide) return;
        if (item.getUUID().equals(outgoing) && LooseCargo.aboard(item)) launch = item.getDeltaMovement();
        if (item.getUUID().equals(slider) && item.onGround() && iceSamples < 3) slide = item.getDeltaMovement();
    }

    @SubscribeEvent public static void afterMove(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof ItemEntity item) || !(item.level() instanceof ServerLevel level)) return;
        if (slide != null && item.getUUID().equals(slider)) {
            double speed = item.getDeltaMovement().horizontalDistance();
            check(Math.abs(speed - slide.horizontalDistance() * (.98f * .98f)) < 1e-6 && speed > .02, "wrong ice drag " + speed);
            slide = null;
            iceSamples++;
        }
        if (launch == null || !item.getUUID().equals(outgoing) || LooseCargo.aboard(item)) return;
        var ship = (CabinEntity) level.getEntity(cabin);
        var at = local(ship, item);
        check(ship.running() && at.z() < -4.56 && at.y() > .1, "release at " + at);
        // Independently compute the displacement of this spot about the centre of the 60-block orbit.
        double angle = Math.toRadians(ship.heading());
        double prior = angle - Math.toRadians(.6);
        double dx = at.x() * (Math.cos(angle) - Math.cos(prior)) - (60 + at.z()) * (Math.sin(angle) - Math.sin(prior));
        double dz = at.x() * (Math.sin(angle) - Math.sin(prior)) + (60 + at.z()) * (Math.cos(angle) - Math.cos(prior));
        releaseSpeed = Math.hypot(dx, dz);
        var after = item.getDeltaMovement();
        error = Math.hypot(after.x - (dx + launch.x) * .98f, after.z - (dz + launch.z) * .98f);
        check(error < 1e-5, "wrong departure velocity " + after + " residual " + error);
        launch = null;
    }

    private static void check(boolean pass, String why) {
        if (!pass) throw new IllegalStateException("Cargo tick " + time + " " + why);
    }

    static String reopen(Minecraft mc) throws IOException {
        var data = Files.readAllLines(SAVE);
        var name = data.getFirst();
        check(name.matches("FlightTest-[0-9]+"), "unexpected fixture");
        cabin = UUID.fromString(data.get(1));
        load = UUID.fromString(data.get(2));
        incoming = UUID.fromString(data.get(3));
        outgoing = UUID.fromString(data.get(4));
        mc.createWorldOpenFlows().openWorld(name, () -> { throw new IllegalStateException("load"); });
        return name;
    }

    private static Point local(CabinEntity ship, Entity item) {
        return ship.pose().local(new Point(item.getX(), item.getY(), item.getZ()));
    }

    private static void serverItems(ServerLevel level, CabinEntity ship, boolean all) {
        check(level.getEntity(load) instanceof ItemEntity item && LooseCargo.aboard(item)
                && item.getItem().is(Items.GOLD_INGOT) && item.getItem().getCount() == 13, "missing load");
        if (!all) return;
        check(level.getEntity(incoming) instanceof ItemEntity in && LooseCargo.aboard(in)
                && in.getItem().is(Items.LAPIS_LAZULI) && in.getItem().getCount() == 5, "missed outside toss");
        check(level.getEntity(outgoing) instanceof ItemEntity out && !LooseCargo.aboard(out)
                && out.getItem().is(Items.AMETHYST_SHARD) && out.getItem().getCount() == 1
                && Math.abs(out.getY() + 60) < .002, "outgoing entity not on terrain");
        int gold = 0, blue = 0, crystal = 0;
        for (var e : level.getAllEntities()) {
            if (!(e instanceof ItemEntity drop) || !e.isAlive()) continue;
            var stack = drop.getItem();
            if (stack.is(Items.GOLD_INGOT)) gold += stack.getCount();
            if (stack.is(Items.LAPIS_LAZULI)) blue += stack.getCount();
            if (stack.is(Items.AMETHYST_SHARD)) crystal += stack.getCount();
        }
        check(gold == 13 && blue == 5 && crystal == 1, "incorrect totals " + gold + "/" + blue + "/" + crystal);
        check(ship.epoch() == 1 && !ship.travelling(), "transfer");
        check(ArrivalTickets.reservedColumns(level.getServer()) == 0, "ticket leak");
    }

    private static void observe(CabinEntity ship, Entity item, double y) {
        check(item instanceof ItemEntity && item.getUUID().equals(load), "no client cargo");
        var p = local(ship, item);
        drift = Math.max(drift, Math.max(Math.abs(p.y() - y), Math.hypot(p.x() - 2, p.z() - 1.5)));
        samples++;
        check(drift < .002, "local drift " + p + " " + drift);
    }

    static void step(Minecraft mc, boolean reload) throws IOException {
        var p = mc.player;
        var server = mc.getSingleplayerServer();
        var uid = p.getUUID();
        var active = CabinClient.active();
        time++;
        if (reload) {
            if (time == 85) {
                if (active == null || !active.getUUID().equals(cabin) || !active.isPilot(p))
                    throw new IllegalStateException("Cargo rejoin " + p.position() + " " + CatchupSmoke.diagnostic(mc, cabin));
                shown = server.submit(() -> {
                    var level = server.overworld();
                    var ship = (CabinEntity) level.getEntity(cabin);
                    serverItems(level, ship, true);
                    return level.getEntity(load).getId();
                }).join();
                p.connection.sendCommand("starship g0 orbit");
            }
            if (time > 94) observe(active, mc.level.getEntity(shown), 0);
            if (time == 140) {
                Files.writeString(Path.of("result.txt"), "PASS cargo cold restart, two attached and one on terrain with original UUIDs. orbit samples="
                        + samples + " localDrift=" + drift);
                mc.stop();
            }
            return;
        }
        if (time == 1) Files.deleteIfExists(SAVE);
        if (time == 18) {
            cabin = server.submit(() -> {
                var player = server.getPlayerList().getPlayer(uid);
                var level = server.overworld();
                var ship = Starship.CABIN.get().create(level);
                ship.moveTo(.5, -40, .5, 0, 0);
                check(ship.prepareDock(player, CabinPlan.DOCK) && level.addFreshEntity(ship) && ship.board(player), "dock");
                return ship.getUUID();
            }).join();
        }
        if (time < 46) return;
        if (time >= 264 && time <= 390 && (active == null || time == 390 && (active.epoch() != 1 ||
                server.submit(() -> ((CabinEntity) server.overworld().getEntity(cabin)).travelling()).join()))) {
            check(++waits < 650, "transfer timeout");
            time--;
            return;
        }
        check(active != null && active.getUUID().equals(cabin), "tried to leave");
        if (time == 46) {
            p.setYRot(active.heading());
            p.setXRot(0);
            mc.options.keyUp.setDown(true);
        }
        if (time == 55) mc.options.keyUp.setDown(false);
        if (time == 73) FreedomSmoke.use(mc, active, new Cell(0, 1, 4), 1.5);
        if (time == 80) p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:smooth_stone_slab");
        if (time == 90) {
            check(active.isPilot(p), "no control");
            p.connection.sendCommand("starship g0 orbit");
        }
        if (time == 93) FreedomSmoke.use(mc, active, STEP, 0);
        if (time == 107) {
            shown = server.submit(() -> {
                var level = server.overworld();
                var ship = (CabinEntity) level.getEntity(cabin);
                check(ship.running(), "no turn");
                check(ship.activeRoom() && level.getBlockState(ship.storage(STEP)).is(Blocks.SMOOTH_STONE_SLAB), "slab");
                var at = ship.storage(STEP);
                var item = new ItemEntity(level, at.getX() + .5, at.getY() + 2.25, at.getZ() + .5,
                        new ItemStack(Items.GOLD_INGOT, 13), 0, 0, 0);
                item.setNeverPickUp();
                check(level.addFreshEntity(item) && LooseCargo.aboard(item), "drop not tracked");
                load = item.getUUID();
                var ice = ship.storage(new Cell(-2, 0, 0));
                check(level.setBlockAndUpdate(ice, Blocks.ICE.defaultBlockState()), "ice");
                var test = new ItemEntity(level, ice.getX() + .5, ice.getY() + 1, ice.getZ() + .5,
                        new ItemStack(Items.COPPER_INGOT), 0, 0, .05);
                test.setNeverPickUp();
                slider = test.getUUID();
                check(level.addFreshEntity(test) && LooseCargo.aboard(test), "slider not attached");
                var here = ship.storage(new Cell(0, 0, 2));
                var orb = new ExperienceOrb(level, here.getX() + .5, here.getY() + .8, here.getZ() + .5, 7);
                orb.setDeltaMovement(Vec3.ZERO);
                check(level.addFreshEntity(orb) && LooseCargo.aboard(orb), "orb not tracked");
                return item.getId();
            }).join();
        }
        if (time >= 125 && time < 175) observe(active, mc.level.getEntity(shown), .5);
        if (time == 175) {
            server.submit(() -> {
                var level = server.overworld();
                var ship = (CabinEntity) level.getEntity(cabin);
                serverItems(level, ship, false);
                var player = level.getPlayerByUUID(uid);
                check(iceSamples == 3, "missing drag samples " + iceSamples);
                level.getEntity(slider).discard();
                check(player.totalExperience == 7, "XP attraction failed " + player.totalExperience);
                check(level.setBlockAndUpdate(ship.storage(STEP), Blocks.AIR.defaultBlockState()), "remove slab");
            }).join();
        }
        if (time >= 189 && time < 231) observe(active, mc.level.getEntity(shown), 0);
        if (time == 215) p.connection.sendCommand("starship g0 stop");
        if (time == 235) {
            oldX = active.getX();
            oldZ = active.getZ();
            p.connection.sendCommand("starship g0 transfer");
        }
        if (time == 396) {
            check(Math.abs(Math.hypot(active.getX() - oldX, active.getZ() - oldZ) - 4096) < .02, "distance");
            shown = server.submit(() -> {
                var level = server.overworld();
                var ship = (CabinEntity) level.getEntity(cabin);
                serverItems(level, ship, false);
                var from = ship.pose().world(new Point(.8, 1, -5.1));
                var to = ship.pose().world(new Point(.8, 1.11, -4.81));
                var in = new ItemEntity(level, from.x(), from.y(), from.z(), new ItemStack(Items.LAPIS_LAZULI, 5),
                        to.x() - from.x(), to.y() - from.y(), to.z() - from.z());
                in.setNeverPickUp();
                incoming = in.getUUID();
                check(level.addFreshEntity(in) && !LooseCargo.aboard(in), "premature intake");
                return level.getEntity(load).getId();
            }).join();
            p.setYRot(active.heading());
            p.setXRot(0);
            mc.options.keyDown.setDown(true);
        }
        if (time == 412) mc.options.keyDown.setDown(false);
        if (time == 420) {
            p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:amethyst_shard");
            p.setYRot(active.heading() + 180);
            p.setXRot(-7);
        }
        if (time == 433) {
            server.submit(() -> {
                var item = server.overworld().getEntity(incoming);
                check(item != null && LooseCargo.aboard(item), "inbound not claimed " + item);
            }).join();
            check(active.feet(p).z() > -3.5 && active.feet(p).z() < -2.3, "wrong launching position " + active.feet(p));
            p.connection.sendCommand("starship g0 orbit");
        }
        if (time == 445) check(p.drop(false), "real drop failed");
        if (time == 448) {
            outgoing = server.submit(() -> {
                var level = server.overworld();
                var ship = (CabinEntity) level.getEntity(cabin);
                var list = level.getEntitiesOfClass(ItemEntity.class, ship.getBoundingBoxForCulling(), e -> e.getItem().is(Items.AMETHYST_SHARD));
                check(list.size() == 1 && LooseCargo.aboard(list.getFirst()), "no unique airborne toss " + list);
                var local = local(ship, list.getFirst());
                check(local.y() > 1 && local.z() > -4.55, "instant throw " + local);
                return list.getFirst().getUUID();
            }).join();
        }
        if (time > 398 && time <= 539) observe(active, mc.level.getEntity(shown), 0);
        if (time == 477) p.connection.sendCommand("starship g0 stop");
        if (time == 540) {
            server.submit(() -> {
                var level = server.overworld();
                serverItems(level, (CabinEntity) level.getEntity(cabin), true);
                check(releaseSpeed > .56 && releaseSpeed < .6, "missing turn velocity " + releaseSpeed);
            }).join();
            Files.write(SAVE, List.of(server.getWorldData().getLevelName(), cabin.toString(), load.toString(),
                    incoming.toString(), outgoing.toString()));
            Files.writeString(Path.of("result.txt"), "PASS native Q through moving door, landing, inward throw, XP=7, 13 gold on slab and falling, 4096 transfer, 5 lapis, 1 amethyst. samples="
                    + samples + " localDrift=" + drift + " iceSamples=" + iceSamples
                    + " releaseCarry=" + releaseSpeed + " launchError=" + error);
            mc.stop();
        }
    }

    private CargoSmoke() {}
}
