package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.GungnirDeck;
import dev.starship.cabin.NavIntent;
import dev.starship.cabin.NavMode;
import dev.starship.core.geometry.Pose;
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
        if (Boolean.getBoolean("starship.g1Crew")) {
            if (Boolean.getBoolean("starship.crewLight")) {
                lights(server, pilot, mate);
                return;
            }
            if (Boolean.getBoolean("starship.g5Witness")) {
                observe(server, pilot, mate);
                return;
            }
            bridge(server, pilot, mate);
            return;
        }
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

    private static Pose start, stopped;
    private static int movingTicks;
    private static boolean builtUnderway, descended, ascended;

    private static void warp(ServerPlayer player, Point local) {
        var at = ship.pose().world(local);
        player.connection.teleport(at.x(), at.y(), at.z(), ship.bow(), 0);
        player.connection.resetPosition();
    }

    private static CabinEntity daylight;

    /** Independent clients agree on each subject's light, including when only the observer moves. */
    private static NavIntent lastExit;

    private static void lights(MinecraftServer server, ServerPlayer pilot, ServerPlayer mate) throws IOException {
        var level = server.overworld();
        if (stage == 8) {
            if (server.getPlayerCount() != 0) return;
            Files.writeString(Path.of("result.txt"), "PASS two ships, cabin, shore and bridge light checks, stale session rejected, same-session exit across counters");
            active = false;
            server.halt(false);
            return;
        }
        if (stage > 1) check(pilot != null && mate != null, "light client disconnected");
        if (stage == 1) {
            if (pilot == null || mate == null) return;
            if (!response(pilot).equals("READY") || !response(mate).equals("READY")) return;
            for (var p : List.of(pilot, mate)) {
                p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                p.connection.teleport(.5, -60, .5, 0, 0);
                p.connection.resetPosition();
            }
            level.setWeatherParameters(12000, 0, false, false);
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, server);
            level.setDayTime(6000);
            signal("LIGHT_LOAD");
            return;
        }
        if (stage == 2) {
            if (age < 100) return;
            ship = Starship.CABIN.get().create(level);
            ship.moveTo(.5, -34, .5, 0, 0);
            daylight = Starship.CABIN.get().create(level);
            daylight.moveTo(.5, -34, 39.5, 0, 0);
            check(ship.prepareDock(mate, CabinPlan.GUNGNIR) && level.addFreshEntity(ship)
                    && daylight.prepareDock(mate, CabinPlan.DAYLIGHT) && level.addFreshEntity(daylight), "two hulls");
            warp(pilot, new Point(-2, 7, -.58));
            warp(mate, new Point(2, 7, -.58));
            check(ship.prepareUse() && level.setBlockAndUpdate(ship.storage(new Cell(2, 8, 0)),
                    Blocks.SEA_LANTERN.defaultBlockState()), "crew lamp");
            signal("LIGHT_NOON");
            return;
        }
        if (!response(pilot).equals("VIEW_" + stage) || !response(mate).equals("VIEW_" + stage)) return;
        switch (stage) {
            case 3 -> {
                level.setDayTime(18000);
                signal("LIGHT_NIGHT");
            }
            case 4 -> {
                ship.leave(pilot, false);
                var at = daylight.pose().world(new Point(-.08, 0, -.58));
                pilot.connection.teleport(at.x(), at.y(), at.z(), 180, 0);
                pilot.connection.resetPosition();
                signal("LIGHT_SPLIT");
            }
            case 5 -> {
                check(daylight.contains(pilot) && ship.contains(mate), "separate ships");
                daylight.leave(pilot, false);
                pilot.connection.teleport(.5, -60, 16.5, 180, -60);
                pilot.connection.resetPosition();
                signal("LIGHT_SHORE");
            }
            case 6 -> {
                check(CabinEntity.current(pilot) == null && ship.contains(mate), "shore observer");
                lastExit = NavIntent.of(ship, mate, NavIntent.Action.DISEMBARK, 0);
                ship.leave(mate, false);
                pilot.getInventory().setItem(8, new ItemStack(Starship.FLIGHT_KEY.get()));
                pilot.inventoryMenu.broadcastChanges();
                warp(mate, new Point(11.8, 19, -.5));
                warp(pilot, new Point(10.42, 19, -2.93));
                signal("LIGHT_BRIDGE");
            }
            case 7 -> {
                check(ship.driving(pilot) && ship.contains(mate), "bridge pair");
                // A delayed exit cannot eject the passenger after reboarding the same ship.
                check(ship.session(mate) != lastExit.session() && !ship.navigate(mate, lastExit)
                        && CabinEntity.current(mate) == ship, "stale exit accepted after reboarding");
                // Arrival can advance both counters while a panel click is in flight.
                var delayed = new NavIntent(ship.getId(), ship.getUUID(), ship.session(mate),
                        ship.epoch() + 1, ship.leg() + 1, NavIntent.Action.DISEMBARK,
                        NavIntent.Target.OPEN, 0, 0, 0, false, lastExit.mark(), "");
                check(ship.navigate(mate, delayed) && CabinEntity.current(mate) == null
                        && !ship.contains(mate) && ship.driving(pilot), "arrival prevented a valid exit");
                signal("LIGHT_FINISH");
            }
        }
    }

    /** Two independent network clients, with burst delivery on the crew member's link. */
    private static void bridge(MinecraftServer server, ServerPlayer pilot, ServerPlayer mate) throws IOException {
        var level = server.overworld();
        var pos = new Cell(20, 12, 0);
        if (stage >= 6 && Boolean.getBoolean("starship.g5Crew")) {
            if (Boolean.getBoolean("starship.g51Crew")) highFlight(server, pilot, mate, pos);
            else navigation(server, pilot, mate, pos);
            return;
        }
        if (stage >= 2 && stage <= 5) check(pilot != null && mate != null, "unexpected G1 disconnect");
        switch (stage) {
            case 1 -> {
                if (pilot == null || mate == null || !response(pilot).equals("READY") || !response(mate).equals("READY"))
                    return;
                for (var p : List.of(pilot, mate)) {
                    var old = CabinEntity.current(p);
                    if (old != null) old.leave(p, false);
                    p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                    p.getInventory().clearContent();
                    p.connection.teleport(.5, -60, .5, 0, 0);
                    p.connection.resetPosition();
                }
                level.setWeatherParameters(0, 12000, true, false);
                signal("G1_LOAD");
            }
            case 2 -> {
                if (age < 100) return;
                for (var old : level.getEntitiesOfClass(CabinEntity.class, new AABB(-300, -64, -300, 300, 200, 300)))
                    old.discard();
                ship = Starship.CABIN.get().create(level);
                ship.moveTo(.5, -34, .5, 172, 0);
                check(ship.prepareDock(mate, CabinPlan.GUNGNIR) && level.addFreshEntity(ship), "G1 spawn");
                // The keyless creator retains command permissions. Only the other player has a key.
                server.getPlayerList().deop(pilot.getGameProfile());
                pilot.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                pilot.getInventory().setItem(8, new ItemStack(Starship.FLIGHT_KEY.get()));
                pilot.inventoryMenu.broadcastChanges();
                mate.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                check(!pilot.hasPermissions(2) && mate.hasPermissions(2)
                        && ShipAccess.hasFlightKey(pilot) && !ShipAccess.hasFlightKey(mate), "G1 credentials");
                mate.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.EMERALD_BLOCK, 2));
                warp(mate, new Point(11.8, 19, -.5));
                signal("G1_CHALLENGE");
            }
            case 3 -> {
                if (!response(mate).equals("REFUSED")) return;
                check(ship.contains(mate) && !ship.isPilot(mate) && ship.blocks().isEmpty(), "keyless creator gained helm");
                warp(mate, new Point(14, 12, -.65));
                warp(pilot, new Point(11.8, 19, -.5));
                signal("G1_CHAIR");
            }
            case 4 -> {
                if (!response(pilot).equals("SEATED") || !response(mate).equals("D2")) return;
                check(ship.driving(pilot) && !ship.driving(mate) && GungnirDeck.room(ship.feet(mate)) == 1, "roles");
                start = ship.pose();
                signal("G1_DRIVE");
            }
            case 5 -> {
                verifyPose(pilot);
                verifyPose(mate);
                var feet = ship.feet(mate);
                int pad = GungnirDeck.lift(feet);
                if (pad == 2 && !descended) {
                    check(Math.hypot(feet.x() - 14, feet.z() + .65) < .001, "D3 drift " + feet);
                    descended = true;
                } else if (pad == 1 && descended && !ascended) {
                    check(Math.hypot(feet.x() - 14, feet.z() + .65) < .001, "D2 drift " + feet);
                    ascended = true;
                }
                check(!(ascended && pad == 2), "repeated lift while moving");
                var above = net.minecraft.core.BlockPos.containing(ship.getX(), ship.getY() + 32, ship.getZ());
                check(level.isRainingAt(above) && !pilot.isInWaterOrRain() && !mate.isInWaterOrRain(),
                        "weather not separated at " + ship.pose());
                check(ship.driving(pilot) && !pilot.getAbilities().flying, "creative pilot lost seat or flew");
                if (ship.running()) {
                    movingTicks++;
                    if (ship.blocks().containsKey(pos)) builtUnderway = true;
                }
                if (age % 100 == 0) System.out.println("G1 dedicated " + age + " " + ship.pose() + " " + ship.blocks());
                if (age < 265 || !response(mate).equals("BUILT")) return;
                check(descended && ascended, "missing moving lift");
                check(movingTicks >= 220 && builtUnderway && ship.getY() - start.y() > 45 && ship.heading() < 0
                        && Math.hypot(ship.getX() - start.x(), ship.getZ() - start.z()) > 80, "short flight " + ship.pose());
                check(ship.blocks().size() == 1 && ship.blocks().get(pos).is(Blocks.EMERALD_BLOCK)
                        && mate.getMainHandItem().getCount() == 1, "wrong cargo or consumption");
                signal(Boolean.getBoolean("starship.g51Crew") ? "G5_HIGH" :
                        Boolean.getBoolean("starship.g5Crew") ? "G5_CRUISE" : "G1_DISCONNECT");
            }
            case 6 -> {
                if (pilot != null) return;
                check(mate != null && ship.contains(mate) && !ship.driving(mate), "implicit succession");
                if (stopped == null) {
                    stopped = ship.pose();
                    age = 0;
                }
                check(ship.pose().equals(stopped) && !ship.running(),
                        "drift after pilot logout start=" + stopped + " now=" + ship.pose() + " running=" + ship.running());
                if (age >= 50) signal("G1_FINISH");
            }
            case 7 -> {
                if (server.getPlayerCount() > 0) return;
                String result = "PASS G1 loopback, two clients, denied keyless creator, non-OP survival pilot with key, survival build in flight,"
                        + " D2-D3-D2 while turning, one item consumed, dry crew under rain, yaw crossed 180, disconnected pilot stopped ship, no seat inheritance, ticks="
                        + movingTicks + " samples=" + samples + " maxOffset=" + maxOffset;
                Files.writeString(Path.of("result.txt"), result);
                System.out.println(result);
                active = false;
                server.halt(false);
            }
        }
    }

    private static int highTicks;
    private static Pose highAt;
    private static boolean builtHigh;

    /** A delayed passenger builds at full speed and requests a stop over unprepared chunks. */
    private static void highFlight(MinecraftServer server, ServerPlayer pilot, ServerPlayer mate, Cell pos) throws IOException {
        check(age < 1450, "high crew timeout " + ship.navigation());
        if (stage == 8 || stage == 9) {
            check(pilot != null && ship.driving(pilot), "driver lost on release");
            check(mate != null, "passenger disconnected during fall");
            verifyPose(pilot);
            if (ship.contains(mate)) {
                check(stage == 8 && separation == null, "passenger pulled back in");
                verifyPose(mate);
                return;
            }
            var route = ship.navigationPose();
            if (separation == null) {
                check(ship.navigation() == NavMode.HIGH && ship.navigationValue() == 2560, "drop below speed");
                separation = route;
                var out = route.world(dev.starship.cabin.GungnirDeck.WELL);
                check(Math.hypot(mate.getX() - out.x(), mate.getZ() - out.z()) <= 12.81, "passenger at wrong anchor");
                System.out.println("G51 passenger left " + mate.position() + " ship at " + route);
            }
            check(mate.getHealth() == 20 && !mate.hasEffect(net.minecraft.world.effect.MobEffects.LEVITATION), "passenger damage or pull");
            check(!mate.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING), "unexpected slow falling");
            DropPool.prepare(mate);
            if (mate.isInWaterOrBubble()) inPool = true;
            if (!inPool && mate.fallDistance > 1 && ++fallSamples % 20 == 0)
                System.out.println("Passenger falling " + mate.getY() + " distance=" + mate.fallDistance);
            if (stage == 8) {
                check(ship.navigationValue() == 2560 && ship.epoch() == 1, "passenger stopped pilot");
                continued = dev.starship.cruise.Voyage.distance(route, separation);
                if (continued > 768) signal("G5_DROP_HOLD");
                return;
            }
            if (!inPool || ship.navigation() != NavMode.MANUAL || !response(mate).equals("LANDED")
                    || !response(pilot).equals("HOVER")) return;
            check(!mate.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING) && fallSamples > 50
                    && ship.epoch() == 2 && ship.blocks().size() == 2 && ArrivalTickets.reservedColumns(server) == 0,
                    "two-client landing");
            signal("G5_HIGH_DONE");
            return;
        }
        if (stage == 10) {
            if (server.getPlayerCount() > 0) return;
            check(!ship.running() && ArrivalTickets.reservedColumns(server) == 0, "high lease after disconnect");
            String result = "PASS G5.1 two clients, non-OP captain, delayed passenger, full speed ticks=" + highTicks
                    + " built=" + builtHigh + " passenger B, cargo=2, same cabin, epoch=1, maxOffset=" + maxOffset
                    + " stop=" + stopped + " samples=" + samples + " passenger drop, pilot continued=" + continued
                    + " freeFallTicks=" + fallSamples + " health=20 finalEpoch=2";
            Files.writeString(Path.of("result.txt"), result);
            System.out.println(result);
            active = false;
            server.halt(false);
            return;
        }
        check(pilot != null && mate != null && ship.driving(pilot) && !ship.driving(mate), "high crew ownership");
        verifyPose(pilot);
        verifyPose(mate);
        var mode = ship.navigation();
        var at = ship.navigationPose();
        check(!mode.jump() && dev.starship.platform.CruiseWindow.activeTickets(server) == 0, "high skip opened vanilla window");
        if (age % 60 == 0) System.out.println("G51 crew " + stage + " age=" + age + " " + mode + " " + at + " full=" + highTicks);
        if (stage == 6) {
            if (mode != NavMode.HIGH) return;
            if (ship.navigationValue() == 2560) {
                check(highAt != null && Math.abs(dev.starship.cruise.Voyage.distance(at, highAt) - 12.8) < .00001,
                        "remote high speed mismatch");
                highTicks++;
                builtHigh |= ship.blocks().size() == 2;
            }
            highAt = at;
            if (highTicks < 165 || !builtHigh || !response(mate).equals("HIGH_BUILT")) return;
            check(ship.epoch() == 0 && ship.blocks().get(pos).is(Blocks.EMERALD_BLOCK)
                    && ship.blocks().get(new Cell(20, 13, 0)).is(Blocks.EMERALD_BLOCK)
                    && mate.getMainHandItem().isEmpty(), "high build or consumption");
            localPilot = ship.feet(pilot);
            localMate = ship.feet(mate);
            stopped = null;
            signal("G5_HIGH_STOP");
            return;
        }
        if (mode == NavMode.HIGH) return;
        if (stopped == null) stopped = at;
        check(dev.starship.cruise.Voyage.distance(at, stopped) < .001, "remote emergency stop drift");
        check(ship.feet(pilot).equals(localPilot) && ship.feet(mate).equals(localMate), "crew local drift");
        if (mode != NavMode.MANUAL || !response(mate).equals("HIGH_READY") || !response(pilot).equals("HIGH_READY")) return;
        check(ship.epoch() == 1 && ship.blocks().size() == 2 && ArrivalTickets.reservedColumns(server) == 0, "high sync");
        signal("G5_DROP");
    }

    private static Pose separation;
    private static int fallSamples;
    private static boolean inPool;
    private static double continued;

    private static int cruisePeak, streamTicks, maxTickets;
    private static Pose jumpStart, arrivedAt;
    private static Point localPilot, localMate;
    private static boolean jumpBegun, airborne;
    private static double transitError;

    private static void navigation(MinecraftServer server, ServerPlayer pilot, ServerPlayer mate, Cell pos) throws IOException {
        var mode = ship.navigation();
        if (stage <= 10) {
            check(mate != null && ship.contains(mate) && !ship.driving(mate), "lost free passenger");
            if (stage < 10) check(pilot != null && ship.driving(pilot), "lost seated pilot");
            if (pilot != null) verifyPose(pilot);
            verifyPose(mate);
            check(ship.blocks().size() == 1 && ship.blocks().get(pos).is(Blocks.EMERALD_BLOCK)
                    && mate.getMainHandItem().getCount() == 1, "navigation cargo");
            check(age < 800, "navigation timeout " + mode);
        }
        int window = dev.starship.platform.CruiseWindow.activeTickets(server);
        int reserve = ArrivalTickets.reservedColumns(server);
        maxTickets = Math.max(maxTickets, window);
        check(window == 0 || reserve == 0, "concurrent leases");
        if (age % 30 == 1) System.out.println("G5 crew " + stage + " age=" + age + " " + ship.pose() + " "
                + mode + " value=" + ship.navigationValue() + " tickets=" + window + "/" + reserve);
        switch (stage) {
            case 6 -> {
                check(!mode.jump(), "crew triggered jump");
                if (mode.cruise()) cruisePeak = Math.max(cruisePeak, ship.navigationValue());
                if (age < 135 || cruisePeak < 300) return;
                check(window > 0 && ship.epoch() == 0, "cruise state");
                signal("G5_DECK_STOP");
            }
            case 7 -> {
                if (age < 15 || mode != NavMode.MANUAL) return;
                check(window == 0, "cruise lease");
                jumpStart = ship.pose();
                localPilot = ship.feet(pilot);
                localMate = ship.feet(mate);
                signal("G5_JUMP");
            }
            case 8 -> {
                if (mode.jump()) jumpBegun = true;
                if (mode == NavMode.ENTRY || mode == NavMode.EXIT) streamTicks++;
                var feet = ship.feet(mate);
                check(ship.feet(pilot).equals(localPilot) && Math.abs(feet.x() - localMate.x()) < .001
                        && Math.abs(feet.z() - localMate.z()) < .001 && feet.y() >= localMate.y() && feet.y() < localMate.y() + 1.5,
                        "local feet changed " + feet + " vs " + localMate);
                if (mode == NavMode.EXIT && ship.epoch() == 1 && !ship.supported(mate) && !airborne) {
                    airborne = true;
                    System.out.println("G5 airborne passenger at destination " + feet);
                }
                double range = Math.hypot(ship.getX() - jumpStart.x(), ship.getZ() - jumpStart.z());
                transitError = Math.max(transitError, Math.min(range, Math.abs(range - 4096)));
                check(transitError < .001, "intermediate position");
                if (ship.epoch() == 0 || mode != NavMode.MANUAL) return;
                if (!response(mate).equals("ARRIVED") || !response(pilot).equals("ARRIVED")) return;
                check(airborne && ship.supported(mate) && ship.feet(mate).equals(localMate), "airborne landing " + feet);
                check(jumpBegun && Math.abs(range - 4096) < .001 && ship.epoch() == 1 && streamTicks == 30
                        && reserve == 0, "jump state " + streamTicks);
                arrivedAt = ship.pose();
                signal("G5_RETRY");
            }
            case 9 -> {
                check(arrivedAt.equals(ship.pose()), "retry drift");
                if (mode == NavMode.CHARGE && ship.navigationValue() < 47) {
                    check(reserve > 0, "missing reservation");
                    signal("G1_DISCONNECT");
                }
            }
            case 10 -> {
                check(arrivedAt.equals(ship.pose()) && ship.epoch() == 1, "logout changed destination");
                if (pilot != null) return;
                check(!ship.running() && mode == NavMode.MANUAL && window == 0 && reserve == 0, "logout lease");
                if (age >= 200) {
                    mate.getInventory().setItem(8, new ItemStack(Starship.FLIGHT_KEY.get()));
                    mate.inventoryMenu.broadcastChanges();
                    ship.leave(mate, false);
                    warp(mate, new Point(11.8, 19, -.5));
                    signal("G5_LAST_SEAT");
                }
            }
            case 11 -> {
                check(mate != null && age < 250, "last pilot");
                if (ship.driving(mate)) {
                    check(!ship.running() && ship.epoch() == 1 && arrivedAt.equals(ship.pose()), "new pilot resumed flight");
                    signal("G5_LAST_JUMP");
                }
            }
            case 12 -> {
                if (mate != null) {
                    check(ship.driving(mate), "lost last pilot");
                    if (age > 50) check(mode.jump() || ship.epoch() == 2, "no jump on delayed connection, leg=" + ship.leg());
                }
                check(age < 350, "commit disconnect timeout");
                if (server.getPlayerCount() > 0) return;
                check(ship.epoch() == 2 && Math.abs(Math.hypot(ship.getX() - arrivedAt.x(), ship.getZ() - arrivedAt.z())
                        - 4096) < .001, "post-commit rollback");
                if (age < 160 || reserve != 0 || ship.running()) return;
                check(ship.blocks().size() == 1 && ship.blocks().get(pos).is(Blocks.EMERALD_BLOCK), "post-commit cargo");
                String result = "PASS G5 loopback two clients, delayed passenger, keyless creator denied, non-OP pilot, moving lift + build,"
                        + " cruise peak=" + cruisePeak / 10.0 + " tickets=" + maxTickets + " deck brake, jump=4096 epoch=1 stream="
                        + streamTicks + " both acknowledged, airborne passenger landed, cargo + feet OK, pilot logout before commit cancels, last logout after commit stays at destination, zero leases"
                        + " samples=" + samples + " maxOffset=" + maxOffset + " endpointError=" + transitError;
                Files.writeString(Path.of("result.txt"), result);
                System.out.println(result);
                active = false;
                server.halt(false);
            }
        }
    }


    private static final StringBuilder witness = new StringBuilder("millis,stage,tick,x,y,z,mode,speedOrTicks,epoch,cruiseTickets,arrivalColumns\n");
    private static int overpassTicks, maxSpeed;
    private static double lastXOnCourse;

    /** A second player remains on a bridge, outside the moving space, for the entire run. */
    private static void observe(MinecraftServer server, ServerPlayer pilot, ServerPlayer ground) throws IOException {
        var level = server.overworld();
        if (stage == 1) {
            if (pilot == null || ground == null || !response(pilot).equals("READY") || !response(ground).equals("READY")) return;
            for (var p : List.of(pilot, ground)) {
                p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                p.getInventory().clearContent();
                p.connection.teleport(p == ground ? 512.5 : .5, -60, .5, 0, 0);
                p.connection.resetPosition();
            }
            level.setWeatherParameters(24000, 0, false, false);
            level.setDayTime(800);
            signal("OBS_LOAD");
            return;
        }
        if (stage == 2) {
            if (age < 80) return;
            for (int z = -54; z <= 54; z++) for (int x = 507; x <= 517; x++) {
                var at = new net.minecraft.core.BlockPos(x, -49, z);
                var block = x == 512 && Math.floorMod(z, 6) <= 2 ? Blocks.WHITE_CONCRETE
                        : x == 508 || x == 516 ? Blocks.YELLOW_CONCRETE : Blocks.GRAY_CONCRETE;
                level.setBlock(at, block.defaultBlockState(), 2);
                if (x == 507 || x == 517) {
                    level.setBlock(at.above(), (z % 8 == 0 ? Blocks.SEA_LANTERN : Blocks.LIGHT_GRAY_CONCRETE).defaultBlockState(), 2);
                    if (z % 12 == 0) for (int i = 1; i <= 11; i++)
                        level.setBlock(at.below(i), Blocks.STONE_BRICKS.defaultBlockState(), 2);
                }
            }
            ground.connection.teleport(512.5, -48, -34.5, 58, -12);
            ground.connection.resetPosition();
            ship = Starship.CABIN.get().create(level);
            ship.moveTo(.5, -32, .5, -90, 0);
            check(ship.prepareDock(ground, CabinPlan.DAYLIGHT) && level.addFreshEntity(ship), "bridge ship");
            server.getPlayerList().deop(pilot.getGameProfile());
            pilot.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            pilot.getInventory().setItem(8, new ItemStack(Starship.FLIGHT_KEY.get()));
            pilot.inventoryMenu.broadcastChanges();
            warp(pilot, new Point(0, 0, 9.3));
            signal("OBS_SEAT");
            return;
        }
        if (stage == 8) {
            if (server.getPlayerCount() != 0) return;
            String result = "PASS bridge witness, ship=" + ship.getUUID() + ", 1024 cruise, peak=" + maxSpeed / 10.0
                    + ", passage=" + overpassTicks + " ticks, jump over observer, arrival and departure, 3 commits, no leases";
            Files.writeString(Path.of("result.txt"), result);
            Files.writeString(Path.of("witness.csv"), witness);
            System.out.println(result);
            active = false;
            server.halt(false);
            return;
        }
        check(age < 1500 && pilot != null && ground != null && CabinEntity.current(ground) == null, "lost bridge crew");
        if (stage == 3) {
            if (age > 45 && ship.driving(pilot)) signal("OBS_PASS");
            return;
        }
        verifyPose(pilot);
        int window = dev.starship.platform.CruiseWindow.activeTickets(server);
        int reserved = ArrivalTickets.reservedColumns(server);
        double x = ship.getX();
        var mode = ship.navigation();
        witness.append(System.currentTimeMillis()).append(',').append(stage).append(',').append(age).append(',')
                .append(x).append(',').append(ship.getY()).append(',').append(ship.getZ()).append(',').append(mode)
                .append(',').append(ship.navigationValue()).append(',').append(ship.epoch()).append(',')
                .append(window).append(',').append(reserved).append('\n');
        if (stage == 4) {
            check(x >= lastXOnCourse && x - lastXOnCourse <= 3.20001 && ship.epoch() == 0 && reserved == 0, "skipped bridge");
            lastXOnCourse = x;
            if (Math.abs(x - 512.5) < 40) overpassTicks++;
            maxSpeed = Math.max(maxSpeed, ship.navigationValue());
            if (mode == NavMode.MANUAL && Math.abs(x - 1024.5) < .001) {
                check(window == 0 && overpassTicks >= 24 && response(ground).equals("PASSED"), "ground observation");
                signal("OBS_SKIP");
            }
            return;
        }
        double start = stage == 5 ? 1024.5 : stage == 6 ? .5 : 512.5;
        double end = stage == 5 ? .5 : stage == 6 ? 512.5 : 4608.5;
        check(window == 0 && Math.min(Math.abs(x - start), Math.abs(x - end)) < .001, "intermediate jump");
        if (ship.epoch() != stage - 4 || mode != NavMode.MANUAL) return;
        check(Math.abs(x - end) < .001 && reserved == 0, "missed destination");
        if (stage == 5) signal("OBS_ARRIVE");
        else if (stage == 6 && response(ground).equals("HERE")) signal("OBS_DEPART");
        else if (stage == 7 && response(ground).equals("GONE")) signal("OBS_END");
    }

    private CrewServer() {}
}
