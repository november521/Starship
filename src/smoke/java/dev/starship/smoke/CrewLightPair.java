package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.GungnirDeck;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;

/** Exercises real remote players. Frame timing excludes screenshots and video readback. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class CrewLightPair {
    private static final boolean BEFORE = Boolean.getBoolean("starship.lightBaseline");
    private static final FlightCapture video = new FlightCapture("light-pair");
    private static final StringBuilder rows = new StringBuilder("phase,player,ship,world,dispatcher,remoteDraw,seated\n");
    private static final StringBuilder frames = new StringBuilder("frameNs\n");
    private static final StringBuilder recording = new StringBuilder("ns,scene\n");
    private static int light = -1, age;
    private static long last, lastVideo;
    private static boolean seated, timing, capture, suppressed, visible;
    private static String scene = "";

    @SubscribeEvent public static void player(RenderPlayerEvent.Post e) {
        if (scene.isEmpty() || e.getEntity() == Minecraft.getInstance().player) return;
        light = e.getPackedLight();
        seated = e.getRenderer().getModel().riding;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void hand(RenderHandEvent e) {
        if (!scene.equals("LIGHT_BRIDGE") || age < 50) return;
        suppressed |= e.isCanceled();
        visible |= !e.isCanceled();
    }

    static void frame(Minecraft mc) throws IOException {
        if (timing) {
            long now = System.nanoTime();
            if (last != 0) frames.append(now - last).append('\n');
            last = now;
        }
        if (capture && System.nanoTime() - lastVideo >= 33_333_333L) {
            lastVideo = System.nanoTime();
            recording.append(lastVideo).append(',').append(scene).append('\n');
            video.record(mc);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new IllegalStateException("Crew light pair " + scene + " " + what);
    }

    private static void inspect(Minecraft mc, Player p, CabinPlan plan, int level, boolean drawn) {
        var ship = CabinEntity.current(p);
        check(plan == null ? ship == null : ship != null && ship.plan() == plan, "ship " + p + " " + ship);
        var d = mc.getEntityRenderDispatcher();
        int raw = d.getRenderer(p).getPackedLightCoords(p, 1);
        int actual = d.getPackedLightCoords(p, 1);
        int expected = BEFORE || plan == null ? raw : LightTexture.pack(level, 0);
        String row = scene + "," + p.getScoreboardName() + "," + (ship == null ? "-" : ship.getUUID())
                + "," + raw + "," + actual + "," + (drawn ? light : "-") + "," + (drawn && seated);
        System.out.println("LIGHT PAIR " + row);
        rows.append(row).append('\n');
        check(actual == expected && (!drawn || light == expected), row + " expected " + expected);
    }

    static int step(Minecraft mc, String command, boolean mate) throws IOException {
        if (!scene.equals(command)) {
            scene = command;
            age = 0;
            light = -1;
            timing = capture = seated = false;
        }
        ++age;
        var p = mc.player;
        if (scene.equals("LIGHT_LOAD")) return 0;
        if (scene.equals("LIGHT_FINISH")) {
            video.close();
            Files.writeString(Path.of("light-pair.csv"), rows);
            Files.writeString(Path.of("light-frames.csv"), frames);
            Files.writeString(Path.of("light-video.csv"), recording);
            Files.writeString(Path.of("result.txt"), "PASS remote player noon, midnight, split ships, shore observer, "
                    + (mate ? "seated pilot" : "hidden hands") + ", baseline=" + BEFORE);
            mc.stop();
            return 0;
        }
        boolean bridge = scene.equals("LIGHT_BRIDGE");
        boolean together = scene.equals("LIGHT_NOON") || scene.equals("LIGHT_NIGHT");
        boolean shore = scene.equals("LIGHT_SHORE");
        if (age == 16) {
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = !bridge || mate;
            mc.gui.getChat().clearMessages(false);
            if (together) {
                p.setYRot(mate ? 90 : -90);
                p.setXRot(9);
            } else if (bridge && !mate) {
                GungnirSmoke.aim(mc, CabinEntity.current(p), GungnirDeck.Chair.STARBOARD);
            } else if (bridge) {
                p.setYRot(132);
                p.setXRot(11);
            }
        }
        if (bridge && !mate && age == 26) KeyMapping.click(mc.options.keyUse.getKey());
        if (scene.equals("LIGHT_NIGHT")) timing = age >= 65 && age < 205;
        if (mate && Boolean.getBoolean("starship.transitCapture"))
            capture = (together || bridge) && age >= 28 && age < 60;
        if (age != (scene.equals("LIGHT_NIGHT") ? 222 : 105)) return 0;
        var other = mc.level.players().stream().filter(a -> a != p).findFirst().orElseThrow();
        if (together) check(mc.level.getDayTime() % 24000 == (scene.equals("LIGHT_NOON") ? 6000 : 18000), "time");
        var pilotShip = together || bridge ? CabinPlan.GUNGNIR : shore ? null : CabinPlan.DAYLIGHT;
        inspect(mc, mate ? p : other, CabinPlan.GUNGNIR, bridge ? 13 : 14, together && !mate);
        // The starboard chair is directly under a D1 fixture at (9,21,-3).
        inspect(mc, mate ? other : p, pilotShip, bridge ? 14 : 13, (together || bridge) && mate);
        if (bridge) check(mate ? seated : suppressed && !visible, "seat=" + seated + " hidden=" + suppressed);
        ClientSmoke.shot(mc, scene.toLowerCase(Locale.ROOT));
        return switch (scene) {
            case "LIGHT_NOON" -> 3;
            case "LIGHT_NIGHT" -> 4;
            case "LIGHT_SPLIT" -> 5;
            case "LIGHT_SHORE" -> 6;
            case "LIGHT_BRIDGE" -> 7;
            default -> throw new IllegalStateException(scene);
        };
    }
}
