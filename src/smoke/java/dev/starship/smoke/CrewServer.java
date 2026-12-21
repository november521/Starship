package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.platform.ArrivalTickets;
import dev.starship.platform.ShipAccess;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/** The two clients and their private build directories exist only for the opt-in dedicated run. */
final class CrewServer {
    private static final Cell TARGET = new Cell(0, 0, 1);
    private static final Path PHASE = Path.of("crew.txt");
    private static boolean active;
    private static int ticks, age, stage, samples, jumps, crouches, sprints, release;
    private static final Cell BARRIER = new Cell(2, 0, -2);
    private static double maxOffset, displaced, worstStep;
    private static int teamContacts, enabledContacts, sharedChecks;
    private static boolean watching, seatRemoved;
    private static int seatRequests;
    private static double lastX = 1;
    private static CabinEntity ship;
    private static HangarLink link;
    private static final List<Point> pilotPath = new ArrayList<>(), matePath = new ArrayList<>();

    private static void append(List<Point> path, Point point) {
        if (path.isEmpty() || !path.getLast().equals(point)) path.add(point);
    }

    private static void match(List<Point> expected, String who, int offset) throws IOException {
        // Ignore only unchanged coordinates. Every intermediate move must appear in the same order.
        var path = new ArrayList<Point>();
        var file = Path.of("../smoke-" + who, "positions.csv");
        for (var line : Files.readAllLines(file).stream().skip(1).toList()) {
            var row = line.split(",");
            append(path, new Point(Double.parseDouble(row[offset]), Double.parseDouble(row[offset + 1]),
                    Double.parseDouble(row[offset + 2])));
        }
        check(path.equals(expected), who + " column " + offset + " trajectory mismatch " + path.size() + "/" + expected.size());
    }

    static void start(MinecraftServer server) throws IOException {
        check(server.isDedicatedServer() && server.getLocalIp().equals("127.0.0.1") && server.getPort() > 0
                && server.getMaxPlayers() == 2 && server.getPlayerList().isUsingWhitelist()
                && !server.usesAuthentication() && !server.isFlightAllowed(), "wrong test configuration");
        verifyPush(server.overworld());
        active = true;
        signal("PORT " + server.getPort());
    }

    private static void verifyPush(net.minecraft.server.level.ServerLevel level) {
        // Use actual vanilla entities in the same dimension, without adding either one to the world.
        var a = net.minecraft.world.entity.EntityType.COW.create(level);
        var b = net.minecraft.world.entity.EntityType.COW.create(level);
        a.setPos(0, -50, 0);
        for (var offset : List.of(new Point(.25, 0, 0), new Point(.32, 0, .5),
                new Point(-.05, 0, -.1), new Point(0, 0, .003))) {
            a.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            b.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            b.setPos(offset.x(), -50, offset.z());
            a.push(b);
            var left = new dev.starship.space.cabin.Walker(new Point(0, 0, 0));
            var right = new dev.starship.space.cabin.Walker(offset);
            left.pushApart(right);
            check(a.getDeltaMovement().distanceToSqr(left.state().vx(), 0, left.state().vz()) < 1e-12
                    && b.getDeltaMovement().distanceToSqr(right.state().vx(), 0, right.state().vz()) < 1e-12,
                    "vanilla push mismatch at " + offset);
        }
    }

