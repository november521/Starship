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
    private static final Path PHASE = Path.of("crew.txt");
    private static boolean active;
    private static int ticks, age, stage, samples, jumps, crouches, sprints, release;
    private static double maxOffset;
    private static CabinEntity ship;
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
                && !server.usesAuthentication(), "wrong test configuration");
        active = true;
        signal("PORT " + server.getPort());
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
        check(++ticks < 6400, "timeout");
        var level = server.overworld();
        var pilot = server.getPlayerList().getPlayerByName("G0Pilot");
        var mate = server.getPlayerList().getPlayerByName("G0Mate");
        if (stage == 5) {
            if (age < 40 || server.getPlayerCount() != 0) return;
            check(ArrivalTickets.reservedColumns(server) == 0, "ticket leak");
            String result = "PASS G0 dedicated loopback two clients, mid-jump lever placement, samples=" + samples + " maxOffset=" + maxOffset
                    + " exactPilotPoses=" + pilotPath.size() + " exactMatePoses=" + matePath.size()
                    + " airborne=" + jumps + " crouched=" + crouches + " sprint=" + sprints + " releaseTick=" + release;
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
                for (var p : List.of(pilot, mate)) {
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
                mate.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEVER));
                check(ship.control(pilot, "orbit"), "orbit start");
                signal("RUN");
            }
            case 4 -> {
                verifyPose(pilot);
                verifyPose(mate);
                if (!response(pilot).startsWith("DONE ") || !response(mate).startsWith("DONE ")) return;
                finalPose(pilot);
                finalPose(mate);
                match(pilotPath, "pilot", 1);
                match(pilotPath, "mate", 5);
                match(matePath, "mate", 1);
                match(matePath, "pilot", 5);
                var placed = ship.blocks().get(new Cell(1, 0, 1));
                check(placed != null && placed.is(Blocks.LEVER), "moving click was not applied at the intended cell " + ship.blocks());
                check(samples > 600 && sprints > 8 && jumps > 20 && crouches > 20, "unexercised controls");
                ship.leave(mate, true);
                ship.leave(pilot, true);
                ship.discard();
                release = ticks;
                signal("FINISH");
            }
        }
    }

    private CrewServer() {}
}
