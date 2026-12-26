package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.DaylightDeck;
import dev.starship.client.CabinClient;
import dev.starship.client.DaylightDraws;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.platform.ShipAccess;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/** No cheats in the fixture. Operator rights are removed immediately after spawning.
 * All movement from the test world's starting mark uses real client inputs. */
final class DaylightSmoke {
    private static final String SCENARIO = System.getProperty("starship.g0");
    private static final int YAW = SCENARIO.endsWith("diagonal") ? 37 : 0;
    private static final Cell CARGO = new Cell(2, 0, -9);
    private static final Path SAVE = Path.of("daylight.txt");
    private static UUID id;
    private static Pose origin, stopped;
    private static int phase, since;

    private static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException("Daylight " + why);
    }

    static String reopen(Minecraft mc) throws IOException {
        var lines = Files.readAllLines(SAVE);
        var world = lines.getFirst();
        check(world.matches("FlightTest-[0-9]+"), "fixture name");
        id = UUID.fromString(lines.get(1));
        mc.createWorldOpenFlows().openWorld(world, () -> { throw new IllegalStateException("Cannot load Daylight world"); });
        return world;
    }

    private static void next(int tick) {
        since = tick;
        phase++;
    }

    private static void fixture(Minecraft mc, java.util.function.Consumer<ServerPlayer> action) {
        var server = mc.getSingleplayerServer();
        var uuid = mc.player.getUUID();
        server.submit(() -> action.accept(server.getPlayerList().getPlayer(uuid))).join();
    }

    private static void key(Minecraft mc, boolean give) {
        fixture(mc, who -> {
            check(!who.hasPermissions(2) && !who.isCreative(), "privilege changed");
            check(ShipAccess.hasFlightKey(who) != give, "key state");
            who.getInventory().setItem(8, give ? Starship.FLIGHT_KEY.get().getDefaultInstance() : ItemStack.EMPTY);
            who.inventoryMenu.broadcastChanges();
        });
    }

    private static void survival(ServerPlayer who) {
        var server = who.getServer();
        check(ShipAccess.hasFlightKey(who), "missing spawn key");
        var grid = CraftingInput.of(2, 2, List.of(new ItemStack(Items.COPPER_INGOT), new ItemStack(Items.REDSTONE),
                ItemStack.EMPTY, new ItemStack(Items.IRON_INGOT)));
        var recipe = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, who.serverLevel()).orElseThrow();
        var result = recipe.value().assemble(grid, server.registryAccess());
        check(result.is(Starship.FLIGHT_KEY.get()) && result.getCount() == 1, "unusable recipe " + recipe.id());
        who.setGameMode(GameType.SURVIVAL);
        server.getPlayerList().deop(who.getGameProfile());
        check(!who.hasPermissions(2) && !who.isCreative(), "survival OP");
        who.getInventory().setItem(0, new ItemStack(Items.GOLD_BLOCK));
        who.inventoryMenu.broadcastChanges();
        who.serverLevel().setWeatherParameters(0, 12000, true, false);
    }

    private static void dry(Minecraft mc) {
        var here = mc.player.blockPosition();
        check(mc.level.isRainingAt(here.above(20)) && !mc.level.isRainingAt(here) && !mc.player.isInWaterOrRain(),
                "client rain " + here);
        fixture(mc, who -> {
            var level = who.serverLevel();
            check(level.isRainingAt(here.above(20)) && !level.isRainingAt(here) && !who.isInWaterOrRain(),
                    "server rain " + here);
        });
    }

    static void aim(Minecraft mc, CabinEntity ship, int column) {
        var p = mc.player;
        var feet = ship.feet(p);
        double dx = column - feet.x(), dz = 11.5 - feet.z();
        p.setYRot(ship.heading() + (float) Math.toDegrees(Math.atan2(-dx, dz)));
        p.setXRot((float) Math.toDegrees(Math.atan2(p.getEyeHeight() - .9, Math.hypot(dx, dz))));
        var hit = ship.look(p, p.getYRot() - ship.heading(), p.getXRot());
        var chair = ship.plan().chair(hit);
        check(chair != null && chair.feet().x() == column, "missed chair " + column + " from " + feet + " " + hit);
    }

    private static KeyMapping mapping(Minecraft mc, String control) {
        for (var k : mc.options.keyMappings) if (k.getName().equals("key.starship." + control)) return k;
        throw new IllegalStateException("Missing control " + control);
    }

    private static void cargo(CabinEntity ship) {
        check(ship.blocks().size() == 1 && ship.blocks().get(CARGO).is(Blocks.GOLD_BLOCK), "cargo " + ship.blocks());
        check(ship.surface().lightAt(CARGO) >= 13, "cargo lighting");
    }

    static void step(Minecraft mc, int tick, boolean reload, String world) throws IOException {
        var p = mc.player;
        var active = CabinClient.active();
        var o = mc.options;
        mc.setWindowActive(true);
        if (reload) {
            if (tick > 112) land(mc, tick);
            if (tick != 112) return;
            check(active != null && active.getUUID().equals(id) && active.plan() == CabinPlan.DAYLIGHT, "lost cabin");
            check(active.supported(p) && active.standingFits(p) && !active.driving(p) && active.hatchOpen()
                    && active.feet(p).y() == 0 && active.feet(p).z() <= 10.5, "rejoin " + active.feet(p));
            check(ShipAccess.hasFlightKey(p), "rejoin key");
            cargo(active);
            dry(mc);
            fixture(mc, who -> check(!who.hasPermissions(2) && !who.isCreative(), "survival after reload"));
            since = tick;
            return;
        }
        if (tick == 1) DaylightDraws.watch();
        if (tick == 12) fixture(mc, who -> {
            who.getServer().getPlayerList().op(who.getGameProfile());
            who.connection.teleport(.5, -60, .5, YAW, 0);
            who.serverLevel().setDayTime(2000);
        });
        if (tick == 56) p.connection.sendCommand("starship g1 daylight");
        if (tick < 86) return;
        var ships = mc.level.getEntitiesOfClass(CabinEntity.class, p.getBoundingBox().inflate(80));
        check(ships.size() == 1 && ships.getFirst().plan() == CabinPlan.DAYLIGHT, "spawn " + ships.size());
        var ship = ships.getFirst();
        var local = ship.pose().local(new Point(p.getX(), p.getY(), p.getZ()));
        int age = tick - since;
        if (tick % 10 == 0 || age == 1) System.out.println("Daylight " + tick + " phase=" + phase + " " + local
                + " aboard=" + (active != null) + " open=" + ship.hatchOpen() + " seat=" + ship.driving(p));
        check(tick < 1400 && age < 400, "timeout " + phase + " " + local);
        switch (phase) {
            case 0 -> {
                check(active == null && ship.hatchOpen() && ShipAccess.hasFlightKey(p), "spawn state");
                id = ship.getUUID();
                origin = ship.pose();
                p.setXRot(3);
                ClientSmoke.shot(mc, "daylight-door");
                fixture(mc, DaylightSmoke::survival);
                next(tick);
            }
            case 1, 3 -> {
                if (age < 12) return;
                check(age < 130, "boarding stalled " + local);
                o.keyUp.setDown(local.x() > .28);
                if (local.x() <= .28) {
                    check(active == ship && ship.supported(p) && Math.abs(local.y()) < .02, "board " + local);
                    check(Math.abs(Mth.wrapDegrees(p.getYRot() - YAW)) < .5 && Math.abs(p.getXRot() - 3) < .5, "door camera");
                    next(tick);
                }
            }
            case 2 -> {
                if (age == 8) {
                    p.setYRot(YAW + 180);
                    o.keyUp.setDown(true);
                }
                check(age < 130, "exit stalled " + local);
                if (local.x() > 6 && p.onGround()) {
                    check(active == null && Math.abs(local.y() + DaylightDeck.RISE) < .02, "exit " + local);
                    check(Math.abs(Mth.wrapDegrees(p.getYRot() - YAW - 180)) < .5 && Math.abs(p.getXRot() - 3) < .5, "exit camera");
                    o.keyUp.setDown(false);
                    p.setYRot(YAW);
                    next(tick);
                }
            }
            case 4 -> {
                check(active == ship, "lost entry");
                if (age == 12) FreedomSmoke.use(mc, ship, CARGO, 0);
                if (age == 30) {
                    cargo(ship);
                    check(p.getMainHandItem().isEmpty(), "survival item not spent");
                    p.setYRot(ship.heading());
                    p.setXRot(0);
                }
                if (age == 42) ClientSmoke.shot(mc, "daylight-saloon");
                if (age == 46) {
                    o.hideGui = false;
                    KeyMapping.click(mapping(mc, "panel").getKey());
                }
                if (age == 52) {
                    check(mc.screen != null && mc.screen.getTitle().equals(
                            net.minecraft.network.chat.Component.translatable("starship.g1.daylight.title")), "wrong panel");
                    ClientSmoke.shot(mc, "daylight-guide");
                }
                if (age == 55) {
                    mc.setScreen(null);
                    o.hideGui = true;
                }
                if (age == 64) {
                    o.keyUp.setDown(true);
                    next(tick);
                }
            }
            case 5 -> {
                check(active == ship && age < 210, "aisle " + local);
                if (age == 51) dry(mc);
                if (local.z() > 9.15) {
                    o.keyUp.setDown(false);
                    key(mc, false);
                    next(tick);
                }
            }
            case 6 -> bridge(mc, ship, local, age, tick, world);
            default -> throw new IllegalStateException("phase " + phase);
        }
    }

    private static void bridge(Minecraft mc, CabinEntity ship, Point local, int age, int tick, String world) throws IOException {
        var p = mc.player;
        var o = mc.options;
        check(CabinClient.active() == ship && !p.isCreative(), "crew lost " + tick);
        switch (age) {
            case 12 -> {
                check(!ShipAccess.hasFlightKey(p), "key still present");
                o.hideGui = false;
                mc.gui.getChat().clearMessages(false);
                mc.getToasts().clear();
                aim(mc, ship, 2);
            }
            case 20 -> {
                check(ship.helm(CabinClient.hovered(ship)), "chair highlight");
                ClientSmoke.shot(mc, "daylight-locked");
                KeyMapping.click(o.keyUse.getKey());
            }
            case 35 -> {
                check(!ship.isPilot(p) && !p.isPassenger(), "unauthorized helm");
                key(mc, true);
            }
            case 45 -> {
                check(ShipAccess.hasFlightKey(p) && p.getMainHandItem().isEmpty(), "carried key");
                aim(mc, ship, 2);
            }
            case 51 -> {
                ClientSmoke.shot(mc, "daylight-chair");
                KeyMapping.click(o.keyUse.getKey());
            }
            case 66 -> {
                check(ship.driving(p) && ship.feet(p).x() == 2 && Math.abs(Mth.wrapDegrees(p.getYRot() - ship.bow())) < 1,
                        "pilot pose " + local + " yaw=" + p.getYRot() + " bow=" + ship.bow());
                ClientSmoke.shot(mc, "daylight-bridge");
                o.keyUp.setDown(true);
                o.keyJump.setDown(true);
                o.keyRight.setDown(true);
            }
            case 106 -> {
                var relative = origin.local(new Point(ship.getX(), ship.getY(), ship.getZ()));
                check(ship.driving(p) && !ship.hatchOpen() && relative.z() > 5 && relative.y() > 4
                        && Mth.wrapDegrees(ship.heading() - (float) origin.yaw()) > 6, "flight " + relative + " " + ship.pose());
                o.setCameraType(CameraType.THIRD_PERSON_BACK);
                p.setYRot(ship.bow() + 55);
                p.setXRot(12);
            }
            case 119 -> {
                check(mc.gameRenderer.getMainCamera().getPosition().distanceTo(p.position()) > 26, "camera trapped");
                ClientSmoke.shot(mc, "daylight-flight");
                mapping(mc, "brake").setDown(true);
            }
            case 134 -> {
                check(ship.driving(p) && ship.hatchOpen() && ship.getY() > origin.y() + 6, "stop in air " + ship.pose());
                stopped = ship.pose();
                o.keyUp.setDown(false);
                o.keyJump.setDown(false);
                o.keyRight.setDown(false);
                o.setCameraType(CameraType.FIRST_PERSON);
            }
            case 145 -> {
                check(ship.pose().equals(stopped), "brake drift " + ship.pose());
                cargo(ship);
                dry(mc);
                mapping(mc, "brake").setDown(false);
                o.keyDown.setDown(true);
            }
            case 165 -> {
                check(!ship.hatchOpen() && !ship.pose().equals(stopped), "reverse");
                key(mc, false);
            }
            case 177 -> {
                check(!ship.isPilot(p) && ship.hatchOpen() && ship.supported(p), "key loss");
                o.keyDown.setDown(false);
                stopped = ship.pose();
            }
            case 189 -> {
                check(ship.pose().equals(stopped), "unattended drift");
                key(mc, true);
                p.getInventory().selected = 8;
                p.setYRot(ship.heading() + 90);
                p.setXRot(0);
                o.keyUp.setDown(true);
            }
            case 198 -> o.keyUp.setDown(false);
            case 203 -> {
                check(p.getMainHandItem().is(Starship.FLIGHT_KEY.get()), "held key");
                aim(mc, ship, -2);
            }
            case 212 -> KeyMapping.click(o.keyUse.getKey());
            case 227 -> {
                check(ship.driving(p) && ship.feet(p).x() == -2, "second chair " + local);
                o.keyJump.setDown(true);
            }
            case 245 -> {
                check(!ship.hatchOpen() && ship.getY() > stopped.y() + 1, "second climb");
                o.keyJump.setDown(false);
                o.keyShift.setDown(true);
            }
            case 255 -> {
                check(!ship.isPilot(p) && ship.hatchOpen() && ship.supported(p), "shift stop " + local);
                stopped = ship.pose();
                o.keyShift.setDown(false);
            }
            case 270 -> {
                check(ship.pose().equals(stopped) && ship.feet(p).z() > 10, "shift drift " + local);
                aim(mc, ship, -2);
            }
            case 276 -> KeyMapping.click(o.keyUse.getKey());
            case 291 -> {
                check(ship.driving(p) && ship.feet(p).x() == -2 && ShipAccess.hasFlightKey(p), "reclaim after shift");
                cargo(ship);
                dry(mc);
                Files.writeString(SAVE, world + "\n" + id + "\n");
                Files.writeString(Path.of("result.txt"), "PASS " + SCENARIO + " real command, survival non-OP, recipe, "
                        + "walk in/out/in at yaw=" + YAW + ", build, light, rain client+server, keyless denial, "
                        + "carried + held key, both chairs, yaw, climb, forward, reverse, F5, hatch, B mid-air, "
                        + "lost key, Shift mid-air, parked at " + stopped + ", occupied seat at quit, "
                        + DaylightDraws.result(SCENARIO.endsWith("iris")) + ", " + id);
                mc.stop();
            }
        }
    }

    // Rejoin high above the world, descend vertically in the rotated ship, and check
    // that the last fraction of a movement tick still leaves a walkable first tread.
    private static void land(Minecraft mc, int tick) throws IOException {
        var p = mc.player;
        var o = mc.options;
        var ship = mc.level.getEntitiesOfClass(CabinEntity.class, p.getBoundingBox().inflate(80),
                candidate -> candidate.getUUID().equals(id)).getFirst();
        var at = ship.pose().local(new Point(p.getX(), p.getY(), p.getZ()));
        int age = tick - since;
        check(tick < 720 && age < 205, "landing timeout phase=" + phase + " at=" + at + " ship=" + ship.pose());
        if (tick % 10 == 0) System.out.println("Daylight landing " + tick + " phase=" + phase
                + " floor=" + ship.getY() + " feet=" + at + " aboard=" + ship.contains(p));
        switch (phase) {
            case 0 -> {
                if (age == 4) aim(mc, ship, -2);
                if (age == 10) KeyMapping.click(o.keyUse.getKey());
                if (age == 26) {
                    check(ship.driving(p), "cannot retake helm after login");
                    mapping(mc, "descend").setDown(true);
                }
                if (age == 55) check(!ship.hatchOpen(), "descent not started");
                if (age == 125) {
                    check(ship.hatchOpen() && ship.getY() >= -60 + DaylightDeck.RISE - .001
                            && ship.getY() < -60 + DaylightDeck.RISE + .001, "ground collision " + ship.pose());
                    mapping(mc, "descend").setDown(false);
                    o.keyShift.setDown(true);
                }
                if (age == 137) {
                    check(!ship.driving(p) && ship.supported(p), "ground dismount");
                    o.keyShift.setDown(false);
                    p.setYRot(ship.heading() - 90);
                    p.setXRot(0);
                    o.keyUp.setDown(true);
                    next(tick);
                }
            }
            case 1 -> {
                if (at.x() > -.3) {
                    o.keyUp.setDown(false);
                    p.setYRot(ship.heading() + 180);
                    next(tick);
                }
            }
            case 2 -> {
                if (age == 9) o.keyUp.setDown(true);
                if (at.z() < -10.7) {
                    o.keyUp.setDown(false);
                    p.setYRot(ship.heading() - 90);
                    next(tick);
                }
            }
            case 3 -> {
                if (age == 10) o.keyUp.setDown(true);
                if (at.x() > 6.2 && p.onGround()) {
                    check(CabinClient.active() == null && Math.abs(p.getY() + 60) < .001, "landed exit");
                    o.keyUp.setDown(false);
                    p.setYRot(ship.heading() + 90);
                    next(tick);
                }
            }
            case 4 -> {
                if (age == 12) {
                    ClientSmoke.shot(mc, "daylight-landed");
                    o.keyUp.setDown(true);
                }
                if (at.x() < 1.0) {
                    check(CabinClient.active() == ship && ship.supported(p), "landed reentry");
                    o.keyUp.setDown(false);
                    cargo(ship);
                    dry(mc);
                    Files.writeString(Path.of("result.txt"), "PASS Daylight non-OP survival rejoin unseated, key, cargo, "
                            + "lit and dry on both sides, retake, descend, walk out and reboard without jumping, "
                            + ship.pose() + " " + id);
                    mc.stop();
                }
            }
        }
    }

    private DaylightSmoke() {}
}
