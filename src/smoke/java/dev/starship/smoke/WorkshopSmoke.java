package dev.starship.smoke;

import dev.starship.cabin.CabinColumns;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.network.PacketDistributor;

/** No rig command. Build a production line with real item placement and fill it with vanilla slot packets. */
final class WorkshopSmoke {
    private static final Cell FURNACE = new Cell(-1, 0, 1);
    private static final Cell HOPPER = new Cell(-1, 1, 1);
    private static final Cell FEED = new Cell(-1, 2, 1);
    private static final Cell LAMP = new Cell(1, 0, 1);
    private static final Cell LEVER = new Cell(1, 0, 0);
    private static final Cell TABLE = new Cell(-2, 0, -1);
    private static int tick;
    private static UUID id;

    static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException("Workshop tick " + tick + " " + message);
    }

    static void hold(Minecraft mc, String item) {
        mc.player.connection.sendCommand("item replace entity @s weapon.mainhand with " + item);
    }

    static void click(Minecraft mc, CabinEntity ship, Cell cell, double y, int action, boolean placing, boolean sneak) {
        var p = mc.player;
        var feet = ship.feet(p);
        double dx = cell.x() - feet.x(), dz = cell.z() + .5 - feet.z();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2(feet.y() + p.getEyeHeight() - y, Math.hypot(dx, dz)));
        p.setYRot(ship.heading() + yaw);
        p.setXRot(pitch);
        var hit = ship.look(p, yaw, pitch);
        check(hit != null && cell.equals(placing ? hit.adjacent() : hit.block()), "ray " + cell + " got " + hit);
        System.out.println("Workshop input " + cell + " item=" + p.getMainHandItem() + " face=" + hit);
        PacketDistributor.sendToServer(new CabinInput(ship.getId(), ship.epoch(), ship.session(p), 0,
                sneak ? CabinInput.SECONDARY : 0, yaw, pitch, action, CabinInput.code(hit.block()),
                CabinInput.code(hit.adjacent()), ship.revision()));
    }

    static void floor(Minecraft mc, CabinEntity ship, Cell cell) {
        click(mc, ship, cell, 0, CabinInput.USE, true, false);
    }

    private static void use(Minecraft mc, CabinEntity ship, Cell cell, double y) {
        click(mc, ship, cell, y, CabinInput.USE, false, false);
    }

    private static void swap(Minecraft mc, int slot, int hotbar) {
        var p = mc.player;
        mc.gameMode.handleInventoryMouseClick(p.containerMenu.containerId, slot, hotbar, ClickType.SWAP, p);
    }

    private static void lamp(CabinEntity ship, boolean on) {
        check(ship.blocks().get(LAMP).getValue(RedstoneLampBlock.LIT) == on, "lamp " + on + " " + ship.blocks());
    }

    static void step(Minecraft mc, int time) throws IOException {
        tick = time;
        var p = mc.player;
        var s = CabinClient.active();
        if (tick > 65 && tick < 665 || tick > 816) check(s != null && id.equals(s.getUUID()), "lost ship");
        switch (tick) {
            case 15 -> p.connection.sendCommand("tp @s 30 -55 10 -42 0");
            case 40 -> p.connection.sendCommand("starship g0 spawn");
            case 65 -> {
                check(s != null && s.blocks().isEmpty(), "empty room");
                id = s.getUUID();
                p.connection.sendCommand("starship g0 orbit");
                hold(mc, "minecraft:furnace");
                p.connection.sendCommand("item replace entity @s hotbar.4 with minecraft:coal");
                p.connection.sendCommand("item replace entity @s hotbar.5 with minecraft:raw_iron 2");
                mc.options.hideGui = false;
            }
            case 80 -> floor(mc, s, FURNACE);
            case 92 -> {
                check(s.blocks().get(FURNACE).is(Blocks.FURNACE), "furnace");
                hold(mc, "minecraft:hopper");
            }
            case 107 -> click(mc, s, HOPPER, 1, CabinInput.USE, true, true);
            case 121 -> {
                check(s.blocks().get(HOPPER).getValue(HopperBlock.FACING) == Direction.DOWN, "hopper facing");
                hold(mc, "minecraft:chest");
            }
            case 133 -> click(mc, s, FEED, 3, CabinInput.USE, true, false);
            case 145 -> {
                check(s.blocks().get(FEED).is(Blocks.CHEST), "chest");
                hold(mc, "minecraft:air");
            }
            case 158 -> use(mc, s, FURNACE, .35);
            case 173 -> {
                check(p.containerMenu instanceof FurnaceMenu, "native furnace");
                swap(mc, 1, 4);
            }
            case 185 -> {
                check(p.containerMenu.getSlot(1).getItem().is(Items.COAL), "fuel insertion");
                p.closeContainer();
            }
            case 195 -> use(mc, s, FEED, 2.5);
            case 212 -> {
                check(p.containerMenu instanceof ChestMenu, "native feed");
                check(s.visual(FEED) instanceof ChestBlockEntity chest && chest.getOpenNess(1) > .6f, "openers");
                swap(mc, 0, 5);
            }
            case 230 -> p.closeContainer();
            case 245 -> {
                check(s.blocks().get(FURNACE).getValue(AbstractFurnaceBlock.LIT), "automation");
                check(((ChestBlockEntity) s.visual(FEED)).getOpenNess(1) < .1f, "lid remained open");
                click(mc, s, FURNACE, .35, CabinInput.BREAK, false, false);
            }
            case 260 -> {
                check(s.blocks().containsKey(FURNACE), "deleted occupied inventory");
                hold(mc, "minecraft:redstone_lamp");
            }
            case 274 -> floor(mc, s, LAMP);
            case 290 -> {
                lamp(s, false);
                hold(mc, "minecraft:lever");
            }
            case 305 -> floor(mc, s, LEVER);
            case 318 -> {
                check(s.blocks().get(LEVER).is(Blocks.LEVER), "lever");
                hold(mc, "minecraft:air");
            }
            case 333 -> use(mc, s, LEVER, .2);
            case 348 -> {
                lamp(s, true);
                use(mc, s, LEVER, .2);
            }
            case 364 -> {
                lamp(s, false);
                use(mc, s, LEVER, .2);
            }
            case 380 -> {
                lamp(s, true);
                hold(mc, "minecraft:crafting_table");
            }
            case 395 -> floor(mc, s, TABLE);
            case 409 -> use(mc, s, TABLE, .5);
            case 428 -> {
                check(p.containerMenu instanceof CraftingMenu, "menu without a block entity");
                p.closeContainer();
            }
            case 445 -> use(mc, s, HOPPER, 1.5);
            case 461 -> {
                check(p.containerMenu instanceof HopperMenu, "native hopper");
                p.closeContainer();
                hold(mc, "minecraft:air");
                p.setXRot(5);
                p.setYRot(s.heading());
                mc.gui.getChat().clearMessages(false);
            }
            case 493 -> ClientSmoke.shot(mc, "workshop-free-build");
            case 538 -> use(mc, s, FURNACE, .45);
            case 556 -> {
                check(p.containerMenu instanceof FurnaceMenu && p.containerMenu.getSlot(2).getItem().getCount() == 1,
                        "automation output, first ingot");
                ClientSmoke.shot(mc, "workshop-running");
                p.closeContainer();
            }
            case 646 -> {
                check(s.blocks().size() == 6, "unexpected layout " + s.blocks());
                check(CabinColumns.of(mc.level).size() == 1, "one client column");
                p.connection.sendCommand("starship g0 stop");
            }
            case 665 -> p.connection.sendCommand("starship g0 leave");
            case 790 -> {
                var server = mc.getSingleplayerServer();
                check(server.submit(() -> {
                    var level = server.overworld();
                    var vessel = (CabinEntity) level.getEntity(id);
                    return vessel != null && !vessel.activeRoom() && CabinColumns.of(level).size() == 0;
                }).join(), "idle server column");
                check(CabinColumns.of(mc.level).size() == 0, "idle client column");
                p.connection.sendCommand("starship g0 board");
            }
            case 817 -> {
                lamp(s, true);
                check(CabinColumns.of(mc.level).size() == 1, "wake");
                use(mc, s, FURNACE, .45);
            }
            case 835 -> {
                check(p.containerMenu instanceof FurnaceMenu && p.containerMenu.getSlot(2).getItem().is(Items.IRON_INGOT)
                        && p.containerMenu.getSlot(2).getItem().getCount() == 2, "missing product after sleep");
                mc.gameMode.handleInventoryMouseClick(p.containerMenu.containerId, 2, 0, ClickType.QUICK_MOVE, p);
                p.closeContainer();
            }
            case 850 -> click(mc, s, HOPPER, 1.5, CabinInput.BREAK, false, false);
            case 865 -> {
                check(!s.blocks().containsKey(HOPPER) && p.getInventory().countItem(Items.IRON_INGOT) == 2,
                        "break empty machine or inventory mismatch");
                Files.writeString(Path.of("result.txt"),
                        "PASS hand-built furnace, shift hopper, chest lid and slots, 2 ingots, break protection, lever and delayed lamp, crafting, sleep/reboard " + id);
                mc.stop();
            }
        }
    }

    private WorkshopSmoke() {}
}
