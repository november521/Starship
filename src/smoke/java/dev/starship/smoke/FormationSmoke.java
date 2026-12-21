package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinColumns;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.Formation;
import dev.starship.client.FormationDraws;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** External overhead view. Server simulation, client mirrors and actual draw calls are checked separately. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class FormationSmoke {
    private static Formation formation;
    private static volatile RuntimeException error;
    private static volatile int published = -1;
    private static int last = -1, samples, complete, onboard, renders;
    private static boolean started, firstSleep, secondSleep;
    private static long lastShells, lastPages, steadyBuilds = -1;
    private static final StringBuilder trace = new StringBuilder(
            "step,ships,visible,columns,cells,frames,fourDraws,shellBakes,rebuilds,bytes\n");

    private static void check(boolean ok, String msg) {
        if (!ok) throw new IllegalStateException("Formation " + published + " " + msg);
    }

    @SubscribeEvent public static void post(ServerTickEvent.Post event) {
        if (formation == null || published >= 1610 || error != null) return;
        try {
            published = formation.step();
        } catch (RuntimeException failure) {
            // Let the integrated server finish its tick and release chunks on normal shutdown.
            error = failure;
        }
    }

    @SubscribeEvent public static void frame(RenderFrameEvent.Post event) {
        if (published < 0) return;
        long shells = FormationDraws.hulls(), pages = FormationDraws.pages();
        if (published >= 150 && published <= 660 || published >= 890 && published <= 1400) {
            renders++;
            if (shells - lastShells == 4 && pages - lastPages == 32) complete++;
        }
        lastShells = shells;
        lastPages = pages;
    }

    static void step(Minecraft mc, int time) throws IOException {
        if (error != null) throw error;
        var server = mc.getSingleplayerServer();
        var player = mc.player;
        check(time < 6000, "timeout");
        if (time == 12) {
            // Wait for actual spectator and teleport acknowledgements. A new terrain region can take
            // more than 100 client ticks to generate and landing cancels creative flight.
            player.connection.sendCommand("gamemode spectator @s");
            player.connection.sendCommand("tp @s 8.0 " + (Formation.HEIGHT + 124) + " 8.0 0 90");
            mc.options.fov().set(80);
            mc.options.hideGui = true;
        }
        if (time < 100) return;
        boolean ready = player.isSpectator() && player.getAbilities().flying
                && player.distanceToSqr(8, Formation.HEIGHT + 124, 8) < .01 && Math.abs(player.getXRot() - 90) < .1;
        if (!started) {
            if (!ready) {
                check(time < 800, "camera " + player.position() + " pitch=" + player.getXRot());
                return;
            }
            server.submit(() -> { formation = new Formation(server.overworld()); }).join();
            started = true;
        }
        check(ready, "camera moved " + player.position());
        int t = published;
        if (t < 0 || t == last) return;
        if (last < 205 && t >= 205) ClientSmoke.shot(mc, "formation-orbit");
        if (last < 820 && t >= 820) ClientSmoke.shot(mc, "formation-sleep");
        if (last < 1060 && t >= 1060) ClientSmoke.shot(mc, "formation-resumed");
        boolean record = last < 0 || t / 20 != last / 20 || t == 1610;
        last = t;
        int ships = 0, visible = 0, cells = 0;
        for (var e : mc.level.entitiesForRendering()) if (e instanceof CabinEntity ship) {
            ships++;
            cells += ship.blocks().size();
            if (ship.shouldRender(player.getX(), player.getEyeY(), player.getZ())) visible++;
        }
        int columns = CabinColumns.of(mc.level).size();
        if (record) {
            trace.append(t).append(',').append(ships).append(',').append(visible).append(',').append(columns)
                    .append(',').append(cells).append(',').append(renders).append(',').append(complete)
                    .append(',').append(FormationDraws.bakes()).append(',').append(FormationDraws.builds())
                    .append(',').append(FormationDraws.bytes()).append('\n');
            Files.writeString(Path.of("formation.csv"), trace);
        }
        if (t >= 150 && t <= 660 || t >= 890 && t <= 1400) {
            samples++;
            if (ships == 4 && columns == 60 && cells == Formation.CELLS * 4) onboard++;
            if (t >= 270 && t < 600) {
                if (steadyBuilds < 0) steadyBuilds = FormationDraws.builds();
                check(FormationDraws.builds() == steadyBuilds, "unexpected rebuilding in stable flight");
            }
        }
        if (columns == 0 && ships == 4 && cells == Formation.CELLS * 4) {
            if (t >= 815 && t < 836) firstSleep = true;
            if (t >= 1555 && t < 1576) secondSleep = true;
        }
        if (t >= 260 && t < 600)
            check(visible == 4 && complete > 0, "drawn=" + complete + " tracked=" + ships + " visible=" + visible);
        if (t == 1610) {
            check(ships == 0 && columns == 0, "stale client copies");
            check(firstSleep && secondSleep && samples >= 500 && samples == onboard,
                    "missing client states sleep=" + firstSleep + "/" + secondSleep + " samples=" + onboard + "/" + samples);
            check(complete >= 100 && renders > 0 && complete * 100L >= renders * 95L, "incomplete drawing");
            check(FormationDraws.bakes() > 0 && FormationDraws.bakes() <= 16, "hull cache");
            String result = "PASS normal terrain, four orbiting hangars, four simulated pilots, one observer, "
                    + (Formation.CELLS * 4) + " blocks, 64 devices, 64 products, 2 orbits, columns 60/0/60/0"
                    + " snapshots=" + samples + " fullDraws=" + complete + "/" + renders
                    + " hullBakes=" + FormationDraws.bakes() + " rebuilds=" + FormationDraws.builds();
            System.out.println(result);
            Files.writeString(Path.of("result.txt"), result);
            mc.stop();
        }
    }

    private FormationSmoke() {}
}
