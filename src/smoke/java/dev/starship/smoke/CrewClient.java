package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.Walker;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelPromise;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.client.KeyMapping;
import net.minecraft.world.item.Items;
import dev.starship.core.geometry.Cell;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Drive actual key mappings, compare predicted feet and the other player's rendered avatar. */
final class CrewClient {
    private static final String SCENARIO = System.getProperty("starship.g0", "");
    private static final boolean MATE = SCENARIO.equals("mate");
    private static final String NAME = MATE ? "G0Mate" : "G0Pilot";
    private static final Path DIR = Path.of("../server-crew");
    private static final StringBuilder rows = new StringBuilder("tick,x,y,z,step,otherX,otherY,otherZ,bodyError,headError,otherLegSpeed\n");
    private static boolean single, bulk;
    private static MiningProbe probe;
    private static String feedback;
    private static int elapsed, phase, tick, samples, legs, crouches, jumps, sharing, racing, watching, pushing;
    private static boolean sawRemoteCrack;
    private static int seatTicks, riding;
    private static double seatError;
    private static boolean stood;
    private static final Cell TARGET = new Cell(0, 0, 1);
    private static Point previous, previousOther;
    private static double maxOtherStep, maxOtherRise;
    private static double maxError, maxStep, firstStep, headError;
    private static Walker reference;
    private static final Deck EMPTY = new Deck();
    private static double trackingError;
    private static final InputDelay DELAY = new InputDelay();

