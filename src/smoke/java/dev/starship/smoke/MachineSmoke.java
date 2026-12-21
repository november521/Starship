package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
import dev.starship.cabin.MachineBench;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;

import static dev.starship.cabin.MachineBench.*;

final class MachineSmoke {
    private static int tick;
    private static UUID id;
    private static MachineBench bench;
    private static String menu;

    private static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException("Machines tick " + tick + " " + why);
    }

    private static void machine(CabinEntity ship, Cell cell, String key) {
        var state = ship.blocks().get(cell);
        check(state != null && BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals(key)
                && ship.visual(cell) != null, "missing " + key + " " + ship.blocks());
        System.out.println("G0 client machine " + cell + " " + state + " " + ship.visual(cell).getClass());
    }

    static String reopen(Minecraft mc) throws IOException {
        var data = Files.readAllLines(Path.of("g0-machines.txt"));
        var world = data.getFirst();
        check(world.matches("FlightTest-[0-9]+"), "machine fixture name");
        id = UUID.fromString(data.get(1));
        mc.createWorldOpenFlows().openWorld(world, () -> { throw new IllegalStateException("test save not opened"); });
        return world;
    }

    static void restored(Minecraft mc, int time) throws IOException {
        tick = time;
        if (tick < 75) return;
        var ship = CabinClient.active();
        var server = mc.getSingleplayerServer();
        var p = mc.player;
        check(ship != null && ship.getUUID().equals(id), "lost ship or crew");
        if (tick == 75) {
            machine(ship, MOTOR, "create:creative_motor");
            machine(ship, MILL, "create:millstone");
            machine(ship, SMELTER, "mekanism:energized_smelter");
            machine(ship, CHARGER, "ae2:charger");
            machine(ship, POWER, "ae2:creative_energy_cell");
            check(Math.abs(Mth.wrapDegrees(p.getYRot() - ship.heading() - 23)) < .02 && Math.abs(p.getXRot() - 11) < .02,
                    "orientation after restart " + (p.getYRot() - ship.heading()) + " " + p.getXRot());
            server.submit(() -> {
                bench = new MachineBench((CabinEntity) server.overworld().getEntity(id));
                bench.resumeExistingJobs();
            }).join();
            p.connection.sendCommand("starship g0 orbit");
        }
        if (tick % 5 == 0) server.submit(bench::step).join();
        if (tick >= 430 && (bench.done() || tick > 650)) {
            check(bench.done(), "disk recovery " + bench.report() + server.submit(bench::diagnose).join());
            Files.writeString(Path.of("result.txt"), "PASS third-party cold restart, restored view, no reinsertions " + bench.report());
            mc.stop();
        }
    }

    static void step(Minecraft mc, int time) throws IOException {
        tick = time;
        var s = CabinClient.active();
        var server = mc.getSingleplayerServer();
        var p = mc.player;
        if (tick == 1) Files.writeString(Path.of("g0-machines.txt"), "RUNNING");
        if ((tick >= 80 && tick <= 660 || tick >= 815) && (s == null || !id.equals(s.getUUID())))
            throw new IllegalStateException("Machines tick " + tick + " lost cabin " + CatchupSmoke.diagnostic(mc, id));
        if (tick >= 250 && tick <= 640 && tick % 5 == 0) {
            server.submit(() -> {
                bench.step();
                if (tick % 100 == 0) System.out.println("G0 client production " + tick + " " + bench.report());
            }).join();
        }
        switch (tick) {
            case 20 -> p.connection.sendCommand("tp @s 50 -55 90 142 0");
            case 45 -> p.connection.sendCommand("starship g0 spawn");
            case 70 -> {
                check(s != null && s.blocks().isEmpty(), "start");
                id = s.getUUID();
                p.connection.sendCommand("starship g0 orbit");
                WorkshopSmoke.hold(mc, "create:creative_motor");
                mc.options.hideGui = false;
            }
            case 85 -> WorkshopSmoke.floor(mc, s, MOTOR);
            case 101 -> {
                machine(s, MOTOR, "create:creative_motor");
                WorkshopSmoke.hold(mc, "create:millstone");
            }
            case 117 -> WorkshopSmoke.click(mc, s, MILL, 1, CabinInput.USE, true, true);
            case 132 -> {
                machine(s, MILL, "create:millstone");
                WorkshopSmoke.hold(mc, "mekanism:energized_smelter");
            }
            case 148 -> WorkshopSmoke.floor(mc, s, SMELTER);
            case 163 -> {
                machine(s, SMELTER, "mekanism:energized_smelter");
                WorkshopSmoke.hold(mc, "ae2:charger");
            }
            case 180 -> WorkshopSmoke.floor(mc, s, CHARGER);
            case 195 -> {
                machine(s, CHARGER, "ae2:charger");
                WorkshopSmoke.hold(mc, "ae2:creative_energy_cell");
            }
            case 210 -> WorkshopSmoke.click(mc, s, POWER, 1, CabinInput.USE, true, true);
            case 230 -> {
                machine(s, POWER, "ae2:creative_energy_cell");
                WorkshopSmoke.hold(mc, "minecraft:air");
                server.submit(() -> {
                    bench = new MachineBench((CabinEntity) server.overworld().getEntity(id));
                    bench.verifyLayout();
                }).join();
            }
            case 265 -> WorkshopSmoke.click(mc, s, SMELTER, .4, CabinInput.USE, false, false);
            case 293 -> {
                menu = p.containerMenu.getClass().getName();
                System.out.println("G0 smelter menu " + menu + " " + mc.screen);
                if (p.containerMenu != p.inventoryMenu) ClientSmoke.shot(mc, "machines-mekanism");
            }
            case 302 -> {
                if (p.containerMenu != p.inventoryMenu) p.closeContainer();
                p.setYRot(s.heading());
                p.setXRot(6);
                mc.options.keyDown.setDown(true);
                mc.options.hideGui = true;
            }
            case 316 -> mc.options.keyDown.setDown(false);
            case 333 -> ClientSmoke.shot(mc, "machines-motion");
            case 350 -> {
                p.setYRot(s.heading() + 19);
                p.setXRot(2);
            }
            case 362 -> ClientSmoke.shot(mc, "machines-create");
            case 371 -> ClientSmoke.shot(mc, "machines-create-turn");
            case 390 -> mc.options.hideGui = false;
            case 650 -> {
                String result = server.submit(() -> bench.report() + "\n" + bench.diagnose()).join();
                Files.writeString(Path.of("diagnostics.txt"), result);
                System.out.println("G0 in-flight " + result.lines().findFirst().orElseThrow());
                check(bench.done(), result);
            }
            case 665 -> p.connection.sendCommand("starship g0 leave");
            case 790 -> p.connection.sendCommand("starship g0 board");
            case 815 -> {
                server.submit(bench::verifyLayout).join();
                machine(s, SMELTER, "mekanism:energized_smelter");
                machine(s, MILL, "create:millstone");
                machine(s, CHARGER, "ae2:charger");
                check(menu.startsWith("mekanism."), "menu " + menu);
                p.connection.sendCommand("starship g0 orbit");
                p.setYRot(s.heading() + 23);
                p.setXRot(11);
                server.submit(() -> bench = new MachineBench((CabinEntity) server.overworld().getEntity(id))).join();
            }
        }
        if (tick > 815 && tick % 5 == 0) server.submit(bench::step).join();
        if (tick > 1100 && (bench.done() || tick > 1310)) {
            check(bench.done(), "after wake " + bench.report());
            Files.writeString(Path.of("g0-machines.txt"), server.getWorldData().getLevelName() + "\n" + id);
            server.submit(bench::stageForRestart).join();
            Files.writeString(Path.of("result.txt"), "PASS hand placement, flight, " + menu + ", processing twice across sleep: " + bench.report());
            mc.stop();
        }
    }

    private MachineSmoke() {}
}