    static boolean active() { return active; }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException("Crew server stage " + stage + " tick " + ticks + " " + reason);
    }

    private static String response(ServerPlayer player) throws IOException {
        return Files.readString(Path.of(player.getGameProfile().getName() + ".txt")).trim();
    }

    private static void signal(String text) throws IOException {
        System.out.println("G0 dedicated crew " + text);
        Files.writeString(PHASE, text);
        stage++;
        age = 0;
    }

    private static void verifyPose(ServerPlayer p) {
        check(ship.contains(p) && !p.isPassenger(), "lost " + p.getGameProfile().getName());
        var body = ship.motion(p);
        append(p.getGameProfile().getName().equals("G0Pilot") ? pilotPath : matePath, body.feet());
        var target = ship.pose().world(body.feet());
        double offset = Math.sqrt(p.distanceToSqr(target.x(), target.y(), target.z()));
        maxOffset = Math.max(maxOffset, offset);
        check(offset < .001, "wrong server position " + offset);
        if (!body.supported()) jumps++;
        if (body.crouching()) crouches++;
        if (body.sprinting()) sprints++;
        samples++;
    }

    private static void finalPose(ServerPlayer p) throws IOException {
        var report = response(p).split(" ");
        check(report.length == 4 && report[0].equals("DONE"), "missing final report");
        var feet = ship.feet(p);
        check(ship.supported(p) && Math.abs(Double.parseDouble(report[1]) - feet.x()) < .001
                && Math.abs(Double.parseDouble(report[2]) - feet.y()) < .001
                && Math.abs(Double.parseDouble(report[3]) - feet.z()) < .001, "client disagrees at rest " + feet);
    }

    static void tick(MinecraftServer server) throws IOException {
        age++;
        check(++ticks < 8200, "timeout");
        var level = server.overworld();
        var pilot = server.getPlayerList().getPlayerByName("G0Pilot");
        var mate = server.getPlayerList().getPlayerByName("G0Mate");
        if (stage == 10) {
            if (age < 40 || server.getPlayerCount() != 0) return;
            check(ArrivalTickets.reservedColumns(server) == 0, "ticket leak");
            String result = "PASS G0 dedicated loopback two clients, mid-jump lever placement, survival footing (allow-flight=false), contested ore with one diamond and one durability, separate observer dig, two 13712-cell copies, 980 edits per client on orbit, samples=" + samples + " maxOffset=" + maxOffset
                    + " exactPilotPoses=" + pilotPath.size() + " exactMatePoses=" + matePath.size()
                    + " airborne=" + jumps + " crouched=" + crouches + " sprint=" + sprints + " releaseTick=" + release
                    + " nativePushVectors=4 ignoredTeamContacts=" + teamContacts + " contacts=" + enabledContacts
                    + " pushed=" + displaced + " maxPushedStep=" + worstStep
                    + (seatRemoved ? " Create occupied seat retained first rider, rival clicks=" + seatRequests : "");
            Files.writeString(Path.of("result.txt"), result);
            System.out.println(result);
            active = false;
            server.halt(false);
            return;
        }
        if (pilot == null || mate == null) {
            check(stage == 1, "early disconnect");
            return;
        }
        switch (stage) {
            case 1 -> {
                if (!response(pilot).equals("READY") || !response(mate).equals("READY")) return;
                var board = server.getScoreboard();
                var oldTeam = board.getPlayerTeam("g0check");
                if (oldTeam != null) board.removePlayerTeam(oldTeam);
                var team = board.addPlayerTeam("g0check");
                team.setCollisionRule(net.minecraft.world.scores.Team.CollisionRule.NEVER);
                for (var p : List.of(pilot, mate)) {
                    check(board.addPlayerToTeam(p.getScoreboardName(), team), "team membership");
                    // The disposable test world may contain a session left by an interrupted earlier run.
                    var previous = CabinEntity.current(p);
                    if (previous != null) previous.leave(p, false);
                    p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                    p.getInventory().clearContent();
                    check(ShipAccess.operate(p), "permissions " + p.getGameProfile().getName());
                    p.connection.teleport(.5, -40, 60.5, 0, 0);
                    p.connection.resetPosition();
                }
                signal("LOAD");
            }
            case 2 -> {
                if (age < 60) return;
                for (var old : level.getEntitiesOfClass(CabinEntity.class, new AABB(-200, -64, -200, 200, 128, 200)))
                    old.discard();
                ship = Starship.CABIN.get().create(level);
                ship.moveTo(.5, -40, 60.5, 179, 0);
                check(ship.prepare(false) && level.addFreshEntity(ship), "spawn");
                check(ship.board(pilot) && ship.board(mate), "boarding");
                signal("BOARD");
            }
            case 3 -> {
                if (!response(pilot).equals("ABOARD") || !response(mate).equals("ABOARD")) return;
                mate.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.LEVER));
                check(ship.control(pilot, "orbit"), "orbit start");
                signal("RUN");
            }
            case 4 -> {
                verifyPose(pilot);
                verifyPose(mate);
                if (ship.motion(pilot).playerBounds().intersects(ship.motion(mate).playerBounds())) teamContacts++;
                if (!response(pilot).startsWith("DONE ") || !response(mate).startsWith("DONE ")) return;
                finalPose(pilot);
                finalPose(mate);
                match(pilotPath, "pilot", 1);
                match(pilotPath, "mate", 5);
                match(matePath, "mate", 1);
                match(matePath, "pilot", 5);
                var placed = ship.blocks().get(new Cell(1, 0, 1));
                check(placed != null && placed.is(Blocks.LEVER), "moving off-hand click was not applied at the intended cell " + ship.blocks());
                check(samples > 600 && sprints > 8 && jumps > 20 && crouches > 20, "unexercised controls");
                check(teamContacts > 0, "players did not cross on the disabled-collision team");
                var board = server.getScoreboard();
                board.removePlayerTeam(board.getPlayerTeam("g0check"));
                mate.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                // Fresh boarding positions and sessions for the two-player mining fixture.
                ship.leave(mate, false);
                ship.leave(pilot, false);
                check(ship.board(pilot) && ship.board(mate) && ship.control(pilot, "orbit"), "reboard");
                check(level.setBlockAndUpdate(ship.storage(TARGET), Blocks.OBSIDIAN.defaultBlockState()), "obsidian");
                for (var player : List.of(pilot, mate)) {
                    player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                    player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
                    check(player.getInventory().countItem(Items.DIAMOND) == 0, "dirty test inventory");
                }
                signal("SHARE");
            }
            case 5 -> {
                for (var player : List.of(pilot, mate))
                    check(!player.mayFly() && ship.supported(player) && player.verticalCollisionBelow && player.onGround(),
                            "lost natural survival footing " + player.getGameProfile().getName());
                check(age < 180, "mining barrier timeout " + sharedChecks);
                var left = response(pilot);
                var right = response(mate);
                if (sharedChecks == 0 && left.equals("TWO_MINERS") && right.equals(left)) {
                    Files.writeString(PHASE, "SHARE_ONE");
                    sharedChecks++;
                } else if (sharedChecks == 1 && left.equals("ONE_MINER") && right.equals(left)) {
                    Files.writeString(PHASE, "SHARE_NONE");
                    sharedChecks++;
                }
                if (!left.equals("ABORTED") || !right.equals("ABORTED")) return;
                check(sharedChecks == 2, "both clients must observe two, then one, then no miners");
                check(ship.blocks().get(TARGET).is(Blocks.OBSIDIAN), "lost obsidian");
                check(level.setBlockAndUpdate(ship.storage(TARGET), Blocks.DIAMOND_ORE.defaultBlockState()), "ore");
                signal("RACE");
            }
            case 6 -> {
                if (!response(pilot).equals("MINED") || !response(mate).equals("MINED")) return;
                check(!ship.blocks().containsKey(TARGET), "ore survived");
                int diamonds = 0, damage = 0;
                for (var player : List.of(pilot, mate)) {
                    diamonds += player.getInventory().countItem(Items.DIAMOND);
                    damage += player.getMainHandItem().getDamageValue();
                }
                for (var drop : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                        ship.getBoundingBoxForCulling()))
                    if (drop.getItem().is(Items.DIAMOND)) diamonds += drop.getItem().getCount();
                check(diamonds == 1 && damage == 1, "contested mining " + diamonds + " / " + damage);
                check(level.setBlockAndUpdate(ship.storage(TARGET), Blocks.STONE.defaultBlockState()), "watch stone");
                signal("WATCH");
            }
            case 7 -> {
                check(age < 140, "observer timeout");
                var left = response(pilot);
                var right = response(mate);
                if (left.equals("WATCHING") && right.equals(left) && !watching) {
                    Files.writeString(PHASE, "WATCH_GO");
                    watching = true;
                }
                if (!left.equals("OBSERVED") || !right.equals(left)) return;
                check(watching && !ship.blocks().containsKey(TARGET), "stone survived");
                check(pilot.getMainHandItem().getDamageValue() + mate.getMainHandItem().getDamageValue() == 2,
                        "observer dig durability");
                check(level.setBlockAndUpdate(ship.storage(BARRIER), Blocks.STONE.defaultBlockState()), "wall");
                check(ship.feet(pilot).x() == 0 && ship.feet(mate).x() == 1, "players drifted before push");
                signal("PUSH");
            }
            case 8 -> {
                var a = ship.motion(pilot);
                var b = ship.motion(mate);
                if (a.playerBounds().intersects(b.playerBounds())) enabledContacts++;
                double x = b.feet().x();
                worstStep = Math.max(worstStep, Math.abs(x - lastX));
                lastX = x;
                displaced = Math.max(displaced, x - 1);
                check(x <= 1.200001 && a.supported() && b.supported(), "wall penetration or lost deck");
                if (!response(pilot).startsWith("PUSHED ") || !response(mate).startsWith("PUSHED ")) return;
                check(enabledContacts > 0 && displaced > .1 && worstStep < .1 && x - a.feet().x() >= .59999,
                        "contact did not resolve " + a + " " + b);
                for (var player : List.of(pilot, mate)) {
                    var report = response(player).split(" ");
                    check(Math.abs(Double.parseDouble(report[1]) - a.feet().x()) < .001
                            && Math.abs(Double.parseDouble(report[2]) - x) < .001, "push prediction did not settle");
                    player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                    player.getInventory().clearContent();
                }
                var cushion = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(
                        net.minecraft.resources.ResourceLocation.parse("create:orange_seat"));
                if (cushion.isPresent()) {
                    check(level.setBlockAndUpdate(ship.storage(TARGET), cushion.get().defaultBlockState()), "seat");
                    check(ship.control(pilot, "orbit"), "seat turn");
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(CrewServer::seatUse);
                    signal("SIT");
                } else {
                    hangar(pilot, mate);
                    signal("HANGAR");
                }
            }
            case 9 -> {
                if (link == null) {
                    check(age < 320 && ship.contains(pilot) && ship.contains(mate), "lost seated crew");
                    if (!seatRemoved) {
                        if (!response(pilot).equals("SEATED") || !response(mate).equals("SEATED")) return;
                        var vehicle = pilot.getVehicle();
                        check(seatRequests > 0 && vehicle != null && !mate.isPassenger() && vehicle.hasPassenger(pilot)
                                && level.getEntitiesOfClass(vehicle.getClass(), new AABB(ship.storage(TARGET))).size() == 1,
                                "duplicate seat or missing rival click, attempts=" + seatRequests);
                        check(level.destroyBlock(ship.storage(TARGET), false), "occupied seat removal");
                        seatRemoved = true;
                        Files.writeString(PHASE, "UNSEAT");
                        return;
                    }
                    if (!response(pilot).equals("STOOD") || !response(mate).equals("STOOD")) return;
                    check(!pilot.isPassenger() && !mate.isPassenger(), "detached seat survived");
                    hangar(pilot, mate);
                    age = 0;
                    Files.writeString(PHASE, "HANGAR");
                    return;
                }
                if (!link.step(age)) return;
                check(response(pilot).equals("UPDATED") && response(mate).equals("UPDATED"), "edits not observed");
                signal("FINISH");
            }
        }
    }

    private static void seatUse(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (stage == 9 && link == null && event.getEntity().getGameProfile().getName().equals("G0Mate")
                && event.getPos().equals(ship.storage(TARGET))) seatRequests++;
    }

    private static void hangar(ServerPlayer pilot, ServerPlayer mate) {
        ship.leave(pilot, true);
        ship.leave(mate, true);
        ship.discard();
        release = ticks;
        link = new HangarLink(pilot, mate);
    }

    private CrewServer() {}
}
