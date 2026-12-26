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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.capabilities.Capabilities;

/** A player obtains a filled creative cube and builds a cable-fed machine. No injected FE or inventory writes to devices. */
final class PowerSmoke {
    private static final Cell CUBE = new Cell(0, 0, 2), CABLE = new Cell(0, 0, 1), OVEN = new Cell(0, 0, 0);
    private static UUID aboard;
    private static int tick, before, output;

    private static void check(boolean value, String reason) {
        if (!value) throw new IllegalStateException("Power tick " + tick + " " + reason);
    }

    private static void cube(Minecraft mc) {
        var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse("mekanism:creative_energy_cube")).orElseThrow();
        CreativeModeTabs.tryRebuildTabContents(mc.level.enabledFeatures(), true, mc.level.registryAccess());
        ItemStack best = ItemStack.EMPTY;
        int max = -1;
        for (var candidate : CreativeModeTabs.searchTab().getDisplayItems()) {
            if (!candidate.is(item)) continue;
            var cap = candidate.getCapability(Capabilities.EnergyStorage.ITEM);
            int stored = cap == null ? 0 : cap.getEnergyStored();
            System.out.println("G0 cube variant " + stored + " " + candidate.getComponentsPatch());
            if (stored > max) {
                max = stored;
                best = candidate.copy();
            }
        }
        check(!best.isEmpty(), "no creative cube in the real tab");
        mc.player.getInventory().setItem(0, best);
        mc.gameMode.handleCreativeModeItemAdd(best, 36);
    }

    private static void menu(Minecraft mc) {
        var p = mc.player;
        var m = p.containerMenu;
        check(m.getClass().getName().startsWith("mekanism."), "wrong menu " + m);
        StringBuilder detail = new StringBuilder();
        for (var slot : m.slots) {
            if (slot.container != p.getInventory())
                detail.append(' ').append(slot.index).append('=').append(slot.getItem()).append('/').append(slot.getClass().getSimpleName());
        }
        System.out.println("G0 power menu " + detail);
    }

    private static void insert(Minecraft mc) {
        menu(mc);
        var p = mc.player;
        check(p.getMainHandItem().is(Items.RAW_IRON), "missing input");
        before = p.getInventory().countItem(Items.IRON_INGOT);
        var m = p.containerMenu;
        for (var slot : m.slots) {
            if (slot.container != p.getInventory() && slot.mayPlace(p.getMainHandItem())) {
                mc.gameMode.handleInventoryMouseClick(m.containerId, slot.index, 0, ClickType.SWAP, p);
                return;
            }
        }
        throw new IllegalStateException("No ore slot");
    }

    private static void extract(Minecraft mc, int count) throws IOException {
        menu(mc);
        var p = mc.player;
        var m = p.containerMenu;
        for (var slot : m.slots) {
            if (slot.container != p.getInventory() && slot.getItem().is(Items.IRON_INGOT)) {
                check(slot.getItem().getCount() == count, "unexpected count");
                mc.gameMode.handleInventoryMouseClick(m.containerId, slot.index, 0, ClickType.QUICK_MOVE, p);
                return;
            }
        }
        throw new IllegalStateException("No ingots after " + tick);
    }

    private static void verify(Minecraft mc, int count) {
        var p = mc.player;
        check(p.getInventory().countItem(Items.IRON_INGOT) == before + count, "player inventory");
        output += count;
        p.closeContainer();
    }

    static void step(Minecraft mc, int time) throws IOException {
        tick = time;
        var ship = CabinClient.active();
        var p = mc.player;
        var server = mc.getSingleplayerServer();
        if (tick == 70 && ship != null) aboard = ship.getUUID();
        if ((tick >= 70 && tick <= 520 || tick >= 690) && (ship == null || !ship.getUUID().equals(aboard)))
            throw new IllegalStateException("Power tick " + tick + " attachment " + CatchupSmoke.diagnostic(mc, aboard));
        switch (tick) {
            case 15 -> p.connection.sendCommand("tp @s 40 -55 70 95 0");
            case 40 -> p.connection.sendCommand("starship g0 spawn");
            case 70 -> {
                p.connection.sendCommand("starship g0 orbit");
                mc.options.hideGui = false;
                cube(mc);
            }
            case 95 -> WorkshopSmoke.floor(mc, ship, CUBE);
            case 110 -> {
                check(ship.visual(CUBE) != null, "cube missing");
                WorkshopSmoke.hold(mc, "mekanism:basic_universal_cable");
            }
            case 123 -> WorkshopSmoke.floor(mc, ship, CABLE);
            case 138 -> {
                check(ship.visual(CABLE) != null, "cable missing " + ship.blocks());
                WorkshopSmoke.hold(mc, "mekanism:energized_smelter");
            }
            case 150 -> WorkshopSmoke.floor(mc, ship, OVEN);
            case 170 -> {
                System.out.println("G0 power layout " + ship.blocks());
                check(ship.visual(OVEN) != null, "oven missing");
                WorkshopSmoke.hold(mc, "minecraft:raw_iron");
            }
            case 189, 465, 715, 1220 -> WorkshopSmoke.click(mc, ship, OVEN, .45, CabinInput.USE, false, false);
            case 205, 730 -> insert(mc);
            case 219, 760 -> {
                menu(mc);
                check(p.getMainHandItem().isEmpty(), "ore swap failed");
                ClientSmoke.shot(mc, "power-slot-" + tick);
            }
            case 235, 785 -> {
                p.closeContainer();
                p.setYRot(ship.heading());
                p.setXRot(0);
                mc.options.keyLeft.setDown(true);
                mc.options.hideGui = true;
            }
            case 247, 797 -> mc.options.keyLeft.setDown(false);
            case 258, 808 -> {
                p.setYRot(ship.heading() + 42);
                p.setXRot(17);
            }
            case 280, 835 -> {
                System.out.println("G0 power active " + ship.blocks());
                ClientSmoke.shot(mc, "cable-fed-" + tick);
            }
            case 444, 1190 -> mc.options.hideGui = false;
            case 487 -> extract(mc, 1);
            case 502 -> verify(mc, 1);
            case 525 -> p.connection.sendCommand("starship g0 leave");
            case 655 -> {
                check(CabinColumns.of(mc.level).size() == 0
                        && server.submit(() -> CabinColumns.of(server.overworld()).size() == 0).join(), "sleep leak");
                p.connection.sendCommand("starship g0 board");
            }
            case 690 -> {
                p.connection.sendCommand("starship g0 orbit");
                WorkshopSmoke.hold(mc, "minecraft:raw_iron 2");
            }
            case 1242 -> extract(mc, 2);
            case 1260 -> {
                verify(mc, 2);
                check(output == 3, "invalid production count");
                Files.writeString(Path.of("result.txt"), "PASS real creative tab cube via basic universal cable to energized smelter, "
                        + "3 ore fed in native slots, 3 ingots retrieved, two orbits across sleep, no test FE");
                mc.stop();
            }
        }
    }

    private PowerSmoke() {}
}
