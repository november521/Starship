package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.GungnirDeck;
import dev.starship.cabin.NavMode;
import dev.starship.client.CabinClient;
import dev.starship.client.ui.ConsoleButton;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.platform.ArrivalTickets;
import dev.starship.platform.CruiseWindow;
import dev.starship.platform.ShipAccess;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/** Real seat clicks, key bindings, menu buttons and the integrated server. Only setup uses creative privileges. */
final class NavigationSmoke {
    private static final Path SAVE = Path.of("navigation.txt");
    private static final boolean LARGE = "g5-gungnir".equals(System.getProperty("starship.g0"))
            || "g5-ui-gungnir".equals(System.getProperty("starship.g0"))
            || "g5-range-gungnir".equals(System.getProperty("starship.g0"))
            || System.getProperty("starship.g0", "").startsWith("g51-gungnir");
    private static final Cell CARGO = LARGE ? new Cell(12, 19, 1) : new Cell(-2, 0, 7);
    private static UUID id;
    private static int launch, phase, since, peak, epoch, maxReserve, maxWindow, start, curtains;
    private static Pose origin, stopped;
    private static Point feet;
    private static double travelled;
    private static boolean charge, transit, exit;

    static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException("Navigation phase=" + phase + " " + why);
    }

    static String reopen(Minecraft mc) throws IOException {
        var lines = Files.readAllLines(SAVE);
        var world = lines.getFirst();
        check(world.matches("FlightTest-[0-9]+"), "fixture name");
        id = UUID.fromString(lines.get(1));
        stopped = new Pose(Double.parseDouble(lines.get(2)), Double.parseDouble(lines.get(3)),
                Double.parseDouble(lines.get(4)), Double.parseDouble(lines.get(5)));
        mc.createWorldOpenFlows().openWorld(world, () -> { throw new IllegalStateException("Cannot load fixture"); });
        return world;
    }

    private static void next(int tick) {
        since = tick;
        phase++;
    }

    static void fixture(Minecraft mc, java.util.function.Consumer<ServerPlayer> action) {
        var server = mc.getSingleplayerServer();
        var uuid = mc.player.getUUID();
        server.submit(() -> action.accept(server.getPlayerList().getPlayer(uuid))).join();
    }

    static void click(Minecraft mc, String key) {
        for (var k : mc.options.keyMappings) if (k.getName().equals("key.starship." + key)) {
            KeyMapping.click(k.getKey());
            return;
        }
        throw new IllegalStateException("Missing " + key);
    }

    static boolean press(Minecraft mc, String id) {
        var s = mc.screen;
        check(s != null && !s.isPauseScreen(), "menu " + s);
        var b = s.children().stream().filter(ConsoleButton.class::isInstance).map(ConsoleButton.class::cast)
                .filter(button -> button.id().equals(id)).findFirst().orElseThrow(() -> new IllegalStateException("Missing " + id));
        return s.mouseClicked(b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0, 0);
    }

    static void button(Minecraft mc, String id) {
        check(mc.screen != null && mc.screen.getClass().getSimpleName().equals("NavigationScreen"), "menu " + mc.screen);
        check(press(mc, id), "disabled " + id);
    }

    static void input(Minecraft mc, int index, String value) {
        var box = mc.screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .skip(index).findFirst().orElseThrow();
        box.setValue(value);
        check(box.getValue().equals(value), "edit " + value);
    }

    static void aim(Minecraft mc, CabinEntity ship) {
        if (LARGE) GungnirSmoke.aim(mc, ship, GungnirDeck.Chair.STARBOARD);
        else DaylightSmoke.aim(mc, ship, 2);
    }

    static void cargo(CabinEntity ship) {
        check(ship.getUUID().equals(id) && ship.blocks().size() == 1 && ship.blocks().get(CARGO) != null
                && ship.blocks().get(CARGO).is(Blocks.GOLD_BLOCK), "identity or cargo " + ship.blocks());
    }

    static void tickets(Minecraft mc, boolean empty) {
        fixture(mc, who -> {
            var server = who.getServer();
            int reserve = ArrivalTickets.reservedColumns(server), window = CruiseWindow.activeTickets(server);
            if (empty) check(reserve == 0 && window == 0, "leaked " + reserve + "/" + window);
            check(reserve == 0 || window == 0, "overlapping modes");
            maxReserve = Math.max(reserve, maxReserve);
            maxWindow = Math.max(window, maxWindow);
        });
    }

    static double forward(CabinEntity ship, Pose from) {
        double r = Math.toRadians(ship.bow());
        double dx = ship.getX() - from.x(), dz = ship.getZ() - from.z();
        check(Math.abs(ship.getY() - from.y()) < .01 && Math.abs(dx * Math.cos(r) + dz * Math.sin(r)) < .04,
                "off course " + from + " -> " + ship.pose());
        return -dx * Math.sin(r) + dz * Math.cos(r);
    }

    static void step(Minecraft mc, int tick, String scenario, String world) throws IOException {
        mc.setWindowActive(true);
        var p = mc.player;
        var o = mc.options;
        // World creation hides the HUD. Hand control of F1 to the UI test once the pilot is seated.
        if (phase < 3 || !scenario.startsWith("g5-ui")) o.hideGui = false;
        var active = CabinClient.active();
        int age = tick - since;
        if (scenario.contains("-drop") && scenario.endsWith("-reload")) {
            DescentSmoke.reloaded(mc, tick, world, id);
            return;
        }
        if (scenario.equals("g5-stress-reload")) {
            if (tick < 150) return;
            check(active != null && active.navigation() == NavMode.MANUAL && !active.driving(p)
                    && active.epoch() == 10 && Math.abs(forward(active, stopped)) < .001, "charge resumed after quit");
            check(active.blocks().size() == 3 && active.blocks().get(CARGO).is(Blocks.GOLD_BLOCK), "saved blocks");
            fixture(mc, who -> dev.starship.cabin.NavigationFixtures.audit(who, true));
            tickets(mc, true);
            Files.writeString(Path.of("result.txt"), "PASS restart during charge, ship and crew at origin, no drive, cargo and ticket accounting, " + id);
            mc.stop();
            return;
        }
        if (scenario.startsWith("g51") && scenario.endsWith("-reload")) {
            int expectedEpoch = scenario.equals("g51-interrupt-reload") ? 0 : HighFlightSmoke.LEGS + 1;
            if (tick < 110) return;
            check(active != null && (tick > 118 || !active.driving(p)) && active.navigation() == NavMode.MANUAL && active.highReady()
                    && active.epoch() == expectedEpoch && dev.starship.cruise.Voyage.distance(active.pose(), stopped) < .005
                    && Math.abs(active.getY() - stopped.y()) < .001, "high reload " + active);
            if (scenario.contains("work")) {
                check(active.getUUID().equals(id) && active.blocks().size() == 2
                        && active.blocks().get(CARGO).is(Blocks.GOLD_BLOCK)
                        && active.blocks().get(new Cell(2, 0, 8)).is(Blocks.FURNACE), "lost furnace or cargo");
            } else cargo(active);
            tickets(mc, true);
            if (tick == 110) {
                fixture(mc, who -> {
                    var s = CabinEntity.current(who);
                    check(s != null && s.getUUID().equals(id) && s.highReady()
                            && dev.starship.cruise.Voyage.distance(s.pose(), stopped) < .005, "server reload");
                });
                aim(mc, active);
            }
            if (tick == 118) KeyMapping.click(o.keyUse.getKey());
            if (tick > 118 && active.driving(p)) {
                Files.writeString(Path.of("result.txt"), "PASS high save and reload, correct stop, epoch="
                        + expectedEpoch + ", gold, keyed helm " + id);
                HighFlightSmoke.leave(mc);
            }
            check(tick < 150, "cannot reclaim helm");
            return;
        }
        if (scenario.equals("g5-reload")) {
            reload(mc, active, tick, age);
            return;
        }
        if (tick == 12) fixture(mc, who -> {
            if (scenario.startsWith("g51-gungnir")) {
                who.serverLevel().setBlockAndUpdate(new net.minecraft.core.BlockPos(0, 223, 0), Blocks.SMOOTH_STONE.defaultBlockState());
                who.connection.teleport(.5, 224, .5, 0, 0);
                who.serverLevel().setWeatherParameters(24000, 0, false, false);
                who.serverLevel().setDayTime(2000);
            } else if (scenario.equals("g5-terrain") || scenario.startsWith("g51")) NavigationTerrain.setup(who);
            else {
                who.connection.teleport(.5, -60, .5, 0, 0);
                who.serverLevel().setDayTime(2000);
            }
        });
        if (launch == 0 && tick >= 55) {
            if (LARGE && scenario.startsWith("g51")) {
                check(tick < 640, "origin still loading");
                if (tick % 5 != 0 || !p.onGround() || !mc.getSingleplayerServer().submit(() -> {
                    var level = mc.getSingleplayerServer().overworld();
                    int x = (int)Math.floor(.5 - GungnirDeck.WELL.x()), z = (int)Math.floor(6.5 - GungnirDeck.WELL.z());
                    for (int i = (x - 65) >> 4; i <= (x + 60) >> 4; i++)
                        for (int j = (z - 18) >> 4; j <= (z + 17) >> 4; j++)
                            if (!level.hasChunk(i, j) || level.getChunkSource().getChunkNow(i, j) == null) return false;
                    return true;
                }).join()) return;
            }
            p.connection.sendCommand("starship g1 " + (LARGE ? "gungnir" : "daylight"));
            launch = tick;
        }
        if (launch == 0 || tick - launch < 30) return;
        if (phase == 0) {
            var ships = mc.level.getEntitiesOfClass(CabinEntity.class, p.getBoundingBox().inflate(150));
            check(ships.size() == 1, "spawn " + ships.size());
            var ship = ships.getFirst();
            id = ship.getUUID();
            var at = ship.pose().world(LARGE ? new Point(11.8, 19, -.5) : new Point(0, 0, 9.3));
            fixture(mc, who -> {
                check(ShipAccess.hasFlightKey(who), "spawn key");
                who.setGameMode(GameType.SURVIVAL);
                who.getInventory().setItem(0, new ItemStack(Items.GOLD_BLOCK));
                who.inventoryMenu.broadcastChanges();
                who.connection.teleport(at.x(), at.y(), at.z(), ship.bow(), 0);
            });
            next(tick);
            return;
        }
        if (tick % 20 == 0 || age == 1) System.out.println("G5 step " + phase + " tick=" + tick + " age=" + age
                + " pos=" + p.position() + (active == null ? " NO SHIP" : " " + active.pose() + " " + active.navigation()
                + " " + active.navigationValue() + " seat=" + active.isPilot(p) + " epoch=" + active.epoch()));
        if (phase == 3 && age >= 65 && (scenario.equals("g5-reliability") || scenario.equals("g5-stress")
                || scenario.equals("g5-timeout") || scenario.equals("g5-terrain") || scenario.startsWith("g5-range") || scenario.startsWith("g51"))) {
            if (scenario.contains("-drop")) {
                DescentSmoke.step(mc, active, tick, scenario, world);
                return;
            }
            if (active == null) {
                System.out.println("G5 lost input p=" + p.position());
                for (var e : mc.level.entitiesForRendering()) if (e instanceof CabinEntity c)
                    System.out.println("G5 lost hull=" + c.getUUID() + " " + c.pose() + " mode=" + c.navigation() + " contains=" + c.contains(p));
            }
            check(active != null && active.getUUID().equals(id), "lost steering");
            if (scenario.startsWith("g51")) HighFlightSmoke.step(mc, active, tick, scenario, world);
            else if (scenario.equals("g5-terrain")) NavigationTerrain.step(mc, active, tick);
            else if (scenario.equals("g5-timeout")) NavigationTimeout.run(mc, active, tick);
            else if (scenario.startsWith("g5-range")) NavigationRange.run(mc, active, tick);
            else NavigationScenarios.run(mc, active, tick, scenario, world);
            return;
        }
        check(age < 900 && tick < 5000, "timeout " + age);
        if (active == null) {
            if (phase > 2) {
                System.out.println("G5 gap " + tick + " phase=" + phase + " player=" + p.position());
                for (var e : mc.level.entitiesForRendering()) if (e instanceof CabinEntity c)
                    System.out.println("G5 tracked " + c.getUUID() + " " + c.pose() + " mode=" + c.navigation() + " contains=" + c.contains(p));
                check(false, "lost tracked ship in flight");
            }
            return;
        }
        check(active.getUUID().equals(id), "changed ship");
        if (scenario.startsWith("g5-ui")) {
            if (phase == 2) ConsoleSmoke.crew(mc, age);
            if (phase == 3 && age >= 65) {
                ConsoleSmoke.run(mc, active, age - 65);
                return;
            }
        }
        var mode = active.navigation();
        if (phase > 1 && tick % 10 == 0) tickets(mc, false);
        switch (phase) {
            case 1 -> {
                if (age < 20) return;
                check(active.supported(p) && ShipAccess.hasFlightKey(p), "boarding " + active.feet(p));
                FreedomSmoke.use(mc, active, CARGO, CARGO.y());
                next(tick);
            }
            case 2 -> {
                if (age == 15) {
                    cargo(active);
                    mc.gui.getChat().clearMessages(false);
                    mc.getToasts().clear();
                    aim(mc, active);
                }
                if (age == 21) KeyMapping.click(o.keyUse.getKey());
                if (age < 34) return;
                check(active.driving(p), "seat " + active.feet(p));
                feet = active.feet(p);
                o.keyJump.setDown(true);
                next(tick);
            }
            case 3 -> {
                if (age == 45) {
                    o.keyJump.setDown(false);
                    click(mc, "brake");
                }
                if (age < 65) return;
                origin = active.pose();
                epoch = active.epoch();
                click(mc, "cruise");
                next(tick);
            }
            case 4 -> {
                if (age == 8) ClientSmoke.shot(mc, "nav-target");
                if (age == 13) {
                    button(mc, "points");
                    input(mc, 0, "Origin");
                }
                if (age == 18) button(mc, "save");
                if (age == 28) {
                    check(active.pilotBook().size() == 1 && active.pilotBook().getFirst().name().equals("Origin"), "save");
                    input(mc, 0, "Home");
                }
                if (age == 32) button(mc, "rename");
                if (age < 42) return;
                check(active.pilotBook().getFirst().name().equals("Home"), "rename");
                ClientSmoke.shot(mc, "nav-waypoints");
                next(tick);
            }
            case 5 -> {
                if (age == 6) button(mc, "close");
                if (age < 14) return;
                click(mc, "fast_cruise");
                start = tick;
                next(tick);
            }
            case 6 -> {
                double d = forward(active, origin);
                check(d + .01 >= travelled && d - travelled < 22 && active.epoch() == epoch, "cruise discontinuity " + d);
                travelled = d;
                if (age > 12) check(mode.cruise() && active.driving(p), "cruise stopped " + mode);
                peak = Math.max(peak, active.navigationValue());
                if (age == 70) ClientSmoke.shot(mc, "nav-cruise");
                if (d < 1024) return;
                System.out.println("G5 1024 blocks in " + (tick - start) + " client ticks peak=" + peak);
                click(mc, "brake");
                next(tick);
            }
            case 7 -> {
                if (age == 12) {
                    stopped = active.pose();
                    check(mode == NavMode.MANUAL && active.driving(p), "B");
                }
                if (age < 23) return;
                check(stopped.equals(active.pose()), "B drift");
                tickets(mc, true);
                click(mc, "cruise");
                next(tick);
            }
            case 8 -> {
                if (age == 7) button(mc, "confirm");
                if (age < 35) return;
                check(mode == NavMode.CHARGE && active.pose().equals(stopped), "charge " + mode);
                ClientSmoke.shot(mc, "nav-charge");
                next(tick);
            }
            case 9 -> {
                if (age == 5) click(mc, "brake");
                if (age < 19) return;
                check(mode == NavMode.MANUAL && active.pose().equals(stopped) && epoch == active.epoch(), "cancel");
                tickets(mc, true);
                click(mc, "cruise");
                next(tick);
            }
            case 10, 12 -> {
                if (age < 7) return;
                if (phase == 12) input(mc, 0, "16384");
                if (phase == 12 && age < 10) return;
                button(mc, "confirm");
                charge = transit = exit = false;
                curtains = 0;
                next(tick);
            }
            case 11, 13 -> {
                int d = phase == 11 ? 4096 : 16384;
                double offset = forward(active, stopped);
                check(Math.abs(offset) < .05 || Math.abs(offset - d) < .05, "intermediate jump position " + offset);
                if (mode == NavMode.CHARGE) charge = true;
                if (mode.stream()) curtains++;
                if (mode == NavMode.ENTRY && !transit) {
                    transit = true;
                    ClientSmoke.shot(mc, "nav-stream-" + d);
                }
                if (mode == NavMode.EXIT && !exit) {
                    exit = true;
                    ClientSmoke.shot(mc, "nav-exit-" + d);
                }
                if (mode != NavMode.MANUAL || age < 20) return;
                check(charge && transit && exit && active.driving(p) && active.feet(p).equals(feet)
                        && active.epoch() == ++epoch && Math.abs(offset - d) < .05, "transfer " + d + " at " + offset
                        + " charged=" + charge + " entry=" + transit + " exit=" + exit + " epoch=" + active.epoch());
                System.out.println("G5 transfer " + d + " serverEpoch=" + epoch + " streamClientTicks=" + curtains + " elapsed=" + age);
                cargo(active);
                tickets(mc, true);
                stopped = active.pose();
                if (phase == 11) click(mc, "cruise");
                else ClientSmoke.shot(mc, "nav-arrival");
                next(tick);
            }
            case 14 -> {
                if (age == 10) click(mc, "cruise");
                if (age == 18) {
                    button(mc, "points");
                    input(mc, 0, "Far");
                }
                if (age == 24) button(mc, "save");
                if (age == 34) {
                    check(active.pilotBook().size() == 2, "second save");
                    button(mc, "close");
                }
                if (age < 43) return;
                check(maxWindow > 0 && maxWindow <= 25 && maxReserve > 0 && peak >= 300 && peak <= 640, "limits " + maxWindow + "/" + maxReserve + "/" + peak);
                Files.writeString(SAVE, world + "\n" + id + "\n" + stopped.x() + "\n" + stopped.y() + "\n" + stopped.z() + "\n" + stopped.yaw());
                Files.writeString(Path.of("result.txt"), "PASS " + scenario + " seat, key, cruise " + travelled + "m peak="
                        + peak / 10.0 + "m/s B-stop, menu, save/rename, B-cancel, 4096 + 16384 jumps, seat/feet/epoch, gold, window="
                        + maxWindow + ", reserved=" + maxReserve + " all released, " + id);
                mc.stop();
            }
        }
    }

    private static void reload(Minecraft mc, CabinEntity ship, int tick, int age) throws IOException {
        if (tick < 100) return;
        check(ship != null && ship.navigation() == NavMode.MANUAL && ship.pose().equals(stopped), "reload " + ship);
        cargo(ship);
        if (tick == 100) {
            check(!ship.driving(mc.player), "pilot resumed");
            tickets(mc, true);
            aim(mc, ship);
        }
        if (tick == 109) KeyMapping.click(mc.options.keyUse.getKey());
        if (tick == 125) click(mc, "cruise");
        if (tick == 134) {
            check(ship.pilotBook().size() == 2 && ship.pilotBook().getFirst().name().equals("Far")
                    && ship.pilotBook().getLast().name().equals("Home"), "reload marks " + ship.pilotBook());
            button(mc, "points");
            button(mc, "next");
            button(mc, "previous");
        }
        if (tick == 140 || tick == 145) button(mc, "delete");
        if (tick == 160) {
            check(ship.pilotBook().size() == 1 && ship.pilotBook().getFirst().name().equals("Home"), "delete selected");
            Files.writeString(Path.of("result.txt"), "PASS rejoin stopped, cargo, seat, two private waypoints, delete only selected, " + id);
            mc.stop();
        }
    }
}
