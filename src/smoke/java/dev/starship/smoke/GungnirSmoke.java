package dev.starship.smoke;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.CabinSaveChecks;
import dev.starship.cabin.GungnirDeck;
import dev.starship.client.CabinClient;
import dev.starship.client.GungnirDraws;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.block.Blocks;

final class GungnirSmoke {
    private static final Cell BLOCK = new Cell(2, 7, 0);
    private static final Cell CEILING = new Cell(19, 9, 0), WALL = new Cell(20, 13, 2);
    private static final Cell[] DECKS = {new Cell(12, 19, 1), new Cell(20, 12, 0),
            new Cell(19, 7, 0), new Cell(23, 0, 0)};
    private static Pose start, stopped;
    private static UUID id;
    private static int entered, cargo;
    private static boolean floated, crossed;
    private static double peak;
    private static final boolean IRIS = "g1-iris".equals(System.getProperty("starship.g0"));

    private static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException("G1 " + why);
    }

    static String reopen(Minecraft mc) throws IOException {
        var lines = Files.readAllLines(Path.of("g1.txt"));
        var world = lines.getFirst();
        check(world.matches("FlightTest-[0-9]+"), "test world");
        id = UUID.fromString(lines.get(1));
        mc.createWorldOpenFlows().openWorld(world, () -> { throw new IllegalStateException("Cannot load G1 world"); });
        return world;
    }

    static void step(Minecraft mc, int tick, boolean reload, String world) throws IOException {
        var p = mc.player;
        var active = CabinClient.active();
        var o = mc.options;
        if (reload) {
            if (tick == 4) p.connection.sendCommand("weather rain 1200");
            if (tick == 1 || tick == 10 || tick == 40 || tick == 98) {
                var server = mc.getSingleplayerServer();
                var uuid = p.getUUID();
                server.execute(() -> {
                    var who = server.getPlayerList().getPlayer(uuid);
                    if (who != null && server.overworld().getEntity(id) instanceof CabinEntity cabin) {
                        System.out.println("G1 login tick=" + tick + " position=" + who.position()
                                + " ship=" + cabin.pose() + " member=" + cabin.contains(who) + " feet=" + cabin.feet(who));
                    }
                });
            }
            if (tick == 100) {
                check(active != null && active.getUUID().equals(id) && active.plan() == CabinPlan.GUNGNIR, "rejoin");
                boolean legacy = Boolean.getBoolean("starship.alpha22");
                System.out.println("G1 restored " + active.blocks() + " feet=" + active.feet(p) + " well=" + active.wellDepth());
                var tags = Files.readAllLines(Path.of("g1.txt"));
                boolean current = tags.contains("alpha24") || tags.contains("alpha25") || tags.contains("alpha26");
                check(active.blocks().size() == (legacy ? 2 : current ? 5 : 1) && active.blocks().get(BLOCK).is(Blocks.GOLD_BLOCK), "saved cargo");
                if (current) verifyDecks(active);
                check(!active.isPilot(p), "reclaimed helm without a click");
                if (legacy) check(active.blocks().get(new Cell(3, 7, -2)).is(Blocks.EMERALD_BLOCK), "saved emerald");
                boolean chair = tags.contains("chair");
                int deck = chair ? 0 : 2;
                check(!p.isPassenger() && active.supported(p) && active.standingFits(p)
                        && GungnirDeck.room(active.feet(p)) == deck, "restored footing");
                if (chair) check(active.feet(p).equals(GungnirDeck.Chair.STARBOARD.aisle()), "unsafe seat restore");
                var here = p.blockPosition();
                check(mc.level.isRainingAt(here.above(48)) && !mc.level.isRainingAt(here) && !p.isInWaterOrRain(),
                        "reloaded client shelter");
                var server = mc.getSingleplayerServer();
                var uuid = p.getUUID();
                check(server.submit(() -> {
                    var who = server.getPlayerList().getPlayer(uuid);
                    var level = server.overworld();
                    CabinSaveChecks.verify(level);
                    return level.isRainingAt(here.above(48)) && !level.isRainingAt(here) && !who.isInWaterOrRain();
                }).join(), "reloaded server shelter");
                Files.writeString(Path.of("result.txt"), "PASS rejoin unseated on D" + (deck + 1) + " with " + active.blocks().size()
                        + " blocks, dual hull save fixtures, rain shelter client+server, source="
                        + (legacy ? "alpha22" : current ? tags.get(2) : "alpha23") + " " + id);
                mc.stop();
            }
            return;
        }
        if (tick == 12) {
            GungnirDraws.watch();
            p.connection.sendCommand("tp @s 0.5 -60 0.5 0 0");
            p.connection.sendCommand("time set 2000");
            p.connection.sendCommand("gamerule doDaylightCycle false");
        }
        if (tick == 65) p.connection.sendCommand("starship g1 gungnir");
        if (tick < 100) return;
        var ships = mc.level.getEntitiesOfClass(CabinEntity.class, p.getBoundingBox().inflate(100));
        check(ships.size() == 1 && ships.getFirst().plan() == CabinPlan.GUNGNIR, "spawn " + ships.size());
        var ship = ships.getFirst();
        var local = ship.pose().local(new Point(p.getX(), p.getY(), p.getZ()));
        if (tick % 20 == 0) System.out.println("G1 " + tick + " " + local + " aboard=" + (active != null));
        if (tick == 100) {
            check(active == null, "spawn boarded player");
            id = ship.getUUID();
            p.setXRot(-15);
        }
        if (tick == 124) {
            ClientSmoke.shot(mc, "well");
            p.connection.sendCommand("gamemode survival");
        }
        if (tick < 142) return;
        if (entered == 0) {
            check(tick < 265, "well timeout " + local);
            o.keyUp.setDown(local.z() < -1.25 && active == null);
            if (p.hasEffect(MobEffects.LEVITATION)) {
                if (!floated) ClientSmoke.shot(mc, "capture");
                floated = true;
                if (!crossed && local.y() > -1.8 && local.y() < 0) {
                    crossed = true;
                    ClientSmoke.shot(mc, "inside-ring");
                }
            }
            if (active == null) return;
            check(floated && !p.isPassenger() && !p.isCreative(), "no survival capture");
            check(crossed && GungnirDeck.exit(ship.feet(p)) && GungnirDeck.lift(ship.feet(p)) == -1,
                    "did not rise through the glass well " + local);
            entered = tick;
            o.keyUp.setDown(false);
        }
        int age = tick - entered;
        if (age <= 5) check(Math.abs(p.getXRot() + 15) < .01 && Math.abs(p.getYRot()) < .01,
                "forced well view " + p.getYRot() + " " + p.getXRot());
        if (age == 6) {
            // Turn to walk to the lift only after checking the actual arrival.
            p.setXRot(19);
            p.setYRot(90);
        }
        if (age > 4) check(!p.hasEffect(MobEffects.LEVITATION), "residual levitation");
        if (age == 9) ClientSmoke.shot(mc, "arrival");
        if (age < 58) {
            check(active == ship, "lost on arrival");
            o.keyUp.setDown(age >= 12 && local.x() > GungnirDeck.pad(3).x() + .25);
            if (age == 48) p.setXRot(83);
            if (age == 53) ClientSmoke.shot(mc, "lift");
            return;
        }
        int t = age - 58;
        if (t == 0) { p.setXRot(8); p.setYRot(-90); }
        if (t >= 190 && t < 240) {
            check(active == ship, "lost walking back to the well");
            o.keyUp.setDown(t >= 194 && local.x() < GungnirDeck.WELL.x() - .25);
            if (t == 234) {
                check(GungnirDeck.exit(ship.feet(p)), "missed return well " + local);
                p.setXRot(68);
            }
            if (t == 238) ClientSmoke.shot(mc, "exit");
            return;
        }
        if (t >= 240) t -= 50;
        if (t < 182) check(active != null, "lost crew " + t);
        switch (t) {
            case 10, 39, 68, 107, 134, 161 -> {
                int index = switch(t) {
                    case 10 -> 3;
                    case 39, 161 -> 2;
                    case 68, 134 -> 1;
                    default -> 0;
                };
                check(GungnirDeck.lift(ship.feet(p)) == index, "wrong pad at " + t + " " + ship.feet(p));
                ClientSmoke.shot(mc, "deck-" + (index + 1));
            }
            case 99 -> {
                check(Math.abs(p.getYRot() + 90) < .01 && Math.abs(p.getXRot() - 8) < .01, "forced D1 view");
                p.setYRot(90); // Look down the bridge aisle for the guide.
            }
            case 16, 46, 77 -> o.keyJump.setDown(true);
            case 34, 62, 94 -> o.keyJump.setDown(false);
            case 112, 139, 166, 191 -> o.keyShift.setDown(true);
            case 128, 155, 181, 202 -> o.keyShift.setDown(false);
            case 186 -> {
                check(GungnirDeck.lift(ship.feet(p)) == 3 && Math.abs(p.getYRot() - 90) < .01,
                        "return to D4 or forced view");
                p.setYRot(-90); // Walk back to the well.
            }
            case 201 -> {
                check(active == null && !p.onGround() && !p.hasEffect(MobEffects.SLOW_FALLING)
                        && local.y() < -.3 && local.y() > -8, "not falling through the well " + local);
            }
            case 221 -> {
                check(Math.abs(p.getXRot() - 68) < .01 && Math.abs(p.getYRot() + 90) < .01, "forced exit view");
                check(active == null && p.onGround() && Math.abs(p.getY() + 60) < .05, "exit loop " + local);
                // Teleport into the ship with no boarding command. Membership must recover at this position.
                var contact = ship.pose().world(new Point(0, 7, -.5));
                p.connection.sendCommand("tp @s " + contact.x() + " " + contact.y() + " " + contact.z() + " 0 0");
            }
            case 242 -> {
                check(active == ship && Math.abs(local.y() - 7) < .01, "missed interior " + local);
                o.keyJump.setDown(true);
            }
            case 248 -> o.keyJump.setDown(false);
            case 275 -> {
                check(peak > 7.75 && active == ship && Math.abs(local.y() - 7) < .01, "ordinary jump " + peak);
                o.keyShift.setDown(true);
                WorkshopSmoke.hold(mc, "gold_block 2");
            }
            case 285 -> o.keyShift.setDown(false);
            case 300 -> {
                check(active == ship && Math.abs(local.y() - 7) < .01, "ordinary sneak");
                FreedomSmoke.use(mc, ship, BLOCK, 7);
            }
            case 325 -> {
                check(ship.blocks().size() == 1 && ship.blocks().get(BLOCK).is(Blocks.GOLD_BLOCK)
                        && p.getMainHandItem().getCount() == 1, "placement " + ship.blocks());
                check(ship.surface().lightAt(BLOCK) >= 13, "dark cargo");
                ClientSmoke.shot(mc, "cargo");
                cargo = ship.surface().lightAt(BLOCK);
            }
            case 345 -> {
                var bridge = ship.pose().world(new Point(11.5, 19, -.5));
                p.connection.sendCommand("tp @s " + bridge.x() + " " + bridge.y() + " " + bridge.z());
            }
            case 365 -> {
                check(active == ship && GungnirDeck.room(ship.feet(p)) == 0, "external deck change " + local);
                p.connection.sendCommand("tp @s 0.5 -60 0.5");
            }
            case 385 -> {
                check(active == null && Math.abs(local.y() + 8) < .05, "external departure " + local);
                var contact = ship.pose().world(new Point(0, 6.95, -.5));
                p.connection.sendCommand("tp @s " + contact.x() + " " + contact.y() + " " + contact.z());
            }
            case 405 -> {
                check(active == ship && Math.abs(local.y() - 7) < .01, "floor tolerance " + local);
                WorkshopSmoke.hold(mc, "emerald_block 6");
                move(mc, ship, 19, 7);
            }
            case 425 -> place(mc, ship, 2);
            case 442 -> {
                verify(mc, ship, 2, 5);
                move(mc, ship, 20, 12);
            }
            case 460 -> place(mc, ship, 1);
            case 478 -> {
                verify(mc, ship, 1, 4);
                move(mc, ship, 22, 0);
            }
            case 487 -> {
                // A real use on the glass well must reject the held block without consuming it.
                FreedomSmoke.use(mc, ship, new Cell(20, 0, -1), 0);
            }
            case 496 -> {
                check(ship.blocks().size() == 3 && p.getMainHandItem().getCount() == 4, "filled the well");
                place(mc, ship, 3);
            }
            case 514 -> {
                verify(mc, ship, 3, 3);
                move(mc, ship, 11.8, 19);
            }
            case 533 -> place(mc, ship, 0);
            case 551 -> {
                verify(mc, ship, 0, 2);
                verifyDecks(ship);
            }
            case 556 -> {
                mc.gui.getChat().clearMessages(false);
                mc.getToasts().clear();
                o.hideGui = false;
                aim(mc, ship, GungnirDeck.Chair.STARBOARD);
            }
            case 565 -> {
                check(ship.helm(CabinClient.hovered(ship)), "no chair highlight " + CabinClient.hovered(ship));
                ClientSmoke.shot(mc, "bridge-chair");
            }
            case 570 -> KeyMapping.click(o.keyUse.getKey());
            case 590 -> {
                check(ship.driving(p) && ship.feet(p).equals(GungnirDeck.Chair.STARBOARD.feet()), "right chair " + local);
                check(!p.isCreative() && p.getMainHandItem().getCount() == 2, "chair consumed a block");
                check(Math.abs(net.minecraft.util.Mth.wrapDegrees(p.getYRot() - ship.bow())) < .1, "seat yaw " + p.getYRot());
                start = ship.pose();
                ClientSmoke.shot(mc, "pilot");
                o.keyUp.setDown(true);
                o.keyJump.setDown(true);
                o.keyRight.setDown(true);
            }
            case 625 -> {
                check(active == ship && ship.driving(p) && ship.supported(p), "unseated by movement");
                check(ship.heading() > 8 && ship.getX() < start.x() - 5 && ship.getY() > start.y() + 3,
                        "flight " + start + " -> " + ship.pose() + " focus=" + mc.isWindowActive());
                check(!p.getAbilities().flying, "player flight leaked");
                o.setCameraType(CameraType.THIRD_PERSON_BACK);
                p.setYRot(ship.bow());
                p.setXRot(0);
                o.keyJump.setDown(false);
            }
            case 635 -> ClientSmoke.shot(mc, "chase");
            case 638 -> {
                p.setYRot(ship.bow() + 55);
                p.setXRot(6);
            }
            case 648 -> {
                check(mc.gameRenderer.getMainCamera().getPosition().distanceTo(p.position()) > 65, "camera trapped");
                ClientSmoke.shot(mc, "flight");
                verifyDecks(ship);
                KeyMapping.click(o.keyUse.getKey());
            }
            case 654 -> mapping(mc, "key.starship.brake").setDown(true);
            case 665 -> {
                stopped = ship.pose();
                KeyMapping.click(mapping(mc, "key.starship.panel").getKey());
            }
            case 671 -> {
                check(mc.screen != null && ship.driving(p), "no flight reference");
                ClientSmoke.shot(mc, "help");
            }
            case 673 -> mc.setScreen(null);
            case 677 -> {
                check(stopped.equals(ship.pose()) && p.getMainHandItem().getCount() == 2, "brake or stray placement");
                o.keyUp.setDown(false);
                o.keyRight.setDown(false);
                mapping(mc, "key.starship.brake").setDown(false);
                o.keyDown.setDown(true);
                o.keyLeft.setDown(true);
                mapping(mc, "key.starship.descend").setDown(true);
            }
            case 701 -> {
                check(ship.getY() < stopped.y() - 1 && ship.getX() > stopped.x() + 1 && ship.heading() < stopped.yaw() - 3,
                        "reverse, descent and left " + ship.pose() + " vs " + stopped);
                o.setCameraType(CameraType.FIRST_PERSON);
                o.keyDown.setDown(false);
                o.keyLeft.setDown(false);
                mapping(mc, "key.starship.descend").setDown(false);
                o.keyShift.setDown(true);
            }
            case 711 -> {
                check(active == ship && !ship.isPilot(p) && GungnirDeck.room(ship.feet(p)) == 0, "dismount " + local);
                o.keyShift.setDown(false);
                stopped = ship.pose();
            }
            case 723 -> {
                check(ship.pose().equals(stopped) && ship.standingFits(p), "off-seat drift or stuck " + local);
                move(mc, ship, 11.8, 19);
            }
            case 742 -> aim(mc, ship, GungnirDeck.Chair.PORT);
            case 748 -> KeyMapping.click(o.keyUse.getKey());
            case 766 -> {
                check(ship.driving(p) && ship.feet(p).equals(GungnirDeck.Chair.PORT.feet()), "left chair " + local);
                mapping(mc, "key.starship.descend").setDown(true);
            }
            case 836 -> {
                check(ship.driving(p) && ship.getY() >= -56.01 && ship.getY() <= -55.4, "floor stop " + ship.pose());
                stopped = ship.pose();
                mapping(mc, "key.starship.descend").setDown(false);
                o.keyShift.setDown(true);
            }
            case 847 -> o.keyShift.setDown(false);
            case 864 -> {
                check(active == ship && !ship.driving(p) && ship.pose().equals(stopped), "lost after stop");
                o.hideGui = true;
                move(mc, ship, GungnirDeck.pad(3).x(), 0);
            }
            case 887 -> {
                check(active == ship && GungnirDeck.lift(ship.feet(p)) == 3, "rotated recovery " + local);
                o.keyJump.setDown(true);
            }
            case 895 -> o.keyJump.setDown(false);
            case 915 -> {
                check(active == ship && GungnirDeck.lift(ship.feet(p)) == 2, "rotated lift " + local);
                verifyDecks(ship);
                WorkshopSmoke.hold(mc, "diamond_pickaxe");
                move(mc, ship, 19, 7);
            }
            case 935 -> MiningSmoke.attack(mc, ship, DECKS[2]);
            case 965 -> MiningSmoke.release(mc);
            case 979 -> {
                check(ship.blocks().size() == 4 && !ship.blocks().containsKey(DECKS[2]), "rotated mining");
                WorkshopSmoke.hold(mc, "emerald_block 2");
            }
            case 990 -> {
                o.hideGui = false;
                mc.gui.getChat().clearMessages(false);
                mc.getToasts().clear();
                p.setYRot(ship.heading() + 35);
                p.setXRot(31);
            }
            case 997 -> ClientSmoke.shot(mc, "grid");
            case 1000 -> {
                p.setYRot(ship.heading());
                p.setXRot(56);
            }
            case 1005 -> ClientSmoke.shot(mc, "grid-free");
            case 1010 -> {
                o.hideGui = true;
                place(mc, ship, 2);
            }
            case 1023 -> verify(mc, ship, 2, 1);
            case 1030 -> FreedomSmoke.use(mc, ship, CEILING, 10.75);
            case 1046 -> {
                check(ship.blocks().containsKey(CEILING) && p.getMainHandItem().isEmpty(), "ceiling support");
                WorkshopSmoke.hold(mc, "diamond_pickaxe");
            }
            case 1060 -> MiningSmoke.attack(mc, ship, CEILING);
            case 1089 -> MiningSmoke.release(mc);
            case 1100 -> {
                verifyDecks(ship);
                move(mc, ship, 20, 12);
                WorkshopSmoke.hold(mc, "emerald_block 2");
            }
            case 1120 -> FreedomSmoke.use(mc, ship, WALL, 13.5);
            case 1135 -> {
                check(ship.blocks().containsKey(WALL) && p.getMainHandItem().getCount() == 1, "wall support");
                WorkshopSmoke.hold(mc, "diamond_pickaxe");
            }
            case 1150 -> MiningSmoke.attack(mc, ship, WALL);
            case 1180 -> MiningSmoke.release(mc);
            case 1190 -> {
                verifyDecks(ship);
                move(mc, ship, 11.8, 19);
            }
            case 1210 -> aim(mc, ship, GungnirDeck.Chair.STARBOARD);
            case 1218 -> KeyMapping.click(o.keyUse.getKey());
            case 1238 -> {
                verifyDecks(ship);
                check(ship.driving(p), "re-enter on turned ship");
                Files.writeString(Path.of("g1.txt"), world + "\n" + id + "\nalpha26\nchair");
                Files.writeString(Path.of("result.txt"), "PASS survival ascent through station 82, effect removed, walk to 76.3, D4-D3-D2-D1 and back, "
                        + "release, interior recovery, off-pad jump/sneak, external teleport in/out, survival building all four decks, "
                        + "both chairs via use key, forward/reverse, yaw both ways, climb/descent, third person, brake, release, "
                        + "terrain stop, rotated lift, survival mining and replacing while rotated, ceiling and wall, occupied seat at quit, cargo light=" + cargo + " " + GungnirDraws.result(IRIS));
                mc.stop();
            }
        }
        if (t >= 560) mc.setWindowActive(true); // Restore focus only inside the hidden test client.
        if (t >= 242 && t <= 275) peak = Math.max(peak, local.y());
    }
    private static void move(Minecraft mc, CabinEntity ship, double x, int y) {
        var to = ship.pose().world(new Point(x, y, -.5));
        mc.player.connection.sendCommand("tp @s " + to.x() + " " + to.y() + " " + to.z());
    }

    private static KeyMapping mapping(Minecraft mc, String name) {
        for (var key : mc.options.keyMappings) if (key.getName().equals(name)) return key;
        throw new IllegalStateException("Missing " + name);
    }

    static void aim(Minecraft mc, CabinEntity ship, GungnirDeck.Chair chair) {
        var p = mc.player;
        var feet = ship.feet(p);
        var target = chair.feet();
        double dx = target.x() - feet.x(), dz = target.z() - feet.z();
        p.setYRot(ship.heading() + (float) Math.toDegrees(Math.atan2(-dx, dz)));
        p.setXRot(10);
        var hit = ship.look(p, p.getYRot() - ship.heading(), p.getXRot());
        check(GungnirDeck.chair(hit) == chair, "missed " + chair + " " + hit);
    }

    private static void place(Minecraft mc, CabinEntity ship, int index) {
        check(GungnirDeck.room(ship.feet(mc.player)) == index, "build deck " + index);
        FreedomSmoke.use(mc, ship, DECKS[index], DECKS[index].y());
    }

    private static void verify(Minecraft mc, CabinEntity ship, int index, int held) throws IOException {
        check(ship.blocks().containsKey(DECKS[index]) && mc.player.getMainHandItem().getCount() == held,
                "place D" + (index + 1) + " " + ship.blocks() + " held=" + mc.player.getMainHandItem());
        ClientSmoke.shot(mc, "build-d" + (index + 1));
    }

    private static void verifyDecks(CabinEntity ship) {
        check(ship.blocks().size() == 5 && ship.blocks().get(BLOCK).is(Blocks.GOLD_BLOCK), "cargo " + ship.blocks());
        for (var cell : DECKS) check(ship.blocks().get(cell).is(Blocks.EMERALD_BLOCK)
                && ship.surface().lightAt(cell) >= 13, "deck block " + cell);
    }

    private GungnirSmoke() {}
}
