package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.LooseCargo;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FogType;

/** Column of still water for the pilot, separate cross-column flume for a floating stack. */
final class PoolSmoke {
    private static int tick, lowAir = 300;
    private static double peak, current, drift, floatHeight, difference;
    private static UUID id, floater, cargo;

    private static void check(boolean condition, String why) {
        if (!condition) throw new IllegalStateException("Pool tick " + tick + " " + why);
    }

    private static void put(CabinEntity ship, int x, int y, int z, Block block) {
        check(ship.level().setBlockAndUpdate(ship.storage(new Cell(x, y, z)), block.defaultBlockState()),
                "write " + block + " " + x + "/" + y + "/" + z);
    }

    private static void tank(CabinEntity ship, boolean fill) {
        for (int y = 0; y < 3; y++) for (int z = -4; z <= 0; z++) for (int x = -2; x <= 2; x++) {
            boolean rim = Math.abs(x) == 2 || z == -4 || z == 0;
            if (rim) {
                if (fill) put(ship, x, y, z, Blocks.GLASS);
            } else if (!fill) put(ship, x, y, z, Blocks.AIR);
        }
        if (fill) for (int y = 0; y < 3; y++) for (int z = -3; z <= -1; z++)
            for (int x = -1; x <= 1; x++) put(ship, x, y, z, Blocks.WATER);
    }

    private static UUID drop(CabinEntity ship, int x, int z) {
        var p = ship.storage(new Cell(x, 0, z));
        var e = new ItemEntity(ship.level(), p.getX() + .5, p.getY() + .27, p.getZ() + .5,
                new ItemStack(Items.COPPER_INGOT, 7), 0, 0, 0);
        e.setNeverPickUp();
        check(ship.level().addFreshEntity(e) && LooseCargo.aboard(e), "item");
        return e.getUUID();
    }

    private static Point local(CabinEntity ship, Entity e) {
        check(e instanceof ItemEntity item && LooseCargo.aboard(item) && item.getItem().getCount() == 7, "lost stack");
        return ship.pose().local(new Point(e.getX(), e.getY(), e.getZ()));
    }

    static void step(Minecraft mc, int t) throws IOException {
        tick = t;
        var server = mc.getSingleplayerServer();
        var p = mc.player;
        var uid = p.getUUID();
        var ship = CabinClient.active();
        if (t == 20) p.connection.sendCommand("starship g0 hangar");
        if (t < 55) return;
        check(ship != null && ship.isPilot(p), "lost helm");
        if (t == 55) {
            id = ship.getUUID();
            p.connection.sendCommand("starship g0 rig");
            p.connection.sendCommand("starship g0 orbit");
            p.connection.sendCommand("gamemode survival");
        }
        if (t == 76) {
            p.setXRot(0);
            p.setYRot(ship.heading());
            server.submit(() -> {
                var s = (CabinEntity) server.overworld().getEntity(id);
                check(s.running() && s.activeRoom(), "stopped");
                tank(s, true);
                for (int x = 3; x <= 13; x++) {
                    put(s, x, 0, 1, Blocks.GLASS);
                    put(s, x, 0, 3, Blocks.GLASS);
                }
                put(s, 3, 0, 2, Blocks.GLASS);
                put(s, 13, 0, 2, Blocks.GLASS);
                put(s, 4, 0, 2, Blocks.WATER);
                floater = drop(s, 1, -2);
            }).join();
        }
        if (t == 106) {
            check(p.isInWater() && p.getEyeInFluidType().equals(NeoForgeMod.WATER_TYPE.value())
                    && mc.gameRenderer.getMainCamera().getFluidInCamera() == FogType.WATER, "no client immersion");
            server.submit(() -> {
                var player = server.getPlayerList().getPlayer(uid);
                var s = (CabinEntity) server.overworld().getEntity(id);
                lowAir = player.getAirSupply();
                System.out.println("Pool submerged " + player.isInWater() + " eyes " + player.getEyeInFluidType().equals(NeoForgeMod.WATER_TYPE.value())
                        + " air=" + lowAir + " feet=" + s.feet(player));
                check(!player.isCreative() && player.isInWater() && player.getEyeInFluidType().equals(NeoForgeMod.WATER_TYPE.value())
                        && lowAir < 295 && lowAir > 200, "air supply " + lowAir);
                cargo = drop(s, 5, 2);
            }).join();
            ClientSmoke.shot(mc, "submerged");
        }
        if (t == 112) mc.options.keyJump.setDown(true);
        if (t > 112 && t < 185) peak = Math.max(peak, ship.feet(p).y());
        if (t == 160) {
            var here = ship.feet(p);
            check(!p.getEyeInFluidType().equals(NeoForgeMod.WATER_TYPE.value()) && mc.gameRenderer.getMainCamera().getFluidInCamera() != FogType.WATER,
                    "camera remained wet " + here + " peak " + peak);
            server.submit(() -> {
                var s = (CabinEntity) server.overworld().getEntity(id);
                var player = server.getPlayerList().getPlayer(uid);
                var stored = s.feet(player);
                difference = Math.abs(here.y() - stored.y());
                System.out.println("Pool surface " + here + " server " + stored + " difference=" + difference
                        + " peak=" + peak + " air=" + player.getAirSupply());
                check(!player.getEyeInFluidType().equals(NeoForgeMod.WATER_TYPE.value()) && player.getAirSupply() > lowAir
                        && peak > 2.65 && difference < .5, "not at surface");
            }).join();
            ClientSmoke.shot(mc, "surface");
        }
        if (t == 184) {
            mc.options.keyJump.setDown(false);
            mc.options.keyShift.setDown(true);
        }
        if (t == 220) {
            mc.options.keyShift.setDown(false);
            check(ship.feet(p).y() < .02 && p.getEyeInFluidType().equals(NeoForgeMod.WATER_TYPE.value()), "dive " + ship.feet(p));
            server.submit(() -> {
                ServerLevel level = server.overworld();
                var s = (CabinEntity) level.getEntity(id);
                var ride = local(s, level.getEntity(cargo));
                var floating = local(s, level.getEntity(floater));
                current = ride.x() - 5;
                drift = Math.abs(ride.z() - 2.5);
                floatHeight = floating.y();
                System.out.println("Pool cargo local " + ride + " floating local " + floating
                        + " X travel=" + current + " z drift=" + drift);
                check(current > 3 && current <= 7.5 && drift < .002 && floatHeight > .7, "fluid current or buoyancy");
                tank(s, false);
            }).join();
        }
        if (t == 252) {
            check(!p.isInWater() && !p.getEyeInFluidType().equals(NeoForgeMod.WATER_TYPE.value()) && ship.motion(p).supported(), "wet after draining");
            mc.options.keyJump.setDown(true);
        }
        if (t == 256) {
            mc.options.keyJump.setDown(false);
            check(ship.feet(p).y() > .7, "dry jump " + ship.feet(p));
        }
        if (t == 290) {
            check(ship.motion(p).supported() && ship.feet(p).y() < .01, "bad landing");
            Files.writeString(Path.of("result.txt"), "PASS orbit pool, immersion, fog, surface, dive, dry jump, air="
                    + lowAir + " peak=" + peak + " surfaceClientServerYDifference=" + difference
                    + " 7 buoyant copper y=" + floatHeight + " 7 flowing copper localXTravel=" + current + " zDrift=" + drift);
            mc.stop();
        }
    }

    private PoolSmoke() {}
}
