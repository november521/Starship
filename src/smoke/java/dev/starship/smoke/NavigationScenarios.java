package dev.starship.smoke;

import static dev.starship.smoke.NavigationSmoke.*;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.NavIntent;
import dev.starship.cabin.NavMode;
import dev.starship.cabin.NavigationFixtures;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Pose;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.network.PacketDistributor;

/** Collision, screen, stale-message, autopilot and long-run checks in temporary flat worlds. */
final class NavigationScenarios {
    private static final Cell FURNACE = new Cell(2, 0, 8);
    private static int phase, since, leg, peak, stops;
    private static boolean slowing, obstructed;
    private static Pose start, serverStart;
    private static UUID neighbour;
    private static BlockPos obstacle;
    private static NavIntent stale;
    private static CabinInput staleBrake;
    private static final StringBuilder record = new StringBuilder();

    private static void mark(int tick, CabinEntity ship, String result) {
        System.out.println("G5 detail " + tick + " " + result + " at " + ship.pose());
        record.append(result).append(' ');
        phase++;
        start = ship.pose();
        leg = ship.leg();
        fixture(Minecraft.getInstance(), who -> serverStart = CabinEntity.current(who).pose());
        peak = 0;
        slowing = false;
        since = tick;
    }

    private static void wall(Minecraft mc, int distance) {
        fixture(mc, who -> {
            var s = CabinEntity.current(who);
            obstacle = BlockPos.containing(s.getX() + distance, s.getY(), s.getZ());
            check(who.serverLevel().setBlockAndUpdate(obstacle, Blocks.STONE.defaultBlockState()), "wall");
        });
    }

    private static void removeWall(Minecraft mc) {
        fixture(mc, who -> check(who.serverLevel().removeBlock(obstacle, false), "wall cleanup"));
    }

    private static void board(Minecraft mc, CabinEntity ship, int age) {
        if (age == 7) aim(mc, ship);
        if (age == 12) KeyMapping.click(mc.options.keyUse.getKey());
        if (age >= 26) check(ship.driving(mc.player), "return to helm " + ship.feet(mc.player));
    }

    private static void shift(Minecraft mc, int slot) {
        var p = mc.player;
        check(p.containerMenu instanceof FurnaceMenu, "inventory " + p.containerMenu);
        mc.gameMode.handleInventoryMouseClick(p.containerMenu.containerId, slot, 0, ClickType.QUICK_MOVE, p);
    }

