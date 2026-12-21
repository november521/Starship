package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.MiningChecks;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import static dev.starship.cabin.HangarChecks.CHEST;
import static dev.starship.cabin.HangarChecks.SECOND;
import static dev.starship.smoke.FreedomSmoke.use;
import static dev.starship.smoke.WorkshopSmoke.hold;

/** Real attack/pick/use keys and unmodified inventory clicks, on a continuously turning deck. */
final class MiningSmoke {
    private static final Cell DOOR = new Cell(0, 0, 1), UPPER = new Cell(0, 1, 1);
    private static final Cell BED = new Cell(2, 0, 1), HEAD = new Cell(2, 0, 2);
    private static final Cell TEST = new Cell(0, 0, 0);
    private static final String[] MODS = {"create:depot", "mekanism:metallurgic_infuser", "ae2:drive"};
    private static boolean down;
    private static Field grab;
    private static int tick, experience, scatterTick = -1;
    private static String proof, feedback;
    private static MiningProbe probe;
    private static UUID id;

    static boolean held() { return down; }

    static void syntheticFocus(Minecraft mc, boolean value) {
        // Vanilla checks the focus flag when holding attack. Never grab the OS cursor.
        try {
            if (grab == null) {
                grab = MouseHandler.class.getDeclaredField("mouseGrabbed");
                grab.setAccessible(true);
            }
            grab.setBoolean(mc.mouseHandler, value);
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException("Mining tick " + tick + " " + reason);
    }

    private static void aim(Minecraft mc, CabinEntity ship, Cell c) {
        var p = mc.player;
        var feet = ship.feet(p);
        double dx = c.x() - feet.x(), dz = c.z() + .5 - feet.z();
        p.setYRot(ship.heading() + (float) Math.toDegrees(Math.atan2(-dx, dz)));
        p.setXRot((float) Math.toDegrees(Math.atan2(feet.y() + p.getEyeHeight() - c.y() - .5, Math.hypot(dx, dz))));
        mc.gameRenderer.pick(1);
        check(mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(ship.storage(c)) && p.canInteractWithBlock(hit.getBlockPos(), 0), "vanilla target missing " + c + " got " + mc.hitResult);
    }

    static void attack(Minecraft mc, CabinEntity ship, Cell c) {
        aim(mc, ship, c);
        down = true;
        mc.options.keyAttack.setDown(true);
        KeyMapping.click(mc.options.keyAttack.getKey());
    }

    static void release(Minecraft mc) {
        mc.options.keyAttack.setDown(false);
        down = false;
    }

    private static void modded(Minecraft mc, CabinEntity ship) throws IOException {
        if (tick >= 75 && tick < 255) {
            int i = (tick - 75) / 60;
            switch ((tick - 75) % 60) {
                case 0 -> hold(mc, MODS[i]);
                case 12 -> use(mc, ship, TEST, 0);
                case 24 -> {
                    var state = ship.blocks().get(TEST);
                    check(state != null && BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals(MODS[i])
                            && ship.visual(TEST) != null, "missing " + MODS[i]);
                    hold(mc, "minecraft:air");
                }
                case 36 -> attack(mc, ship, TEST);
                case 38 -> release(mc);
                case 54 -> check(!ship.blocks().containsKey(TEST) && ship.visual(TEST) == null, "failed to break " + MODS[i]);
            }
        }
        if (tick == 265) {
            Files.writeString(Path.of("result.txt"), "PASS real keys placed and broke unlisted machines during orbit "
                    + String.join(", ", MODS));
            mc.stop();
        }
    }

    static void step(Minecraft mc, int time, boolean modded) throws IOException {
        tick = time;
        var p = mc.player;
        var ship = CabinClient.active();
        var server = mc.getSingleplayerServer();
        var uuid = p.getUUID();
        if (tick == 15) p.connection.sendCommand("tp @s 0 -24 0 0 0");
        if (tick == 35) p.connection.sendCommand("starship g0 hangar");
        if (tick < 65) return;
        if (tick > 787) {
            if (tick == 801) p.connection.sendCommand("tp @s 0.5 -60 0.5 0 0");
            if (tick == 815) p.connection.sendCommand("setblock 0 -59 2 minecraft:stone");
            if (tick == 830) {
                check(ship == null && mc.hitResult instanceof BlockHitResult hit
                        && hit.getBlockPos().equals(new net.minecraft.core.BlockPos(0, -59, 2)), "terrain aim after leave");
                KeyMapping.click(mc.options.keyAttack.getKey());
            }
            if (tick == 850) {
                var pos = new net.minecraft.core.BlockPos(0, -59, 2);
                check(mc.level.isEmptyBlock(pos) && server.submit(() -> server.overworld().isEmptyBlock(pos)).join(),
                        "ordinary terrain mining after leave");
                Files.writeString(Path.of("result.txt"), proof + " ordinary terrain after leaving");
                mc.stop();
            }
            return;
        }
        check(ship != null && !p.isPassenger(), "lost cabin");
        if (tick == 65) {
            id = ship.getUUID();
            p.connection.sendCommand("starship g0 orbit");
            mc.options.hideGui = false;
        }
        if (modded) { modded(mc, ship); return; }
        if (tick >= 512 && tick < 527) aim(mc, ship, TEST);
        if (probe != null && probe.sample(mc)) {
            ClientSmoke.shot(mc, "mining-burst");
            scatterTick = tick + 3;
        }
        if (tick == scatterTick) ClientSmoke.shot(mc, "mining-scatter");
        switch (tick) {
            case 70 -> hold(mc, "minecraft:oak_door");
            case 83 -> use(mc, ship, DOOR, 0);
            case 98 -> {
                server.submit(() -> MiningChecks.arm((CabinEntity) server.overworld().getEntity(id), TEST)).join();
                check(ship.blocks().containsKey(UPPER), "door");
                hold(mc, "minecraft:air");
            }
            case 112 -> {
                aim(mc, ship, UPPER);
                KeyMapping.click(mc.options.keyPickItem.getKey());
            }
            case 120 -> {
                aim(mc, ship, UPPER);
                check(p.getMainHandItem().is(Items.OAK_DOOR)
                        && !ship.selection(UPPER).outline().isEmpty()
                        && ship.selection(TEST).outline().isEmpty(), "selected door with block in hand");
                ClientSmoke.shot(mc, "mining-aim");
            }
            case 124 -> {
                check(p.getMainHandItem().is(Items.OAK_DOOR), "pick block " + p.getMainHandItem());
                attack(mc, ship, UPPER);
            }
            case 126, 171, 220, 251, 282, 391, 468, 505, 527, 590, 741, 767 -> release(mc);
            case 138 -> {
                check(ship.blocks().isEmpty(), "orphan door half " + ship.blocks());
                hold(mc, "minecraft:blue_bed");
            }
            case 152 -> use(mc, ship, BED, 0);
            case 169 -> {
                check(ship.blocks().containsKey(HEAD), "bed missing");
                attack(mc, ship, BED);
            }
            case 184 -> {
                check(ship.blocks().isEmpty(), "orphan bed half");
                hold(mc, "minecraft:iron_block");
            }
            case 197 -> use(mc, ship, TEST, 0);
            case 208 -> hold(mc, "minecraft:air");
            case 218 -> attack(mc, ship, TEST);
            case 235 -> {
                server.submit(MiningChecks::permit).join();
                check(ship.blocks().get(TEST).is(Blocks.IRON_BLOCK) && !ship.hidden(TEST)
                        && !ship.selection(TEST).outline().isEmpty() && ship.damage.cracks().isEmpty(), "veto");
                aim(mc, ship, TEST);
                hold(mc, "minecraft:diamond_sword");
            }
            case 249 -> attack(mc, ship, TEST);
            case 250 -> check(!ship.hidden(TEST), "creative sword predicted a removal");
            case 265 -> {
                check(ship.blocks().get(TEST).is(Blocks.IRON_BLOCK) && !ship.hidden(TEST), "sword");
                hold(mc, "minecraft:air");
            }
            case 280 -> attack(mc, ship, TEST);
            case 295 -> {
                check(ship.blocks().isEmpty(), "creative break");
                hold(mc, "minecraft:bedrock");
            }
            case 310 -> use(mc, ship, TEST, 0);
            case 325 -> {
                hold(mc, "minecraft:iron_pickaxe");
                p.connection.sendCommand("gamemode survival");
            }
            case 342 -> attack(mc, ship, TEST);
            case 375 -> {
                release(mc);
                check(ship.blocks().get(TEST).is(Blocks.BEDROCK) && p.getMainHandItem().getDamageValue() == 0, "bedrock");
                p.connection.sendCommand("gamemode creative");
            }
            case 389 -> attack(mc, ship, TEST);
            case 402 -> hold(mc, "minecraft:diamond_ore");
            case 417 -> use(mc, ship, TEST, 0);
            case 430 -> {
                hold(mc, "minecraft:iron_pickaxe");
                p.connection.sendCommand("gamemode survival");
            }
            case 449 -> attack(mc, ship, TEST);
            case 459 -> {
                // Vanilla can retain five ticks of creative destroy cooldown across a mode switch.
                check(ship.damage.stageAt(TEST) > 0, "no native crack before tool change "
                        + ship.damage.stageAt(TEST) + " native=" + mc.gameMode.getDestroyStage());
                hold(mc, "minecraft:wooden_pickaxe");
            }
            case 480 -> {
                check(ship.blocks().get(TEST).is(Blocks.DIAMOND_ORE) && ship.damage.cracks().isEmpty()
                        && p.getMainHandItem().getDamageValue() == 0, "tool reset");
                hold(mc, "minecraft:iron_pickaxe");
            }
            case 495 -> attack(mc, ship, TEST);
            case 501 -> p.setYRot(ship.heading() + 90);
            case 510 -> {
                check(ship.damage.cracks().isEmpty(), "crack after looking away");
                mc.options.keyJump.setDown(true);
            }
            case 513 -> attack(mc, ship, TEST);
            case 514 -> mc.options.keyJump.setDown(false);
            case 545 -> {
                check(p.getMainHandItem().getDamageValue() == 0 && ship.blocks().containsKey(TEST), "abort during jump");
                server.submit(() -> MiningChecks.changing(true)).join();
            }
            case 565 -> {
                mc.gui.getChat().clearMessages(false);
                probe = new MiningProbe(mc, ship, TEST, true);
                attack(mc, ship, TEST);
            }
            case 574 -> {
                check(ship.damage.stageAt(TEST) > 0, "no visible crack");
                ClientSmoke.shot(mc, "mining-orbit");
            }
            case 602 -> {
                feedback = probe.finish();
                probe = null;
                check(!ship.blocks().containsKey(TEST) && ship.damage.cracks().isEmpty()
                        && p.getMainHandItem().getDamageValue() == 1, "ore or tool");
                experience = server.submit(() -> {
                    MiningChecks.changing(false);
                    return MiningChecks.ore(server.getPlayerList().getPlayer(uuid));
                }).join();
                p.connection.sendCommand("gamemode creative");
                hold(mc, "minecraft:chest");
                p.connection.sendCommand("item replace entity @s hotbar.5 with minecraft:emerald 7");
                p.connection.sendCommand("item replace entity @s hotbar.6 with minecraft:gold_ingot 13");
            }
            case 606 -> p.connection.sendCommand("starship g0 stop");
            case 611 -> p.connection.sendCommand("starship g0 orbit");
            case 614 -> {
                p.setYRot(ship.heading());
                p.setXRot(5);
                mc.options.keyUp.setDown(true);
                mc.options.keySprint.setDown(true);
            }
            case 648 -> {
                mc.options.keyUp.setDown(false);
                mc.options.keySprint.setDown(false);
            }
            case 660 -> {
                check(Math.abs(ship.feet(p).z() - 8) < .6, "walk " + ship.feet(p));
                use(mc, ship, CHEST, 0);
            }
            case 672 -> use(mc, ship, SECOND, 0);
            case 683 -> hold(mc, "minecraft:air");
            case 694 -> use(mc, ship, CHEST, .5);
            case 705 -> {
                check(p.containerMenu instanceof ChestMenu chest && chest.getRowCount() == 6, "double chest");
                WorkshopSmoke.swap(mc, 4, 5);
                WorkshopSmoke.swap(mc, 43, 6);
            }
            case 718 -> p.closeContainer();
            case 733 -> server.submit(() -> MiningChecks.chest(server.getPlayerList().getPlayer(uuid), 2)).join();
            case 739 -> attack(mc, ship, CHEST);
            case 755 -> {
                check(ship.visual(CHEST) == null && ship.blocks().get(SECOND).getValue(ChestBlock.TYPE)
                        == ChestType.SINGLE, "broken seam");
                server.submit(() -> MiningChecks.chest(server.getPlayerList().getPlayer(uuid), 1)).join();
            }
            case 765 -> attack(mc, ship, SECOND);
            case 787 -> {
                check(ship.damage.cracks().isEmpty() && ship.visual(SECOND) == null && !ship.blocks().containsKey(SECOND),
                        "stale client chest " + ship.blocks() + " " + ship.damage.cracks());
                var detail = server.submit(() -> {
                    check(((CabinEntity) server.overworld().getEntity(id)).running(), "orbit ended");
                    MiningChecks.chest(server.getPlayerList().getPlayer(uuid), 0);
                    return MiningChecks.finish();
                }).join();
                proof = "PASS native pick, door, bed, protection, creative sword, bedrock, "
                        + "tool swap, aim abort, airborne speed 1.2 vs grounded 6, 1 diamond, XP=" + experience
                        + ", durability=1, cross-chunk double chest 7 emeralds + 13 gold, orbit. " + detail + " " + feedback;
                p.connection.sendCommand("starship g0 leave");
            }
        }
    }

    private MiningSmoke() {}
}
