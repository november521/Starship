package dev.starship.smoke;

import static dev.starship.smoke.NavigationSmoke.*;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.NavIntent;
import dev.starship.cabin.NavMode;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Pose;
import dev.starship.platform.ArrivalTickets;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Black-box timeout tests. Competing bookings consume the normal per-tick budget.
 * Dropping only READY simulates a client unable to acknowledge its destination. */
final class NavigationTimeout {
    private static int stage, since, held, prepare, sync, curtains;
    private static volatile int lost;
    private static volatile boolean busy, suppress;
    private static Pose start, pausedAt;
    private static double border;

    private static void occupy(ServerTickEvent.Pre tick) {
        if (!busy) return;
        var level = tick.getServer().overworld();
        for (int i = 0; i < 4; i++) {
            try (var ticket = ArrivalTickets.reserve(level, new Box(-5, -55, -5, 32, -33, 32), 64)) {
                check(ticket != null, "competing reservation");
                ticket.prepare();
            }
        }
    }

    private static void begin(Minecraft mc, CabinEntity ship) {
        start = ship.pose();
        fixture(mc, p -> {
            var world = p.serverLevel().getWorldBorder();
            border = world.getSize();
            world.setSize(2048);
            NeoForge.EVENT_BUS.addListener(NavigationTimeout::occupy);
        });
        mc.player.connection.getConnection().channel().pipeline().addBefore("packet_handler", "slow_arrival",
                new ChannelDuplexHandler() {
                    @Override public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
                        if (suppress && msg instanceof ServerboundCustomPayloadPacket pkt
                                && pkt.payload() instanceof NavIntent n && n.action() == NavIntent.Action.READY) {
                            lost++;
                            promise.setSuccess();
                        } else ctx.write(msg, promise);
                    }
                });
    }

    static void run(Minecraft mc, CabinEntity ship, int tick) throws IOException {
        if (start == null) {
            begin(mc, ship);
            since = tick;
        }
        int age = tick - since;
        var mode = ship.navigation();
        check(age < 1000 && ship.driving(mc.player), "timeout case " + stage + " " + mode);
        if (stage == 5) {
            if (pausedAt == null && age == 8) click(mc, "fast_cruise");
            if (pausedAt == null && mode.cruise() && ship.navigationValue() >= 120) {
                // Stall only this opt-in integrated test, exactly between physical steps.
                fixture(mc, p -> {
                    pausedAt = CabinEntity.current(p).pose();
                    System.out.println("G5 host pause at " + pausedAt + " leg=" + CabinEntity.current(p).leg());
                    try {
                        Thread.sleep(5250);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(ex);
                    }
                });
                since = tick;
            }
            if (pausedAt == null || tick - since < 20) return;
            fixture(mc, p -> {
                var serverShip = CabinEntity.current(p);
                System.out.println("G5 host resumed at " + serverShip.pose() + " leg=" + serverShip.leg());
                check(pausedAt.equals(serverShip.pose()) && serverShip.leg() == 10, "catch-up drift");
            });
            check(mode == NavMode.MANUAL && ship.epoch() == 2, "resumed without input");
            tickets(mc, true);
            cargo(ship);
            Files.writeString(Path.of("result.txt"), "PASS world border, B during preparation after " + held
                    + " ticks, load timeout at origin " + prepare + " ticks, sync timeout at destination " + sync
                    + " ticks, dropped " + lost + " READY messages, retry 4096, host pause without drift, same pilot, gold, zero leases");
            mc.stop();
            return;
        }
        if (age == 8) click(mc, "cruise");
        if (age == 17) button(mc, "confirm");
        if (age % 50 == 0) {
            tickets(mc, false);
            System.out.println("G5 timeout " + stage + " age=" + age + " " + mode + " pos=" + ship.pose());
        }
        double distance = forward(ship, start);
        double from = stage <= 3 ? 0 : 4096;
        double to = stage <= 2 ? 0 : from + 4096;
        check(Math.min(Math.abs(distance - from), Math.abs(distance - to)) < .01, "unexpected position " + distance);
        if (stage <= 2) check(ship.epoch() == 0 && !mode.stream(), "unexpected transfer");
        if (mode == NavMode.PREPARE) {
            if (stage == 1 && ++held == 15) click(mc, "brake");
            if (stage == 2 && ++prepare == 40) ClientSmoke.shot(mc, "nav-prepare");
        }
        if (mode == NavMode.ENTRY || mode == NavMode.EXIT) curtains++;
        if (mode == NavMode.SYNC && stage == 3 && ++sync == 45) ClientSmoke.shot(mc, "nav-sync");
        if (age < 40 || mode != NavMode.MANUAL) return;
        tickets(mc, true);
        cargo(ship);
        switch (stage) {
            case 0 -> {
                check(ship.leg() == 0, "border admitted");
                fixture(mc, p -> p.serverLevel().getWorldBorder().setSize(border));
                busy = true;
            }
            case 1 -> check(held >= 15 && held < 80 && ship.leg() == 2, "cancel during load");
            case 2 -> {
                check(prepare >= 590 && prepare <= 610 && ship.leg() == 4, "load deadline " + prepare);
                busy = false;
                suppress = true;
            }
            case 3 -> {
                check(sync >= 590 && sync <= 610 && lost > 100 && ship.epoch() == 1
                        && curtains >= 25 && Math.abs(distance - to) < .01, "sync deadline " + sync + " lost " + lost);
                suppress = false;
                curtains = 0;
            }
            case 4 -> check(ship.epoch() == 2 && curtains >= 25 && age < 300 && Math.abs(distance - to) < .01, "retry");
        }
        stage++;
        since = tick;
    }

    private NavigationTimeout() {}
}