    static void run(Minecraft mc, CabinEntity ship, int tick, String scenario, String world) throws IOException {
        var p = mc.player;
        var mode = ship.navigation();
        int age = tick - since;
        peak = Math.max(peak, ship.navigationValue());
        if (tick % 25 == 0 || age == 1) {
            System.out.println("G5 case " + phase + " age=" + age + " " + ship.pose() + " " + mode + " " + ship.navigationValue()
                    + " pilot=" + ship.driving(p) + " feet=" + ship.feet(p));
            tickets(mc, false);
        }
        check(age < 850, "case " + phase + " timeout");
        if (scenario.equals("g5-stress")) {
            runs(mc, ship, tick, age, world);
            return;
        }
        switch (phase) {
            case 0 -> {
                cargo(ship);
                fixture(mc, who -> {
                    var s = CabinEntity.current(who);
                    var other = Starship.CABIN.get().create(who.serverLevel());
                    other.moveTo(s.getX() + 118, s.getY(), s.getZ(), s.heading(), 0);
                    check(other.prepare(false, CabinPlan.DAYLIGHT) && who.serverLevel().addFreshEntity(other), "neighbour");
                    neighbour = other.getUUID();
                    NavigationFixtures.foreignPoint(who);
                });
                click(mc, "cruise");
                mark(tick, ship, "neighbour");
            }
            case 1 -> {
                if (age == 12) {
                    check(ship.pilotBook().size() == 1 && !ship.pilotBook().getFirst().local(p), "foreign point");
                    button(mc, "points");
                }
                if (age == 17) {
                    ClientSmoke.shot(mc, "nav-foreign");
                    check(!press(mc, "confirm"), "foreign allowed");
                    PacketDistributor.sendToServer(NavIntent.of(ship, p, NavIntent.Action.JUMP, NavIntent.Target.MARK,
                            0, 0, 0, false, ship.pilotBook().getFirst().id(), ""));
                }
                if (age < 25) return;
                check(mode == NavMode.MANUAL && ship.leg() == leg, "foreign server validation");
                button(mc, "close");
                stale = NavIntent.of(ship, p, NavIntent.Action.STOP, 0);
                staleBrake = CabinInput.of(ship, p, ship.leg(), dev.starship.core.controls.Keys.BRAKE, 0, 0,
                        CabinInput.DRIVE, null);
                click(mc, "fast_cruise");
                mark(tick, ship, "dimension-rejected");
            }
            case 2, 3 -> {
                if (age == 18) {
                    PacketDistributor.sendToServer(stale);
                    PacketDistributor.sendToServer(staleBrake);
                }
                if (age == 25) check(mode.cruise() && ship.leg() != leg, "stale stop");
                if (mode == NavMode.BRAKING) {
                    if (!slowing && age > 14) ClientSmoke.shot(mc, phase == 2 ? "nav-neighbour" : "nav-mountain");
                    slowing = true;
                }
                if (mode != NavMode.MANUAL || age < 28) return;
                double d = forward(ship, start);
                double gap = (phase == 2 ? 118 - 38 : obstacle.getX() - start.x() - 19) - d;
                check(peak > 160 && slowing && gap > 13.8 && gap < 24, "braking " + d + " gap=" + gap + " peak=" + peak);
                tickets(mc, true);
                if (phase == 2) {
                    fixture(mc, who -> who.serverLevel().getEntity(neighbour).discard());
                    wall(mc, 127);
                    click(mc, "fast_cruise");
                    mark(tick, ship, "ship-stop-" + gap);
                } else {
                    removeWall(mc);
                    wall(mc, 160);
                    click(mc, "cruise");
                    mark(tick, ship, "terrain-stop-" + gap);
                }
            }
            case 4, 5 -> {
                if (age == 6) input(mc, 0, "160");
                if (age == 10) button(mc, "confirm");
                if (age == 30) check(mode == NavMode.CHARGE, "jump not started");
                if (phase == 5 && !obstructed && mode == NavMode.ENTRY) {
                    wall(mc, 160);
                    obstructed = true;
                }
                if (age < 50 || mode != NavMode.MANUAL) return;
                fixture(mc, who -> check(serverStart.equals(CabinEntity.current(who).pose()), "server drift"));
                check(Math.abs(forward(ship, start)) < .001 && ship.epoch() == 0 && (phase != 5 || obstructed), "blocked jump");
                tickets(mc, true);
                removeWall(mc);
                click(mc, phase == 4 ? "cruise" : "fast_cruise");
                mark(tick, ship, phase == 4 ? "occupied-destination" : "late-obstruction");
            }
            case 6 -> {
                if (age == 47) {
                    check(mode.cruise() && forward(ship, start) > 12, "manual cruise");
                    mc.options.keyShift.setDown(true);
                }
                if (age == 50) mc.options.keyShift.setDown(false);
                if (age < 63) return;
                check(mode == NavMode.MANUAL && !ship.driving(p), "manual Shift");
                tickets(mc, true);
                fixture(mc, who -> {
                    who.getInventory().setItem(0, new ItemStack(Items.FURNACE));
                    who.getInventory().setItem(1, new ItemStack(Items.COAL));
                    who.getInventory().setItem(2, new ItemStack(Items.RAW_IRON));
                    who.inventoryMenu.broadcastChanges();
                });
                mark(tick, ship, "manual-Shift");
            }
            case 7 -> {
                if (age == 10) {
                    check(Math.abs(forward(ship, start)) < .001, "Shift drift");
                    FreedomSmoke.use(mc, ship, FURNACE, 0);
                }
                if (age < 22) return;
                check(ship.blocks().get(FURNACE) != null && ship.blocks().get(FURNACE).is(Blocks.FURNACE), "furnace placement");
                mark(tick, ship, "furnace");
            }
            case 8, 11, 15 -> {
                board(mc, ship, age);
                if (age < 26) return;
                click(mc, phase == 15 ? "fast_cruise" : "cruise");
                mark(tick, ship, "pilot");
            }
            case 9, 12 -> {
                if (age == 8) {
                    input(mc, 0, "2048");
                    button(mc, "speed.32");
                    button(mc, "auto");
                }
                if (age == 13) button(mc, "engage");
                if (age == 52) {
                    check(ship.automatic() && mode.cruise(), "autopilot");
                    p.setXRot(-11);
                    mc.options.keyShift.setDown(true);
                }
                if (age == 55) mc.options.keyShift.setDown(false);
                if (age < 67) return;
                check(!ship.driving(p) && ship.automatic() && mode.cruise() && peak <= 320, "auto Shift");
                check(Math.abs(p.getXRot() + 11) < .01, "auto Shift turned view " + p.getXRot());
                FreedomSmoke.use(mc, ship, FURNACE, .65);
                mark(tick, ship, "auto-Shift-32");
            }
            case 10 -> {
                check(ship.automatic() && mode.cruise() && peak <= 320, "auto lost while working");
                if (age == 16) shift(mc, 31);
                if (age == 21) shift(mc, 32);
                if (age == 116) ClientSmoke.shot(mc, "nav-smelting");
                if (age < 232) return;
                check(p.containerMenu instanceof FurnaceMenu, "furnace closed");
                var result = p.containerMenu.getSlot(2).getItem();
                if (age < 330 && result.isEmpty()) return;
                check(result.is(Items.IRON_INGOT) && result.getCount() == 1 && forward(ship, start) > 225, "ingot " + result);
                shift(mc, 2);
                p.closeContainer();
                mark(tick, ship, "smelted-1-underway");
            }
            case 13 -> {
                if (age == 20) {
                    check(forward(ship, start) > 8 && p.containerMenu instanceof FurnaceMenu, "auto work");
                    for (var k : mc.options.keyMappings) if (k.getName().equals("key.starship.brake")) {
                        var press = new net.neoforged.neoforge.client.event.ScreenEvent.KeyPressed.Post(
                                mc.screen, k.getKey().getValue(), 0, 0);
                        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(press);
                        check(press.isCanceled(), "unhandled emergency brake in container");
                    }
                }
                if (age < 32) return;
                check(mode == NavMode.MANUAL && !ship.driving(p) && p.getInventory().countItem(Items.IRON_INGOT) == 1,
                        "deck stop or item count");
                tickets(mc, true);
                p.closeContainer();
                mark(tick, ship, "furnace-B");
            }
            case 14 -> {
                if (age < 12) return;
                check(Math.abs(forward(ship, start)) < .001, "deck drift");
                mark(tick, ship, "hold");
                if (++stops < 3) phase = 11;
            }
            case 16 -> {
                if (age == 16) click(mc, "panel");
                if (age == 28) {
                    check(mode.cruise() && mc.screen != null && mc.screen.getClass().getSimpleName().equals("CabinPanel"),
                            "V interrupted cruise");
                    mc.screen.onClose();
                }
                if (age == 58) {
                    check(mode.cruise(), "R");
                    click(mc, "cruise");
                }
                if (mode == NavMode.STOPPING) slowing = true;
                if (age < 61 || mc.screen == null) return;
                check(slowing && mode == NavMode.MANUAL && ship.driving(p), "plan while cruising");
                tickets(mc, true);
                button(mc, "position");
                input(mc, 0, String.valueOf(Math.round(ship.getX() + 75)));
                input(mc, 1, String.valueOf(Math.round(ship.getZ() + 40)));
                mark(tick, ship, "G-deceleration");
            }
            case 17 -> {
                if (age == 5) button(mc, "engage");
                if (mode == NavMode.TURN) slowing = true;
                if (age < 17 || mode != NavMode.MANUAL) return;
                check(slowing && Math.abs(ship.getX() - Math.round(start.x() + 75)) < .01
                        && Math.abs(ship.getZ() - Math.round(start.z() + 40)) < .01, "coordinate target " + ship.pose());
                check(ship.epoch() == 0 && ship.blocks().size() == 2, "cargo");
                tickets(mc, true);
                click(mc, "fast_cruise");
                mark(tick, ship, "turn+finite-stop");
            }
            case 18 -> {
                if (age == 31) {
                    check(mode.cruise(), "before losing key");
                    fixture(mc, who -> {
                        who.getInventory().setItem(8, ItemStack.EMPTY);
                        who.inventoryMenu.broadcastChanges();
                    });
                }
                if (age < 50) return;
                check(mode == NavMode.MANUAL && !ship.driving(p), "key loss");
                tickets(mc, true);
                mark(tick, ship, "key-loss");
                Files.writeString(Path.of("result.txt"), "PASS " + scenario + " " + record);
                mc.stop();
            }
        }
    }

