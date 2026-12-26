package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.Welcome;
import dev.starship.client.CabinClient;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class ReturnSmoke {
    private static Welcome test;
    private static volatile int step = -1;
    private static volatile RuntimeException error;
    private static boolean attached;
    private static int samples;
    private static double maxDrop;

    @SubscribeEvent public static void post(ServerTickEvent.Post event) {
        if (test == null || step >= 283 || error != null) return;
        try {
            step = test.step();
        } catch (RuntimeException failure) {
            error = failure;
        }
    }

    static void step(Minecraft mc, int tick) throws IOException {
        if (error != null) throw error;
        if (tick > 1400) throw new IllegalStateException("Late deck timeout " + step);
        if (tick == 10) mc.player.connection.sendCommand("tp @s 0.5 -60 0.5 0 0");
        if (tick == 55) {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            server.submit(() -> { test = new Welcome(server.getPlayerList().getPlayer(id)); }).join();
        }
        int now = step;
        if (now >= 14 && now <= 54) {
            samples++;
            maxDrop = Math.max(maxDrop, -34 - mc.player.getY());
        }
        if (now >= 66 && now <= 90) {
            var active = CabinClient.active();
            if (active != null && active.getUUID().equals(test.id()) && active.isPilot(mc.player)
                    && Math.abs(mc.player.getY() + 34) < .001 && Math.abs(mc.player.getX() - 1.5) < .001)
                attached = true;
        }
        if (now == 283) {
            if (!attached || samples < 10 || maxDrop > 2 || CabinClient.active() != null || mc.player.getY() > -59)
                throw new IllegalStateException("Late deck client samples=" + samples + " drop=" + maxDrop
                        + " attached=" + attached + " position=" + mc.player.position());
            Files.writeString(Path.of("result.txt"), "PASS deck published 56 server ticks late, pilot and local feet, "
                    + "external teleport, missing ship timeout, invalid dimension and NaN, maxServerDrop="
                    + test.drop() + " maxClientDrop=" + maxDrop + " samples=" + samples);
            mc.stop();
        }
    }

    private ReturnSmoke() {}
}
