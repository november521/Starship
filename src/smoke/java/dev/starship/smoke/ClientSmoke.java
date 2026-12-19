package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.core.controls.Keys;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Pose;
import dev.starship.cruise.Voyage;
import dev.starship.network.ShipProtocol.Controls;
import dev.starship.network.ShipProtocol.Edit;
import dev.starship.platform.ArrivalTickets;
import dev.starship.ship.ShipEntity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Opt-in integration test. Operates only the fresh level created by this test. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class ClientSmoke {
    private static int tick;
    private static int elapsed;
    private static String testWorld;
    private static Pose takeoff;
    private static double walkStart;
    private static ShipEntity ship;
    private static Pose departure;
    private static UUID vessel;
    private static int arrivalWait;

    private static void shot(Minecraft mc, String name) throws IOException {
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(Path.of(name + ".png"));
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("SMOKE FAILED at tick " + tick + ": " + message);
    }

    private static void verifyPersistence(ServerLevel level, UUID id) {
        var entity = (ShipEntity) level.getEntity(id);
        check(entity != null && !entity.decorations().isEmpty(), "server decoration");
        var tag = entity.saveWithoutId(new CompoundTag());
        check(tag.getInt("StarshipFormat") == 1 && tag.getCompound("Decor").size() == 1, "format 1");
        var copy = Starship.DAYLIGHT.get().create(level);
        check(copy != null, "new ship");
        copy.load(tag);
        check(copy.decorations().equals(entity.decorations()) && copy.parked() && !copy.readOnly(), "NBT");
        check(copy.getPassengers().isEmpty(), "stale session");
        check(copy.pose().equals(entity.pose()), "ship pose");
        check(!copy.canSpawn(), "overlapping ship allowed");
        copy.setPos(copy.getX(), level.getMinBuildHeight(), copy.getZ());
        check(!copy.canSpawn(), "below-world spawn allowed");
        tag.putInt("StarshipFormat", 99);
        tag.putString("StarshipExtension", "future");
        copy.load(tag);
        check(copy.readOnly() && copy.decorations().isEmpty(), "unknown version");
        var preserved = copy.saveWithoutId(new CompoundTag());
        check(preserved.getInt("StarshipFormat") == 99
                && preserved.getString("StarshipExtension").equals("future")
                && preserved.getCompound("Decor").equals(tag.getCompound("Decor")), "preservation");
        System.out.println("DAYLIGHT NBT PASS");
    }

    private static void createWorld(Minecraft mc) {
        mc.options.pauseOnLostFocus = false;
        mc.options.hideGui = true;
        testWorld = "FlightTest-" + System.currentTimeMillis();
        var settings = new LevelSettings(testWorld, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(testWorld, settings, new WorldOptions(7, false, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                        .value().createWorldDimensions(), mc.screen);
    }

    @SubscribeEvent
    public static void after(ClientTickEvent.Post event) throws IOException {
        if (!Boolean.getBoolean("starship.smoke")) return;
        var mc = Minecraft.getInstance();
        check(++elapsed < 3400, "timed out " + mc.screen);
        if (testWorld == null && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            createWorld(mc);
            return;
        }
        var p = mc.player;
        if (testWorld == null || p == null || mc.level == null || mc.getOverlay() != null || mc.screen != null) return;
        var server = mc.getSingleplayerServer();
        check(server != null && testWorld.equals(server.getWorldData().getLevelName()), "unexpected world");

        switch (++tick) {
            case 15 -> {
                p.connection.sendCommand("time set 1000");
                p.connection.sendCommand("tp @s 0 -51 0 0 0");
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
            }
            case 60 -> {
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.connection.sendCommand("tp @s 0 -51 0 0 0");
            }
            case 70 -> p.connection.sendCommand("starship spawn");
            case 90 -> {
                var found = mc.level.getEntitiesOfClass(ShipEntity.class, p.getBoundingBox().inflate(64));
                check(found.size() == 1, "spawn " + found.size());
                ship = found.getFirst();
                var v = ship.position();
                mc.options.fov().set(55);
                p.connection.sendCommand("tp @s " + (v.x - 17) + " " + (v.y + 6) + " " + (v.z + 19) + " -152 15");
            }
            case 132 -> {
                shot(mc, "exterior");
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:bookshelf");
                p.connection.sendCommand("starship cabin");
            }
            case 145 -> {
                p.setYRot(ship.getYRot());
                p.setXRot(5);
                mc.options.fov().set(74);
            }
            case 157 -> {
                check(p.getVehicle() == ship && ship.parked(), "cabin");
                shot(mc, "aisle");
                mc.options.fov().set(78);
                p.setXRot(33);
                p.setYRot(ship.getYRot() - 28);
            }
            case 165, 194 -> PacketDistributor.sendToServer(new Edit(true));
            case 176 -> {
                check(ship.decorations().size() == 1 && ship.decorations().containsKey(new Cell(1, 0, -9)),
                        "grid placement " + ship.decorations().keySet());
                shot(mc, "shelf");
                PacketDistributor.sendToServer(new Edit(false));
            }
            case 186 -> check(ship.decorations().isEmpty(), "removal");
            case 204 -> {
                check(ship.decorations().size() == 1, "replace");
                p.connection.sendCommand("starship pilot");
            }
            case 225 -> {
                check(p.getVehicle() == ship && ship.isPilot(p), "pilot");
                shot(mc, "helm");
                takeoff = ship.pose();
            }
            case 285 -> {
                // Loading a fresh level may reset creative flight before spawn. Compare with the
                // observed takeoff pose, independent of the initial elevation of the player.
                var now = ship.pose();
                System.out.println("FLIGHT " + takeoff + " -> " + now);
                check(now.x() < takeoff.x() - 6, "forward motion");
                check(now.yaw() > takeoff.yaw() + 5, "turn");
                check(now.y() > takeoff.y() + 3, "ascent");
                check(ship.decorations().size() == 1, "cargo");
                p.connection.sendCommand("starship cabin");
            }
            case 316 -> {
                check(p.getVehicle() == ship && ship.parked(), "cabin");
                shot(mc, "interior");
                walkStart = p.getX();
                var id = ship.getUUID();
                server.submit(() -> verifyPersistence(server.overworld(), id)).join();
            }
            case 361 -> {
                check(p.getX() < walkStart - 2, "walk");
                System.out.println("CABIN dx=" + (p.getX() - walkStart));
                shot(mc, "walking");
                p.setYRot(ship.getYRot() - 144);
                p.setXRot(8);
                mc.options.fov().set(54);
            }
            case 371 -> {
                shot(mc, "booth");
                p.connection.sendCommand("starship pilot");
            }
            case 390 -> {
                check(ship.isPilot(p), "pilot before cruise");
                departure = ship.pose();
                vessel = ship.getUUID();
                p.connection.sendCommand("starship cruise");
            }
            case 410 -> {
                check(ship.cruiseStatus() != null && ship.cruiseStatus().remaining() < 4096, "cruise advance");
                check(server.submit(() -> ArrivalTickets.reservedColumns(server)).join() > 0, "reserved no columns");
                check(ship.position().distanceToSqr(departure.x(), departure.y(), departure.z()) < .01, "anchor");
                PacketDistributor.sendToServer(new Controls(Keys.BRAKE));
            }
            case 430 -> {
                check(ship.cruiseStatus() == null && ship.isPilot(p), "cruise brake");
                check(server.submit(() -> ArrivalTickets.reservedColumns(server)).join() == 0, "brake leaked lease");
                var obstacle = BlockPos.containing(1536, departure.y(), 0);
                server.submit(() -> server.overworld().setBlockAndUpdate(obstacle, Blocks.STONE.defaultBlockState())).join();
                p.connection.sendCommand("starship cruise to 1536 0");
            }
            case 445 -> check(ship.cruiseStatus() != null, "blocked leg not started");
            case 480 -> {
                if (ship.cruiseStatus() != null) {
                    check(++arrivalWait < 300, "blocked leg not resolved");
                    tick--;
                    return;
                }
                check(ship.position().distanceToSqr(departure.x(), departure.y(), departure.z()) < .01,
                        "obstructed destination accepted");
                System.out.println("CRUISE CANCEL AND OBSTRUCTION PASS");
                check(server.submit(() -> ArrivalTickets.reservedColumns(server)).join() == 0, "obstacle leaked lease");
                mc.options.hideGui = false;
                mc.options.fov().set(78);
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:air");
                p.connection.sendCommand("starship cruise to 16384 -2048");
            }
            case 550 -> mc.gui.getChat().clearMessages(false);
            case 600 -> {
                check(ship.cruiseStatus() != null && ship.cruiseStatus().phase() == Voyage.Phase.CRUISING, "cruise HUD");
                check(ship.position().distanceToSqr(departure.x(), departure.y(), departure.z()) < .01, "cruise drift");
                shot(mc, "cruise");
                arrivalWait = 0;
            }
            case 740 -> {
                if (!(p.getVehicle() instanceof ShipEntity arrived) || arrived.cruiseStatus() != null) {
                    check(++arrivalWait < 500, "arrival timeout " + p.getVehicle() + " at " + p.position()
                            + " status=" + (p.getVehicle() instanceof ShipEntity s ? s.cruiseStatus() : null));
                    tick--;
                    return;
                }
                ship = arrived;
                check(vessel.equals(ship.getUUID()) && ship.isPilot(p), "lost pilot or replaced ship");
                check(ship.position().distanceToSqr(16384, departure.y(), -2048) < .01, "wrong arrival " + ship.pose());
                check(p.distanceToSqr(ship) < 400 && ship.decorations().size() == 1, "lost cargo or rider");
                check(server.submit(() -> ArrivalTickets.reservedColumns(server)).join() == 0, "arrival leaked lease");
                server.submit(() -> verifyPersistence(server.overworld(), vessel)).join();
                System.out.println("CRUISE ARRIVAL PASS " + ship.pose() + " wait=" + arrivalWait);
            }
            case 765 -> {
                shot(mc, "arrival");
                p.connection.sendCommand("starship cruise 8192");
            }
            case 780 -> {
                check(ship.cruiseStatus() != null, "return leg");
                p.connection.sendCommand("ride @s dismount");
            }
            case 800 -> {
                check(p.getVehicle() == null, "dismount");
                check(ship.cruiseStatus() == null && ship.parked(), "cruise after pilot left");
                check(server.submit(() -> ArrivalTickets.reservedColumns(server)).join() == 0, "dismount leaked lease");
                p.connection.sendCommand("starship remove");
            }
            case 825 -> {
                check(ship.isRemoved(), "remove");
                Files.writeString(Path.of("result.txt"), "PASS spawn, render, board, edit, pilot, flight, turn, "
                        + "ascent, cabin, NBT, spawn checks, unknown version, walk, cruise cancel, blocked approach, "
                        + "long cruise, pilot and cargo after arrival, dismount cancellation, lease release, remove");
                System.out.println("DAYLIGHT SMOKE PASS");
                mc.stop();
            }
        }
        if ((tick >= 226 && tick < 273) || (tick >= 318 && tick < 354)) {
            int keys = Keys.FORWARD | (tick < 253 ? Keys.UP | Keys.RIGHT : 0);
            PacketDistributor.sendToServer(new Controls(keys));
        }
        if (tick == 273) PacketDistributor.sendToServer(new Controls(Keys.BRAKE));
    }

    private ClientSmoke() {}
}
