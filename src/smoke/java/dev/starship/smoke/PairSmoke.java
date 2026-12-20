package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
import dev.starship.client.CabinClient;
import dev.starship.platform.ArrivalTickets;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Items;

/** Two isolated dev clients. No LAN broadcast. Only the new smoke world listens, on IPv4 loopback. */
final class PairSmoke {
    private static final String OBSERVER = "G0Observer";
    private static final Path SIGNAL = Path.of("pair.txt");
    private static final Path HOST_SIGNAL = Path.of("../smoke-host/pair.txt");
    private static int elapsed, phase, age, stride;
    private static boolean connected, clicked, took;
    private static UUID id;
    private static double x, z;
    private static final StringBuilder track = new StringBuilder(
            "tick,shipX,shipY,shipZ,yaw,actorX,actorY,actorZ,expectedX,expectedY,expectedZ,error\n");
    private static int samples;
    private static double worst;

    private static void observe(CabinEntity ship, net.minecraft.world.entity.player.Player actor) {
        var at = ship.pose().world(ship.feet(actor));
        double distance = Math.sqrt(actor.distanceToSqr(at.x(), at.y(), at.z()));
        samples++;
        worst = Math.max(worst, distance);
        track.append(String.format(Locale.ROOT, "%d,%.8f,%.8f,%.8f,%.6f,%.8f,%.8f,%.8f,%.8f,%.8f,%.8f,%.9f%n",
                ship.tickCount, ship.getX(), ship.getY(), ship.getZ(), ship.heading(),
                actor.getX(), actor.getY(), actor.getZ(), at.x(), at.y(), at.z(), distance));
    }

    private static void saveTrack() throws IOException {
        Files.writeString(Path.of("motion.csv"), track);
        System.out.println("G0 observed ticks=" + samples + " maxOffset=" + worst);
        require(samples >= 6, "not enough tracked positions");
        require(worst <= .05, "relative player drift " + worst);
    }

    private static void require(boolean condition, String detail) {
        if (!condition) throw new IllegalStateException("G0 pair phase " + phase + " tick " + elapsed + ": " + detail);
    }

    private static void signal(String next) throws IOException {
        Files.writeString(SIGNAL, next);
        phase++;
        age = 0;
        System.out.println("G0 pair " + next);
    }

    private static void take(Minecraft mc) {
        var menu = mc.player.containerMenu;
        require(menu instanceof ChestMenu, "no shared menu");
        mc.gameMode.handleInventoryMouseClick(menu.containerId, 0, 0, ClickType.QUICK_MOVE, mc.player);
    }

