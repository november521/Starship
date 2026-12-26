package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
import dev.starship.cabin.GungnirDeck;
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
    private static final boolean G1 = Boolean.getBoolean("starship.g1Crew");
    private static final String RUN = System.getProperty("starship.flightRun", "");
    private static final Path DIR = Path.of(G1 && RUN.matches("[0-9]{1,19}") ? "../server-crew-g5-" + RUN
            : G1 ? "../server-crew-g1" : "../server-crew");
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
        if (G1) {
            if (phase >= 2) bridge(mc, ship, command);
            return;
        }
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

    private static int chairTick, flightTicks;
    private static boolean onDeck, cargo, sawD3, sawD2, remoteDown, remoteBack;
    private static float aimedYaw, aimedPitch, worstLook;

    private static void movingLift(Minecraft mc, CabinEntity ship) {
        var p = mc.player;
        var o = mc.options;
        if (flightTicks <= 59) {
            float relative = Mth.wrapDegrees(p.getYRot() - ship.heading());
            if (flightTicks == 1) {
                aimedYaw = relative;
                aimedPitch = p.getXRot();
            }
            worstLook = Math.max(worstLook, Math.max(Math.abs(Mth.wrapDegrees(relative - aimedYaw)),
                    Math.abs(p.getXRot() - aimedPitch)));
            check(worstLook < .5, "delayed lift look " + worstLook + " at " + flightTicks);
            var feet = ship.feet(p);
            int pad = GungnirDeck.lift(feet);
            if (flightTicks >= 7 && flightTicks <= 18) check(o.keyShift.isDown(), "lost held Shift");
            if (flightTicks >= 31 && flightTicks <= 43) check(o.keyJump.isDown(), "lost held Jump");
            check((pad == 1 || pad == 2) && Math.hypot(feet.x() - 14, feet.z() + .65) < .001
                    && !p.isCrouching(), "moving lift offset/pose " + feet);
            if (pad == 2) {
                check(!sawD2, "delayed repeated shift");
                if (!sawD3) System.out.println("G1 moving lift D3 " + feet + " tick=" + flightTicks);
                sawD3 = true;
            } else if (sawD3 && !sawD2) {
                System.out.println("G1 moving lift D2 " + feet + " tick=" + flightTicks);
                sawD2 = true;
            }
            o.keyShift.setDown(flightTicks >= 6 && flightTicks < 18);
            o.keyJump.setDown(flightTicks >= 30 && flightTicks < 43);
            float yaw = p.getYRot(), pitch = p.getXRot();
            p.turn(7, -2);
            aimedYaw += p.getYRot() - yaw;
            aimedPitch += p.getXRot() - pitch;
        } else if (flightTicks <= 105) {
            check(sawD2 && sawD3, "missed D2-D3-D2");
            p.setYRot(ship.heading() - 90);
            p.setXRot(0);
            o.keyUp.setDown(flightTicks < 100 && ship.feet(p).x() < 19.55);
        }
    }

    private static void observeLift(Minecraft mc, CabinEntity ship) {
        var mate = mc.level.players().stream().filter(other -> other != mc.player).findFirst().orElseThrow();
        var feet = ship.feet(mate);
        check(feet != null, "missing crew during lift");
        var at = ship.pose().world(feet);
        check(mate.distanceToSqr(at.x(), at.y(), at.z()) < .0001, "remote pose during lift " + feet);
        check(feet.y() == 12 || feet.y() == 7, "remote player between levels " + feet);
        if (feet.y() == 7) {
            check(!remoteBack, "remote replayed descent");
            remoteDown = true;
        } else if (remoteDown) remoteBack = true;
    }

    private static void bridge(Minecraft mc, CabinEntity ship, String command) throws IOException {
        var p = mc.player;
        var o = mc.options;
        mc.setWindowActive(true);
        if (command.startsWith("LIGHT_")) {
            int ready = CrewLightPair.step(mc, command, MATE);
            if (ready != 0) note("VIEW_" + ready);
            return;
        }
        if (command.startsWith("OBS_") && Boolean.getBoolean("starship.g5Witness")) {
            observe(mc, ship, command);
            return;
        }
        if (command.startsWith("G5_") && Boolean.getBoolean("starship.g5Crew")) {
            navigation(mc, ship, command);
            return;
        }
        switch (command) {
            case "G1_CHALLENGE", "G1_CHAIR" -> {
                if (ship == null) return;
                if (MATE && command.equals("G1_CHAIR")) {
                    if (!onDeck && GungnirDeck.room(ship.feet(p)) == 1) {
                        note("D2");
                        onDeck = true;
                    }
                    return;
                }
                if (MATE != command.equals("G1_CHALLENGE")) return;
                switch (++chairTick) {
                    case 10 -> GungnirSmoke.aim(mc, ship, GungnirDeck.Chair.STARBOARD);
                    case 18 -> {
                        check(ship.helm(CabinClient.hovered(ship)), "bridge selection");
                        KeyMapping.click(o.keyUse.getKey());
                    }
                    case 42 -> {
                        check(ship.driving(p) != MATE, "wrong bridge access");
                        note(MATE ? "REFUSED" : "SEATED");
                    }
                }
            }
            case "G1_DRIVE" -> {
                check(ship != null && ship.driving(p) != MATE, "lost helm / crew");
                check(mc.level.isRaining() && !p.isInWaterOrRain(), "wet crew or raining not active " + flightTicks);
                flightTicks++;
                if (!MATE) {
                    if (flightTicks <= 90) observeLift(mc, ship);
                    o.keyUp.setDown(true);
                    o.keyRight.setDown(true);
                    o.keyJump.setDown(true);
                } else {
                    var cell = new Cell(20, 12, 0);
                    movingLift(mc, ship);
                    if (flightTicks == 120) FreedomSmoke.use(mc, ship, cell, 12);
                    if (flightTicks > 145 && !cargo && ship.blocks().containsKey(cell)) {
                        check(p.getMainHandItem().getCount() == 1 && ship.blocks().get(cell).is(Blocks.EMERALD_BLOCK),
                                "passenger cargo");
                        cargo = true;
                        note("BUILT");
                    }
                }
                if (flightTicks == 160) {
                    var other = mc.level.players().stream().filter(player -> player != p).findFirst().orElseThrow();
                    var feet = ship.feet(other);
                    var at = ship.pose().world(feet);
                    check(ship.driving(other) == MATE && other.distanceToSqr(at.x(), at.y(), at.z()) < .0001, "remote drift");
                }
            }
            case "G1_DISCONNECT", "G1_FINISH" -> {
                if (MATE != command.equals("G1_FINISH")) return;
                check(ship != null && ship.driving(p) != MATE && flightTicks > 150, "wrong controls at shutdown");
                if (MATE) check(cargo && ship.blocks().size() == 1 && DELAY.count > 20, "missing delayed build");
                else check(remoteDown && remoteBack, "missed remote level change");
                String result = (Boolean.getBoolean("starship.g5Crew") ? "PASS G5 " : "PASS G1 ") + NAME + " remote position, dry crew in rain, flight ticks=" + flightTicks
                        + (MATE ? ", keyless creator denied, moving lift D2-D3-D2, look error=" + worstLook
                                + ", survival block placed, delayed packets=" + DELAY.count
                        : Boolean.getBoolean("starship.g5Crew") ? ", cruise + jump with passenger, logout while charging"
                                : ", saw D2-D3-D2 without intermediate floors, disconnected with forward + climb + right held");
                Files.writeString(Path.of("result.txt"), result);
                System.out.println(result);
                mc.stop();
            }
        }
    }

    private static String leg = "";
    private static int age, transit, gaps;
    private static boolean jumped;
    private static int highTicks;
    private static boolean highBuilt, highReady, separated, finishedDrop;
    private static int fullDrop;

    private static void navigation(Minecraft mc, CabinEntity ship, String command) throws IOException {
        var p = mc.player;
        var o = mc.options;
        if (!leg.equals(command)) {
            leg = command;
            age = 0;
        }
        o.keyUp.setDown(false);
        o.keyJump.setDown(false);
        o.keyRight.setDown(false);
        if (command.equals("G5_DROP") || command.equals("G5_DROP_HOLD")) {
            age++;
            if (MATE) {
                if (ship != null) {
                    check(!separated && !ship.driving(p), "mate reattached");
                    if (ship.navigationValue() == 2560) {
                        if (++fullDrop == 76) NavigationSmoke.click(mc, "panel");
                        if (fullDrop == 84) DescentSmoke.selectExit(mc);
                    }
                    return;
                }
                check(!p.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING), "unexpected slow falling");
                if (p.getDeltaMovement().y < -1.8) separated = true;
                o.keyJump.setDown(p.isInWaterOrBubble());
                if (!finishedDrop && separated && p.isInWaterOrBubble()) {
                    check(p.getHealth() == 20, "passenger landed hurt");
                    note("LANDED");
                    finishedDrop = true;
                }
            } else {
                check(ship != null && ship.driving(p), "pilot lost control");
                if (age == 10) NavigationSmoke.click(mc, command.equals("G5_DROP") ? "fast_cruise" : "brake");
                if (ship.epoch() == 2 && ship.navigation() == dev.starship.cabin.NavMode.MANUAL && !finishedDrop) {
                    note("HOVER");
                    finishedDrop = true;
                }
            }
            return;
        }
        if (command.equals("G5_HIGH_DONE")) {
            check(highReady && finishedDrop && (!MATE || DELAY.count > 20 && separated), "high closure");
            Files.writeString(Path.of("result.txt"), "PASS G5.1 " + NAME + " observed=" + highTicks
                    + " full ticks, delayed=" + DELAY.count + " gaps=" + gaps + " cargo=2, emergency landing epoch=1, passenger drop");
            mc.stop();
            return;
        }
        if (MATE && command.equals("G5_LAST_SEAT")) {
            if (ship == null || GungnirDeck.room(ship.feet(p)) != 0) return;
            if (++age == 16) GungnirSmoke.aim(mc, ship, GungnirDeck.Chair.STARBOARD);
            if (age == 24) KeyMapping.click(o.keyUse.getKey());
            return;
        }
        if (MATE && command.equals("G5_LAST_JUMP")) {
            if (ship == null || !ship.driving(p)) return;
            if (++age == 8) NavigationSmoke.click(mc, "cruise");
            if (age == 17 || age == 31) System.out.println("G5 last flight " + age + " leg=" + ship.leg() + " " + ship.navigation());
            if (age == 17) NavigationSmoke.button(mc, "confirm");
            if (ship.epoch() == 2 && ship.navigation() == dev.starship.cabin.NavMode.EXIT) {
                check(cargo && ship.blocks().size() == 1 && DELAY.count > 20 && gaps == 0 && jumped, "last pilot manifest");
                String result = "PASS G5 delayed passenger airborne, standing deck stop, acquired key after pilot logout, "
                        + "disconnected immediately after second transfer, gaps=" + gaps + " delayed=" + DELAY.count;
                Files.writeString(Path.of("result.txt"), result);
                System.out.println(result);
                mc.stop();
            }
            return;
        }
        if (ship == null) {
            check(++gaps < 40 && command.equals("G5_JUMP"), "lost tracked ship " + command);
            return;
        }
        age++;
        check(ship.driving(p) != MATE, "changed role");
        switch (command) {
            case "G5_HIGH" -> {
                if (!MATE) {
                    if (age == 10) NavigationSmoke.click(mc, "cruise");
                    if (age == 21) {
                        NavigationSmoke.input(mc, 0, "16384");
                        NavigationSmoke.button(mc, "speed.256");
                    }
                    if (age == 28) NavigationSmoke.button(mc, "engage");
                }
                if (ship.navigationValue() != 2560) return;
                highTicks++;
                if (MATE && highTicks == 15) FreedomSmoke.use(mc, ship, new Cell(20, 13, 0), 13);
                if (MATE && !highBuilt && ship.blocks().size() == 2 && p.getMainHandItem().isEmpty()) {
                    highBuilt = true;
                    note("HIGH_BUILT");
                }
                if (highTicks == 92) ClientSmoke.shot(mc, "high-crew");
            }
            case "G5_HIGH_STOP" -> {
                if (age == 5 && MATE) NavigationSmoke.click(mc, "brake");
                if (!highReady && ship.epoch() == 1 && ship.navigation() == dev.starship.cabin.NavMode.MANUAL) {
                    check(highTicks >= 100 && (!MATE || highBuilt) && ship.blocks().size() == 2 && gaps == 0, "high pass");
                    highReady = true;
                    note("HIGH_READY");
                }
            }
            case "G5_CRUISE" -> {
                if (age == 8 && !MATE) NavigationSmoke.click(mc, "fast_cruise");
                if (age == 41 && MATE) {
                    var fake = dev.starship.cabin.NavIntent.of(ship, p, dev.starship.cabin.NavIntent.Action.JUMP,
                            dev.starship.cabin.NavIntent.Target.AHEAD, 8192, 0, 0, false, null, "");
                    net.neoforged.neoforge.network.PacketDistributor.sendToServer(fake);
                }
                if (age == 75) ClientSmoke.shot(mc, "nav-crew-cruise");
            }
            case "G5_DECK_STOP" -> {
                if (age == 3 && MATE) NavigationSmoke.click(mc, "brake");
            }
            case "G5_JUMP", "G5_RETRY" -> {
                if (!MATE && age == 6) NavigationSmoke.click(mc, "cruise");
                if (!MATE && age == 14) NavigationSmoke.button(mc, "confirm");
                if (!command.equals("G5_JUMP")) return;
                if (MATE && !jumped && ship.navigation() == dev.starship.cabin.NavMode.CHARGE && ship.navigationValue() <= 5) {
                    o.keyJump.setDown(true);
                    jumped = true;
                }
                if (ship.navigation().stream() && ++transit == 4) ClientSmoke.shot(mc, "nav-crew-jump");
                if (ship.epoch() == 1 && ship.navigation() == dev.starship.cabin.NavMode.MANUAL && transit > 0) {
                    check(transit > 10 && ship.blocks().size() == 1 && ship.feet(p) != null, "arrival");
                    if (transit != Integer.MAX_VALUE) {
                        System.out.println("G5 " + NAME + " stream=" + transit + " gaps=" + gaps + " feet=" + ship.feet(p));
                        note("ARRIVED");
                        transit = Integer.MAX_VALUE;
                    }
                }
            }
        }
    }


    private static final StringBuilder view = new StringBuilder("frame,millis,stage,localTick,x,mode,epoch\n");
    private static final FlightCapture camera = new FlightCapture("witness");
    private static int frame, drawn, crossing;
    private static java.util.UUID vessel;
    private static boolean across, here, gone;
    private static String observing;
    private static CabinEntity visibleHull;

    private static void observe(Minecraft mc, CabinEntity ship, String command) throws IOException {
        var p = mc.player;
        if (!leg.equals(command)) { leg = command; age = 0; }
        age++;
        if (command.equals("OBS_LOAD")) return;
        if (command.equals("OBS_SEAT")) {
            if (!MATE && ship != null) {
                if (++chairTick == 12) DaylightSmoke.aim(mc, ship, 2);
                if (chairTick == 19) KeyMapping.click(mc.options.keyUse.getKey());
            }
            return;
        }
        if (command.equals("OBS_END")) {
            observing = null;
            if (age == 4) {
                check(MATE ? across && here && gone : ship != null && ship.epoch() == 3, "observation incomplete");
                camera.close();
                Files.writeString(Path.of("witness.csv"), view);
                String result = "PASS G5 " + NAME + " ship=" + vessel + " bridge frames=" + frame
                        + (MATE ? " near=" + crossing + " skipped transit, saw arrival and departure" : " real chair and targets");
                Files.writeString(Path.of("result.txt"), result);
                System.out.println(result);
                mc.stop();
            }
            return;
        }
        observing = command;
        if (MATE) {
            check(ship == null && Math.abs(p.getX() - 512.5) < .01, "observer displaced");
            mc.options.hideGui = true;
            for (var e : mc.level.entitiesForRendering()) if (e instanceof CabinEntity s) {
                check(ship == null && !s.contains(p), "unexpected second ship or passenger");
                ship = s;
            }
            if (command.equals("OBS_SKIP")) check(ship == null, "jump visible at intermediate point");
            if (command.equals("OBS_PASS")) {
                if (ship != null) {
                    double dx = ship.getX() - p.getX();
                    if (Math.abs(dx) < 48) crossing++;
                    if (Math.abs(dx) <= 2) ClientSmoke.shot(mc, "nav-overpass");
                    if (dx > 51 && !across) {
                        check(crossing >= 16 && ship.navigation().cruise(), "no passage");
                        across = true;
                        note("PASSED");
                    }
                }
            } else if (command.equals("OBS_ARRIVE") && ship != null && !here) {
                check(Math.abs(ship.getX() - 512.5) < .01, "wrong arrival");
                here = true;
                note("HERE");
            } else if (command.equals("OBS_DEPART") && ship == null && !gone) {
                gone = true;
                note("GONE");
            }
            double dx = command.equals("OBS_PASS") ? ship != null ? ship.getX() - p.getX() : across ? 92 : -92 : 0;
            p.setYRot((float) Math.toDegrees(Math.atan2(-dx, 35)));
            p.setXRot((float) -Math.toDegrees(Math.atan2(15, Math.hypot(dx, 35))));
        } else {
            check(ship != null && ship.driving(p), "observer flight lost pilot");
            boolean cruise = command.equals("OBS_PASS");
            if (age == 8) NavigationSmoke.click(mc, "cruise");
            if (age == 15) {
                if (cruise) NavigationSmoke.input(mc, 0, "1024");
                else if (!command.equals("OBS_DEPART")) {
                    NavigationSmoke.button(mc, "position");
                    NavigationSmoke.input(mc, 0, command.equals("OBS_SKIP") ? "0.5" : "512.5");
                    NavigationSmoke.input(mc, 1, "0.5");
                }
            }
            if (age == 25) NavigationSmoke.button(mc, cruise ? "engage" : "confirm");
            if (cruise && ship.getX() > 185 && ship.getX() < 803) {
                mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                p.setYRot(ship.bow() + 49);
                p.setXRot(17);
                if (Math.abs(ship.getX() - 512.5) < 2) ClientSmoke.shot(mc, "nav-from-bridge");
            } else {
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                p.setYRot(ship.bow());
                p.setXRot(12);
            }
        }
        visibleHull = ship;
        if (ship != null) {
            if (vessel == null) vessel = ship.getUUID();
            check(ship.getUUID().equals(vessel), "changed ship");
        }
    }

    static void frame(Minecraft mc) throws IOException {
        CrewLightPair.frame(mc);
        if (observing == null || drawn == elapsed) return;
        drawn = elapsed;
        var ship = visibleHull;
        view.append(frame++).append(',').append(System.currentTimeMillis()).append(',').append(observing).append(',')
                .append(age).append(',').append(ship == null ? "" : ship.getX()).append(',')
                .append(ship == null ? "" : ship.navigation()).append(',').append(ship == null ? -1 : ship.epoch()).append('\n');
        camera.record(mc);
    }

    private CrewClient() {}
}
