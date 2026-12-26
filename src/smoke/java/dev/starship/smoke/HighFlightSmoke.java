package dev.starship.smoke;

import static dev.starship.smoke.NavigationSmoke.*;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.NavMode;
import dev.starship.core.geometry.Pose;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import dev.starship.client.FlightGroundProbe;
import dev.starship.cruise.Voyage;
import dev.starship.platform.ArrivalTickets;
import dev.starship.platform.CruiseWindow;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Real ship, navigation controls and ordinary Overworld. The middle of the route is
 * neither pre-generated nor force-loaded by the fixture. */
final class HighFlightSmoke {
    private static final StringBuilder trace = new StringBuilder("tick,ns,tickMs,phase,speed,x,y,z,anchorX,anchorZ,loaded,window,arrival,epoch,driving,groundChunk\n");
    private static int stage, began, full, ticks, steady, longest, stopAge, skipped;
    private static long lastChunk = Long.MIN_VALUE;
    private static long start;
    private static int dh, local, renders, slow, maxTiles;
    private static Pose origin, previous, frozen, firstServerPose;
    private static CabinEntity serverShip;
    private static int lostTracking, completed;
    static final int LEGS = System.getProperty("starship.g0", "").contains("-series-") ? 6 : 1;
    private static boolean cockpit, exterior, high, brakes, quickPress;

    // Real keyboard events precede ClientTickEvent.Post. A synthetic R at the very
    // end of Post would reach Iris before either mod could arbitrate the binding.
    static void pumpKeys(Minecraft mc) {
        if (quickPress) {
            quickPress = false;
            click(mc, "fast_cruise");
        }
    }
    private static double lastDistance;
    private static final boolean WORK = System.getProperty("starship.g0", "").contains("work");
    private static final boolean LONG = System.getProperty("starship.g0", "").contains("-long-");
    private static final int RANGE = LONG ? 32768 : WORK ? 8192 : 6144;
    private static final boolean GATE = "g51-gate".equals(System.getProperty("starship.g0"));
    private static final boolean TURN = System.getProperty("starship.g0", "").startsWith("g51-gungnir-turn");
    private static net.minecraft.core.BlockPos ceiling;
    private static boolean climbed;
    private static final Cell FURNACE = new Cell(2, 0, 8);
    private static int workAge;
    private static Point aisle;
    private static double walked;
    private static boolean smelted;

    private static void shift(Minecraft mc, int slot) {
        var p = mc.player;
        check(p.containerMenu instanceof FurnaceMenu, "furnace menu " + p.containerMenu);
        mc.gameMode.handleInventoryMouseClick(p.containerMenu.containerId, slot, 0, ClickType.QUICK_MOVE, p);
    }

    private static void work(Minecraft mc, CabinEntity ship) throws IOException {
        var p = mc.player;
        int n = ++workAge;
        if (n == 1) {
            fixture(mc, who -> {
                who.getInventory().setItem(0, new ItemStack(Items.FURNACE));
                who.getInventory().setItem(1, new ItemStack(Items.COAL));
                who.getInventory().setItem(2, new ItemStack(Items.RAW_IRON));
                who.inventoryMenu.broadcastChanges();
            });
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            p.setXRot(-11);
            mc.options.keyShift.setDown(true);
        }
        if (n == 4) mc.options.keyShift.setDown(false);
        if (n == 16) {
            check(ship.automatic() && !ship.driving(p) && Math.abs(p.getXRot() + 11) < .02, "Shift changed look");
            aisle = ship.feet(p);
            mc.options.keyDown.setDown(true);
        }
        if (n == 24) mc.options.keyDown.setDown(false);
        if (n == 31) {
            var at = ship.feet(p);
            walked = Math.hypot(at.x() - aisle.x(), at.z() - aisle.z());
            check(walked > .5 && ship.supported(p), "deck move " + aisle + " -> " + at);
            mc.options.keyUp.setDown(true);
        }
        if (n == 39) mc.options.keyUp.setDown(false);
        if (n == 53) FreedomSmoke.use(mc, ship, FURNACE, 0);
        if (n == 68) {
            check(ship.blocks().get(FURNACE) != null && ship.blocks().get(FURNACE).is(Blocks.FURNACE), "place " + ship.feet(p));
            FreedomSmoke.use(mc, ship, FURNACE, .65);
        }
        if (n == 83) shift(mc, 31);
        if (n == 90) shift(mc, 32);
        if (n == 192) shot(mc, "high-smelting");
        if (n > 100) check(p.containerMenu instanceof FurnaceMenu, "furnace closed at " + ship.navigation());
        if (n > 292 && !smelted) {
            var output = p.containerMenu.getSlot(2).getItem();
            if (!output.isEmpty()) {
                check(output.is(Items.IRON_INGOT) && output.getCount() == 1 && ship.navigationValue() == 2560, "ingot " + output);
                smelted = true;
                shot(mc, "high-ingot");
            }
        }
    }