    static void observer(Minecraft mc) throws IOException {
        require(++elapsed < 5500, "observer timeout " + mc.screen);
        if (!Files.exists(HOST_SIGNAL)) return;
        String instruction = Files.readString(HOST_SIGNAL).trim();
        if (!connected && mc.screen instanceof TitleScreen && mc.getOverlay() == null && instruction.matches("PORT [0-9]+")) {
            String endpoint = "127.0.0.1:" + Integer.parseInt(instruction.substring(5));
            connected = true;
            mc.options.pauseOnLostFocus = false;
            ConnectScreen.startConnecting(mc.screen, mc, ServerAddress.parseString(endpoint),
                    new ServerData("G0 loopback", endpoint, ServerData.Type.LAN), false, null);
            return;
        }
        if (mc.player == null || mc.level == null || mc.getOverlay() != null) return;
        var p = mc.player;
        var ship = CabinClient.active();
        switch (instruction) {
            case "VIEW" -> {
                var ships = mc.level.getEntitiesOfClass(CabinEntity.class, p.getBoundingBox().inflate(64));
                if (ships.isEmpty()) return;
                var c = ships.getFirst();
                for (var other : mc.level.players()) if (other != p && c.contains(other)) observe(c, other);
                var delta = c.position().add(0, 1.35, 0).subtract(p.getEyePosition());
                p.setYRot((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
                p.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance())));
                mc.options.hideGui = true;
                if (++age <= 40 && age % 2 == 0) ClientSmoke.shot(mc, "g0-outside-" + age);
            }
            case "CHEST" -> {
                if (ship != null && !clicked) {
                    mc.options.hideGui = false;
                    CabinSmoke.click(mc, ship, 2, 0, 2, CabinInput.USE);
                    clicked = true;
                }
            }
            case "TAKE" -> {
                if (!took) { take(mc); took = true; }
            }
            case "CLOSE" -> {
                if (p.containerMenu instanceof ChestMenu) p.closeContainer();
            }
            case "WALK" -> {
                require(ship != null, "guest lost deck while walking");
                if (++stride == 1) {
                    p.setYRot(ship.heading());
                    p.setXRot(0);
                }
                mc.options.keyLeft.setDown(stride < 25);
                mc.options.keyJump.setDown(stride >= 5 && stride <= 7);
                for (var other : mc.level.players()) if (other != p && ship.contains(other)) observe(ship, other);
                if (stride == 40) ClientSmoke.shot(mc, "g0-guest-walk");
            }
            case "JUMP" -> mc.options.keyJump.setDown(true);
            case "LANDED" -> {
                mc.options.keyJump.setDown(false);
                if (ship != null && ship.epoch() == 1 && !Files.exists(Path.of("landed-" + ship.getStringUUID()))) {
                    ClientSmoke.shot(mc, "g0-guest-arrival");
                    Files.writeString(Path.of("landed-" + ship.getStringUUID()), "seen");
                }
            }
            case "QUIT" -> {
                saveTrack();
                require(ship != null && ship.epoch() == 1, "observer lost on transfer");
                Files.writeString(Path.of("result.txt"), "PASS observer exterior, shared menu, simultaneous walk and arrival " + ship.getUUID());
                mc.stop();
            }
            default -> { }
        }
    }

    private static int picks(ServerPlayer player) {
        int count = 0;
        for (var stack : player.getInventory().items)
            if (stack.is(Items.IRON_PICKAXE) && stack.getDamageValue() == 17 && stack.getHoverName().getString().startsWith("G0"))
                count += stack.getCount();
        return count;
    }

    static void host(Minecraft mc) throws IOException {
        var server = mc.getSingleplayerServer();
        var p = mc.player;
        var hostId = p.getUUID();
        require(++elapsed < 6200, "host timeout");
        age++;
        var ship = CabinClient.active();
        if (elapsed == 25) p.connection.sendCommand("tp @s 0 -54 0 0 0");
        if (elapsed == 45) p.connection.sendCommand("starship g0 spawn");
        if (elapsed == 65) p.connection.sendCommand("starship g0 rig");
        if (elapsed < 90) return;
        if (phase == 0) {
            require(ship != null && ship.blocks().size() == 7, "host setup");
            id = ship.getUUID();
            int port = server.submit(() -> {
                try {
                    var loopback = InetAddress.getByName("127.0.0.1");
                    int number;
                    try (var socket = new ServerSocket(0, 1, loopback)) { number = socket.getLocalPort(); }
                    server.getConnection().startTcpServerListener(loopback, number);
                    server.setUsesAuthentication(false);
                    return number;
                } catch (IOException failure) { throw new IllegalStateException(failure); }
            }).join();
            signal("PORT " + port);
            return;
        }
        var guest = server.submit(() -> server.getPlayerList().getPlayerByName(OBSERVER)).join();
        if (phase == 1) {
            if (guest == null) return;
            server.submit(() -> {
                server.setUsesAuthentication(true);
                server.getPlayerList().op(guest.getGameProfile());
                guest.getAbilities().flying = true;
                guest.onUpdateAbilities();
                var s = (CabinEntity) server.overworld().getEntity(id);
                guest.connection.teleport(s.getX() - 19, s.getY() + 2, s.getZ() - 12, -45, 0);
            }).join();
            p.connection.sendCommand("starship g0 orbit");
            mc.options.hideGui = true;
            signal("VIEW");
        } else if (phase == 2 && age <= 40) {
            observe(ship, p);
            if (age % 2 == 0) ClientSmoke.shot(mc, "g0-inside-" + age);
        } else if (phase == 2 && age >= 42) {
            p.connection.sendCommand("starship g0 stop");
            server.submit(() -> {
                var s = (CabinEntity) server.overworld().getEntity(id);
                require(s.board(guest), "guest board");
            }).join();
            signal("CHEST");
        } else if (phase == 3) {
            if (age == 10) CabinSmoke.click(mc, ship, 2, 0, 2, CabinInput.USE);
            if (age > 15 && server.submit(() -> {
                var owner = server.getPlayerList().getPlayer(hostId);
                return owner.containerMenu instanceof ChestMenu a && guest.containerMenu instanceof ChestMenu b
                        && a.getContainer() == b.getContainer() && a.getSlot(0).getItem().getDamageValue() == 17;
            }).join()) {
                signal("TAKE");
                take(mc);
            }
        } else if (phase == 4 && age >= 25) {
            server.submit(() -> {
                var owner = server.getPlayerList().getPlayer(hostId);
                require(picks(owner) + picks(guest) == 1 && owner.containerMenu.getSlot(0).getItem().isEmpty(),
                        "duplicate or missing pick");
            }).join();
            p.closeContainer();
            signal("CLOSE");
        } else if (phase == 5 && age >= 15) {
            p.setYRot(ship.heading());
            p.setXRot(0);
            p.connection.sendCommand("starship g0 orbit");
            signal("WALK");
        } else if (phase == 6) {
            mc.options.keyRight.setDown(age < 25);
            mc.options.keyJump.setDown(age >= 8 && age <= 10);
            for (var other : mc.level.players()) if (other != p && ship.contains(other)) observe(ship, other);
            if (age >= 85) {
                server.submit(() -> {
                    var s = (CabinEntity) server.overworld().getEntity(id);
                    var owner = server.getPlayerList().getPlayer(hostId);
                    require(s.running() && s.supported(owner) && s.supported(guest)
                            && s.feet(owner).x() < -3.1 && s.feet(guest).x() > 3.1,
                            "simultaneous walk " + s.feet(owner) + " " + s.feet(guest));
                }).join();
                p.connection.sendCommand("starship g0 stop");
                signal("STOP");
            }
        } else if (phase == 7 && age >= 15) {
            x = ship.getX();
            z = ship.getZ();
            p.connection.sendCommand("starship g0 transfer");
            signal("JUMP");
        } else if (phase == 8 && age >= 90 && ship != null && ship.epoch() == 1) {
            boolean arrived = server.submit(() -> {
                var s = (CabinEntity) server.overworld().getEntity(id);
                var owner = server.getPlayerList().getPlayer(hostId);
                if (s.travelling()) return false;
                require(s.contains(owner) && s.contains(guest) && guest.distanceToSqr(s) < 30
                        && owner.distanceToSqr(s) < 30 && !guest.isPassenger() && !owner.isPassenger(), "crew");
                require(Math.abs(Math.hypot(s.getX() - x, s.getZ() - z) - 4096) < .05, "distance");
                return true;
            }).join();
            if (arrived) signal("LANDED");
        } else if (phase == 9 && age >= 25 && Files.exists(Path.of("../smoke-observer/landed-" + id))) {
            // Let the guest pilot, start a second leg, disconnect before commit.
            server.submit(() -> {
                var s = (CabinEntity) server.overworld().getEntity(id);
                var owner = server.getPlayerList().getPlayer(hostId);
                s.leave(owner, false);
                require(s.board(owner) && s.control(guest, "transfer"), "guest departure");
            }).join();
            signal("QUIT");
        } else if (phase == 10 && guest == null && age >= 130) {
            saveTrack();
            server.submit(() -> {
                var s = (CabinEntity) server.overworld().getEntity(id);
                require(s != null && !s.travelling() && s.epoch() == 1
                        && ArrivalTickets.reservedColumns(server) == 0, "pilot disconnect cancellation");
            }).join();
            String result = "PASS G0 loopback pair, one named pick, simultaneous walk and jump in orbit, 4096, pilot disconnect, released " + id;
            Files.writeString(Path.of("result.txt"), result);
            System.out.println(result);
            mc.stop();
        }
    }

    private PairSmoke() {}
}
