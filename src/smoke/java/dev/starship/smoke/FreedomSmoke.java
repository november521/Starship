package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/** All interactions use the normal client key and the server's own ray while the ship turns. */
final class FreedomSmoke {
    private static UUID id;
    private static int tick;
    private static final Cell LOG = new Cell(-2, 0, -2), LIGHT = new Cell(2, 0, -2),
            SNOW = new Cell(1, 0, -1), DOOR = new Cell(0, 0, 1), FOOT = new Cell(2, 0, 1),
            LEFT = new Cell(-2, 0, 1), RIGHT = new Cell(-1, 0, 1), REAR = new Cell(0, 0, -4);
    private static final Cell[] EXAMPLES = {LEFT, DOOR, FOOT};
    private static final String[] DEVICES = {"create:depot", "mekanism:metallurgic_infuser", "ae2:drive"};

    private static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException("Free building tick " + tick + " " + reason);
    }

    static String reopen(Minecraft mc) throws IOException {
        var lines = Files.readAllLines(Path.of("freedom.txt"));
        var world = lines.getFirst();
        check(world.matches("FlightTest-[0-9]+"), "fixture name");
        id = UUID.fromString(lines.get(1));
        mc.createWorldOpenFlows().openWorld(world, () -> { throw new IllegalStateException("test save not opened"); });
        return world;
    }

    private static void use(Minecraft mc, CabinEntity ship, Cell cell, double y) {
        var p = mc.player;
        var feet = ship.feet(p);
        double dx = cell.x() - feet.x(), dz = cell.z() + .5 - feet.z();
        var yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        var pitch = (float) Math.toDegrees(Math.atan2(feet.y() + p.getEyeHeight() - y, Math.hypot(dx, dz)));
        p.setYRot(ship.heading() + yaw);
        p.setXRot(pitch);
        var hit = ship.look(p, yaw, pitch);
        check(hit != null && (cell.equals(hit.adjacent()) || cell.equals(hit.block())), "wrong target " + cell + " got " + hit);
        System.out.println("G0 real click " + tick + " " + p.getMainHandItem() + " " + p.getOffhandItem() + " " + hit);
        KeyMapping.click(mc.options.keyUse.getKey());
    }

    private static void verify(CabinEntity ship, boolean modded) {
        var blocks = ship.blocks();
        System.out.println("G0 freedom state " + blocks);
        if (modded) {
            for (int i = 0; i < EXAMPLES.length; i++) {
                var c = EXAMPLES[i];
                var state = blocks.get(c);
                check(state != null && BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals(DEVICES[i])
                        && ship.visual(c) != null, "lost machine " + DEVICES[i]);
            }
            return;
        }
        check(blocks.get(LOG).is(Blocks.STRIPPED_OAK_LOG), "axe use");
        check(blocks.get(LIGHT).is(Blocks.LANTERN), "offhand");
        check(blocks.get(SNOW).getValue(SnowLayerBlock.LAYERS) == 2, "snow stacking");
        check(blocks.get(LEFT).getValue(FenceBlock.EAST) && blocks.get(RIGHT).getValue(FenceBlock.WEST), "fence connection");
        check(blocks.get(FOOT).getValue(BedBlock.PART) == BedPart.FOOT
                && blocks.get(new Cell(2, 0, 2)).getValue(BedBlock.PART) == BedPart.HEAD, "bed");
        var upper = blocks.get(new Cell(0, 1, 1));
        check(blocks.get(DOOR).getValue(DoorBlock.OPEN) && upper.getValue(DoorBlock.OPEN)
                && upper.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER, "door");
        check(blocks.get(REAR).is(Blocks.DISPENSER) && ship.visual(REAR) != null, "dispenser");
    }

    static void step(Minecraft mc, int time, boolean modded, boolean reload) throws IOException {
        tick = time;
        var p = mc.player;
        var ship = CabinClient.active();
        var server = mc.getSingleplayerServer();
        if (reload) {
            if (tick != 85) return;
            check(ship != null && ship.getUUID().equals(id), "restart identity");
            verify(ship, modded);
            Files.writeString(Path.of("result.txt"), "PASS cold restart " + id + " " + ship.blocks());
            mc.stop();
            return;
        }
        if (tick == 15) p.connection.sendCommand("tp @s 0 -60 0 0 0");
        if (tick == 35) p.connection.sendCommand("starship g0 spawn");
        if (tick < 65) return;
        check(ship != null && !p.isPassenger(), "lost moving room");
        if (tick == 65) {
            id = ship.getUUID();
            server.submit(() -> WalkthroughSmoke.markers(server.overworld())).join();
            p.connection.sendCommand("starship g0 orbit");
        }
        if (modded) {
            if (tick >= 75 && tick < 165) {
                int i = (tick - 75) / 30;
                if (tick % 30 == 15) WorkshopSmoke.hold(mc, DEVICES[i]);
                if (tick % 30 == 0) use(mc, ship, EXAMPLES[i], 0);
            }
            switch (tick) {
                case 170 -> {
                    verify(ship, true);
                    WorkshopSmoke.hold(mc, "minecraft:air");
                }
                case 190 -> use(mc, ship, DOOR, .5);
                case 210 -> {
                    check(p.containerMenu.getClass().getName().startsWith("mekanism."), "native menu " + p.containerMenu);
                    ClientSmoke.shot(mc, "infuser");
                }
                case 220 -> p.closeContainer();
                case 235 -> use(mc, ship, FOOT, .5);
                case 255 -> {
                    check(p.containerMenu.getClass().getName().startsWith("appeng."), "drive menu " + p.containerMenu);
                    ClientSmoke.shot(mc, "drive");
                }
                case 265 -> p.closeContainer();
            }
        } else {
            switch (tick) {
                case 75 -> WorkshopSmoke.hold(mc, "minecraft:blue_bed");
                case 88 -> use(mc, ship, REAR, 0);
                case 100 -> {
                    check(ship.blocks().isEmpty(), "partial out-of-bounds bed");
                    use(mc, ship, FOOT, 0);
                }
                case 115 -> WorkshopSmoke.hold(mc, "minecraft:oak_fence");
                case 130 -> use(mc, ship, LEFT, 0);
                case 145 -> use(mc, ship, RIGHT, 0);
                case 160 -> WorkshopSmoke.hold(mc, "minecraft:oak_door");
                case 175 -> use(mc, ship, DOOR, 0);
                case 190 -> WorkshopSmoke.hold(mc, "minecraft:air");
                case 205 -> use(mc, ship, DOOR, .75);
                case 220 -> WorkshopSmoke.hold(mc, "minecraft:oak_log");
                case 235 -> use(mc, ship, LOG, 0);
                case 250 -> WorkshopSmoke.hold(mc, "minecraft:iron_axe");
                case 265 -> use(mc, ship, LOG, .5);
                case 280 -> {
                    WorkshopSmoke.hold(mc, "minecraft:air");
                    p.connection.sendCommand("item replace entity @s weapon.offhand with minecraft:lantern");
                }
                case 295 -> use(mc, ship, LIGHT, 0);
                case 310 -> {
                    p.connection.sendCommand("item replace entity @s weapon.offhand with minecraft:air");
                    WorkshopSmoke.hold(mc, "minecraft:snow");
                }
                case 325, 340 -> use(mc, ship, SNOW, 0);
                case 355 -> WorkshopSmoke.hold(mc, "minecraft:dispenser");
                case 370 -> use(mc, ship, REAR, 0);
                case 385 -> {
                    verify(ship, false);
                    WorkshopSmoke.hold(mc, "minecraft:air");
                }
                case 400 -> use(mc, ship, REAR, .5);
                case 415 -> {
                    check(p.containerMenu instanceof net.minecraft.world.inventory.DispenserMenu, "native dispenser menu");
                    p.closeContainer();
                }
            }
        }
        int finish = modded ? 320 : 480;
        if (tick == finish - 40) {
            check(Math.abs(ship.heading()) > 5, "ship did not turn");
            p.connection.sendCommand("starship g0 stop");
            p.setYRot(ship.heading());
            p.setXRot(15);
        }
        if (tick == finish - 15) ClientSmoke.shot(mc, "gallery");
        if (tick == finish) {
            verify(ship, modded);
            Files.writeString(Path.of("freedom.txt"), server.getWorldData().getLevelName() + "\n" + id);
            Files.writeString(Path.of("result.txt"), "PASS real use key and native menus " + id + " " + ship.blocks());
            mc.stop();
        }
    }
}