    private static final boolean SHADE = System.getProperty("starship.g0", "").contains("-shade-");
    private static final boolean VISTA = System.getProperty("starship.g0", "").contains("-vista-");
    private static final boolean REEL = System.getProperty("starship.g0", "").contains("-reel-");
    private static void sun(Minecraft mc, int time) {
        fixture(mc, who -> {
            var level = who.serverLevel();
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, who.getServer());
            level.setDayTime(time);
            if (System.getProperty("starship.g0", "").contains("-rain-"))
                level.setWeatherParameters(0, 6000, true, false);
        });
    }
    private static final boolean PERF = System.getProperty("starship.g0", "").endsWith("-perf");
    private static void shot(Minecraft mc, String tag) throws IOException {
        if (!PERF && !REEL) ClientSmoke.shot(mc, tag);
    }

    private static final FlightCapture recording = new FlightCapture("high");
    private static final StringBuilder frames = new StringBuilder("ns,mode,speed,x,y,z,view,rendered,tiles,dh,local,record,displayX,displayZ,opacity,thrust,uploads,epoch\n");
    private static long due;
    private static int record;

    static void frame(Minecraft mc) throws IOException {
        if (DescentSmoke.recording()) {
            DescentSmoke.frame(mc);
            return;
        }
        var s = dev.starship.client.CabinClient.active();
        if (s == null || (REEL ? (stage != 1 && stage != 2) : stage != 1 || !s.navigation().overflight())) return;
        var at = s.navigationPose();
        long time = System.nanoTime();
        boolean save = !PERF && time >= due && Boolean.getBoolean("starship.transitCapture");
        if (save) {
            recording.record(mc);
            due = Math.max(time, due + (REEL ? 33_333_333 : 50_000_000));
        }
        float f = mc.gameRenderer.getMainCamera().getPartialTickTime();
        frames.append(time).append(',').append(s.navigation()).append(',').append(s.navigationValue() * .1)
                .append(',').append(at.x()).append(',').append(at.y()).append(',').append(at.z()).append(',')
                .append(mc.options.getCameraType()).append(',').append(FlightGroundProbe.frames()).append(',')
                .append(FlightGroundProbe.tiles()).append(',').append(FlightGroundProbe.dh()).append(',')
                .append(FlightGroundProbe.local()).append(',').append(save ? record++ : -1).append(',')
                .append(FlightGroundProbe.x(f)).append(',').append(FlightGroundProbe.z(f)).append(',')
                .append(FlightGroundProbe.coverage(f)).append(',').append(FlightGroundProbe.power(f)).append(',')
                .append(FlightGroundProbe.uploads()).append(',').append(s.epoch()).append('\n');
    }

    private static void before(ServerTickEvent.Pre e) { start = System.nanoTime(); }

    // Even a remove + re-pair between client ticks causes a flash and wipes
    // the crew's local terrain cache. Test the server event itself.
    private static void untracked(net.neoforged.neoforge.event.entity.player.PlayerEvent.StopTracking event) {
        if (serverShip != null && event.getTarget() == serverShip && serverShip.contains(event.getEntity()))
            lostTracking++;
    }

    private static void after(ServerTickEvent.Post e) {
        if (serverShip == null || e.getServer().getPlayerCount() == 0) return;
        var s = serverShip;
        var at = s.navigationPose();
        var level = (net.minecraft.server.level.ServerLevel)s.level();
        var server = e.getServer();
        int window = CruiseWindow.activeTickets(server);
        int reserve = ArrivalTickets.reservedColumns(server);
        int cx = net.minecraft.util.Mth.floor(at.x()) >> 4, cz = net.minecraft.util.Mth.floor(at.z()) >> 4;
        boolean loaded = level.getChunkSource().getChunkNow(cx, cz) != null;
        long column = net.minecraft.world.level.ChunkPos.asLong(cx, cz);
        if (s.navigation() == NavMode.HIGH && s.navigationValue() == 2560 && !loaded && column != lastChunk) skipped++;
        lastChunk = column;
        long t = System.nanoTime();
        trace.append(server.getTickCount()).append(',').append(t).append(',').append((t-start)/1e6).append(',')
                .append(s.navigation()).append(',').append(s.navigationValue() * .1).append(',').append(at.x())
                .append(',').append(at.y()).append(',').append(at.z()).append(',').append(s.getX()).append(',')
                .append(s.getZ()).append(',').append(level.getChunkSource().getLoadedChunksCount()).append(',')
                .append(window).append(',').append(reserve).append(',').append(s.epoch()).append(',')
                .append(s.isPilot(server.getPlayerList().getPlayers().getFirst())).append(',').append(loaded).append('\n');
        if (s.navigation() == NavMode.HIGH && previous != null) {
            ticks++;
            double d = Voyage.distance(at, previous);
            check(window == 0 && d <= 12.80001 && s.highReady(), "unsafe step " + d);
            // NAV_RANGE is a throttled HUD field. Derive the independent
            // boundary from this server tick's route, including on diagonals.
            double remaining = RANGE - Voyage.distance(firstServerPose, at);
            boolean inWindow = s.epoch() == completed && remaining <= 6144 + 1e-6;
            check(inWindow == (reserve > 0), "endpoint reservation " + reserve
                    + " at remaining=" + remaining + ", display=" + s.navigationRange() + ", epoch=" + s.epoch());
            if (s.navigationValue() == 2560) {
                check(Math.abs(d - 12.8) < 1e-6, "HUD did not match server route " + d);
                full++;
                longest = Math.max(longest, ++steady);
            } else steady = 0;
        }
        previous = at;
    }

    private static void next(int tick) { stage++; began = tick; }

    // Two rejected launches in an isolated world before the diagonal flight.
    private static void preflight(Minecraft mc, CabinEntity ship, int tick, int age) {
        if (stage == -2 && age == 1) {
            ceiling = net.minecraft.core.BlockPos.containing(origin.x(), origin.y() + 44, origin.z());
            fixture(mc, who -> {
                var level = who.serverLevel();
                check(level.isEmptyBlock(ceiling) && level.setBlockAndUpdate(ceiling,
                        Blocks.STONE.defaultBlockState()), "test ceiling");
            });
        }
        if (age == 10) click(mc, "cruise");
        if (age == 18) {
            button(mc, "speed.256");
            button(mc, "engage");
        }
        var mode = ship.navigation();
        check((mode == NavMode.MANUAL || mode == NavMode.CLIMB) && ship.epoch() == 0
                && Voyage.distance(ship.navigationPose(), origin) < .01 && ship.driving(mc.player), "premature skip");
        if (mode == NavMode.CLIMB) climbed = true;
        if (stage == -1 && age == 34) {
            check(climbed && mode == NavMode.CLIMB, "did not climb");
            click(mc, "brake");
        }
        check(age < 150, "climb guard did not stop");
        if (age < 40 || mode != NavMode.MANUAL) return;
        check(climbed && ship.getY() > origin.y() + 4 && !ship.highReady(), "climb guard");
        tickets(mc, true);
        if (stage == -2) {
            double gap = ceiling.getY() - ship.getY() - 4.25;
            check(gap >= 0 && gap < 1, "ceiling gap " + gap);
            fixture(mc, who -> {
                var level = who.serverLevel();
                check(level.getBlockState(ceiling).is(Blocks.STONE)
                        && level.removeBlock(ceiling, false), "ceiling not intact");
            });
            System.out.println("G51 ceiling stopped with gap=" + gap);
        } else {
            check(ship.getY() < origin.y() + 20, "late brake");
            System.out.println("G51 B during climb held position at " + ship.pose());
        }
        origin = ship.pose();
        climbed = false;
        next(tick);
    }

    static void step(Minecraft mc, CabinEntity s, int tick, String scenario, String world) throws IOException {
        if (origin == null) {
            origin = s.pose();
            if (GATE) stage = -2;
            if (SHADE) sun(mc, 11500);
            if (VISTA || REEL) sun(mc, scenario.contains("-dusk-") ? 11400 : scenario.contains("-night-") ? 18000 : 3700);
            fixture(mc, p -> {
                serverShip = CabinEntity.current(p);
                firstServerPose = serverShip.pose();
                NeoForge.EVENT_BUS.addListener(HighFlightSmoke::before);
                NeoForge.EVENT_BUS.addListener(HighFlightSmoke::after);
                NeoForge.EVENT_BUS.addListener(HighFlightSmoke::untracked);
            });
            began = tick;
        }
        int age = tick - began;
        var mode = s.navigation();
        var at = s.navigationPose();
        var p = mc.player;
        double d = Voyage.distance(origin, at);
        dh = Math.max(dh, FlightGroundProbe.dh());
        local = Math.max(local, FlightGroundProbe.local());
        renders = Math.max(renders, FlightGroundProbe.frames());
        maxTiles = Math.max(maxTiles, FlightGroundProbe.tiles());
        if (mode == NavMode.HIGH && s.navigationValue() > 0 && FlightGroundProbe.view(s) != 256) slow++;
        if (tick % 60 == 0) System.out.println("G51 ground dh=" + dh + " local=" + local + " frames=" + renders
                + " tiles=" + FlightGroundProbe.tiles() + " limit=" + FlightGroundProbe.view(s));
        if (tick % 20 == 0) System.out.printf(java.util.Locale.ROOT, "G51 stage=%d age=%d %s Y=%.2f d=%.1f full=%d%n",
                stage, age, mode, at.y(), d, full);
        check(age < (LONG ? 3700 : 1500) && !mode.jump(), "flight timeout " + mode);
        if (!WORK || workAge < 53) cargo(s);
        else check(s.blocks().values().stream().anyMatch(b -> b.is(Blocks.GOLD_BLOCK)), "cargo disappeared");
        switch (stage) {
            case -2, -1 -> preflight(mc, s, tick, age);
            case 0 -> {
                if (age == 10) click(mc, "cruise");
                if (age == 18) {
                    if (TURN) {
                        button(mc, "position");
                        input(mc, 0, Double.toString(origin.x()));
                        input(mc, 1, Double.toString(origin.z() + RANGE));
                    } else if (GATE) {
                        button(mc, "position");
                        input(mc, 0, String.format(java.util.Locale.ROOT, "%.3f", origin.x() + .6 * RANGE));
                        input(mc, 1, String.format(java.util.Locale.ROOT, "%.3f", origin.z() - .8 * RANGE));
                    } else input(mc, 0, String.valueOf(RANGE));
                    button(mc, "speed.256");
                    button(mc, "auto");
                }
                if (age == 24) shot(mc, "high-plan");
                // A real shader pass for both pages. The flight below must still use the original
                // coordinates, automatic guidance and 256 m/s after switching back to the editor.
                boolean checkOverview = TURN && scenario.endsWith("-iris");
                if (checkOverview) {
                    if (age == 26) button(mc, "overview");
                    if (age == 34) {
                        check(mc.screen != null && mc.screen.getClass().getSimpleName().equals("CabinPanel"),
                                "missing ship overview");
                        shot(mc, "high-overview");
                    }
                    if (age == 36) check(press(mc, "position"), "reopen coordinates from ship overview");
                    if (age == 41) {
                        check(mc.screen != null && mc.screen.getClass().getSimpleName().equals("NavigationScreen"),
                                "missing coordinate editor");
                        var fields = mc.screen.children().stream().filter(EditBox.class::isInstance)
                                .map(EditBox.class::cast).map(EditBox::getValue).toList();
                        check(fields.equals(java.util.List.of(Double.toString(origin.x()), Double.toString(origin.z() + RANGE))),
                                "lost position after overview " + fields);
                    }
                }
                if (age < (checkOverview ? 44 : 30)) return;
                button(mc, "engage");
                p.setXRot(15);
                if (VISTA || REEL) {
                    mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                    p.setYRot(s.bow() + 47);
                    p.setXRot(12);
                }
                next(tick);
            }
            case 1 -> {
                if (VISTA || REEL) CruiseViews.point(mc, s, d, age, REEL);
                if (age > 10 && d < RANGE - 1) check(mode.cruise(), "stopped early " + at);
                if (mode == NavMode.HIGH) {
                    high = true;
                    check(s.automatic() && s.highReady() && s.epoch() == completed, "automatic high gate");
                    check(d >= lastDistance - .001, "reversed " + d);
                    lastDistance = d;
                    if (scenario.equals("g51-interrupt") && d > 2280) {
                        check(s.navigationValue() == 2560 && s.epoch() == completed, "not in full flight");
                        fixture(mc, who -> {
                            check(serverShip.navigation() == NavMode.HIGH && serverShip.navigationValue() == 2560
                                    && ArrivalTickets.reservedColumns(who.getServer()) > 0, "no active arrival lease");
                            serverShip = null;
                        });
                        recording.close();
                        Files.writeString(Path.of("frames.csv"), frames);
                        saveFixture(s, world);
                        Files.writeString(Path.of("result.txt"), "PASS closing at 256 m/s, before commit, lease active, route="
                                + at + " physical=" + s.pose());
                        Files.writeString(Path.of("high-result.txt"), Files.readString(Path.of("result.txt")));
                        leave(mc);
                        return;
                    }
                    if (WORK && d > 820) {
                        work(mc, s);
                        return;
                    }
                    if (!VISTA && !REEL && !cockpit && d > 570) {
                        shot(mc, "high-bridge");
                        cockpit = true;
                    }
                    if (!VISTA && !REEL && d > 810) {
                        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                        p.setYRot(s.bow() + 47);
                        p.setXRot(16);
                    }
                    if (!exterior && d > 1310) {
                        shot(mc, "high-exterior");
                        exterior = true;
                    }
                    if (!VISTA && !REEL) {
                        if (d > 2100 && d < 3300) p.setXRot(37);
                        if (d >= 2450 && d < 2463) shot(mc, "high-below");
                        if (d > 3500) p.setXRot(LONG ? 18 : 6);
                    }
                    if (d > 4150 && !brakes) {
                        shot(mc, "high-distance");
                        brakes = true;
                    }
                }
                if (age < 12 || mode != NavMode.MANUAL) return;
                if (!REEL) {
                    recording.close();
                    Files.writeString(Path.of("frames.csv"), frames);
                }
                check(high && longest >= (LONG ? 2350 : 200) && Math.abs(forwardAtHeight(s) - RANGE) < .02,
                        "finite leg " + at + " longest=" + longest);
                check(s.epoch() == completed + 1 && (WORK || s.driving(p)), "rejoin lost seat");
                if (TURN) check(Math.abs(s.getX() - origin.x()) < .005
                        && Math.abs(s.getZ() - origin.z() - RANGE) < .005
                        && Math.abs(s.heading() + 90) < .001, "rotated arrival " + s.pose());
                if (GATE) check(Math.abs(s.getX() - origin.x() - .6 * RANGE) < .005
                        && Math.abs(s.getZ() - origin.z() + .8 * RANGE) < .005, "coordinate course " + s.pose());
                if (WORK) {
                    check(smelted && p.containerMenu instanceof FurnaceMenu, "open menu lost at commit");
                    shift(mc, 2);
                    p.closeContainer();
                }
                tickets(mc, true);
                next(tick);
            }
            case 2 -> {
                if (VISTA && age == 40) shot(mc, "settled");
                if ((VISTA || REEL) && age < 62) {
                    if (age == 10) shot(mc, "high-arrived");
                    return;
                }
                if (REEL && age == 62) {
                    recording.close();
                    Files.writeString(Path.of("frames.csv"), frames);
                }
                if (WORK) {
                    if (age == 8) {
                        check(p.getInventory().countItem(Items.IRON_INGOT) == 1, "item count");
                        aim(mc, s);
                    }
                    if (age == 14) KeyMapping.click(mc.options.keyUse.getKey());
                    if (age < 30) return;
                    check(s.driving(p), "reclaim helm");
                }
                if (SHADE) {
                    if (age == 1) {
                        p.setYRot(s.bow() + 80);
                        p.setXRot(13);
                    }
                    if (age == 34) shot(mc, "shade-sunset");
                    if (age == 35) {
                        p.setYRot(s.bow() - 95);
                        p.setXRot(20);
                    }
                    if (age == 62) shot(mc, "shade-starboard");
                    if (age == 63) {
                        sun(mc, 6000);
                        p.setYRot(s.bow() + 46);
                        p.setXRot(24);
                    }
                    if (age == 111) shot(mc, "shade-noon");
                    if (age == 113) {
                        sun(mc, 9300);
                        p.setYRot(s.bow() + 32);
                        p.setXRot(37);
                    }
                    if (age == 165) shot(mc, "shade-afternoon");
                    if (age == 170) sun(mc, 18000);
                    if (age == 222) shot(mc, "shade-night");
                    if (age < 230) return;
                }
                if (age == 10) shot(mc, "high-arrived");
                if (age < 22) return;
                origin = s.pose();
                if (completed + 1 < LEGS) {
                    fixture(mc, who -> {
                        check(CabinEntity.current(who) == serverShip && !serverShip.running(), "crew between legs");
                        check(lostTracking == 0, "untracked before leg " + (completed + 2));
                        completed++;
                        longest = steady = 0;
                        firstServerPose = serverShip.pose();
                    });
                    System.out.println("G51 arrived without unpairing leg=" + completed + " at " + origin);
                    lastDistance = 0;
                    high = false;
                    stage = 0;
                    began = tick;
                    return;
                }
                quickPress = true;
                next(tick);
            }
            case 3 -> {
                if (age > 40) check(mode == NavMode.HIGH, "quick R " + mode);
                if (d < 1250) return;
                check(s.navigationValue() == 2560, "quick speed");
                click(mc, "brake");
                next(tick);
            }
            case 4 -> {
                if (mode == NavMode.ARRIVAL || mode == NavMode.REJOIN) {
                    if (frozen == null) frozen = at;
                    check(Voyage.distance(at, frozen) < .01, "B drift");
                    stopAge++;
                }
                if (mode != NavMode.MANUAL) return;
                check(s.epoch() == completed + 2 && frozen != null && Voyage.distance(at, frozen) < .02 && s.driving(p), "B rejoin " + at);
                next(tick);
            }
            case 5 -> {
                if (age < (SHADE ? 240 : 110)) return;
                if (scenario.contains("-descent-") && !CruiseViews.descend(mc, s, age - 110)) return;
                tickets(mc, true);
                check(Voyage.distance(s.pose(), frozen) < .02, "stopped drift");
                fixture(mc, who -> {
                    check(CabinEntity.current(who) == serverShip && !serverShip.running(), "server lost crew");
                    check(lostTracking == 0, "occupied ship untracked " + lostTracking + " times");
                    serverShip = null;
                });
                saveFixture(s, world);
                check(skipped >= (LONG ? 1800 : 128), "too few skipped columns " + skipped);
                check(renders >= 200 && local > 0 && maxTiles <= 625, "terrain frames=" + renders + " local=" + local);
                if (VISTA || REEL) {
                    check(FlightGroundProbe.advanced() && FlightGroundProbe.uploads() > 0
                            && FlightGroundProbe.uploads() < renders, "survey shader or cache inactive");
                }
                Files.writeString(Path.of("result.txt"), "PASS " + scenario + " normal Overworld " + world + " finite=" + RANGE
                        + " high=" + ticks + " full=" + full + " longest=" + longest + " B=" + frozen + " held=" + stopAge
                        + " skipped=" + skipped + " groundFrames=" + renders + " local=" + local + " dh=" + dh + " maxTiles=" + maxTiles + " slow=" + slow
                        + " ceilingBrakeDiagonal=" + GATE + " worked=" + smelted + " walked=" + walked + " landing=" + s.pose()
                        + " legs=" + LEGS + " epoch=" + s.epoch() + " seat cargo tickets lostTracking=" + lostTracking);
                Files.writeString(Path.of("high-result.txt"), Files.readString(Path.of("result.txt")));
                leave(mc);
            }
        }
    }

    private static void saveFixture(CabinEntity s, String world) throws IOException {
        Files.writeString(Path.of("navigation.txt"), world + "\n" + s.getUUID() + "\n" + s.getX() + "\n"
                + s.getY() + "\n" + s.getZ() + "\n" + s.heading());
        Files.writeString(Path.of("flight.csv"), trace);
    }

    static void leave(Minecraft mc) {
        // Follow the integrated-server branch of PauseScreen.onDisconnect.
        mc.level.disconnect();
        mc.disconnect(new net.minecraft.client.gui.screens.GenericMessageScreen(
                net.minecraft.network.chat.Component.translatable("menu.savingLevel")));
        mc.setScreen(new net.minecraft.client.gui.screens.TitleScreen());
        mc.stop();
    }

    private static double forwardAtHeight(CabinEntity s) {
        return forward(s, new Pose(origin.x(), s.getY(), origin.z(), origin.yaw()));
    }
}