    private static Pose home;
    private static int laps, streams;
    private static final Path RESTART = Path.of("navigation.txt");

    private static void runs(Minecraft mc, CabinEntity ship, int tick, int age, String world) throws IOException {
        var p = mc.player;
        check(ship.driving(p), "pilot in lap " + laps);
        if (phase == 0) cargo(ship);
        else if (phase >= 2) check(ship.blocks().size() == 3, "workshop blocks " + ship.blocks());
        var mode = ship.navigation();
        switch (phase) {
            case 0 -> {
                home = ship.pose();
                fixture(mc, NavigationFixtures::load);
                click(mc, "cruise");
                mark(tick, ship, "start");
            }
            case 1 -> {
                if (age == 9) {
                    button(mc, "points");
                    input(mc, 0, "Base");
                }
                if (age == 13) button(mc, "save");
                if (age < 25) return;
                check(ship.pilotBook().size() == 1, "saved base");
                button(mc, "ahead");
                mark(tick, ship, "saved");
            }
            case 2 -> {
                if (age == 6) input(mc, 0, "192");
                if (age < 12) return;
                var conflict = NavIntent.of(ship, p, NavIntent.Action.JUMP, NavIntent.Target.AHEAD, 4096, 0, 0, false, null, "");
                button(mc, "engage");
                PacketDistributor.sendToServer(conflict);
                mark(tick, ship, "out" + laps);
            }
            case 3 -> {
                check(!mode.jump() && ship.epoch() == laps, "racing jump won");
                if (age == 27) check(mode.cruise() && forward(ship, home) > 2, "underway " + laps);
                if (age < 30 || mode != NavMode.MANUAL) return;
                check(Math.abs(forward(ship, home) - 192) < .01 && ship.leg() == leg + 2, "outbound");
                tickets(mc, true);
                click(mc, "cruise");
                mark(tick, ship, "turnaround");
            }
            case 4 -> {
                if (age == 8) button(mc, "points");
                if (age < 14) return;
                var conflict = NavIntent.of(ship, p, NavIntent.Action.CRUISE, 64);
                button(mc, "confirm");
                PacketDistributor.sendToServer(conflict);
                streams = 0;
                mark(tick, ship, "return" + laps);
            }
            case 5 -> {
                check(!mode.cruise(), "racing cruise won");
                if (mode.stream()) streams++;
                if (age == 26) check(mode == NavMode.CHARGE, "missed charge " + laps);
                if (age < 47 || mode != NavMode.MANUAL) return;
                check(ship.epoch() == ++laps && Math.abs(forward(ship, home)) < .01 && streams >= 15
                        && ship.leg() == leg + 2, "jump home " + ship.epoch() + " " + streams);
                tickets(mc, true);
                fixture(mc, who -> NavigationFixtures.audit(who, laps == 10));
                mark(tick, ship, "ok-" + streams);
                click(mc, "cruise");
                if (laps < 10) phase = 2;
            }
            case 6 -> {
                if (age == 12) button(mc, "confirm");
                if (age < 34) return;
                check(mode == NavMode.CHARGE && ship.epoch() == 10, "interrupt charge");
                Files.writeString(RESTART, world + "\n" + ship.getUUID() + "\n" + home.x() + "\n" + home.y() + "\n" + home.z() + "\n" + home.yaw());
                Files.writeString(Path.of("result.txt"), "PASS 10 round trips, simultaneous cruise/jump attempts, 20 releases, same pilot, "
                        + ship.getUUID() + " gold, 91 named diamonds and 8 ingots intact, shutdown in charge at " + ship.pose() + " " + record);
                mc.stop();
            }
        }
    }
}
