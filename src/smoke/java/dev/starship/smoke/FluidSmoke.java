package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.material.Fluids;

import static dev.starship.smoke.WorkshopSmoke.hold;

final class FluidSmoke {
    private static final Cell TAP = new Cell(0, 0, 0);
    private static final Cell STEP = new Cell(-2, 0, 1);
    private static final Cell SILL = new Cell(0, 0, -4);
    private static final Path SAVE = Path.of("water.txt");
    private static int tick, wet;
    private static UUID id;

    private static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException("Fluid tick " + tick + " " + why);
    }

    static String reopen(Minecraft mc) throws IOException {
        var data = Files.readAllLines(SAVE);
        var world = data.getFirst();
        check(world.matches("FlightTest-[0-9]+"), "fixture name");
        id = UUID.fromString(data.get(1));
        mc.createWorldOpenFlows().openWorld(world, () -> { throw new IllegalStateException("water restore"); });
        return world;
    }

    private static void click(Minecraft mc, CabinEntity ship, Cell c, double y, boolean collect) {
        var p = mc.player;
        var feet = ship.feet(p);
        double dx = c.x() - feet.x(), dz = c.z() + .5 - feet.z();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2(feet.y() + p.getEyeHeight() - y, Math.hypot(dx, dz)));
        p.setYRot(ship.heading() + yaw);
        p.setXRot(pitch);
        var hit = ship.useTarget(p, yaw, pitch);
        System.out.println("Fluid click " + tick + " at " + feet + " " + p.getMainHandItem() + " " + hit);
        check(hit != null && (c.equals(hit.block()) || !collect && c.equals(hit.adjacent())), "target " + hit);
        if (c.equals(TAP) && collect) {
            var solid = ship.look(p, yaw, pitch);
            check(solid != null && solid.block().y() == -1, "attack ray missed floor through source " + solid);
        }
        KeyMapping.click(mc.options.keyUse.getKey());
    }

    private static int count(CabinEntity ship) {
        return (int) ship.blocks().values().stream().filter(state -> !state.getFluidState().isEmpty()).count();
    }

    private static void verifyWet(Minecraft mc, CabinEntity ship) {
        var state = ship.blocks().get(STEP);
        check(state != null && state.is(Blocks.SMOOTH_STONE_SLAB) && state.getValue(SlabBlock.WATERLOGGED),
                "dry slab " + state);
        check(mc.player.getMainHandItem().is(Items.BUCKET), "lost empty bucket " + mc.player.getMainHandItem());
        var server = mc.getSingleplayerServer();
        server.submit(() -> {
            var s = (CabinEntity) server.overworld().getEntity(id);
            var level = s.level();
            var p = s.storage(STEP);
            check(level.getBlockState(p) == state && level.getFluidState(p).isSourceOfType(Fluids.WATER), "slab disagreement");
        }).join();
    }

    static void step(Minecraft mc, int time, boolean reload, String world) throws IOException {
        tick = time;
        var p = mc.player;
        var uid = p.getUUID();
        var server = mc.getSingleplayerServer();
        var ship = CabinClient.active();
        if (reload) {
            if (time == 90) {
                check(ship != null && ship.getUUID().equals(id) && !p.isCreative(), "cold load");
                verifyWet(mc, ship);
                click(mc, ship, STEP, .86, true);
            }
            if (time == 114) {
                check(p.getMainHandItem().is(Items.WATER_BUCKET) && !ship.blocks().get(STEP).getValue(SlabBlock.WATERLOGGED),
                        "did not collect from slab");
            }
            if (time == 198) {
                check(count(ship) == 0 && ship.blocks().size() == 5 && ship.blocks().get(STEP).is(Blocks.SMOOTH_STONE_SLAB),
                        "residual flow " + count(ship));
                check(p.getInventory().countItem(Items.WATER_BUCKET) == 1 && p.getInventory().countItem(Items.BUCKET) == 0,
                        "bucket not conserved");
                Files.writeString(Path.of("result.txt"), "PASS survival, waterlogged slab restored, collected source by right click, "
                        + "one slab dry, one water bucket, all flow drained " + id);
                mc.stop();
            }
            return;
        }
        if (time == 18) id = server.submit(() -> {
            var player = server.getPlayerList().getPlayer(uid);
            var level = server.overworld();
            var s = Starship.CABIN.get().create(level);
            s.moveTo(.5, -40, .5, 0, 0);
            check(s.prepareDock(player, CabinPlan.DOCK) && level.addFreshEntity(s) && s.board(player), "spawn");
            return s.getUUID();
        }).join();
        if (time < 46) return;
        check(ship != null && ship.getUUID().equals(id), "left ship");
        switch (time) {
            case 46 -> {
                p.setYRot(ship.heading());
                p.setXRot(0);
                mc.options.keyUp.setDown(true);
            }
            case 55 -> mc.options.keyUp.setDown(false);
            case 73 -> FreedomSmoke.use(mc, ship, new Cell(0, 1, 4), 1.5);
            case 86 -> {
                check(ship.isPilot(p), "not pilot");
                p.connection.sendCommand("starship g0 orbit");
                p.connection.sendCommand("gamemode survival");
                hold(mc, "minecraft:water_bucket");
            }
            case 103 -> {
                check(!p.isCreative() && p.getMainHandItem().is(Items.WATER_BUCKET), "setup");
                click(mc, ship, TAP, 0, false);
            }
            case 117 -> {
                check(p.getMainHandItem().is(Items.BUCKET) && ship.blocks().containsKey(TAP)
                        && ship.blocks().get(TAP).getFluidState().isSourceOfType(Fluids.WATER), "no source " + p.getMainHandItem() + " " + ship.blocks());
                p.setYRot(ship.heading());
                p.setXRot(38);
            }
            case 151 -> {
                wet = count(ship);
                check(wet > 25 && ship.blocks().containsKey(SILL), "short flow " + wet);
                server.submit(() -> {
                    var s = (CabinEntity) server.overworld().getEntity(id);
                    check(s.running() && count(s) == wet, "server water count " + count(s));
                    var mouth = s.storage(SILL);
                    check(s.level().getFluidState(mouth.north()).isEmpty() && s.level().getBlockState(mouth.north()).isAir(), "flooded outside");
                }).join();
                ClientSmoke.shot(mc, "water-orbit");
            }
            case 164 -> click(mc, ship, TAP, .81, true);
            case 185 -> check(p.getMainHandItem().is(Items.WATER_BUCKET), "pickup " + p.getMainHandItem());
            case 263 -> {
                check(count(ship) == 0, "water not drained " + count(ship));
                p.connection.sendCommand("item replace entity @s weapon.offhand with minecraft:smooth_stone_slab");
                p.connection.sendCommand("item replace entity @s hotbar.5 with minecraft:air");
                p.getInventory().selected = 5;
            }
            case 279 -> click(mc, ship, STEP, 0, false);
            case 295 -> {
                check(ship.blocks().get(STEP).is(Blocks.SMOOTH_STONE_SLAB), "no slab");
                p.getInventory().selected = 0;
            }
            case 310 -> {
                check(p.getMainHandItem().is(Items.WATER_BUCKET), "bucket " + p.getMainHandItem());
                click(mc, ship, STEP, .35, false);
            }
            case 314 -> server.submit(() -> {
                // Retain this source in a small glass trough so the current does not
                // carry the player away while the save is closing or reopening.
                var s = (CabinEntity) server.overworld().getEntity(id);
                var at = s.storage(STEP);
                for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL)
                    check(s.level().setBlockAndUpdate(at.relative(side), Blocks.GLASS.defaultBlockState()), "glass rim");
            }).join();
            case 332 -> {
                verifyWet(mc, ship);
                ClientSmoke.shot(mc, "waterlogged-orbit");
            }
            case 359 -> {
                verifyWet(mc, ship);
                Files.writeString(SAVE, world + "\n" + id);
                Files.writeString(Path.of("result.txt"), "PASS survival, right click helm, orbit, bucket, wet cells=" + wet
                        + ", dry outside open hatch, collect, drain, place offhand slab, waterlog " + id);
                mc.stop();
            }
        }
    }

    private FluidSmoke() {}
}
