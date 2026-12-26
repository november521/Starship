package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;

/** Same camera, skin, server edits and render events on both sides of the lighting change.
 * The reference run must also compile against the old client. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class CrewLightSmoke {
    private static final StringBuilder log = new StringBuilder(
            "view,player,ship,hour,rain,x,y,z,worldBlock,worldSky,cabin,finalBlock,finalSky,body,main,off\n");
    private static final long[] times = new long[32768];
    private static long last;
    private static int count, body = -1, hand = -1, off = -1;
    private static boolean watch, timing, before, small;
    private static CabinEntity ship;
    private static int empty, ceiling;
    private static final Cell UNDER_LAMP = new Cell(2, 1, -2);
    private static Cell stone, lamp;

    @SubscribeEvent public static void body(RenderPlayerEvent.Pre event) {
        if (watch && event.getEntity() == Minecraft.getInstance().player) body = event.getPackedLight();
    }

    @SubscribeEvent public static void hands(RenderHandEvent event) {
        if (!watch) return;
        if (event.getHand() == InteractionHand.MAIN_HAND) hand = event.getPackedLight();
        else off = event.getPackedLight();
    }

    static void frame() {
        if (!timing) return;
        long now = System.nanoTime();
        if (last != 0 && count < times.length) times[count++] = now - last;
        last = now;
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException("Crew light " + reason);
    }

    private static void edit(Minecraft mc, Cell c, Block block) {
        NavigationSmoke.fixture(mc, who -> {
            var active = CabinEntity.current(who);
            check(active != null && active.prepareUse() && who.serverLevel().setBlockAndUpdate(active.storage(c),
                    block.defaultBlockState()), "edit " + c);
        });
    }

    private static void view(Minecraft mc, boolean first) {
        mc.options.setCameraType(first ? CameraType.FIRST_PERSON : CameraType.THIRD_PERSON_FRONT);
        mc.options.hideGui = !first;
        mc.player.setXRot(first ? 14 : -10);
        mc.player.setYRot(ship.heading() + (small ? 0 : -90));
        mc.gui.getChat().clearMessages(false);
        mc.getToasts().clear();
        body = hand = off = -1;
    }

    private static String light(int packed) {
        return packed < 0 ? "-" : LightTexture.block(packed) + "/" + LightTexture.sky(packed);
    }

    private static int sample(Minecraft mc, String label) throws IOException {
        var p = mc.player;
        var active = CabinEntity.current(p);
        boolean aboard = !label.startsWith("outside");
        check(aboard ? active == ship : active == null, "membership " + label + " " + p.position());
        var v = p.getLightProbePosition(1);
        var loc = ship.pose().local(new Point(v.x, v.y, v.z));
        var cell = new Cell(Mth.floor(loc.x() + .5), Mth.floor(loc.y()), Mth.floor(loc.z()));
        var d = mc.getEntityRenderDispatcher();
        int raw = d.getRenderer(p).getPackedLightCoords(p, 1);
        int actual = d.getPackedLightCoords(p, 1);
        int cabin = aboard ? ship.surface().lightAt(cell) : -1;
        int expected = !aboard || before ? raw : LightTexture.pack(p.isOnFire() ? 15 : cabin, 0);
        String line = label + "," + p.getScoreboardName() + "," + (aboard ? ship.getUUID() : "-")
                + "," + mc.level.getDayTime() % 24000 + "," + mc.level.isRaining() + ","
                + cell.x() + "," + cell.y() + "," + cell.z() + "," + LightTexture.block(raw) + ","
                + LightTexture.sky(raw) + "," + cabin + "," + LightTexture.block(actual) + ","
                + LightTexture.sky(actual) + "," + light(body) + "," + light(hand) + "," + light(off);
        System.out.println("CREW LIGHT " + line);
        log.append(line).append('\n');
        Files.writeString(Path.of("light.csv"), log);
        check(actual == expected && (!aboard || cabin >= 13), line);
        if (mc.options.getCameraType().isFirstPerson()) {
            check(hand == expected, "hand " + line);
            if (!p.getOffhandItem().isEmpty()) check(off == expected, "offhand " + line);
        } else check(body == expected, "body " + line);
        ClientSmoke.shot(mc, label);
        body = hand = off = -1;
        return cabin;
    }

    // Optional in-game dispatch microbenchmark. Alternate order and consume every result.
    private static volatile int checksum;

    private static void measure(Minecraft mc) throws IOException {
        var p = mc.player;
        var d = mc.getEntityRenderDispatcher();
        var bean = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        var out = new StringBuilder("round,dispatcher,calls,ns,bytes\n");
        int calls = 2048;
        // Warm both call paths for the optimizing compiler before the 96 timed pairs.
        for (int round = -1024; round < 96; round++) for (int pass = 0; pass < 2; pass++) {
            boolean dispatcher = ((round + pass) & 1) == 0;
            int sum = 0;
            long bytes = bean.getCurrentThreadAllocatedBytes(), start = System.nanoTime();
            if (dispatcher) {
                for (int i = 0; i < calls; i++) sum += d.getPackedLightCoords(p, (i & 63) / 64f);
            } else {
                for (int i = 0; i < calls; i++) sum += d.getRenderer(p).getPackedLightCoords(p, (i & 63) / 64f);
            }
            long elapsed = System.nanoTime() - start;
            bytes = bean.getCurrentThreadAllocatedBytes() - bytes;
            checksum = sum;
            if (round >= 0) out.append(round).append(',').append(dispatcher).append(',').append(calls)
                    .append(',').append(elapsed).append(',').append(bytes).append('\n');
        }
        Files.writeString(Path.of("cost.csv"), out);
    }

    static void step(Minecraft mc, int t, String scenario) throws IOException {
        var p = mc.player;
        // Longer stationary interval for optional paired performance trials.
        if (scenario.contains("-cost") && t > 370) {
            if (t <= 630) return;
            t -= 260;
        }
        if (t == 12) {
            before = scenario.endsWith("-before");
            small = scenario.contains("daylight");
            watch = true;
            p.connection.sendCommand("tp @s 0.5 -60 0.5 0 0");
            p.connection.sendCommand("gamerule doDaylightCycle false");
            p.connection.sendCommand("gamerule doWeatherCycle false");
            p.connection.sendCommand("time set 6000");
            p.connection.sendCommand("weather clear 1200");
        }
        if (t == 60) p.connection.sendCommand("starship g1 " + (small ? "daylight" : "gungnir"));
        if (t == 100) {
            var ships = mc.level.getEntitiesOfClass(CabinEntity.class, p.getBoundingBox().inflate(100));
            check(ships.size() == 1, "spawn " + ships.size());
            ship = ships.getFirst();
            check(ship.plan() == (small ? CabinPlan.DAYLIGHT : CabinPlan.GUNGNIR), "plan");
            int y = small ? 0 : 7;
            stone = small ? new Cell(1, 0, -1) : new Cell(0, 7, 0);
            lamp = new Cell(stone.x(), y + 1, stone.z());
            var at = ship.pose().world(new Point(-.08, y, -.58));
            p.connection.sendCommand("tp @s " + at.x() + " " + at.y() + " " + at.z());
        }
        // Set only the client flag consumed by the vanilla renderer. Never ignite the ship or the server player.
        if (t >= 725 && t < 753) p.setSharedFlagOnFire(true);
        if (t == 753) p.setSharedFlagOnFire(false);
        if (small && scenario.contains("-cover")) {
            var fixture = new Cell(2, 2, -2);
            if (t == 535) edit(mc, fixture, Blocks.LIGHT_GRAY_CONCRETE);
            if (t == 555) {
                check(ship.blocks().containsKey(fixture) && ship.surface().lightAt(UNDER_LAMP) == 13,
                        "ceiling fixture covered");
                edit(mc, fixture, Blocks.AIR);
            }
            if (t == 587) {
                int back = ship.surface().lightAt(UNDER_LAMP);
                System.out.println("Daylight covered fixture " + ceiling + "/13/" + back);
                check(!ship.blocks().containsKey(fixture) && back == ceiling, "uncovered fixture " + back);
                edit(mc, fixture, Blocks.GLASS);
            }
            if (t == 625) {
                check(ship.blocks().get(fixture).is(Blocks.GLASS) && ship.surface().lightAt(UNDER_LAMP) == 14,
                        "transparent cover");
                edit(mc, fixture, Blocks.AIR);
            }
        }
        switch (t) {
            case 126 -> view(mc, false);
            case 165 -> {
                check(ship.blocks().isEmpty() && mc.level.getDayTime() % 24000 == 6000, "empty");
                empty = sample(mc, "noon-empty");
                if (small) ceiling = ship.surface().lightAt(UNDER_LAMP);
            }
            case 170 -> edit(mc, stone, Blocks.LIGHT_GRAY_CONCRETE);
            case 200 -> {
                check(ship.blocks().containsKey(stone), "wall " + ship.blocks());
                check(sample(mc, "noon") == empty, "first ordinary block changed lighting");
                if (small) {
                    int after = ship.surface().lightAt(UNDER_LAMP);
                    System.out.println("Daylight under ceiling before/after first edit " + ceiling + "/" + after);
                    check(before || ceiling == 14 && after == ceiling, "preset lighting " + ceiling + "/" + after);
                }
            }
            case 210 -> view(mc, true);
            case 240 -> sample(mc, "noon-hand");
            case 248 -> {
                p.connection.sendCommand("time set 18000");
                view(mc, false);
            }
            case 322 -> {
                check(mc.level.getDayTime() % 24000 == 18000, "midnight");
                check(sample(mc, "night") == empty, "night");
            }
            case 338 -> timing = true;
            case 480 -> timing = false;
            case 485 -> view(mc, true);
            case 520 -> sample(mc, "night-hand");
            case 526 -> NavigationSmoke.fixture(mc, who -> {
                who.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
                who.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                who.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.LIGHT_BLUE_STAINED_GLASS));
                who.inventoryMenu.broadcastChanges();
            });
            case 558 -> {
                check(p.getOffhandItem().is(Items.LIGHT_BLUE_STAINED_GLASS)
                        && p.getMainHandItem().is(Items.IRON_SWORD)
                        && p.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE), "equipment");
                sample(mc, "night-hands");
            }
            case 565 -> view(mc, false);
            case 600 -> sample(mc, "armour");
            case 605 -> edit(mc, lamp, Blocks.SEA_LANTERN);
            case 640 -> check(sample(mc, "lamp") == 14 && empty == 13, "lamp not reflected");
            case 645 -> mc.options.keyShift.setDown(true);
            case 665 -> {
                check(p.isCrouching(), "sneak");
                sample(mc, "crouch");
            }
            case 669 -> mc.options.keyShift.setDown(false);
            case 680 -> edit(mc, lamp, Blocks.AIR);
            case 710 -> check(sample(mc, "removed") == empty, "light persisted");
            case 715 -> p.connection.sendCommand("weather rain 1200");
            case 743 -> {
                check(p.isOnFire(), "fire flag");
                sample(mc, "fire");
            }
            case 792 -> {
                check(!p.isOnFire(), "fire persisted");
                check(mc.level.isRaining(), "rain");
                check(sample(mc, "rain") == empty, "rain light");
            }
            case 796 -> {
                if (scenario.contains("-cost")) measure(mc);
            }
            case 800 -> p.connection.sendCommand("tp @s 0.5 -60 -48.5 0 -10");
            case 837 -> sample(mc, "outside");
            case 845 -> {
                check(count > 10, "not enough frames");
                StringBuilder raw = new StringBuilder("frameNs\n");
                for (int i = 0; i < count; i++) raw.append(times[i]).append('\n');
                Files.writeString(Path.of("light-frames.csv"), raw);
                Arrays.sort(times, 0, count);
                Files.writeString(Path.of("result.txt"), "PASS " + scenario + " body, hands, armour, sky, rain, crouch,"
                        + " lamp=" + empty + "->14->" + empty + ", outside, frames=" + count
                        + ", p50ns=" + times[count / 2] + ", p95ns=" + times[count * 95 / 100]);
                mc.stop();
            }
        }
    }
}