    static boolean enabled() { return MATE || SCENARIO.equals("pilot"); }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException(NAME + " tick " + tick + " " + reason);
    }

    /** Delay G0 inputs and crew snapshots in the test client. Preserve ordering within each stream. */
    private static final class InputDelay extends ChannelDuplexHandler {
        private static final ResourceLocation CREW = ResourceLocation.fromNamespaceAndPath("starship", "crew");
        private ArrayList<Object> replies;
        volatile int received, replyBursts, largestReply;

        @Override public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (!(msg instanceof ClientboundCustomPayloadPacket pkt && pkt.payload().type().id().equals(CREW))) {
                ctx.fireChannelRead(msg);
                return;
            }
            if (replies == null) {
                replies = new ArrayList<>(3);
                ctx.executor().schedule(() -> {
                    var group = replies;
                    replies = null;
                    largestReply = Math.max(largestReply, group.size());
                    received += group.size();
                    replyBursts++;
                    for (var reply : group) ctx.fireChannelRead(reply);
                }, 86, TimeUnit.MILLISECONDS);
            }
            replies.add(msg);
        }

        volatile int count;
        volatile long min = Long.MAX_VALUE, max;
        private record Write(Object msg, ChannelPromise promise, long time) {}
        private ArrayList<Write> group;
        private long cutoff;
        volatile int batches;
        volatile int longest;

        @Override public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
            if (!(msg instanceof ServerboundCustomPayloadPacket pkt && pkt.payload() instanceof CabinInput)) {
                ctx.write(msg, promise);
                return;
            }
            long now = System.nanoTime();
            if (group == null || now >= cutoff) {
                cutoff = now + TimeUnit.MILLISECONDS.toNanos(75);
                group = new ArrayList<>(3);
                var ordered = group;
                // A single event-loop timer per burst. Independent near-identical deadlines can reorder writes.
                ctx.executor().schedule(() -> {
                    long start = System.nanoTime();
                    for (var write : ordered) {
                        long delay = TimeUnit.NANOSECONDS.toMillis(start - write.time);
                        min = Math.min(min, delay);
                        max = Math.max(max, delay);
                        count++;
                        ctx.write(write.msg, write.promise);
                    }
                    ctx.flush();
                    batches++;
                    longest = Math.max(longest, ordered.size());
                }, 155, TimeUnit.MILLISECONDS);
            }
            group.add(new Write(msg, promise, now));
        }
    }

    private static void note(String s) throws IOException {
        Files.writeString(DIR.resolve(NAME + ".txt"), s);
        System.out.println(NAME + " " + s);
    }

    private static void report(String s) throws IOException {
        note(s);
        phase++;
    }

    static void step(Minecraft mc) throws IOException {
        check(!(mc.screen instanceof net.minecraft.client.gui.screens.DisconnectedScreen), "unexpected disconnect");
        check(++elapsed < 8500, "timeout " + mc.screen);
        if (!Files.exists(DIR.resolve("crew.txt"))) return;
        String command = Files.readString(DIR.resolve("crew.txt")).trim();
        if (phase == 0 && mc.screen instanceof TitleScreen && mc.getOverlay() == null && command.matches("PORT [0-9]+")) {
            String endpoint = "127.0.0.1:" + Integer.parseInt(command.substring(5));
            phase++;
            mc.options.pauseOnLostFocus = false;
            ConnectScreen.startConnecting(mc.screen, mc, ServerAddress.parseString(endpoint),
                    new ServerData("G0 dedicated test", endpoint, ServerData.Type.LAN), false, null);
            return;
        }
        var p = mc.player;
        if (p == null || mc.level == null || mc.getOverlay() != null) return;
        if (phase == 1 && mc.screen == null) {
            var channel = p.connection.getConnection().channel();
            check(channel.remoteAddress() instanceof InetSocketAddress address && address.getAddress().isLoopbackAddress()
                    && NAME.equals(p.getGameProfile().getName()), "wrong local test endpoint");
            if (MATE) channel.pipeline().addBefore("packet_handler", "g0_motion_delay", DELAY);
            report("READY");
        }
        var ship = CabinClient.active();
        if (phase == 2 && command.equals("BOARD") && ship != null) {
            p.setYRot(ship.heading());
            p.setXRot(0);
            report("ABOARD");
        }
        if (phase == 3 && command.equals("RUN")) {
            check(ship != null && !p.isPassenger(), "no free-standing ship");
            observe(mc, ship);
            drive(mc);
            if (tick == 400) {
                var feet = ship.feet(p);
                check(ship.supported(p) && samples > 300 && crouches > 10 && jumps > 10 && legs > 12, "missing avatar motions");
                check(Math.abs(firstStep - .098) < .0001 && Math.abs(maxStep - .46914244) < .0001, "input delay or speed spike " + firstStep + " / " + maxStep);
                Files.writeString(Path.of("positions.csv"), rows);
                check(Math.abs(maxOtherStep - maxStep) < .0001 && Math.abs(maxOtherRise - .42) < .0001, "remote step skipped " + maxOtherStep + " / " + maxOtherRise);
                check(maxError < .001 && headError < .01, "remote pose " + maxError + " head " + headError);
                check(trackingError < .005, "deviation from uninterrupted replay " + trackingError);
                check(!MATE || DELAY.count > 120 && DELAY.min >= 70 && DELAY.longest > 1, "missing delayed movement " + DELAY.count);
                check(!MATE || DELAY.received > 120 && DELAY.largestReply > 1, "missing inbound bursts " + DELAY.received);
                report("DONE " + feet.x() + " " + feet.y() + " " + feet.z());
            }
        }
        if (phase == 4 && command.startsWith("SHARE")) {
            if (ship == null || p.isCreative() || !p.getMainHandItem().is(Items.DIAMOND_PICKAXE)
                    || ship.blocks().get(TARGET) == null) return;
            // The two JVMs have independent tick counters. Neither key is released before both
            // clients have actually checked the same crack count, even if a window misses a frame.
            if (sharing == 50 && !command.equals("SHARE_ONE")) return;
            if (sharing == 80 && !command.equals("SHARE_NONE")) return;
            switch (++sharing) {
                case 10 -> MiningSmoke.attack(mc, ship, TARGET);
                case 50 -> {
                    check(ship.damage.miners(TARGET) == 2 && ship.damage.stageAt(TARGET) > 0,
                            "missing simultaneous cracks " + ship.damage.cracks());
                    note("TWO_MINERS");
                }
                case 51 -> {
                    if (!MATE) MiningSmoke.release(mc);
                }
                case 80 -> {
                    check(ship.damage.miners(TARGET) == 1 && ship.damage.stageAt(TARGET) > 0,
                            "one player stopped both miners " + ship.damage.cracks());
                    note("ONE_MINER");
                }
                case 81 -> {
                    if (MATE) MiningSmoke.release(mc);
                }
                case 104 -> {
                    check(ship.damage.cracks().isEmpty() && ship.blocks().containsKey(TARGET)
                            && p.getMainHandItem().getDamageValue() == 0, "aborted obsidian");
                    report("ABORTED");
                }
            }
        }
        if (phase == 5 && command.equals("RACE")) {
            check(ship != null, "lost cabin before contested break");
            if (racing == 0) probe = new MiningProbe(mc, ship, TARGET, false);
            probe.sample(mc);
            switch (++racing) {
                case 12 -> MiningSmoke.attack(mc, ship, TARGET);
                case 41 -> MiningSmoke.release(mc);
                case 64 -> {
                    check(ship.damage.cracks().isEmpty() && !ship.blocks().containsKey(TARGET), "ghost block or damage");
                    feedback = probe.finish();
                    report("MINED");
                }
            }
        }
        if (phase == 6 && command.startsWith("WATCH")) {
            check(ship != null, "lost cabin before watching");
            if (watching == 0) {
                var state = ship.blocks().get(TARGET);
                if (state == null || !state.is(Blocks.STONE)) return;
                probe = new MiningProbe(mc, ship, TARGET, false);
                note("WATCHING");
                watching++;
            }
            probe.sample(mc);
            if (!command.equals("WATCH_GO")) return;
            if (MATE && ship.damage.stageAt(TARGET) >= 0) sawRemoteCrack = true;
            switch (++watching) {
                case 8 -> { if (!MATE) MiningSmoke.attack(mc, ship, TARGET); }
                case 22 -> { if (!MATE) MiningSmoke.release(mc); }
                case 48 -> {
                    check(ship.damage.cracks().isEmpty() && !ship.blocks().containsKey(TARGET), "observed ghost");
                    check(!MATE || sawRemoteCrack, "observer missed remote crack");
                    feedback += (MATE ? " observer " : " miner ") + probe.finish(MATE);
                    report("OBSERVED");
                }
            }
        }
        if (phase == 7 && command.equals("PUSH")) {
            check(ship != null, "lost cabin before push");
            if (!ship.blocks().containsKey(new Cell(2, 0, -2))) return;
            switch (++pushing) {
                case 6 -> {
                    p.setXRot(0);
                    p.setYRot(ship.heading());
                }
                case 12 -> { if (!MATE) mc.options.keyLeft.setDown(true); }
                case 16 -> mc.options.keyLeft.setDown(false);
                case 70 -> {
                    var other = mc.level.players().stream().filter(q -> q != p && ship.contains(q)).findFirst().orElseThrow();
                    var a = ship.motion(MATE ? other : p);
                    var b = ship.motion(MATE ? p : other);
                    check(a.supported() && b.supported() && a.vx() == 0 && b.vx() == 0, "invalid end");
                    check(b.feet().x() > 1.1 && b.feet().x() <= 1.200001 && b.feet().x() - a.feet().x() >= .59999,
                            "did not see other player move to wall " + a + " " + b);
                    report("PUSHED " + a.feet().x() + " " + b.feet().x());
                }
            }
        }
        if (phase == 8 && command.equals("SIT")) {
            var deck = CabinEntity.current(p);
            if (deck == null || !deck.blocks().containsKey(TARGET)) return;
            if (++seatTicks == 12 && !MATE) FreedomSmoke.use(mc, deck, TARGET, .15);
            var rider = MATE ? mc.level.players().stream().filter(q -> q != p && deck.contains(q)).findFirst().orElseThrow() : p;
            var vehicle = rider.getVehicle();
            if (vehicle == null && riding == 0) return;
            check(vehicle != null && (!MATE || !p.isPassenger()), "seat stolen");
            if (++riding == 20 && MATE) FreedomSmoke.use(mc, deck, TARGET, .15);
            if (riding >= 12) {
                var anchor = deck.pose().world(new Point(TARGET.x(), TARGET.y(), TARGET.z() + .5));
                seatError = Math.max(seatError, Math.sqrt(vehicle.distanceToSqr(anchor.x(), anchor.y(), anchor.z())));
                check(seatError < .002 && rider.distanceToSqr(vehicle) < 1, "chair drift " + seatError);
            }
            if (riding == 60) note("SEATED");
        }
        if (phase == 8 && command.equals("UNSEAT") && !stood && ship != null && !ship.blocks().containsKey(TARGET)
                && mc.level.players().stream().noneMatch(q -> ship.contains(q) && q.isPassenger())) {
            stood = true;
            note("STOOD");
        }
        if (phase == 8 && command.equals("HANGAR") && ship != null && ship.blocks().size() == HangarLink.SIZE) {
            var first = ship.blocks().get(HangarLink.patch(0));
            var last = ship.blocks().get(HangarLink.patch(47));
            if (first.is(Blocks.GRAY_CONCRETE)) {
                if (last.is(Blocks.SMOOTH_QUARTZ)) single = true;
                if (last.is(Blocks.GRAY_CONCRETE)) bulk = true;
            }
            if (first.is(Blocks.LIGHT_BLUE_CONCRETE)) {
                check(single && bulk && ship.isPilot(p) != MATE && ship.supported(p), "missing edit or crew state");
                for (int j = 0; j < 48; j++)
                    check(ship.blocks().get(HangarLink.patch(j)).is(Blocks.LIGHT_BLUE_CONCRETE),
                            "incomplete patch " + j);
                report("UPDATED");
            }
        }
        if (phase == 9 && command.equals("FINISH")) {
            var result = "PASS " + NAME + " " + feedback + " cracks=2->1->0 contestedRemoval=1 wallPush=settled hangar=13712 single+bulk=observed samples=" + samples + " maxOffset=" + maxError + " maxHeadError=" + headError
                    + " maxOtherStep=" + maxOtherStep + " maxOtherRise=" + maxOtherRise
                    + (stood ? " seatSamples=" + riding + " seatError=" + seatError : "")
                    + " firstStep=" + firstStep + " maxStep=" + maxStep + " legSamples=" + legs + " crouchSamples=" + crouches
                    + " airborneSamples=" + jumps + " maxReplayError=" + trackingError + " delayed=" + DELAY.count
                    + (MATE ? " delayMs=" + DELAY.min + ".." + DELAY.max + " batches=" + DELAY.batches + " largest=" + DELAY.longest
                    + " replies=" + DELAY.received + " bursts=" + DELAY.replyBursts + " largestReply=" + DELAY.largestReply : "");
            Files.writeString(Path.of("result.txt"), result);
            System.out.println(result);
            phase++;
            mc.stop();
        }
    }

    private static void observe(Minecraft mc, CabinEntity ship) {
        tick++;
        var now = ship.feet(mc.player);
        double step = previous == null ? 0 : Math.hypot(now.x() - previous.x(), now.z() - previous.z());
        previous = now;
        compareWithUninterruptedInput(ship, mc);
        maxStep = Math.max(maxStep, step);
        if (tick == 41) firstStep = step;
        for (var p : mc.level.players()) {
            if (p == mc.player || !ship.contains(p)) continue;
            var state = ship.motion(p);
            var at = state.feet();
            if (previousOther != null) {
                double travel = Math.hypot(at.x() - previousOther.x(), at.z() - previousOther.z());
                maxOtherStep = Math.max(maxOtherStep, travel);
                maxOtherRise = Math.max(maxOtherRise, at.y() - previousOther.y());
            }
            previousOther = at;
            var projected = ship.pose().world(at);
            var offset = Math.sqrt(p.distanceToSqr(projected.x(), projected.y(), projected.z()));
            float yaw = Math.abs(Mth.wrapDegrees(p.yHeadRot - ship.heading() - ship.viewYaw(p)));
            maxError = Math.max(maxError, offset);
            headError = Math.max(headError, yaw);
            samples++;
            if (p.walkAnimation.speed() > .35f) legs++;
            if (p.getBbHeight() < 1.51f && state.crouching()) crouches++;
            if (!state.supported() && at.y() > .1) jumps++;
            if (tick > 380) check(p.walkAnimation.speed() < .01, "walking in place");
            rows.append(tick).append(',').append(now.x()).append(',').append(now.y()).append(',').append(now.z())
                    .append(',').append(step).append(',').append(at.x()).append(',').append(at.y()).append(',').append(at.z())
                    .append(',').append(offset).append(',').append(yaw).append(',').append(p.walkAnimation.speed()).append('\n');
        }
    }

    // Compute the entire input trace independently of packet delivery, including jump arcs and braking.
    private static void compareWithUninterruptedInput(CabinEntity ship, Minecraft mc) {
        var p = mc.player;
        var actual = ship.feet(p);
        if (reference == null) {
            reference = new Walker(actual);
            reference.step(EMPTY, 0, 0);
        }
        var options = mc.options;
        int keys = (options.keyUp.isDown() ? Walker.FORWARD : 0) | (options.keyDown.isDown() ? Walker.BACK : 0)
                | (options.keyLeft.isDown() ? Walker.LEFT : 0) | (options.keyRight.isDown() ? Walker.RIGHT : 0)
                | (options.keyJump.isDown() ? Walker.JUMP : 0) | (options.keyShift.isDown() ? Walker.SNEAK : 0)
                | (tick >= 43 && tick <= 55 ? Walker.SPRINT : 0);
        reference.step(EMPTY, keys, Mth.wrapDegrees(p.getYRot() - ship.heading()));
        var expected = reference.feet();
        double error = Math.hypot(Math.hypot(expected.x() - actual.x(), expected.z() - actual.z()), expected.y() - actual.y());
        if (error > .001 && error > trackingError + .0001)
            System.out.println(NAME + " divergence at " + tick + " " + expected + " got " + actual);
        trackingError = Math.max(trackingError, error);
    }

    private static void drive(Minecraft mc) throws IOException {
        var keys = mc.options;
        var side = MATE ? keys.keyLeft : keys.keyRight;
        var other = MATE ? keys.keyRight : keys.keyLeft;
        switch (tick) {
            case 40 -> keys.keyUp.setDown(true);
            case 42 -> keys.keySprint.setDown(true);
            case 45, 170, 247, 318 -> keys.keyJump.setDown(true);
            case 48, 173, 250, 321 -> keys.keyJump.setDown(false);
            case 50 -> {
                if (MATE) {
                    var p = mc.player;
                    check(p.getMainHandItem().isEmpty() && p.getOffhandItem().is(Items.LEVER), "off-hand test tool");
                    var ship = CabinClient.active();
                    p.setXRot(90);
                    var target = ship.look(p, p.getYRot() - ship.heading(), p.getXRot());
                    check(target != null && new Cell(1, 0, 1).equals(target.adjacent()), "moving target " + target);
                    KeyMapping.click(keys.keyUse.getKey());
                }
            }
            case 53 -> {
                keys.keySprint.setDown(false);
                mc.player.setXRot(0);
            }
            case 67 -> check(CabinClient.active().blocks().containsKey(new Cell(1, 0, 1)), "lost moving click");
            case 55 -> keys.keyUp.setDown(false);
            case 71 -> side.setDown(true);
            case 80 -> side.setDown(false);
            case 92 -> {
                keys.keyShift.setDown(true);
                keys.keyDown.setDown(true);
            }
            case 117 -> {
                keys.keyShift.setDown(false);
                keys.keyDown.setDown(false);
            }
            case 130 -> {
                mc.player.turn(MATE ? 520 : -520, 50);
                keys.keyUp.setDown(true);
            }
            case 149 -> keys.keyUp.setDown(false);
            case 160 -> mc.player.turn(MATE ? -520 : 520, -50);
            case 165 -> keys.keyDown.setDown(true);
            case 183 -> keys.keyDown.setDown(false);
            case 200 -> other.setDown(true);
            case 207 -> other.setDown(false);
            case 222 -> ClientSmoke.shot(mc, "crew-" + SCENARIO);
            case 240 -> {
                keys.keyUp.setDown(true);
                side.setDown(true);
            }
            case 258 -> {
                keys.keyUp.setDown(false);
                side.setDown(false);
            }
            case 280 -> mc.player.turn(MATE ? 1050 : -1050, -30);
            case 298 -> mc.player.turn(MATE ? -1050 : 1050, 30);
            case 312 -> keys.keyDown.setDown(true);
            case 331 -> keys.keyDown.setDown(false);
        }
    }

    private CrewClient() {}
}
