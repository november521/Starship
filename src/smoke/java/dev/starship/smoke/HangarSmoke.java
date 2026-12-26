package dev.starship.smoke;

import dev.starship.cabin.CabinColumns;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.HangarChecks;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;

import static dev.starship.cabin.HangarChecks.*;
import static dev.starship.smoke.FreedomSmoke.use;
import static dev.starship.smoke.WorkshopSmoke.hold;

/** Walk through multiple chunk seams, operate machines on a seam and cross the old distance limit. */
final class HangarSmoke {
    private static UUID id;
    private static int tick;
    private static double far;
    private static int[] revisions;

    private static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException("Hangar tick " + tick + " " + reason);
    }

    static String reopen(Minecraft mc) throws IOException {
        var data = Files.readAllLines(Path.of("hangar.txt"));
        var world = data.getFirst();
        check(world.matches("FlightTest-[0-9]+"), "fixture name");
        id = UUID.fromString(data.get(1));
        mc.createWorldOpenFlows().openWorld(world, () -> { throw new IllegalStateException("test save not opened"); });
        return world;
    }

    private static void lamp(CabinEntity ship, boolean on) {
        check(ship.blocks().get(LAMP).getValue(RedstoneLampBlock.LIT) == on, "lamp " + on);
    }

    private static void run(Minecraft mc, CabinEntity ship, boolean start) {
        mc.player.setYRot(ship.heading());
        mc.player.setXRot(6);
        mc.options.keyUp.setDown(start);
        mc.options.keySprint.setDown(start);
    }

    private static void verifyState(Minecraft mc, CabinEntity ship) {
        var server = mc.getSingleplayerServer();
        check(CabinColumns.of(mc.level).size() == 15, "client grid leak or missing chunks");
        check(ship.blocks().size() == TOTAL && ship.blocks().get(new Cell(-15, 5, -32)).is(Blocks.SMOOTH_QUARTZ)
                && ship.blocks().get(new Cell(-13, 4, 31)).is(Blocks.SEA_LANTERN), "wall sync " + ship.blocks().size());
        lamp(ship, true);
        server.submit(() -> HangarChecks.verify((CabinEntity) server.overworld().getEntity(id))).join();
    }

    static void step(Minecraft mc, int time, boolean reload) throws IOException {
        tick = time;
        var p = mc.player;
        var ship = CabinClient.active();
        var server = mc.getSingleplayerServer();
        if (reload) {
            if (tick == 95) {
                check(ship != null && ship.getUUID().equals(id) && ship.plan() == CabinPlan.HANGAR, "restart identity");
                check(ship.feet(p).z() > 27, "far-end position " + ship.feet(p));
                verifyState(mc, ship);
                Files.writeString(Path.of("result.txt"), "PASS 15-column hangar, far-end recovery, 1156 cells, "
                        + "cross-chunk double chest with 7 emeralds, lit lamp, 2 frames and 1-cell edit " + id);
                mc.stop();
            }
            return;
        }
        if (tick == 15) p.connection.sendCommand("tp @s 0 -24 0 0 0");
        if (tick == 45) p.connection.sendCommand("starship g0 hangar");
        if (tick < 75) return;
        if (tick <= 447 || tick >= 601)
            check(ship != null && ship.plan() == CabinPlan.HANGAR && !p.isPassenger(), "lost hangar");
        switch (tick) {
            case 75 -> {
                id = ship.getUUID();
                check(CabinColumns.of(mc.level).size() == 0, "empty hangar allocated storage");
                p.connection.sendCommand("starship g0 orbit");
                p.connection.sendCommand("item replace entity @s hotbar.5 with minecraft:emerald 7");
                hold(mc, "minecraft:chest");
                run(mc, ship, true);
            }
            case 109 -> run(mc, ship, false);
            case 125 -> {
                var feet = ship.feet(p);
                check(Math.abs(feet.z() - 8) < .55 && Math.abs(feet.x()) < .05, "missed seam " + feet);
                use(mc, ship, CHEST, 0);
            }
            case 140 -> use(mc, ship, SECOND, 0);
            case 155 -> {
                check(ship.visual(CHEST) != null && ship.visual(SECOND) != null, "missing chest " + ship.blocks());
                hold(mc, "minecraft:air");
            }
            case 170 -> use(mc, ship, CHEST, .5);
            case 185 -> {
                check(p.containerMenu instanceof ChestMenu chest && chest.getRowCount() == 6, "not double " + ship.blocks());
                WorkshopSmoke.swap(mc, 43, 5);
            }
            case 199 -> {
                check(p.containerMenu.getSlot(43).getItem().is(Items.EMERALD), "deposit");
                ClientSmoke.shot(mc, "double-chest");
            }
            case 205 -> p.closeContainer();
            case 215 -> hold(mc, "minecraft:redstone_lamp");
            case 230 -> use(mc, ship, LAMP, 0);
            case 245 -> hold(mc, "minecraft:lever");
            case 260 -> use(mc, ship, LEVER, 0);
            case 275 -> hold(mc, "minecraft:air");
            case 290 -> use(mc, ship, LEVER, .2);
            case 305 -> {
                lamp(ship, true);
                use(mc, ship, LEVER, .2);
            }
            case 320 -> {
                lamp(ship, false);
                use(mc, ship, LEVER, .2);
            }
            case 340 -> {
                lamp(ship, true);
                check(Math.abs(ship.heading()) > 60, "stalled orbit");
                run(mc, ship, true);
            }
            case 360 -> mc.options.keyJump.setDown(true);
            case 363 -> mc.options.keyJump.setDown(false);
            case 415 -> run(mc, ship, false);
            case 430 -> {
                far = ship.feet(p).z();
                check(far > 27 && far <= 31.71, "failed to reach end " + far);
                p.connection.sendCommand("starship g0 stop");
                server.submit(() -> HangarChecks.fill((CabinEntity) server.overworld().getEntity(id))).join();
            }
            case 447 -> {
                verifyState(mc, ship);
                p.connection.sendCommand("starship g0 leave");
            }
            case 568 -> {
                check(ship == null && CabinColumns.of(mc.level).size() == 0
                        && server.submit(() -> CabinColumns.of(server.overworld()).size() == 0).join(), "grid leaked");
                p.connection.sendCommand("starship g0 board");
            }
            case 601 -> {
                verifyState(mc, ship);
                run(mc, ship, true);
                mc.options.hideGui = true;
            }
            case 630 -> {
                var surface = ship.surface();
                revisions = new int[surface.count()];
                for (int i = 0; i < revisions.length; i++) revisions[i] = surface.page(i).revision();
                check(surface.lighting().get(-12, 4, 21) == 14, "lantern not propagated");
                server.submit(() -> HangarChecks.edit((CabinEntity) server.overworld().getEntity(id), false)).join();
            }
            case 650 -> {
                check(ship.blocks().get(TILE).is(Blocks.BLUE_CONCRETE), "tile update");
                int changed = 0;
                for (int i = 0; i < revisions.length; i++) {
                    if (revisions[i] == ship.surface().page(i).revision()) continue;
                    changed++;
                    check(i == 6, "unrelated page was invalidated " + i);
                }
                check(changed == 1, "one tile must invalidate only its own mesh");
                server.submit(() -> HangarChecks.edit((CabinEntity) server.overworld().getEntity(id), true)).join();
            }
            case 670 -> check(ship.blocks().get(TILE).is(Blocks.SMOOTH_QUARTZ), "tile repair");
            case 710 -> {
                run(mc, ship, false);
                p.setYRot(ship.heading() + 180);
                p.setXRot(4);
            }
            case 728 -> ClientSmoke.shot(mc, "hangar");
            case 744 -> {
                check(ship.feet(p).z() > 27, "second run");
                Files.writeString(Path.of("hangar.txt"), server.getWorldData().getLevelName() + "\n" + id);
                Files.writeString(Path.of("result.txt"), "PASS orbit sprint jump end=" + far
                        + " cross-chunk chest, lever, delayed lamp, 1156 cells, 15 columns released and restored, light=14, one page for a tile edit " + id);
                mc.stop();
            }
        }
    }
}
