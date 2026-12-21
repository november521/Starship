package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinColumns;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import dev.starship.platform.ArrivalTickets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Time warm plateaus and report first-use transitions separately. One player, one world and one ship. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class LifecycleSmoke {
    private static final int WARM = 240, COUNT = 400, RUNS = 3, LENGTH = WARM + COUNT * RUNS;
    private static final String[] NAMES = {"terrain", "shell", "furnished"};
    private static final int MOVE = LENGTH * NAMES.length;
    private static final int CELLS = HangarLink.SIZE + 1;
    private static final Cell CHEST = new Cell(2, 1, 1);
    private static final long[][] ticks = new long[9][COUNT], frames = new long[9][50000];
    private static final int[] n = new int[9];
    private static final int MAX_TICKS = MOVE + 1900;
    private static final long[] durations = new long[MAX_TICKS];
    private static final int[] columns = new int[MAX_TICKS], tickets = new int[MAX_TICKS];
    private static final String[] calls = new String[MAX_TICKS];
    private static final long[] callCost = new long[MAX_TICKS];
    // Server data is read after a volatile publication. Never block the server on the renderer.
    private static volatile int published = -1, window = -1;
    private static volatile RuntimeException error;
    private static volatile boolean done;
    private static ServerPlayer player;
    private static CabinEntity ship;
    private static int time, landed = -1, asleep = -1, resumed = -1;
    private static long begin;
    // Client only.
    private static int lastWindow = -1, pictures;
    private static long lastFrame;
    private static final int[] first = {-1, -1, -1, -1, -1, -1, -1};

    private static void check(boolean ok, String msg) {
        if (!ok) throw new IllegalStateException("Lifecycle tick " + published + " " + msg);
    }

    private static void mark(String label, Runnable action) {
        long start = System.nanoTime();
        action.run();
        callCost[time] = System.nanoTime() - start;
        calls[time] = label;
    }

    private static Container inventory() {
        var pos = ship.storage(CHEST);
        if (pos == null || !(player.serverLevel().getBlockEntity(pos) instanceof Container chest))
            throw new IllegalStateException("Missing chest");
        return chest;
    }

    private static void verifyCargo() {
        var chest = inventory();
        check(chest.countItem(Items.COBBLESTONE) == 41 && chest.countItem(Items.IRON_PICKAXE) == 1
                && chest.getItem(15).getDamageValue() == 37, "cargo or item damage");
    }

    private static void act() {
        var level = player.serverLevel();
        if (time == LENGTH) mark("board_empty", () -> {
            ship = Starship.CABIN.get().create(level);
            ship.moveTo(.5, -40, .5, 0, 0);
            check(ship.prepare(false, CabinPlan.HANGAR) && level.addFreshEntity(ship)
                    && ship.board(player) && ship.blocks().isEmpty() && !ship.activeRoom(), "initial boarding");
        });
        if (time == LENGTH * 2) mark("fill", () -> {
            check(ship.control(player, "course"), "open grid");
            ship.leave(player, false);
            HangarLink.fill(ship, level);
            check(level.setBlockAndUpdate(ship.storage(CHEST), Blocks.CHEST.defaultBlockState()), "place chest");
            inventory().setItem(0, new ItemStack(Items.COBBLESTONE, 41));
            var pickaxe = new ItemStack(Items.IRON_PICKAXE);
            pickaxe.setDamageValue(37);
            inventory().setItem(15, pickaxe);
        });
        if (time == LENGTH * 2 + 6) mark("board_full", () -> {
            check(ship.blocks().size() == CELLS && ship.board(player), "board after fill " + ship.blocks().size());
            verifyCargo();
        });
        if (time == MOVE) mark("request", () -> {
            verifyCargo();
            check(ship.control(player, "transfer"), "request transfer");
        });
        if (time <= MOVE) return;
        if (landed < 0) {
            if (!ship.travelling()) {
                check(ship.epoch() == 1 && ship.distanceToSqr(.5, -40, 4096.5) < .001 && ship.isPilot(player), "arrival");
                verifyCargo();
                landed = time;
                calls[time] = "synchronised";
            }
            return;
        }
        if (time == landed + 80) mark("leave", () -> ship.leave(player, true));
        if (time > landed + 80 && asleep < 0 && !ship.activeRoom()) {
            check(time == landed + 180 && ship.blocks().size() == CELLS, "wrong sleep delay");
            asleep = time;
            calls[time] = "sleep";
        }
        if (asleep < 0) return;
        if (time == asleep + 80) mark("wake", () -> {
            check(ship.board(player) && ship.activeRoom(), "wake");
            resumed = time;
            verifyCargo();
        });
        if (resumed < 0) return;
        if (time == resumed + 100) mark("discard", () -> {
            verifyCargo();
            ship.leave(player, true);
            ship.discard();
        });
        if (time == resumed + 200) {
            check(CabinEntity.current(player) == null && CabinColumns.of(level).size() == 0
                    && ArrivalTickets.reservedColumns(level.getServer()) == 0, "leaked resources");
            calls[time] = "released";
        }
    }

    @SubscribeEvent public static void before(ServerTickEvent.Pre event) {
        if (player == null || done || error != null) return;
        int offset = time % LENGTH - WARM;
        window = time < MOVE && offset >= 0 ? time / LENGTH * RUNS + offset / COUNT : -1;
        begin = System.nanoTime();
    }

    @SubscribeEvent public static void after(ServerTickEvent.Post event) {
        if (player == null || begin == 0 || done || error != null) return;
        try {
            check(time < MAX_TICKS, "timeout");
            act();
            durations[time] = System.nanoTime() - begin;
            if (window >= 0) {
                ticks[window][(time % LENGTH - WARM) % COUNT] = durations[time];
                if (time >= LENGTH) check(ship.contains(player) && ship.supported(player), "lost standing pilot");
            }
            columns[time] = CabinColumns.of(player.level()).size();
            tickets[time] = ArrivalTickets.reservedColumns(event.getServer());
            if (time < MOVE && window >= 0)
                check(columns[time] == (time >= LENGTH * 2 ? 15 : 0) && tickets[time] == 0, "wrong steady columns");
            published = time++;
            done = resumed >= 0 && published == resumed + 200;
        } catch (RuntimeException failure) {
            error = failure;
        }
    }

    @SubscribeEvent public static void frame(RenderFrameEvent.Post event) {
        if (published < 0 || done) return;
        long now = System.nanoTime();
        int i = window;
        if (i >= 0 && i == lastWindow) frames[i][n[i]++] = now - lastFrame;
        lastFrame = now;
        lastWindow = i;
    }

    private static void observe(int i, int tick, boolean ok) {
        if (first[i] == -1 && ok) first[i] = tick;
    }

    static void step(Minecraft mc, int tick) throws IOException {
        if (error != null) throw error;
        if (tick == 15) {
            mc.player.connection.sendCommand("tp @s 0.5 -60 0.5 0 0");
            mc.options.hideGui = true;
        }
        if (tick == 140) {
            var id = mc.player.getUUID();
            var server = mc.getSingleplayerServer();
            server.submit(() -> { player = server.getPlayerList().getPlayer(id); }).join();
        }
        int t = published;
        if (t < 0) return;
        var local = CabinClient.active();
        int count = CabinColumns.of(mc.level).size();
        boolean seated = local != null && local.isPilot(mc.player) && !mc.player.isPassenger();
        boolean full = seated && local.blocks().size() == CELLS && count == 15;
        observe(0, t, t < LENGTH && mc.player.onGround() && local == null && count == 0);
        observe(1, t, t >= LENGTH && t < LENGTH * 2 && seated && local.blocks().isEmpty() && count == 0);
        observe(2, t, t >= LENGTH * 2 && t < MOVE && full);
        observe(3, t, t >= MOVE && full && local.epoch() == 1 && Math.abs(local.getZ() - 4096.5) < .01);
        observe(4, t, asleep >= 0 && t >= asleep && local == null && count == 0);
        observe(5, t, first[4] >= 0 && full && local.epoch() == 1);
        observe(6, t, first[5] >= 0 && local == null && count == 0);
        if (t < MOVE && t / LENGTH == pictures && t % LENGTH >= 100) {
            check(t % LENGTH < WARM, "capture in timed window");
            ClientSmoke.shot(mc, "life-" + NAMES[pictures++]);
        }
        if (!done) return;
        for (int i = 0; i < first.length; i++) check(first[i] >= 0, "missing client transition " + i);
        check(pictures == 3 && local == null && count == 0, "stale client");
        save();
        Files.writeString(Path.of("result.txt"), "PASS terrain, empty hull, 13713 cells, 4096 transfer in "
                + (landed - MOVE) + " server ticks, 41 cobblestone, iron pickaxe damage 37, sleep after 100 ticks, release"
                + " clientTransitions=" + java.util.Arrays.toString(first));
        mc.stop();
    }

    private static void save() throws IOException {
        var series = new StringBuilder("tick,work_ns,columns,tickets,action,action_ns\n");
        for (int t = 0; t < time; t++)
            series.append(t).append(',').append(durations[t]).append(',').append(columns[t])
                    .append(',').append(tickets[t]).append(',').append(calls[t] == null ? "" : calls[t])
                    .append(',').append(callCost[t]).append('\n');
        Files.writeString(Path.of("life.csv"), series);
        var warm = new StringBuilder("phase,run,tick_ns,frame_ns\n");
        for (int i = 0; i < ticks.length; i++) {
            check(n[i] > 50, "too few frames " + i);
            for (int j = 0; j < Math.max(n[i], COUNT); j++)
                warm.append(NAMES[i / RUNS]).append(',').append(i % RUNS + 1).append(',')
                        .append(j < COUNT ? Long.toString(ticks[i][j]) : "").append(',')
                        .append(j < n[i] ? Long.toString(frames[i][j]) : "").append('\n');
        }
        Files.writeString(Path.of("plateaus.csv"), warm);
    }

    private LifecycleSmoke() {}
}
