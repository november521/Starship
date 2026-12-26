package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.platform.ArrivalTickets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;

/** A real client, network packets, menus, tracking and integrated server in a new seed-7 world. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
final class CabinSmoke {
    private static int tick;
    private static UUID id;
    private static Point anchor;
    private static double error;
    private static int jumps;
    private static boolean grounded, lit, dark, heated;
    private static double originX, originZ;
    private static int waited;
    private static Point landing;
    private static UUID thrown;

    @SubscribeEvent public static void launch(ItemTossEvent event) {
        if (!(event.getPlayer() instanceof net.minecraft.server.level.ServerPlayer p)
                || !event.getEntity().getItem().is(Items.AMETHYST_SHARD)) return;
        var ship = CabinEntity.current(p);
        if (ship == null || !ship.getUUID().equals(id)) return;
        var item = event.getEntity();
        thrown = item.getUUID();
        // Predict the landing on dry stone using this particular vanilla toss, including its random spread.
        var v = item.getDeltaMovement();
        var a = ship.pose().local(new Point(item.getX(), item.getY(), item.getZ()));
        var b = ship.pose().local(new Point(item.getX() + v.x, item.getY() + v.y, item.getZ() + v.z));
        double x = a.x(), y = a.y(), z = a.z(), dx = b.x() - x, dy = v.y, dz = b.z() - z;
        for (int i = 0; i < 40; i++) {
            dy -= .04;
            x += dx;
            z += dz;
            y = Math.max(0, y + dy);
            double friction = y == 0 ? .588 : .98;
            dx *= friction;
            dz *= friction;
            dy = y == 0 ? 0 : dy * .98;
        }
        landing = new Point(x, y, z);
    }

    private static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException("G0 failed at " + tick + " " + why);
    }

    private static void command(Minecraft mc, String action) {
        mc.player.connection.sendCommand("starship g0 " + action);
    }

    static void click(Minecraft mc, CabinEntity ship, int x, int y, int z, int action) {
        var p = mc.player;
        var foot = ship.feet(p);
        double dx = x - foot.x(), dz = z + .5 - foot.z();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2(foot.y() + p.getEyeHeight() - y, Math.hypot(dx, dz)));
        p.setYRot(ship.heading() + yaw);
        p.setXRot(pitch);
        var hit = ship.look(p, yaw, pitch);
        check(hit != null, "no hit from " + foot + " to " + x + "/" + y + "/" + z
                + " within reach " + p.blockInteractionRange());
        System.out.println("G0 click " + hit);
        PacketDistributor.sendToServer(CabinInput.of(ship, p, 0, 0, yaw, pitch, action, hit));
    }

    private static boolean serverCheck(Minecraft mc, boolean drift) {
        var server = mc.getSingleplayerServer();
        UUID playerId = mc.player.getUUID();
        return server.submit(() -> {
            var level = server.overworld();
            var ship = (CabinEntity) level.getEntity(id);
            var p = server.getPlayerList().getPlayer(playerId);
            check(ship != null && p != null && ship.contains(p) && !p.isPassenger(), "server membership");
            if (drift) {
                Point at = ship.pose().local(new Point(p.getX(), p.getY(), p.getZ()));
                error = Math.max(error, Math.max(Math.abs(at.y() - anchor.y()),
                        Math.hypot(at.x() - anchor.x(), at.z() - anchor.z())));
                check(error <= .05 && ship.supported(p), "drift " + error);
            }
            return ship.running() || ship.travelling();
        }).join();
    }

    static void step(Minecraft mc, int time) throws IOException {
        var p = mc.player;
        var ship = CabinClient.active();
        tick++;
        if (tick == 12) {
            p.connection.sendCommand("time set 1000");
            p.connection.sendCommand("tp @s -45 -55 -45 45 0");
        }
        if (tick == 35) command(mc, "spawn");
        if (tick < 55) return;
        if (ship == null && tick >= 1800 && ++waited < 300) { tick--; return; }
        check(ship != null && ship.contains(p) && !p.isPassenger(), "client membership");
        if (tick == 55) {
            id = ship.getUUID();
            anchor = ship.feet(p);
            p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:iron_block");
            mc.options.hideGui = false;
            ClientSmoke.shot(mc, "g0-empty");
            Samples.begin();
        }
        if (tick == 70) click(mc, ship, 0, 0, 0, CabinInput.USE);
        if (tick == 83) {
            check(ship.blocks().containsKey(new Cell(0, 0, 0)), "wrong edit " + ship.blocks());
            ClientSmoke.shot(mc, "g0-edit");
            click(mc, ship, 0, 1, 0, CabinInput.BREAK);
        }
        if (tick == 98) {
            check(ship.blocks().isEmpty(), "break");
            p.setXRot(0);
            command(mc, "rig");
        }
        if (tick == 115) {
            check(ship.blocks().size() == 7, "equipment " + ship.blocks());
            mc.gui.getChat().clearMessages(false);
            mc.options.hideGui = true;
            p.setXRot(8);
            ClientSmoke.shot(mc, "g0-rig");
            click(mc, ship, 2, 0, 2, CabinInput.USE);
        }
        if (tick == 128) {
            check(p.containerMenu instanceof ChestMenu && p.containerMenu.getSlot(0).getItem().is(Items.IRON_PICKAXE)
                    && p.containerMenu.getSlot(0).getItem().getDamageValue() == 17, "cargo");
            ClientSmoke.shot(mc, "g0-chest");
            p.closeContainer();
            command(mc, "load");
        }
        if (tick == 141) {
            p.setYRot(ship.heading());
            p.setXRot(4);
            command(mc, "line");
        }
        if (tick > 130 && tick <= 1710) {
            var lamp = ship.blocks().get(new Cell(0, 2, 2));
            if (lamp != null && lamp.getValue(RedstoneLampBlock.LIT)) lit = true;
            else if (lit) dark = true;
            var furnace = ship.blocks().get(new Cell(-2, 0, 2));
            heated |= furnace != null && furnace.is(Blocks.FURNACE) && furnace.getValue(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT);
        }
        if (tick == 180) ClientSmoke.shot(mc, "g0-flight");
        if (tick == 185) mc.options.hideGui = false;
        if (tick > 155 && tick <= 1440) {
            boolean busy = serverCheck(mc, true);
            if ((tick == 800 || tick == 1440) && busy) { tick--; return; }
            if (tick == 800) {
                check(Math.abs(Math.hypot(ship.getX() + 44.5, ship.getZ() + 44.5) - 256) < 2, "line " + ship.pose());
                check(lit && dark && heated, "redstone " + lit + " " + dark + " " + heated);
                System.out.println("G0 line PASS " + ship.pose() + " drift " + error);
                command(mc, "orbit");
            }
            if (tick == 1440) {
                System.out.println("G0 orbit PASS " + ship.pose() + " drift " + error);
                command(mc, "orbit");
                grounded = true;
            }
        }
        if (tick >= 1441 && tick <= 1680) {
            mc.options.keyJump.setDown((tick - 1441) % 24 < 4);
            if (grounded && !ship.supported(p)) jumps++;
            grounded = ship.supported(p);
        }
        if (tick == 1681) {
            check(jumps == 10 && grounded, "jumps " + jumps);
            command(mc, "stop");
        }
        if (tick == 1710) {
            Samples.finish(mc, "cabin-route-machines");
            originX = ship.getX();
            originZ = ship.getZ();
            command(mc, "transfer");
        }
        if (tick == 1725) command(mc, "cancel");
        if (tick == 1760) {
            check(ship.epoch() == 0 && !serverCheck(mc, false) && Math.hypot(ship.getX() - originX, ship.getZ() - originZ) < .05, "abort");
            click(mc, ship, -2, 0, 2, CabinInput.USE);
        }
        if (tick == 1775) {
            check(mc.screen instanceof AbstractContainerScreen && p.containerMenu instanceof FurnaceMenu, "furnace screen");
            if (p.containerMenu.getSlot(2).getItem().getCount() < 8 && ++waited < 300) { tick--; return; }
            check(p.containerMenu.getSlot(2).getItem().is(Items.IRON_INGOT)
                    && p.containerMenu.getSlot(2).getItem().getCount() == 8
                    && p.containerMenu.getSlot(0).getItem().isEmpty() && p.containerMenu.getSlot(1).getItem().isEmpty(), "iron");
            ClientSmoke.shot(mc, "g0-ingots");
            mc.gameMode.handleInventoryMouseClick(p.containerMenu.containerId, 2, 0, ClickType.QUICK_MOVE, p);
            p.closeContainer();
            waited = 0;
        }
        if (tick == 1790) command(mc, "transfer");
        if (tick == 1900) {
            if (serverCheck(mc, false) && ++waited < 780) { tick--; return; }
            check(ship.getUUID().equals(id) && ship.epoch() == 1, "commit");
            check(Math.abs(Math.hypot(ship.getX() - originX, ship.getZ() - originZ) - 4096) < .05, "distance");
            var server = mc.getSingleplayerServer();
            check(server.submit(() -> ArrivalTickets.reservedColumns(server)).join() == 0, "ticket leak");
            click(mc, ship, 2, 0, 2, CabinInput.USE);
        }
        if (tick == 1920) {
            check(p.containerMenu instanceof ChestMenu && p.containerMenu.getSlot(0).getItem().getDamageValue() == 17, "lost cargo");
            p.closeContainer();
            check(p.getInventory().countItem(Items.IRON_INGOT) == 8, "furnace extraction");
            command(mc, "load");
            p.setYRot(ship.heading());
            p.setXRot(6);
            p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:amethyst_shard");
        }
        if (tick == 1935) {
            check(p.drop(false), "drop");
            command(mc, "orbit");
        }
        if (tick == 1975) {
            var server = mc.getSingleplayerServer();
            server.submit(() -> {
                var level = server.overworld();
                var s = (CabinEntity) level.getEntity(id);
                var list = level.getEntitiesOfClass(ItemEntity.class, s.getBoundingBox().inflate(6),
                        item -> item.getItem().is(Items.AMETHYST_SHARD));
                check(list.size() == 1 && list.getFirst().getItem().getCount() == 1, "unique drop aboard");
                var item = list.getFirst();
                var at = s.pose().local(new Point(item.getX(), item.getY(), item.getZ()));
                check(item.getUUID().equals(thrown) && landing != null && Math.abs(at.y()) < .01
                        && Math.hypot(at.x() - landing.x(), at.z() - landing.z()) < .02,
                        "drop drift " + at + " expected " + landing);
            }).join();
            mc.options.keyUp.setDown(true);
        }
        if (tick == 1993) mc.options.keyUp.setDown(false);
        if (tick == 1994) mc.options.keyDown.setDown(true);
        if (tick == 2005) {
            check(p.getInventory().countItem(Items.AMETHYST_SHARD) == 1, "pickup");
            command(mc, "stop");
        }
        if (tick == 2012) mc.options.keyDown.setDown(false);
        if (tick == 2180) click(mc, ship, -2, 0, 2, CabinInput.USE);
        if (tick == 2200) {
            check(p.containerMenu instanceof FurnaceMenu && p.containerMenu.getSlot(2).getItem().getCount() == 1,
                    "expected second job in progress before save");
            p.closeContainer();
            String result = "PASS G0 creative test cabin " + id + " drift=" + error + " jumps=" + jumps
                    + " rig, named pick, redstone, hopper, 8 ingots, cancel, 4096, cargo, ticket release, drop/pickup, mid-job save";
            Files.writeString(Path.of("result.txt"), result);
            Files.writeString(Path.of("g0-reopen.txt"), mc.getSingleplayerServer().getWorldData().getLevelName()
                    + "\n" + id + "\n" + ship.getX() + "\n" + ship.getZ());
            System.out.println(result);
            mc.stop();
        }
    }

    static String reopen(Minecraft mc) throws IOException {
        var data = Files.readAllLines(Path.of("g0-reopen.txt"));
        String world = data.getFirst();
        check(world.matches("FlightTest-[0-9]+"), "test save name");
        id = UUID.fromString(data.get(1));
        originX = Double.parseDouble(data.get(2));
        originZ = Double.parseDouble(data.get(3));
        mc.createWorldOpenFlows().openWorld(world, () -> { throw new IllegalStateException("test save not opened"); });
        return world;
    }

    static void restored(Minecraft mc, int step) throws IOException {
        tick = step;
        if (step < 90) return;
        var ship = CabinClient.active();
        check(ship != null && id.equals(ship.getUUID()), "restored ship or crew");
        check(ship.epoch() == 1, "duplicate transfer");
        if (step <= 140 || step > 900)
            check(Math.hypot(ship.getX() - originX, ship.getZ() - originZ) <= .05, "wrong restored location " + ship.pose());
        if (step == 90) click(mc, ship, -2, 0, 2, CabinInput.USE);
        if (Boolean.getBoolean("starship.retired")) {
            if (step == 110) {
                var menu = mc.player.containerMenu;
                check(menu instanceof FurnaceMenu && menu.getSlot(2).getItem().getCount() == 8,
                        "second restore lost the completed job");
                mc.player.closeContainer();
                var server = mc.getSingleplayerServer();
                server.submit(() -> dev.starship.cabin.WorkshopChecks.afterMigration(
                        (CabinEntity) server.overworld().getEntity(id))).join();
            }
            if (step == 130) click(mc, ship, 2, 0, 2, CabinInput.USE);
            if (step == 150) {
                var menu = mc.player.containerMenu;
                check(menu instanceof ChestMenu && menu.getSlot(0).getItem().getDamageValue() == 17, "migrated cargo");
                mc.player.closeContainer();
                Files.writeString(Path.of("result-retired.txt"), "PASS Alpha.8 retired once " + id);
                Files.writeString(Path.of("result.txt"), "PASS second reopen, 8 ingots, no legacy duplicates " + id);
                mc.stop();
            }
            return;
        }
        if (step == 110) {
            var menu = mc.player.containerMenu;
            check(menu instanceof FurnaceMenu && menu.getSlot(2).getItem().getCount() >= 1
                    && menu.getSlot(2).getItem().getCount() < 8, "restored in-progress furnace");
            check(mc.player.getInventory().countItem(Items.AMETHYST_SHARD) == 1
                    && mc.player.getInventory().countItem(Items.IRON_INGOT) == 8, "restored player items");
            mc.player.closeContainer();
        }
        if (step == 125) click(mc, ship, 2, 0, 2, CabinInput.USE);
        if (step == 140) {
            var menu = mc.player.containerMenu;
            check(menu instanceof ChestMenu && menu.getSlot(0).getItem().getDamageValue() == 17, "restored pick");
            mc.player.closeContainer();
            command(mc, "orbit");
        }
        if (step == 170) {
            mc.options.hideGui = true;
            mc.player.setXRot(12);
            mc.player.setYRot(ship.heading());
            mc.options.keyDown.setDown(true);
        }
        if (step == 179) mc.options.keyDown.setDown(false);
        if (step == 210) ClientSmoke.shot(mc, "g0-restored");
        if (step == 220) {
            mc.options.hideGui = false;
            // Return from the screenshot position before testing normal furnace reach.
            mc.options.keyUp.setDown(true);
        }
        if (step == 229) mc.options.keyUp.setDown(false);
        if (step == 1450) click(mc, ship, -2, 0, 2, CabinInput.USE);
        if (step == 1465) ClientSmoke.shot(mc, "g0-resumed-furnace");
        if (step == 1470) {
            var menu = mc.player.containerMenu;
            check(menu instanceof FurnaceMenu && menu.getSlot(2).getItem().getCount() == 8
                    && menu.getSlot(0).getItem().isEmpty() && menu.getSlot(1).getItem().isEmpty(), "resumed smelting");
            mc.player.closeContainer();
            Files.writeString(Path.of("result.txt"), "PASS G0 restart, stable location, ship, membership, resumed smelting to 8, single pickup and pick " + id);
            mc.stop();
        }
    }
}
