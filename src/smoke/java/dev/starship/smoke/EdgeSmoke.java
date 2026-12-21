package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.Deck;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.network.PacketDistributor;

/** Repeat the same physical inputs in the stationary control and the rotating cabin. */
final class EdgeSmoke {
    private static UUID first;
    private static int tick;
    private static boolean sawJump;

    private static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException("Edges tick " + tick + " " + why);
    }

    private static void straight(Minecraft mc, CabinEntity c) {
        mc.player.setYRot(c.heading());
        mc.player.setXRot(0);
    }

    private static void height(Minecraft mc, CabinEntity c, double y) {
        check(Math.abs(c.feet(mc.player).y() - y) < .001 && c.supported(mc.player),
                "feet " + c.feet(mc.player) + " expected " + y);
    }

    static void step(Minecraft mc, int time) throws IOException {
        tick = time;
        var p = mc.player;
        if (time == 20) p.connection.sendCommand("tp @s -120 -55 -130 179 0");
        if (time < 40) return;
        boolean moving = time >= 390;
        int t = (time - 40) % 350;
        if (t == 0) p.connection.sendCommand(moving ? "starship g0 spawn" : "starship g0 fixed");
        if (t < 20) return;
        var c = CabinClient.active();
        if (t < 320) check(c != null && !p.isPassenger(), "lost membership");
        switch (t) {
            case 20 -> {
                if (!moving) first = c.getUUID();
                else {
                    check(!first.equals(c.getUUID()), "same cabin");
                    p.connection.sendCommand("starship g0 orbit");
                }
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:iron_block");
                sawJump = false;
            }
            case 34 -> {
                var hit = c.look(p, 0, 90);
                PacketDistributor.sendToServer(new CabinInput(c.getId(), c.epoch(), c.session(p), 0, 0, 0, 90, CabinInput.USE,
                        CabinInput.code(hit.block()), Deck.index(new Cell(2, 0, 3)), 0, 0, 0));
            }
            case 43 -> {
                check(c.blocks().isEmpty(), "spoofed cell accepted");
                CabinSmoke.click(mc, c, 0, 0, 0, CabinInput.USE);
                check(c.selection(new Cell(0, 0, 0)).outline().isEmpty(), "empty target outlined");
            }
            case 55 -> {
                check(c.blocks().get(new Cell(0, 0, 0)).is(Blocks.IRON_BLOCK), "first placement");
                straight(mc, c);
                mc.options.keyUp.setDown(true);
            }
            case 59 -> {
                check(c.supported(p) && Math.abs(c.feet(p).z() + .873) < .005, "bad run-up " + c.feet(p));
                mc.options.keyJump.setDown(true);
            }
            case 62 -> mc.options.keyJump.setDown(false);
            case 65 -> mc.options.keyUp.setDown(false);
            case 80 -> {
                check(sawJump, "no airborne tick");
                height(mc, c, 1);
                CabinSmoke.click(mc, c, 0, 1, 0, CabinInput.BREAK);
            }
            case 98 -> {
                height(mc, c, 0);
                check(c.blocks().isEmpty(), "block below feet");
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:stone_slab");
            }
            case 111 -> CabinSmoke.click(mc, c, 0, 0, 2, CabinInput.USE);
            case 122 -> {
                straight(mc, c);
                mc.options.keyUp.setDown(true);
            }
            case 129 -> mc.options.keyUp.setDown(false);
            case 144 -> {
                height(mc, c, .5);
                CabinSmoke.click(mc, c, 0, 0, 2, CabinInput.BREAK);
            }
            case 162 -> {
                height(mc, c, 0);
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:iron_block");
            }
            case 175 -> CabinSmoke.click(mc, c, 0, 3, 2, CabinInput.USE);
            case 185 -> {
                check(c.blocks().get(new Cell(0, 2, 2)).is(Blocks.IRON_BLOCK), "ceiling");
                mc.options.keyJump.setDown(true);
            }
            case 195 -> mc.options.keyJump.setDown(false);
            case 206 -> {
                height(mc, c, 0);
                CabinSmoke.click(mc, c, 0, 3, 2, CabinInput.BREAK);
            }
            case 219 -> {
                straight(mc, c);
                p.connection.sendCommand("starship g0 rig");
            }
            case 238 -> CabinSmoke.click(mc, c, 2, 0, 2, CabinInput.USE);
            case 255 -> {
                check(p.containerMenu instanceof ChestMenu, "chest");
                var name = p.containerMenu.getSlot(0).getItem().getHoverName().getString();
                check(name.contains(c.getStringUUID().substring(0, 8)), "crossed inventories " + name);
                p.setYRot(p.getYRot() + 180);
            }
            case 275 -> {
                check(p.containerMenu instanceof ChestMenu, "looking away closed an in-range chest");
                var server = mc.getSingleplayerServer();
                var id = c.getUUID();
                server.submit(() -> {
                    var level = server.overworld();
                    var ship = (CabinEntity) level.getEntity(id);
                    check(level.removeBlock(ship.storage(new Cell(2, 0, 2)), false), "remove open chest");
                }).join();
            }
            case 300 -> {
                check(p.containerMenu == p.inventoryMenu, "removed chest left a stale menu");
                if (moving) p.connection.sendCommand("starship g0 stop");
                System.out.println("G0 edges PASS " + (moving ? "moving" : "fixed") + " " + c.getUUID());
            }
            case 320 -> p.connection.sendCommand("starship g0 leave");
            case 338 -> {
                check(c == null, "exit");
                if (moving) {
                    Files.writeString(Path.of("result.txt"), "PASS fixed and moving: placement, mismatch rejection, walk jump, "
                            + "break underfoot, slab, low ceiling, separate inventories, persistent menu on turn, invalidation on removal and exit");
                    mc.stop();
                }
            }
            default -> { }
        }
        if (t >= 56 && t < 80 && !c.supported(p)) sawJump = true;
        if (t >= 186 && t <= 205) check(c.feet(p).y() <= .20001, "through low ceiling");
    }

    private EdgeSmoke() {}
}
