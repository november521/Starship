package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinColumns;
import dev.starship.cabin.CabinEntity;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;

/** Real Create seat. A failed test must stop before vanilla can teleport to an unregistered mount. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
final class SeatSmoke {
    private static final Cell SEAT = new Cell(1, 0, 1);
    private static final Cell BOX = new Cell(1, 0, 4);
    private static double fromX, fromZ;
    private static int landed;
    private static final Point ANCHOR = new Point(1, 0, 1.5);
    private static UUID id, user;
    private static volatile String unsafe;
    private static int tick;
    private static double error;
    private static volatile int veto, canceled;

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beforeAdmission(EntityJoinLevelEvent event) { vetoMount(event, 1); }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void afterProjection(EntityJoinLevelEvent event) { vetoMount(event, 2); }

    private static void vetoMount(EntityJoinLevelEvent event, int phase) {
        if (event.getLevel().isClientSide || veto != phase || !isSeat(event.getEntity())) return;
        check(CabinColumns.reserved(event.getEntity().chunkPosition().toLong()) == (phase == 1), "projection order");
        event.setCanceled(true);
        canceled++;
    }

    private static boolean isSeat(Entity entity) {
        return entity != null && BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().equals("create:seat");
    }

    private static void verifyVeto(CabinEntity ship, Player p, int count) {
        veto = 0;
        check(canceled == count && !p.isPassenger() && ship == CabinClient.active()
                && ship.contains(p) && ship.nearby(p, 1), "canceled entity could be ridden " + canceled);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void guard(EntityMountEvent event) {
        if (!event.isMounting() || !(event.getEntityMounting() instanceof ServerPlayer p) || !p.getUUID().equals(user)) return;
        var v = event.getEntityBeingMounted();
        if (v != null && (!v.isAddedToLevel() || CabinColumns.reserved(v.chunkPosition().toLong()))) {
            unsafe = "unregistered or reserved mount " + v.getType() + " " + v.position();
            event.setCanceled(true);
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException("Seat tick " + tick + " " + message);
    }

    private static double sample(CabinEntity ship, Player p) {
        check(ship != null && ship.contains(p) && ship.isPilot(p), "lost membership");
        Entity seat = p.getVehicle();
        check(isSeat(seat)
                && seat.isAlive() && seat.isAddedToLevel(), "missing native seat " + seat);
        check(!CabinColumns.reserved(p.chunkPosition().toLong()) && !CabinColumns.reserved(seat.chunkPosition().toLong()),
                "storage position");
        var anchor = ship.pose().world(ANCHOR);
        check(p.distanceToSqr(seat) < 1, "passenger detached");
        return Math.sqrt(seat.distanceToSqr(anchor.x(), anchor.y(), anchor.z()));
    }

    private static void verifyMount(ServerPlayer player) {
        var ship = CabinEntity.current(player);
        var seat = player.getVehicle();
        check(seat != null && ship != null, "missing mount");
        var found = ship.level().getEntitiesOfClass(seat.getClass(), new AABB(ship.storage(SEAT)));
        check(found.size() == 1 && found.getFirst() == seat, "seat occupancy query " + found);
        var data = player.saveWithoutId(new CompoundTag());
        check(!data.contains("RootVehicle"), "ephemeral seat would be saved as a second mount");
    }

    static String reopen(Minecraft mc) throws IOException {
        var lines = Files.readAllLines(Path.of("seat-world.txt"));
        var world = lines.getFirst();
        check(world.matches("FlightTest-[0-9]+"), "fixture name");
        id = UUID.fromString(lines.get(1));
        mc.createWorldOpenFlows().openWorld(world, () -> { throw new IllegalStateException("seat save not opened"); });
        return world;
    }

    private static void walkBack(Minecraft mc, CabinEntity ship) {
        check(!mc.player.isPassenger() && CabinClient.active() == ship && ship.isPilot(mc.player), "dismount");
        mc.player.setYRot(ship.heading());
        mc.player.setXRot(0);
        mc.options.keyDown.setDown(true);
    }

    static void step(Minecraft mc, int time, boolean reload) throws IOException {
        tick = time;
        var p = mc.player;
        var server = mc.getSingleplayerServer();
        var ship = CabinEntity.current(p);
        check(unsafe == null, unsafe);
        if (reload) {
            if (tick == 85) {
                check(ship != null && id.equals(ship.getUUID()) && ship.isPilot(p) && !p.isPassenger()
                        && ship.blocks().containsKey(SEAT) && ship.standingFits(p), "lost deck or reloaded ghost mount");
                check(ship.nearby(p, 1) && !CabinColumns.reserved(p.chunkPosition().toLong()), "lost rider");
                user = p.getUUID();
                p.connection.sendCommand("starship g0 leave");
            }
            // Confirm that the optional adapter never filters a regular terrain mount or its save.
            switch (tick) {
                case 103 -> {
                    check(ship == null, "leave after reload");
                    p.connection.sendCommand("tp @s 0.5 -60 0.5 0 0");
                }
                case 145 -> p.connection.sendCommand("setblock 0 -60 2 create:red_seat");
                case 163 -> {
                    p.setYRot(0);
                    p.setXRot(32);
                    mc.gameRenderer.pick(1);
                    check(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                            && hit.getBlockPos().equals(new net.minecraft.core.BlockPos(0, -60, 2)), "missed ground seat");
                    KeyMapping.click(mc.options.keyUse.getKey());
                }
                case 188 -> {
                    check(ship == null && isSeat(p.getVehicle()), "terrain seat failed");
                    server.submit(() -> {
                        var rider = server.getPlayerList().getPlayer(user);
                        check(isSeat(rider.getVehicle()) && rider.saveWithoutId(new CompoundTag()).contains("RootVehicle"),
                                "terrain vehicle lost from player save");
                    }).join();
                    mc.options.keyShift.setDown(true);
                }
                case 193 -> mc.options.keyShift.setDown(false);
                case 211 -> {
                    check(!p.isPassenger() && p.onGround() && ship == null, "terrain dismount");
                    Files.writeString(Path.of("result.txt"), "PASS loaded while seated, standing on original ship, same pilot,"
                            + " no ghost seat, normal terrain seat, RootVehicle save and dismount");
                    mc.stop();
                }
            }
            return;
        }
        switch (tick) {
            case 15 -> p.connection.sendCommand("tp @s 0 -24 0 0 0");
            case 35 -> p.connection.sendCommand("starship g0 hangar");
            case 65 -> {
                id = ship.getUUID();
                user = p.getUUID();
                p.connection.sendCommand("starship g0 orbit");
                WorkshopSmoke.hold(mc, "create:red_seat");
            }
            case 80 -> FreedomSmoke.use(mc, ship, SEAT, 0);
            case 98 -> {
                check(ship.blocks().containsKey(SEAT), "place");
                WorkshopSmoke.hold(mc, "minecraft:air");
            }
            case 103 -> {
                veto = 1;
                FreedomSmoke.use(mc, ship, SEAT, .25);
            }
            case 113 -> {
                verifyVeto(ship, p, 1);
                FreedomSmoke.use(mc, ship, SEAT, .25);
            }
            case 142 -> {
                server.submit(() -> verifyMount(server.getPlayerList().getPlayer(user))).join();
                p.setXRot(18);
                p.setYRot(ship.heading() + 43);
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            }
            case 165 -> ClientSmoke.shot(mc, "seat-turn");
            case 177 -> mc.options.setCameraType(CameraType.FIRST_PERSON);
            case 192 -> mc.options.keyShift.setDown(true);
            case 197 -> mc.options.keyShift.setDown(false);
            case 218 -> walkBack(mc, ship);
            case 232 -> mc.options.keyDown.setDown(false);
            case 241 -> {
                veto = 2;
                FreedomSmoke.use(mc, ship, SEAT, .25);
            }
            case 251 -> {
                verifyVeto(ship, p, 2);
                FreedomSmoke.use(mc, ship, SEAT, .25);
            }
            case 274 -> {
                error = Math.max(error, sample(ship, p));
                server.submit(() -> {
                    var player = server.getPlayerList().getPlayer(user);
                    verifyMount(player);
                    check(server.overworld().destroyBlock(CabinEntity.current(player).storage(SEAT), false),
                            "cannot remove occupied seat");
                }).join();
            }
            case 296 -> {
                check(!ship.blocks().containsKey(SEAT), "seat block survived");
                walkBack(mc, ship);
                WorkshopSmoke.hold(mc, "create:blue_seat");
            }
            case 308 -> mc.options.keyDown.setDown(false);
            case 327 -> FreedomSmoke.use(mc, ship, SEAT, 0);
            case 341 -> WorkshopSmoke.hold(mc, "minecraft:air");
            case 354 -> FreedomSmoke.use(mc, ship, SEAT, .25);
            case 378 -> {
                error = Math.max(error, sample(ship, p));
                server.submit(() -> verifyMount(server.getPlayerList().getPlayer(user))).join();
                check(CabinClient.active() == ship, "no cabin controls while seated");
                WorkshopSmoke.hold(mc, "minecraft:chest");
            }
            case 392 -> FreedomSmoke.use(mc, ship, BOX, 0);
            case 408 -> {
                check(ship.blocks().containsKey(BOX), "seated chest placement");
                WorkshopSmoke.hold(mc, "minecraft:air");
            }
            case 423 -> FreedomSmoke.use(mc, ship, BOX, .5);
            case 437 -> {
                check(p.containerMenu instanceof net.minecraft.world.inventory.ChestMenu && p.isPassenger(),
                        "seated chest access");
                p.closeContainer();
            }
            case 450 -> MiningSmoke.attack(mc, ship, BOX);
            case 452 -> MiningSmoke.release(mc);
            case 470 -> {
                check(!ship.blocks().containsKey(BOX) && p.isPassenger(), "seated chest break");
                p.connection.sendCommand("starship g0 stop");
            }
            case 486 -> {
                fromX = ship.getX();
                fromZ = ship.getZ();
                p.connection.sendCommand("starship g0 transfer");
            }
        }
        if (tick >= 495) {
            check(tick < 1200, "no transfer while seated");
            if (ship != null && ship.epoch() == 1 && server.submit(() -> {
                var cabin = (CabinEntity) server.overworld().getEntity(id);
                return cabin != null && cabin.epoch() == 1 && !cabin.travelling();
            }).join() && ++landed == 25) {
                check(Math.abs(Math.hypot(ship.getX() - fromX, ship.getZ() - fromZ) - 4096) < .02, "seat transfer distance");
                error = Math.max(error, sample(ship, p));
                error = Math.max(error, server.submit(() -> sample((CabinEntity) server.overworld().getEntity(id),
                        server.getPlayerList().getPlayer(user))).join());
                check(error < .002, "drift " + error);
                Files.writeString(Path.of("seat-world.txt"), server.getWorldData().getLevelName() + "\n" + id);
                Files.writeString(Path.of("result.txt"), "PASS Create vetoes before and after projection, right-click, 60 samples per side on orbit, Shift down,"
                        + " occupancy query, second mount removed while occupied, seated chest use and mining, 4096 transfer, blue seat save, maxError=" + error);
                mc.stop();
            }
        }
        if (tick >= 132 && tick < 192) {
            error = Math.max(error, sample(ship, p));
            error = Math.max(error, server.submit(() -> sample((CabinEntity) server.overworld().getEntity(id),
                    server.getPlayerList().getPlayer(user))).join());
        }
    }

    private SeatSmoke() {}
}
